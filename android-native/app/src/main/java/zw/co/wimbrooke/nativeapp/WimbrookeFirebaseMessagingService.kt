package zw.co.wimbrooke.nativeapp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val WIMBROOKE_API = "https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/"
private const val WIMBROOKE_NOTIFICATION_CHANNEL = "wimbrooke_business_alerts_v2"

private val pushHttp by lazy {
    OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
}

suspend fun unregisterCurrentWimbrookeFcmToken(accessToken: String) {
    withContext(Dispatchers.IO) {
        val deviceToken = Tasks.await(FirebaseMessaging.getInstance().token)
        val payload = JSONObject().put("token", deviceToken).toString()
        val request = Request.Builder()
            .url(WIMBROOKE_API + "api/notifications/device-token")
            .header("Authorization", "Bearer " + accessToken)
            .delete(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        pushHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Push unregistration failed: HTTP ${response.code}")
        }
    }
}

suspend fun registerCurrentWimbrookeFcmToken(accessToken: String) {
    withContext(Dispatchers.IO) {
        val deviceToken = Tasks.await(FirebaseMessaging.getInstance().token)
        val payload = JSONObject().put("token", deviceToken).put("platform", "android").toString()
        val request = Request.Builder()
            .url(WIMBROOKE_API + "api/notifications/device-token")
            .header("Authorization", "Bearer " + accessToken)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        pushHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty()
                throw IOException("Push registration failed (HTTP ${response.code}): ${detail.take(240)}")
            }
        }
    }
}

class WimbrookeFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                val key = MasterKey.Builder(this@WimbrookeFirebaseMessagingService)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                val prefs = EncryptedSharedPreferences.create(
                    this@WimbrookeFirebaseMessagingService, "wimbrooke_session", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
                val sessionToken = prefs.getString("token", null) ?: return@runCatching
                registerTokenDirect(sessionToken, token)
            }
        }
    }

    private suspend fun registerTokenDirect(sessionToken: String, deviceToken: String) {
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("token", deviceToken).put("platform", "android").toString()
            val request = Request.Builder()
                .url(WIMBROOKE_API + "api/notifications/device-token")
                .header("Authorization", "Bearer " + sessionToken)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            pushHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Push token refresh registration failed: HTTP ${response.code}")
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        // Device tokens are registered to one authenticated account. Reject
        // any push whose supplied recipient metadata conflicts with this device.
        val key = try {
            MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        } catch (_: Exception) { return }
        val session = try {
            EncryptedSharedPreferences.create(
                this, "wimbrooke_session", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) { return }
        if (session.getString("token", null).isNullOrBlank()) return
        val profile = try {
            EncryptedSharedPreferences.create(
                this, "wimbrooke_offline_workspace", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            ).getString("staff-profile", null)?.let { JSONObject(it) }
        } catch (_: Exception) { null } ?: return
        val localUserId = profile.optString("id")
        val localRole = profile.optString("role")
        val localBranch = profile.optString("branch")
        val recipientId = data["recipient_user_id"]
        val recipientRole = data["recipient_role"]
        val recipientBranch = data["recipient_branch"]
        if (!recipientId.isNullOrBlank() && recipientId != localUserId) return
        if (!recipientRole.isNullOrBlank() && recipientRole != localRole) return
        if (localRole != "admin" && !recipientBranch.isNullOrBlank() && !recipientBranch.equals(localBranch, ignoreCase = true)) return
        val title = data["title"] ?: message.notification?.title ?: "Wimbrooke update"
        val body = data["body"] ?: message.notification?.body ?: "There is a new business notification."
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                WIMBROOKE_NOTIFICATION_CHANNEL, "Wimbrooke business alerts", NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Important updates from your Wimbrooke business system." })
        }
        val notificationId = data["notification_id"] ?: data["id"].orEmpty()
        val androidNotificationId = (notificationId.ifBlank { "$title|$body|" + System.currentTimeMillis() }).hashCode()
        val destination = data["target_module"] ?: data["destination"].orEmpty()
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("wimbrooke_notification_id", notificationId)
            putExtra("wimbrooke_notification_destination", destination)
        }
        val pendingIntent = PendingIntent.getActivity(
            this, androidNotificationId, openApp, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, WIMBROOKE_NOTIFICATION_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                Log.w("WimbrookePush", "Notification received but Android notification permission is disabled.")
                return
            }
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                Log.w("WimbrookePush", "Notification received but app notifications are disabled in Android settings.")
                return
            }
            NotificationManagerCompat.from(this).notify(
                androidNotificationId, notification
            )
        } catch (error: Exception) {
            Log.e("WimbrookePush", "Could not display business notification", error)
        }
    }
}
