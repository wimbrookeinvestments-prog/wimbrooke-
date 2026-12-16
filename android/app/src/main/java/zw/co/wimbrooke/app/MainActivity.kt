package zw.co.wimbrooke.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WimbrookeRepository.appContext = applicationContext
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    WimbrookeApp(isOnline = { hasInternet(applicationContext) })
                }
            }
        }
    }

    private fun hasInternet(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

@Composable
private fun WimbrookeApp(isOnline: () -> Boolean) {
    var session by remember { mutableStateOf<WimbrookeRepository.Session?>(null) }
    var restoring by remember { mutableStateOf(true) }
    var identifier by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("Sign in with your existing Wimbrooke account.") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        session = WimbrookeRepository.restoreSession(isOnline())
        restoring = false
        if (session == null) message = if (isOnline()) {
            "Sign in with your existing Wimbrooke account."
        } else {
            "You are offline. Connect to the internet and sign in once to enable offline access."
        }
    }

    if (restoring) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Restoring secure session…")
        }
    } else if (session != null) {
        NativeHomeScreen(session = session!!, online = isOnline(), onSignOut = {
            scope.launch {
                busy = true
                WimbrookeRepository.signOut()
                session = null
                message = "You have signed out."
                busy = false
            }
        }, busy = busy)
    } else {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Wimbrooke", style = MaterialTheme.typography.headlineLarge)
                Text("Business management", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = identifier,
                    onValueChange = { identifier = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Username or email") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            message = try {
                                session = WimbrookeRepository.signIn(identifier.trim(), password)
                                password = ""
                                "Signed in successfully."
                            } catch (error: Exception) {
                                error.message ?: "Sign-in failed. Check your connection and details."
                            }
                            busy = false
                        }
                    },
                    enabled = !busy && isOnline() && identifier.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busy) "Signing in…" else "Sign in")
                }
                Text(if (!isOnline()) "Offline" else "Online", style = MaterialTheme.typography.labelMedium)
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun NativeHomeScreen(
    session: WimbrookeRepository.Session,
    online: Boolean,
    onSignOut: () -> Unit,
    busy: Boolean
) {
    val user = session.user
    val role = user.get("role")?.asString ?: "user"
    val name = user.get("fullName")?.asString
        ?: user.get("full_name")?.asString
        ?: user.get("username")?.asString
        ?: "Wimbrooke user"
    val branch = user.get("branch")?.takeUnless { it.isJsonNull }?.asString
    val roleLabel = when (role) {
        "admin" -> "Administrator"
        "manager" -> "Manager"
        "accountant" -> "Accountant"
        "worker" -> "Cashier"
        else -> role.replaceFirstChar { it.uppercase() }
    }

    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Wimbrooke", style = MaterialTheme.typography.headlineLarge)
            Text("Welcome, $name", style = MaterialTheme.typography.titleLarge)
            Text("$roleLabel account", style = MaterialTheme.typography.titleMedium)
            if (!branch.isNullOrBlank()) Text("Assigned branch: $branch")
            if (role == "admin") {
                Text("Administrator access")
                Text("Branch selection will be presented before opening the POS Catalogue.")
            } else if (role == "accountant") {
                Text("Finance and accounting workspace")
            } else if (role == "manager") {
                Text("Branch management workspace")
            } else if (role == "worker") {
                Text("Cashier workspace")
            }
            Text(if (online) "Connected to Wimbrooke Enterprise" else "Offline session")
            Text("Native app foundation is active. Business modules and offline transaction sync are still being connected.")
            Button(onClick = onSignOut, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Signing out…" else "Sign out")
            }
        }
    }
}
