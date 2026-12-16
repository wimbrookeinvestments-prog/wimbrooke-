package zw.co.wimbrooke.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.delay
import java.util.UUID
import com.google.gson.JsonArray

private data class NativeCartLine(val id: String, val name: String, val uom: String, val unitPrice: Double, val qty: Double)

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
        session != null -> NativeHomeScreen(session!!, isOnline, {
            scope.launch {
                busy = true
                WimbrookeRepository.signOut()
                session = null
                busy = false
            }
        }, busy)
        else -> NativeLoginScreen(
            identifier = identifier,
            onIdentifierChange = { identifier = it },
            password = password,
            onPasswordChange = { password = it },
            message = message,
            busy = busy,
            online = isOnline(),
            onSignIn = {
                scope.launch {
                    busy = true
                    message = ""
                    try {
                        session = WimbrookeRepository.signIn(identifier.trim(), password)
                        password = ""
                    } catch (e: Exception) {
                        message = e.message ?: "Sign-in failed. Check your details and try again."
                    } finally {
                        busy = false
                    }
                }
            }
        )
    }
}


@Composable
private fun NativeLoginScreen(
    identifier: String,
    onIdentifierChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    message: String,
    busy: Boolean,
    online: Boolean,
    onSignIn: () -> Unit
) {
    var showPassword by remember { mutableStateOf(false) }
    val navy = Color(0xFF090D16)
    val card = Color(0xFF101827)
    val input = Color(0xFF090F1C)
    val border = Color(0xFF34415A)
    val white = Color.White
    Box(
        Modifier.fillMaxSize().background(
            androidx.compose.ui.graphics.Brush.radialGradient(
                colors = listOf(Color(0xFF14265A), navy, Color(0xFF05070C)),
                center = androidx.compose.ui.geometry.Offset(900f, 0f),
                radius = 1500f
            )
        ).padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = 390.dp)
                .background(card, RoundedCornerShape(22.dp))
                .border(1.dp, Color(0x8C3B5BFF), RoundedCornerShape(22.dp))
                .padding(horizontal = 22.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Box(
                Modifier.size(76.dp).background(white, RoundedCornerShape(50))
                    .border(3.dp, ProductionUi.blue, RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    Modifier.fillMaxWidth(0.82f).height(38.dp)
                        .background(navy, RoundedCornerShape(50))
                        .border(2.dp, ProductionUi.blue, RoundedCornerShape(50)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text("W", color = white, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    Text("P", color = ProductionUi.blue, fontSize = 20.sp, fontWeight = FontWeight.Black)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("Wimbrooke Investments", color = white, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text("PRIVATE LIMITED · POS & ERP", color = Color(0xFF8DA3FF), fontSize = 10.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(12.dp))
            Text("Sign in to access your business system", color = Color(0xFFAAB4C8), fontSize = 12.sp)
            Spacer(Modifier.height(26.dp))
            Column(Modifier.fillMaxWidth()) {
                Text("Username or email", color = Color(0xFFDBE4FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(7.dp))
                OutlinedTextField(
                    value = identifier, onValueChange = onIdentifierChange,
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    placeholder = { Text("Enter username or email", color = Color(0xFF8792A5), fontSize = 14.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(11.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = white, unfocusedTextColor = white,
                        focusedContainerColor = input, unfocusedContainerColor = input,
                        focusedBorderColor = border, unfocusedBorderColor = border,
                        cursorColor = white
                    )
                )
                Spacer(Modifier.height(17.dp))
                Text("Password", color = Color(0xFFDBE4FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(7.dp))
                OutlinedTextField(
                    value = password, onValueChange = onPasswordChange,
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    placeholder = { Text("Enter your password", color = Color(0xFF8792A5), fontSize = 14.sp) },
                    singleLine = true,
                    visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(if (showPassword) "◉" else "◎", color = Color(0xFFAEBBD2), fontSize = 20.sp)
                        }
                    },
                    shape = RoundedCornerShape(11.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = white, unfocusedTextColor = white,
                        focusedContainerColor = input, unfocusedContainerColor = input,
                        focusedBorderColor = border, unfocusedBorderColor = border,
                        cursorColor = white
                    )
                )
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(message, color = Color(0xFFFFB4B4), fontSize = 12.sp)
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onSignIn,
                    enabled = !busy && online && identifier.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(49.dp),
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ProductionUi.blue, disabledContainerColor = Color(0xFF26356F))
                ) {
                    Text(if (busy) "SIGNING IN..." else "SIGN IN", color = white, fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("Secure staff access · Wimbrooke Investments (Pvt) Ltd",
                color = Color(0xFF7F8BA2), fontSize = 10.sp)
        }
    }
}

@Composable
private fun NativeHomeScreen(
    session: WimbrookeRepository.Session,
    isOnline: () -> Boolean,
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
    val cart = remember(session.token) { mutableStateListOf<NativeCartLine>() }
    var paymentMode by remember { mutableStateOf("CASH") }
    var currency by remember { mutableStateOf("USD") }
    var customerName by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var checkoutOpen by remember { mutableStateOf(false) }
    var saleBusy by remember { mutableStateOf(false) }
    var receiptMessage by remember { mutableStateOf<String?>(null) }
    var lastReceipt by remember(session.token) { mutableStateOf<com.google.gson.JsonObject?>(null) }
    var receiptOpen by remember { mutableStateOf(false) }
    val activityContext = LocalContext.current
    var cashierSales by remember(session.token) { mutableStateOf<com.google.gson.JsonArray?>(null) }
    var historyLoading by remember { mutableStateOf(false) }
    var historyError by remember { mutableStateOf<String?>(null) }
    var branchPicker by remember { mutableStateOf(false) }
    var pendingSalesCount by remember(session.token) { mutableIntStateOf(WimbrookeRepository.pendingOfflineSales().size) }
    val scope = rememberCoroutineScope()
    var online by remember { mutableStateOf(isOnline()) }

    // Re-check validated connectivity while the native workspace is open.
    // A restored connection triggers the pending-sale replay effect below.
    LaunchedEffect(session.token) {
        while (true) {
            val current = isOnline()
            if (current != online) online = current
            delay(2500)
        }
    }

    LaunchedEffect(online, session.token) {
        pendingSalesCount = WimbrookeRepository.pendingOfflineSales().size
        if (online && pendingSalesCount > 0) {
            try {
                WimbrookeRepository.syncPendingOfflineSales(session)
                pendingSalesCount = WimbrookeRepository.pendingOfflineSales().size
                if (pendingSalesCount == 0) receiptMessage = "Offline sales have synced successfully."
                if (tab == "cashier-history") cashierSales = WimbrookeRepository.loadCashierSales(session).getAsJsonArray("sales")
            } catch (_: Exception) {
                pendingSalesCount = WimbrookeRepository.pendingOfflineSales().size
            }
        }
    }

    LaunchedEffect(tab, session.token) {
        if (tab == "cashier-history" && isOnline()) {
            historyLoading = true
            historyError = null
            try {
                cashierSales = WimbrookeRepository.loadCashierSales(session).getAsJsonArray("sales")
            } catch (e: Exception) {
                historyError = e.message ?: "Could not load sales history."
            } finally { historyLoading = false }
        }
    }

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

        if (checkoutOpen) {
            val totalUsd = cart.sumOf { it.qty * it.unitPrice }
            val exchangeRate = posState?.get("exchangeRateZiGPerUSD")?.takeUnless { it.isJsonNull }?.asDouble
                ?: posState?.getAsJsonObject("currencySettings")?.get("exchangeRateZiGPerUSD")?.takeUnless { it.isJsonNull }?.asDouble ?: 50.0
            val total = if (currency == "ZiG") totalUsd * exchangeRate else totalUsd
            AlertDialog(onDismissRequest = { if (!saleBusy) checkoutOpen = false },
                title = { Text("Payment Confirmation") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Total: " + currency + " " + "%.2f".format(total), fontWeight = FontWeight.Bold)
                        OutlinedTextField(customerName, { customerName = it }, label = { Text("Customer name") }, singleLine = true)
                        OutlinedTextField(customerPhone, { customerPhone = it }, label = { Text("Customer phone (optional)") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("USD", "ZiG").forEach { c -> FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c) }) }
                        }
                        Text("Payment mode", fontWeight = FontWeight.Bold)
                        if (paymentMode == "CREDIT" && customerName.isBlank()) Text("Enter a customer name for credit sales.", color = Color(0xFFB45309), style = MaterialTheme.typography.bodySmall)
                        listOf("CASH", "ECOCASH", "BANK / SWIPE", "DIRECT DEPOSIT", "CREDIT").forEach { mode ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = paymentMode == mode, onClick = { paymentMode = mode })
                                Text(mode)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(enabled = !saleBusy && cart.isNotEmpty() && (paymentMode != "CREDIT" || customerName.isNotBlank()), onClick = {
                        scope.launch {
                            saleBusy = true
                            try {
                                val body = com.google.gson.JsonObject()
                                val lines = JsonArray()
                                cart.forEach { line ->
                                    val row = com.google.gson.JsonObject()
                                    row.addProperty("id", line.id); row.addProperty("qty", line.qty); lines.add(row)
                                }
                                val payments = JsonArray()
                                val leg = com.google.gson.JsonObject()
                                leg.addProperty("mode", paymentMode); leg.addProperty("amount", total)
                                body.add("lines", lines); body.add("payments", payments)
                                body.addProperty("currency", currency); body.addProperty("customerName", customerName)
                                body.addProperty("customerPhone", customerPhone); body.addProperty("docType", "CASH RECEIPT")
                                val requestId = UUID.randomUUID().toString()
                                var savedSale: com.google.gson.JsonObject? = null
                                var receiptId = "Pending sync"
                                if (online) {
                                    payments.add(leg)
                                    try {
                                        val response = WimbrookeRepository.createCashierSale(session, requestId, body)
                                        savedSale = response.getAsJsonObject("sale")
                                        receiptId = savedSale?.get("id")?.asString ?: "Saved"
                                    } catch (networkError: Exception) {
                                        if (networkError !is java.io.IOException) throw networkError
                                        leg.addProperty("offlinePendingVerification", true)
                                        leg.addProperty("verificationStatus", "PENDING")
                                        WimbrookeRepository.queueOfflineSale(requestId, session.user.get("id")?.takeUnless { it.isJsonNull }?.asString.orEmpty(), body)
                                        pendingSalesCount = WimbrookeRepository.pendingOfflineSales().size
                                        receiptId = "OFFLINE-" + requestId.take(8).uppercase()
                                    }
                                } else {
                                    leg.addProperty("offlinePendingVerification", true)
                                    leg.addProperty("verificationStatus", "PENDING")
                                    payments.add(leg)
                                    WimbrookeRepository.queueOfflineSale(requestId, session.user.get("id")?.takeUnless { it.isJsonNull }?.asString.orEmpty(), body)
                                    pendingSalesCount = WimbrookeRepository.pendingOfflineSales().size
                                    receiptId = "OFFLINE-" + requestId.take(8).uppercase()
                                }
                                if (savedSale == null) {
                                    savedSale = com.google.gson.JsonObject().apply {
                                        addProperty("id", receiptId)
                                        addProperty("docType", "CASH RECEIPT")
                                        addProperty("branch", branch)
                                        addProperty("customer", customerName.ifBlank { "Walk-in Customer" })
                                        addProperty("date", java.time.Instant.now().toString())
                                        addProperty("currency", currency)
                                        addProperty("total", total)
                                        addProperty("status", "PENDING SYNC")
                                        val receiptLineRows = JsonArray()
                                        cart.forEach { cartLine ->
                                            val receiptLine = com.google.gson.JsonObject()
                                            receiptLine.addProperty("id", cartLine.id)
                                            receiptLine.addProperty("name", cartLine.name)
                                            receiptLine.addProperty("qty", cartLine.qty)
                                            receiptLine.addProperty("unitPrice", cartLine.unitPrice)
                                            receiptLine.addProperty("total", cartLine.qty * cartLine.unitPrice * if (currency == "ZiG") exchangeRate else 1.0)
                                            receiptLineRows.add(receiptLine)
                                        }
                                        add("lines", receiptLineRows)
                                        add("payments", payments.deepCopy())
                                    }
                                }
                                lastReceipt = savedSale
                                receiptOpen = true
                                cart.clear(); customerName = ""; customerPhone = ""; checkoutOpen = false
                                receiptMessage = if (receiptId.startsWith("OFFLINE-")) {
                                    "Sale $receiptId saved securely on this device. Payment verification and server sync are pending. Pending sales: $pendingSalesCount."
                                } else {
                                    "Sale $receiptId saved."
                                }
                                refreshState()
                            } catch (e: Exception) {
                                error = e.message ?: "Sale could not be completed."
                            } finally { saleBusy = false }
                        }
                    }) { Text(if (saleBusy) "Saving…" else "Complete Sale & View Receipt") }
                },
                dismissButton = { TextButton(enabled = !saleBusy, onClick = { checkoutOpen = false }) { Text("Cancel") } }
            )
        }

        if (receiptOpen && lastReceipt != null) {
            val receipt = lastReceipt!!
            val receiptId = receipt.get("id")?.takeUnless { it.isJsonNull }?.asString ?: "Receipt"
            val receiptCustomer = receipt.get("customer")?.takeUnless { it.isJsonNull }?.asString ?: "Walk-in Customer"
            val receiptBranch = receipt.get("branch")?.takeUnless { it.isJsonNull }?.asString ?: branch
            val receiptCurrency = receipt.get("currency")?.takeUnless { it.isJsonNull }?.asString ?: "USD"
            val receiptTotal = receipt.get("total")?.takeUnless { it.isJsonNull }?.toString() ?: "0"
            val receiptLines = receipt.getAsJsonArray("lines")?.toList().orEmpty()
            AlertDialog(
                onDismissRequest = { receiptOpen = false },
                title = { Text("Wimbrooke · Cash Receipt") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(receiptId, fontWeight = FontWeight.ExtraBold, color = ProductionUi.blue)
                        Text(receiptBranch + " · " + receiptCustomer, color = ProductionUi.muted)
                        HorizontalDivider()
                        receiptLines.forEach { element ->
                            if (element.isJsonObject) {
                                val row = element.asJsonObject
                                val lineName = row.get("name")?.takeUnless { it.isJsonNull }?.asString ?: "Item"
                                val qty = row.get("qty")?.takeUnless { it.isJsonNull }?.toString() ?: "1"
                                val lineTotal = row.get("total")?.takeUnless { it.isJsonNull }?.toString()
                                    ?: row.get("unitPrice")?.takeUnless { it.isJsonNull }?.toString() ?: ""
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("$lineName × $qty", modifier = Modifier.weight(1f))
                                    Text(lineTotal)
                                }
                            }
                        }
                        HorizontalDivider()
                        Text("TOTAL  $receiptCurrency $receiptTotal", fontWeight = FontWeight.ExtraBold)
                        Text(receipt.get("status")?.takeUnless { it.isJsonNull }?.asString ?: "PAID",
                            color = if (receiptId.startsWith("OFFLINE-")) Color(0xFFB45309) else ProductionUi.muted)
                        Text("Thank you for your business.", color = ProductionUi.muted, style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    Button(onClick = { NativeReceiptPrinter.print(activityContext, receipt) }) { Text("Print receipt") }
                },
                dismissButton = {
                    TextButton(onClick = { receiptOpen = false }) { Text("Close") }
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
                        receiptMessage?.let { msg -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { Text(msg, color = ProductionUi.blue); TextButton(onClick = { receiptMessage = null }) { Text("Dismiss") } } } }
                        Text("Live catalogue • " + catalogue.size + " configured items" + if (pendingSalesCount > 0) " • $pendingSalesCount offline sale(s) pending sync" else "", color = ProductionUi.muted, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = catalogueQuery,
                            onValueChange = { catalogueQuery = it },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            singleLine = true,
                            placeholder = { Text("Search catalogue") },
                            label = { Text("Search items") }
                        )

                        if (role != "admin") {
                            Card(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Current sale · " + cart.size + " item(s)", fontWeight = FontWeight.Bold)
                                        Text("%.2f".format(cart.sumOf { it.qty * it.unitPrice }), color = ProductionUi.blue, fontWeight = FontWeight.ExtraBold)
                                    }
                                    cart.forEachIndexed { index, line ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(line.name, fontWeight = FontWeight.Bold)
                                                Text(line.qty.toString() + " " + line.uom + " × " + line.unitPrice, color = ProductionUi.muted, style = MaterialTheme.typography.bodySmall)
                                            }
                                            TextButton(onClick = { if (line.qty <= 1) cart.removeAt(index) else cart[index] = line.copy(qty = line.qty - 1) }) { Text("−") }
                                            TextButton(onClick = { cart[index] = line.copy(qty = line.qty + 1) }) { Text("+") }
                                        }
                                    }
                                    Button(onClick = { checkoutOpen = true }, enabled = cart.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                                        Text("Checkout · " + "%.2f".format(cart.sumOf { it.qty * it.unitPrice }))
                                    }
                                }
                            }
                        }

                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                            items(visibleCatalogue) { item ->
                                val itemName = item.get("name")?.takeUnless { it.isJsonNull }?.asString ?: "Item"
                                val type = item.get("type")?.takeUnless { it.isJsonNull }?.asString ?: "ITEM"
                                val unit = item.get("uom")?.takeUnless { it.isJsonNull }?.asString ?: "each"
                                val price = item.get("price")?.takeUnless { it.isJsonNull }?.toString() ?: "0"
                                Card(Modifier.fillMaxWidth().clickable {
                                    val id = item.get("id")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
                                    if (id.isNotBlank()) {
                                        val existing = cart.indexOfFirst { it.id == id }
                                        if (existing >= 0) cart[existing] = cart[existing].copy(qty = cart[existing].qty + 1.0)
                                        else cart.add(NativeCartLine(id, itemName, unit, item.get("price")?.takeUnless { it.isJsonNull }?.asDouble ?: 0.0, 1.0))
                                    }
                                }, shape = RoundedCornerShape(12.dp)) {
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

                    tab == "cashier-history" -> {
                        Text("My Sales · Transactions", style = MaterialTheme.typography.titleLarge, color = ProductionUi.black, fontWeight = FontWeight.ExtraBold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text((cashierSales?.size() ?: 0).toString() + " recorded sale(s)", color = ProductionUi.muted)
                            TextButton(enabled = !historyLoading && online, onClick = {
                                scope.launch {
                                    historyLoading = true; historyError = null
                                    try { cashierSales = WimbrookeRepository.loadCashierSales(session).getAsJsonArray("sales") }
                                    catch (e: Exception) { historyError = e.message ?: "Could not refresh history." }
                                    finally { historyLoading = false }
                                }
                            }) { Text(if (historyLoading) "Loading…" else "Refresh") }
                        }
                        historyError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (!online && cashierSales == null) Text("Connect to the internet to load recorded transactions.", color = ProductionUi.muted)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(cashierSales?.toList().orEmpty()) { saleElement ->
                                if (saleElement.isJsonObject) {
                                    val sale = saleElement.asJsonObject
                                    val receipt = sale.get("id")?.takeUnless { it.isJsonNull }?.asString ?: "Receipt"
                                    val amount = sale.get("total")?.takeUnless { it.isJsonNull }?.toString() ?: "0"
                                    val saleCurrency = sale.get("currency")?.takeUnless { it.isJsonNull }?.asString ?: "USD"
                                    val customer = sale.get("customer")?.takeUnless { it.isJsonNull }?.asString ?: "Walk-in Customer"
                                    val date = sale.get("date")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
                                    val status = sale.get("status")?.takeUnless { it.isJsonNull }?.asString ?: "RECORDED"
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(receipt, fontWeight = FontWeight.Bold, color = ProductionUi.black)
                                                Text(saleCurrency + " " + amount, fontWeight = FontWeight.ExtraBold, color = ProductionUi.blue)
                                            }
                                            Text(customer + " · " + status, color = ProductionUi.muted, style = MaterialTheme.typography.bodySmall)
                                            Text(date, color = ProductionUi.muted, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                            if (!historyLoading && (cashierSales?.size() ?: 0) == 0) item { Text("No transactions are available yet.", color = ProductionUi.muted) }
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
