package zw.co.wimbrooke.app

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LoginRequest(val identifier: String, val password: String)
data class LoginResponse(val token: String?, val user: JsonObject?, val workspace: JsonObject?)
data class CurrentUserResponse(val user: JsonObject?)
data class PosStateResponse(val state: JsonObject?, val updatedAt: String?)

interface WimbrookeApi {
    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): LoginResponse

    @GET("api/auth/me")
    suspend fun currentUser(@Header("Authorization") authorization: String): CurrentUserResponse

    @POST("api/auth/logout")
    suspend fun logout(@Header("Authorization") authorization: String): JsonObject

    @GET("api/pos/state")
    suspend fun posState(@Header("Authorization") authorization: String): PosStateResponse

    @GET("api/cashier/sales")
    suspend fun cashierSales(@Header("Authorization") authorization: String): JsonObject

    @POST("api/cashier/sales")
    suspend fun createCashierSale(@Header("Authorization") authorization: String, @Header("Idempotency-Key") requestId: String, @Body body: JsonObject): JsonObject
}

object WimbrookeRepository {
    private const val SESSION_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    private val api: WimbrookeApi by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .client(OkHttpClient.Builder().build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(WimbrookeApi::class.java)
    }

    lateinit var appContext: Context

    data class Session(
        val token: String,
        val user: JsonObject,
        val workspace: JsonObject? = null
    )

    private fun preferences() = EncryptedSharedPreferences.create(
        appContext,
        "wimbrooke_secure_session",
        MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    suspend fun signIn(identifier: String, password: String): Session = withContext(Dispatchers.IO) {
        require(identifier.isNotBlank() && password.isNotBlank()) {
            "Enter your username and password."
        }
        val response = api.login(LoginRequest(identifier.trim(), password))
        val token = response.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The Enterprise API did not return a session token.")
        val user = response.user
            ?: throw IllegalStateException("The Enterprise API did not return the user profile.")
        val now = System.currentTimeMillis()
        preferences().edit()
            .putString("token", token)
            .putString("user", user.toString())
            .putString("workspace", response.workspace?.toString())
            .putLong("saved_at", now)
            .apply()
        Session(token, user, response.workspace)
    }

    suspend fun restoreSession(isOnline: Boolean): Session? = withContext(Dispatchers.IO) {
        val prefs = preferences()
        val token = prefs.getString("token", null) ?: return@withContext null
        val savedAt = prefs.getLong("saved_at", 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > SESSION_MAX_AGE_MS) {
            clearSession()
            return@withContext null
        }
        if (isOnline) {
            val user = try {
                api.currentUser("Bearer $token").user
            } catch (_: Exception) {
                null
            }
            if (user == null) {
                clearSession()
                return@withContext null
            }
            prefs.edit().putString("user", user.toString()).apply()
            val workspace = prefs.getString("workspace", null)?.let {
                try { com.google.gson.JsonParser.parseString(it).asJsonObject } catch (_: Exception) { null }
            }
            return@withContext Session(token, user, workspace)
        }
        val userJson = prefs.getString("user", null) ?: return@withContext null
        val user = try {
            com.google.gson.JsonParser.parseString(userJson).asJsonObject
        } catch (_: Exception) {
            clearSession()
            return@withContext null
        }
        val workspace = prefs.getString("workspace", null)?.let {
            try { com.google.gson.JsonParser.parseString(it).asJsonObject } catch (_: Exception) { null }
        }
        Session(token, user, workspace)
    }

    suspend fun loadPosState(session: Session): PosStateResponse = withContext(Dispatchers.IO) {
        api.posState("Bearer ${session.token}")
    }

    suspend fun loadCashierSales(session: Session): JsonObject = withContext(Dispatchers.IO) {
        api.cashierSales("Bearer ${session.token}")
    }

    suspend fun createCashierSale(session: Session, requestId: String, body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        api.createCashierSale("Bearer ${session.token}", requestId, body)
    }

    data class PendingSale(val requestId: String, val staffId: String, val body: JsonObject)

    fun queueOfflineSale(requestId: String, staffId: String, body: JsonObject) {
        val prefs = preferences()
        val queue = try {
            com.google.gson.JsonParser.parseString(prefs.getString("pending_sales", "[]")).asJsonArray
        } catch (_: Exception) { com.google.gson.JsonArray() }
        val row = com.google.gson.JsonObject()
        row.addProperty("requestId", requestId)
        row.addProperty("staffId", staffId)
        row.add("body", body.deepCopy())
        queue.add(row)
        prefs.edit().putString("pending_sales", queue.toString()).apply()
    }

    fun pendingOfflineSales(): List<PendingSale> {
        val queue = try {
            com.google.gson.JsonParser.parseString(preferences().getString("pending_sales", "[]")).asJsonArray
        } catch (_: Exception) { com.google.gson.JsonArray() }
        return queue.mapNotNull { element ->
            try {
                val row = element.asJsonObject
                PendingSale(row.get("requestId").asString, row.get("staffId")?.asString.orEmpty(), row.getAsJsonObject("body"))
            } catch (_: Exception) { null }
        }
    }

    fun removePendingOfflineSale(requestId: String) {
        val prefs = preferences()
        val queue = try {
            com.google.gson.JsonParser.parseString(prefs.getString("pending_sales", "[]")).asJsonArray
        } catch (_: Exception) { com.google.gson.JsonArray() }
        val remaining = com.google.gson.JsonArray()
        queue.forEach { element ->
            try { if (element.asJsonObject.get("requestId").asString != requestId) remaining.add(element) }
            catch (_: Exception) { }
        }
        prefs.edit().putString("pending_sales", remaining.toString()).apply()
    }

    suspend fun syncPendingOfflineSales(session: Session): Int = withContext(Dispatchers.IO) {
        var synced = 0
        val activeStaffId = session.user.get("id")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
        for (pending in pendingOfflineSales()) {
            if (pending.staffId.isBlank() || pending.staffId != activeStaffId) continue
            val legs = pending.body.getAsJsonArray("payments")
            val modes = legs?.mapNotNull { try { it.asJsonObject.get("mode")?.asString } catch (_: Exception) { null } }.orEmpty()
            // Do not silently mark offline electronic payments as verified. They remain queued for a dedicated verification flow.
            if (modes.any { it !in listOf("CASH", "CREDIT") }) continue
            api.createCashierSale("Bearer ${session.token}", pending.requestId, pending.body)
            removePendingOfflineSale(pending.requestId)
            synced++
        }
        synced
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val token = preferences().getString("token", null)
        if (!token.isNullOrBlank()) {
            try { api.logout("Bearer $token") } catch (_: Exception) { /* local sign-out still proceeds */ }
        }
        clearSession()
    }

    private fun clearSession() {
        preferences().edit()
            .remove("token").remove("user").remove("workspace").remove("saved_at")
            .apply()
    }
}
