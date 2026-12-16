package zw.co.wimbrooke.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WimbrookeRepository.appContext = applicationContext
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = ProductionUi.blue, background = ProductionUi.background)) {
                Surface(Modifier.fillMaxSize(), color = ProductionUi.background) {
                    WimbrookeApp { hasInternet(applicationContext) }
                }
            }
        }
    }
    private fun hasInternet(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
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
        if (session == null && !isOnline()) message = "You are offline. Connect and sign in once to enable offline access."
    }
    when {
        restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Restoring secure session…") }
        session != null -> NativeHomeScreen(session!!, isOnline(), {
            scope.launch {
                busy = true
                WimbrookeRepository.signOut()
                session = null
                busy = false
            }
        }, busy)
        else -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 440.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Wimbrooke", style = MaterialTheme.typography.headlineLarge, color = ProductionUi.black, fontWeight = FontWeight.Black)
                Text("Business management", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(identifier, { identifier = it }, Modifier.fillMaxWidth(), label = { Text("Username or email") }, singleLine = true)
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Button(onClick = {
                    scope.launch {
                        busy = true
                        message = try {
                            session = WimbrookeRepository.signIn(identifier.trim(), password)
                            password = ""
                            "Signed in successfully."
                        } catch (e: Exception) { e.message ?: "Sign-in failed. Check your details." }
                        busy = false
                    }
                }, enabled = !busy && isOnline() && identifier.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "Signing in…" else "Sign in")
                }
                Text(if (isOnline()) "ONLINE" else "OFFLINE", color = if (isOnline()) ProductionUi.blue else Color(0xFFB45309))
                Text(message)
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
    val role = (user.get("role")?.takeUnless { it.isJsonNull }?.asString ?: "user")
        .trim().lowercase().let { rawRole ->
            when (rawRole) {
                "admin", "administrator", "owner", "superadmin", "super_admin" -> "admin"
                "manager", "branch_manager" -> "manager"
                "accountant", "finance" -> "accountant"
                "worker", "cashier", "sales", "salesperson" -> "worker"
                else -> rawRole
            }
        }
    val name = user.get("fullName")?.takeUnless { it.isJsonNull }?.asString
        ?: user.get("full_name")?.takeUnless { it.isJsonNull }?.asString
        ?: user.get("username")?.takeUnless { it.isJsonNull }?.asString ?: "Wimbrooke user"
    val assignedBranch = user.get("branch")?.takeUnless { it.isJsonNull }?.asString
    var posState by remember(session.token) { mutableStateOf<com.google.gson.JsonObject?>(null) }
    var loading by remember(session.token) { mutableStateOf(true) }
    var error by remember(session.token) { mutableStateOf<String?>(null) }
    var branch by remember(session.token) { mutableStateOf(if (role == "admin") "" else assignedBranch.orEmpty()) }
    var tab by remember(session.token) { mutableStateOf(if (role == "manager") "manager-home" else if (role == "accountant") "accountant-home" else "pos") }
    var menuOpen by remember { mutableStateOf(false) }
    var branchPicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refreshState() {
        loading = true
        try {
            posState = WimbrookeRepository.loadPosState(session).state
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Could not load the live business workspace."
        } finally { loading = false }
    }
    LaunchedEffect(session.token) { refreshState() }

    // Branch names must come only from the live production state; never invent fallbacks.
    val branches = remember(posState) {
        posState?.get("branches")?.takeUnless { it.isJsonNull }?.asJsonArray
            ?.mapNotNull { value ->
                when {
                    value.isJsonPrimitive -> value.asString.takeIf { it.isNotBlank() }
                    value.isJsonObject -> (value.asJsonObject.get("name")
                        ?: value.asJsonObject.get("branch")
                        ?: value.asJsonObject.get("branchName"))
                        ?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
                    else -> null
                }
            }?.distinct().orEmpty()
    }
    var catalogueQuery by remember(session.token) { mutableStateOf("") }
    val catalogue = remember(posState) {
        posState?.get("items")?.takeUnless { it.isJsonNull }?.asJsonArray
            ?.mapNotNull { if (it.isJsonObject) it.asJsonObject else null }
            ?.filter { item ->
                item.get("active")?.takeUnless { it.isJsonNull }?.asBoolean != false &&
                    item.get("saleable")?.takeUnless { it.isJsonNull }?.asBoolean != false &&
                    item.get("internalUse")?.takeUnless { it.isJsonNull }?.asBoolean != true
            } ?: emptyList()
    }
    val visibleCatalogue = remember(catalogue, catalogueQuery) {
        val query = catalogueQuery.trim().lowercase()
        if (query.isEmpty()) catalogue else catalogue.filter { item ->
            val itemName = item.get("name")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
            val unit = item.get("uom")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
            itemName.lowercase().contains(query) || unit.lowercase().contains(query)
        }
    }
    val nav = when (role) {
        "worker" -> listOf(
            ProductionNavItem("pos", "POS Sales", "▣"),
            ProductionNavItem("documents", "Quotations & Invoices", "▤"),
            ProductionNavItem("cashier-history", "My Sales", "◷"),
            ProductionNavItem("cashier-stock", "Stock Requests", "▦"),
            ProductionNavItem("cashier-lowstock", "Low Stock", "⚠"),
            ProductionNavItem("bluetooth", "Bluetooth Devices", "⌁"),
            ProductionNavItem("branch-transfers", "Branch Transfers", "⇄")
        )
        "accountant" -> listOf(
            ProductionNavItem("accountant-home", "Accountant Dashboard", "▦"),
            ProductionNavItem("branch-transfers", "Branch Transfers", "⇄"),
            ProductionNavItem("reports", "Reports & Analytics", "▥")
        )
        "manager" -> listOf(
            ProductionNavItem("manager-home", "Manager Dashboard", "▦"),
            ProductionNavItem("pos", "POS & Sales", "▣"),
            ProductionNavItem("branch-transfers", "Branch Transfers", "⇄"),
            ProductionNavItem("stock-requests", "Stock Requests", "▤"),
            ProductionNavItem("reports", "Reports", "▥")
        )
        else -> listOf(
            ProductionNavItem("pos", "POS & Catalogue", "▣"),
            ProductionNavItem("ledgers", "Ledgers & Accounts", "≋"),
            ProductionNavItem("currency", "Currency & Exchange Rate", "⇄"),
            ProductionNavItem("documents", "Quotations & Invoices", "▤"),
            ProductionNavItem("accounting", "Accounting & Finance", "▧"),
            ProductionNavItem("orders", "Orders & Vouchers", "▤"),
            ProductionNavItem("payroll", "Payroll", "♙"),
            ProductionNavItem("staff", "Staff & Activity", "♧"),
            ProductionNavItem("stock-requests", "Stock Requests", "▦"),
            ProductionNavItem("branch-transfers", "Branch Transfers", "⇄"),
            ProductionNavItem("reports", "Reports & Analytics", "▥"),
            ProductionNavItem("customers", "Customer Database", "♙"),
            ProductionNavItem("suppliers", "Supplier Database", "▱"),
            ProductionNavItem("bluetooth", "Bluetooth Devices", "⌁")
        )
    }

    Column(Modifier.fillMaxSize().background(ProductionUi.background)) {
        ProductionHeader(if (online) "ONLINE" else "OFFLINE", { menuOpen = true }, {}, onSignOut)
        if (menuOpen) {
            AlertDialog(
                onDismissRequest = { menuOpen = false },
                title = { Text("Wimbrooke workspace") },
                text = {
                    LazyColumn {
                        items(nav) { entry ->
                            Text(entry.label, Modifier.fillMaxWidth().clickable {
                                tab = entry.id
                                menuOpen = false
                            }.padding(vertical = 11.dp), color = ProductionUi.black,
                                fontWeight = if (tab == entry.id) FontWeight.Bold else FontWeight.Normal)
                        }
                        if (role == "admin") item {
                            Text("Select branch", Modifier.fillMaxWidth().clickable {
                                menuOpen = false
                                branchPicker = true
                            }.padding(vertical = 11.dp), color = ProductionUi.blue, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { menuOpen = false }) { Text("Close") }
                }
            )
        }
        if (branchPicker) {
            AlertDialog(
                onDismissRequest = { branchPicker = false },
                title = { Text("Select a branch") },
                text = { Column { branches.forEach { value ->
                    Text(value, Modifier.fillMaxWidth().clickable {
                        branch = value
                        tab = "pos"
                        branchPicker = false
                    }.padding(vertical = 12.dp), color = ProductionUi.black)
                } } },
                confirmButton = { TextButton(onClick = { branchPicker = false }) { Text("Cancel") } }
            )
        }
        if (role == "admin" && branch.isBlank()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
                Card(Modifier.fillMaxWidth().widthIn(max = 520.dp), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Select a branch", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text("Choose a branch before opening the POS Catalogue.", color = ProductionUi.muted)
                        branches.forEach { value ->
                            Button(onClick = { branch = value; tab = "pos" }, modifier = Modifier.fillMaxWidth()) { Text(value) }
                        }
                    }
                }
            }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth().padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Welcome, " + name, color = ProductionUi.black, fontWeight = FontWeight.Bold)
                        Text(role.replaceFirstChar { it.uppercase() } + " workspace", color = ProductionUi.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    if (role == "admin") Text(branch, Modifier.clickable { branchPicker = true }
                        .background(Color.White, RoundedCornerShape(8.dp)).padding(9.dp), color = ProductionUi.blue)
                    else if (!assignedBranch.isNullOrBlank()) Text(assignedBranch, color = ProductionUi.blue, style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.height(12.dp))
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Loading business data…") }
                    error != null -> Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("Could not load the live workspace", fontWeight = FontWeight.Bold)
                        Text(error!!, color = Color(0xFFB45309))
                        Button(onClick = { scope.launch { refreshState() } }) { Text("Retry") }
                    }
                    tab == "pos" -> {
                        Text("POS & Catalogue", style = MaterialTheme.typography.titleLarge, color = ProductionUi.black, fontWeight = FontWeight.ExtraBold)
                        Text("Live catalogue • " + catalogue.size + " configured items", color = ProductionUi.muted, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = catalogueQuery,
                            onValueChange = { catalogueQuery = it },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            singleLine = true,
                            placeholder = { Text("Search catalogue") },
                            label = { Text("Search items") }
                        )
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                            items(visibleCatalogue) { item ->
                                val itemName = item.get("name")?.takeUnless { it.isJsonNull }?.asString ?: "Item"
                                val type = item.get("type")?.takeUnless { it.isJsonNull }?.asString ?: "ITEM"
                                val unit = item.get("uom")?.takeUnless { it.isJsonNull }?.asString ?: "each"
                                val price = item.get("price")?.takeUnless { it.isJsonNull }?.toString() ?: "0"
                                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                                    Row(Modifier.fillMaxWidth().padding(13.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text(type, color = ProductionUi.blue, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            Text(itemName, color = ProductionUi.black, fontWeight = FontWeight.Bold)
                                            Text("Unit: " + unit, color = ProductionUi.muted, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text(price, color = ProductionUi.blue, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                            if (catalogue.isEmpty()) item { Text("The live catalogue is empty or unavailable.", color = ProductionUi.muted) }
                            else if (visibleCatalogue.isEmpty()) item { Text("No catalogue items match your search.", color = ProductionUi.muted) }
                        }
                    }
                    tab == "manager-home" || tab == "accountant-home" -> {
                        Text(if (role == "accountant") "Accountant Dashboard" else "Branch Manager Dashboard",
                            style = MaterialTheme.typography.titleLarge, color = ProductionUi.black, fontWeight = FontWeight.ExtraBold)
                        val links = if (role == "accountant") listOf("branch-transfers" to "Branch Transfers", "reports" to "Reports & Analytics")
                            else listOf("pos" to "POS & Sales", "branch-transfers" to "Branch Transfers", "stock-requests" to "Stock Requests", "reports" to "Reports")
                        links.forEach { pair ->
                            Card(Modifier.fillMaxWidth().padding(top = 8.dp).clickable { tab = pair.first }) {
                                Text(pair.second, Modifier.padding(18.dp), color = ProductionUi.black, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    else -> {
                        Text(nav.firstOrNull { it.id == tab }?.label ?: tab, style = MaterialTheme.typography.titleLarge,
                            color = ProductionUi.black, fontWeight = FontWeight.ExtraBold)
                        Text("This native module is still being connected to its matching production workflow.",
                            color = ProductionUi.muted)
                    }
                }
            }
            ProductionBottomNavigation(role, tab) { tab = it }
        }
    }
}
