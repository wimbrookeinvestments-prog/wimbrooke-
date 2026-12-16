package zw.co.wimbrooke.app

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LoginRequest(val identifier: String, val password: String)
data class LoginResponse(val token: String?, val user: JsonObject?)

interface WimbrookeApi {
    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): LoginResponse
}

object WimbrookeRepository {
    private val api: WimbrookeApi by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .client(OkHttpClient.Builder().build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(WimbrookeApi::class.java)
    }

    lateinit var appContext: Context

    data class Session(val token: String, val user: JsonObject)

    suspend fun signIn(identifier: String, password: String): Session = withContext(Dispatchers.IO) {
        require(identifier.isNotBlank() && password.isNotBlank()) { "Enter your username and password." }
        val response = api.login(LoginRequest(identifier, password))
        val token = response.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The Enterprise API did not return a session token.")
        val user = response.user ?: throw IllegalStateException("The Enterprise API did not return the user profile.")
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val prefs = EncryptedSharedPreferences.create(
            appContext,
            "wimbrooke_secure_session",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        prefs.edit().putString("token", token).putString("user", user.toString()).apply()
        Session(token, user)
    }
}
