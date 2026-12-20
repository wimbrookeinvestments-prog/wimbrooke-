package zw.co.wimbrooke.nativeapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.content.ContextCompat
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.BackoffPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val Ink = Color(0xFF090D16)
private val Card = Color(0xFF101827)
private val Accent = Color(0xFF1557B0)
private val LightPage = Color(0xFFF1F5FB)
private val LightCard = Color(0xFFFFFFFF)
private val TextPrimary = Color(0xFF172B4D)
private val TextSecondary = Color(0xFF52627A)
private val PageGutter = 16.dp
private val ContentMaxWidth = 1200.dp
private val StandardTouchTarget = 48.dp
private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
private val jsonType = "application/json; charset=utf-8".toMediaType()

data class StaffUser(val id:String,val username:String,val email:String,val fullName:String,val role:String,val title:String,val branch:String)
data class CatalogueItem(val id:String,val name:String,val type:String,val uom:String,val price:Double,val stock:Double,val minStock:Double=5.0)
data class NativeReceiptSettings(val name:String="",val address:String="",val phone:String="",val cell:String="",val tin:String="",val paperWidth:String="80",val footer:String="")
data class PosSnapshot(val branch:String,val branches:List<String>,val items:List<CatalogueItem>,val exchangeRate:Double,val transferItems:List<CatalogueItem> = emptyList(),val receiptSettings:NativeReceiptSettings=NativeReceiptSettings(),val usdWallets:Map<String,Double> = emptyMap(),val zigWallets:Map<String,Double> = emptyMap())

class MainActivity : ComponentActivity() {
 @Volatile private var startupReady = false
 private var notificationLaunch by mutableStateOf<Pair<String,String>?>(null)
 private fun readNotificationLaunch(intent:Intent?):Pair<String,String>? {
  val id=intent?.getStringExtra("wimbrooke_notification_id").orEmpty()
  val destination=intent?.getStringExtra("wimbrooke_notification_destination").orEmpty()
  if(id.isBlank() && destination.isBlank())return null
  return id to destination
 }
 override fun onNewIntent(intent:Intent) {
  super.onNewIntent(intent)
  setIntent(intent)
  notificationLaunch=readNotificationLaunch(intent)
 }
 override fun onConfigurationChanged(newConfig: Configuration) {
  super.onConfigurationChanged(newConfig)
 }

 private val prefs by lazy {
  val key = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
  EncryptedSharedPreferences.create(this,"wimbrooke_session",key,
   EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
   EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
 }
 override fun onCreate(savedInstanceState:Bundle?) {
  notificationLaunch=readNotificationLaunch(intent)
  val splashScreen=installSplashScreen()
  super.onCreate(savedInstanceState)
  splashScreen.setKeepOnScreenCondition { !startupReady }
  splashScreen.setOnExitAnimationListener { splashProvider ->
   splashProvider.view.animate().alpha(0f).scaleX(1.025f).scaleY(1.025f)
    .setDuration(350L).withEndAction { splashProvider.remove() }.start()
  }
  setContent {
   MaterialTheme(colorScheme=lightColorScheme(primary=Accent,onPrimary=Color.White,secondary=Accent,onSecondary=Color.White,background=LightPage,onBackground=TextPrimary,surface=LightCard,onSurface=TextPrimary,outline=Color(0xFF9AAAC0))) {
    WimbrookeApp({prefs.getString("token",null)},{prefs.edit().putString("token",it).apply()},{prefs.edit().remove("token").apply()},{startupReady=true},notificationLaunch,{notificationLaunch=null})
   }
  }
 }
}

@Composable
private fun WimbrookeApp(loadToken:()->String?,saveToken:(String)->Unit,clearToken:()->Unit,onStartupReady:()->Unit,notificationLaunch:Pair<String,String>?,onNotificationLaunchConsumed:()->Unit) {
 val scope= rememberCoroutineScope()
 val appContext=LocalContext.current
 var token by remember { mutableStateOf<String?>(null) }
 var user by remember { mutableStateOf<StaffUser?>(null) }
 var loading by remember { mutableStateOf(true) }
 var busy by remember { mutableStateOf(false) }
 var identifier by remember { mutableStateOf("") }
 var password by remember { mutableStateOf("") }
 var message by remember { mutableStateOf("Sign in to access your business system") }
 var branches by remember { mutableStateOf<List<String>>(emptyList()) }
 var selectedBranch by remember { mutableStateOf<String?>(null) }
 var branchError by remember { mutableStateOf<String?>(null) }
 var posSnapshot by remember { mutableStateOf<PosSnapshot?>(null) }
 var activeModule by remember { mutableStateOf<String?>(null) }
 var selectedStockItem by remember { mutableStateOf("") }
 var popupNotification by remember { mutableStateOf<NativeNotificationRow?>(null) }

 LaunchedEffect(notificationLaunch,user?.id,posSnapshot?.branch,selectedBranch) {
  val launch=notificationLaunch ?: return@LaunchedEffect
  val activeUser=user ?: return@LaunchedEffect
  if(posSnapshot==null)return@LaunchedEffect
  if(activeUser.role=="admin" && selectedBranch.isNullOrBlank())return@LaunchedEffect
  val raw=launch.second.trim().lowercase().replace('_',' ').replace('-',' ')
  val requested=when(raw) {
   "pos","catalogue","pos catalogue","pos & catalogue" -> "POS & Catalogue"
   "pos sales","pos & sales" -> "POS & Sales"
   "administrator","admin dashboard","administrator dashboard" -> "Administrator Dashboard"
   "accountant","accountant dashboard" -> "Accountant Dashboard"
   "branch transfer","branch transfers" -> "Branch Transfers"
   "stock request","stock requests" -> "Stock Requests"
   "payment verification" -> "Payment Verification"
   "my sales","my sales history","my sales & history" -> "My Sales & History"
   "supplier payment","supplier payment request" -> "Supplier Payment Request"
   "documents","quotations","quotations & invoices" -> "Quotations & Invoices"
   "reports","reports & analytics" -> "Reports & Analytics"
   "notifications","notification" -> "Notifications"
   else -> "Notifications"
  }
  val allowed=when(activeUser.role) {
   "admin" -> setOf("Administrator Dashboard","POS & Catalogue","Branch Transfers","Stock Requests","Payment Verification","Quotations & Invoices","Reports & Analytics","Notifications")
   "manager" -> setOf("POS & Sales","Branch Transfers","Stock Requests","Payment Verification","Quotations & Invoices","Reports & Analytics","Notifications")
   "worker" -> setOf("POS & Catalogue","Branch Transfers","My Sales & History","Supplier Payment Request","Quotations & Invoices","Notifications")
   "accountant" -> setOf("Accountant Dashboard","Branch Transfers","Reports & Analytics","Notifications")
   else -> setOf("Notifications")
  }
  activeModule=if(requested in allowed)requested else "Notifications"
  popupNotification=null
  onNotificationLaunchConsumed()
 }

  val pushPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
   val activeToken=token
   if(granted && activeToken!=null) scope.launch {
    runCatching { registerCurrentWimbrookeFcmToken(activeToken) }
   }
  }
  LaunchedEffect(user?.id,token) {
   val activeUser=user ?: return@LaunchedEffect
   val activeToken=token ?: return@LaunchedEffect
   if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(appContext,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
    pushPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    return@LaunchedEffect
   }
   // Keep retrying registration after transient network/API failures. Previously
   // this was a single silent attempt, so one failed request left the device
   // permanently unregistered until the next login or FCM token rotation.
   var attempt=0
   while(true) {
    try {
     registerCurrentWimbrookeFcmToken(activeToken)
     android.util.Log.i("WimbrookePush","Firebase device token registered for "+activeUser.id)
     break
    } catch(error:Exception) {
     attempt++
     android.util.Log.e("WimbrookePush","Firebase token registration attempt "+attempt+" failed",error)
     delay((minOf(attempt,6)*5_000L).coerceAtMost(30_000L))
    }
   }
  }

  LaunchedEffect(user?.id,token) {
   val activeUser=user ?: return@LaunchedEffect
   val activeToken=token ?: return@LaunchedEffect
   var knownIds:Set<String>?=null
   while(true) {
    if(hasValidatedNetwork(appContext)) {
     try {
      val fresh=visibleNotifications(appContext,activeUser,loadNativeNotifications(activeToken))
      val currentIds=fresh.map{it.id}.filter{it.isNotBlank()}.toSet()
      val previous=knownIds
      if(previous!=null) popupNotification=fresh.firstOrNull{it.id.isNotBlank() && it.id !in previous}
      knownIds=currentIds
      saveNotificationCache(appContext,activeUser,fresh)
     } catch(_:Exception) { }
    }
    delay(3_000)
   }
  }
 
  LaunchedEffect(user?.id,token,selectedBranch) {
   val activeUser=user ?: return@LaunchedEffect
   val activeToken=token ?: return@LaunchedEffect
   while(true) {
    if(hasValidatedNetwork(appContext)) {
     try {
      if(activeUser.role=="admin" && selectedBranch==null) {
       val latest=withContext(Dispatchers.IO){getPosState(activeToken,null)}
       branches=latest.branches
       cachePosSnapshot(appContext,latest)
      } else {
       val branch=if(activeUser.role=="admin")selectedBranch.orEmpty() else activeUser.branch
       if(branch.isNotBlank()) {
        val latest=withContext(Dispatchers.IO){getPosState(activeToken,branch)}
        cachePosSnapshot(appContext,latest)
        posSnapshot=latest
        if(activeUser.role=="admin")branches=latest.branches
       }
      }
     } catch(_:Exception) { /* Keep the last complete cached snapshot when the server is unavailable. */ }
    }
    delay(3_000)
   }
  }

 suspend fun prepareWorkspace(accessToken:String,staff:StaffUser) {
  cacheStaffUser(appContext,staff)
  scheduleWimbrookeSystemSync(appContext,staff)
  enqueueOfflineCashierSync(appContext,staff)
  // Always attempt the authenticated live API first. Android network capability
  // checks can be stale or report INTERNET unavailable even while data requests work.
  // The server remains authoritative; encrypted cache is only a fallback.
  if(staff.role=="admin") {
   try {
    val available=withContext(Dispatchers.IO){getPosState(accessToken,null)}
    branches=available.branches
    cachePosSnapshot(appContext,available)
    branchError=""
   } catch(e:Exception) {
    if(e is ApiHttpException && e.statusCode in listOf(401,403,409)) throw e
    branches=readCachedBranches(appContext)
    branchError=if(branches.isNotEmpty()) "OFFLINE: using saved branch data. "+workspaceDownloadFailure(e) else workspaceDownloadFailure(e)
   }
   selectedBranch=null
  } else {
   val assignedBranch=staff.branch.trim()
   if(assignedBranch.isBlank()) throw IOException("Your staff account has no assigned branch. Ask an administrator to assign your branch before signing in.")
   selectedBranch=assignedBranch
   posSnapshot=try {
    withContext(Dispatchers.IO){getPosState(accessToken,assignedBranch)}.also{cachePosSnapshot(appContext,it)}
   } catch(e:Exception) {
    if(e is ApiHttpException && e.statusCode in listOf(401,403,409)) throw e
    readCachedPosSnapshot(appContext,assignedBranch)
     ?: throw IOException(workspaceDownloadFailure(e),e)
   }
  }
 }
 LaunchedEffect(Unit) {
  val saved=withContext(Dispatchers.IO){loadToken()}
  if(saved!=null) try {
   val restored=if(hasValidatedNetwork(appContext)) {
    try { withContext(Dispatchers.IO){getCurrentUser(saved)}.also{cacheStaffUser(appContext,it)} }
    catch(e:Exception) {
     if(e is ApiHttpException && e.statusCode in listOf(401,403)) throw e
     readCachedStaffUser(appContext) ?: throw e
    }
   } else readCachedStaffUser(appContext) ?: throw IOException("No saved sign-in profile is available offline. Connect once and sign in.")
   token=saved; user=restored
   prepareWorkspace(saved,restored)
  } catch(e:Exception) {
   if(e is ApiHttpException && e.statusCode in listOf(401,403)) {
    withContext(Dispatchers.IO){clearToken()}
    token=null; user=null
    message="Your session has expired. Please sign in again."
   } else {
    message=e.message ?: "Could not restore the saved workspace. Connect and try again."
   }
  }
  loading=false
  onStartupReady()
 }
 when {
  loading -> Box(Modifier.fillMaxSize().background(LightPage)) {}
  user!=null && token!=null && user!!.role=="admin" && selectedBranch==null ->
   BranchSelectionScreen(branches,branchError,busy,{branch ->
    scope.launch {
     busy=true
     try {
      posSnapshot=if(hasValidatedNetwork(appContext)) {
       try { withContext(Dispatchers.IO){getPosState(token!!,branch)}.also{cachePosSnapshot(appContext,it)} }
       catch(e:Exception) {
       readCachedPosSnapshot(appContext,branch) ?: throw IOException(workspaceDownloadFailure(e),e)
      }
      } else readCachedPosSnapshot(appContext,branch) ?: throw IOException("This branch has no saved offline data yet. Connect once to download it.")
      selectedBranch=branch
     } catch(e:Exception) { branchError=e.message ?: "Could not load this branch." }
     finally { busy=false }
    }
   }, {
    scope.launch {
     try { withContext(Dispatchers.IO){logout(token!!)} } catch(_:Exception) {}
     withContext(Dispatchers.IO){clearToken()}
     token=null; user=null; branches=emptyList(); selectedBranch=null; posSnapshot=null
    }
   })
  user!=null && token!=null && posSnapshot!=null && ((user!!.role=="admin" && (activeModule==null || activeModule=="POS & Catalogue")) || (user!!.role=="worker" && activeModule=="POS & Catalogue") || (user!!.role=="manager" && activeModule=="POS & Sales")) -> MaterialTheme(colorScheme=lightColorScheme(primary=Accent,onPrimary=Color.White,secondary=Accent,onSecondary=Color.White,background=LightPage,onBackground=TextPrimary,surface=LightCard,onSurface=TextPrimary,outline=Color(0xFF9AAAC0))) { NativePosScreen(user!!,posSnapshot!!,token!!,(user!!.role=="admin" || activeModule=="POS & Catalogue"),{ scope.launch { try { posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,selectedBranch ?: user!!.branch)}.also{cachePosSnapshot(appContext,it)} } catch(_:Exception) {} } },{activeModule=if(user!!.role=="admin") "Administrator Dashboard" else null},{activeModule="Notifications"},{ 
   scope.launch {
    busy=true
    try { withContext(Dispatchers.IO){logout(token!!)} } catch(_:Exception) {}
    withContext(Dispatchers.IO){clearToken()}
    token=null; user=null; branches=emptyList(); selectedBranch=null
    identifier=""; password=""; message="You have signed out."; busy=false
   }
  }) }
  user!=null && token!=null && posSnapshot!=null && activeModule=="Supplier Payment Request" && user!!.role=="worker" -> NativeSupplierPaymentRequestScreen(user!!,token!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="My Sales & History" && user!!.role=="worker" -> NativeCashierSalesHistoryScreen(user!!,token!!,{activeModule=null},{activeModule="POS & Catalogue"})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Saved Offline Sales" && user!!.role=="worker" -> NativeSavedOfflineSalesScreen(user!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Quotations & Invoices" && user!!.role in listOf("worker","manager") -> NativeDocumentsScreen(user!!,token!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Quotations & Invoices" && user!!.role=="admin" -> NativeDocumentsScreen(user!!.copy(branch=posSnapshot!!.branch),token!!,{activeModule="Administrator Dashboard"})
  user!=null && token!=null && activeModule=="Cashier Sales Report" && user!!.role=="admin" -> NativeCashierSalesReportScreen(token!!,{activeModule="Administrator Dashboard"})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Payment Verification" && user!!.role in listOf("admin","manager") -> NativePaymentVerificationScreen(user!!,token!!,{ scope.launch { val destination=if(user!!.role=="admin")"Administrator Dashboard" else null;try{posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,selectedBranch ?: user!!.branch)}.also{cachePosSnapshot(appContext,it)}}catch(_:Exception){};activeModule=destination } })
  user!=null && token!=null && posSnapshot!=null && activeModule=="Notifications" -> NativeNotificationsScreen(user!!,token!!,{activeModule=if(user!!.role=="admin") "Administrator Dashboard" else null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Accountant Dashboard" && user!!.role=="accountant" -> NativeAccountantDashboardScreen(user!!,{activeModule="Branch Transfers"},{activeModule="Reports & Analytics"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Payroll" && user!!.role=="admin" -> NativePayrollScreen(token!!,user!!.id,posSnapshot!!.branches,{activeModule="Administrator Dashboard"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Orders & Vouchers" && user!!.role=="admin" -> NativeOrdersVouchersScreen(user!!,token!!,posSnapshot!!.branches,posSnapshot!!.branch,{ scope.launch { try{posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,selectedBranch ?: posSnapshot!!.branch)}.also{cachePosSnapshot(appContext,it)}}catch(_:Exception){};activeModule="Administrator Dashboard" } })
   user!=null && token!=null && posSnapshot!=null && activeModule=="Orders & Vouchers" && user!!.role=="manager" -> NativeOrdersVouchersScreen(user!!,token!!,listOf(user!!.branch),user!!.branch,{activeModule=null})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Staff & Activity" && user!!.role=="admin" -> NativeStaffActivityScreen(token!!,{activeModule="Administrator Dashboard"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Stock Requests" && user!!.role=="admin" -> NativeAdminStockRequestsScreen(token!!,posSnapshot!!.branch,{activeModule="Administrator Dashboard"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Ledgers & Accounts" && user!!.role=="admin" -> NativeAccountingOverviewScreen(token!!,posSnapshot!!.branches,{activeModule="Administrator Dashboard"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Accounting & Finance" && user!!.role=="admin" -> NativeAccountingFinanceReportsScreen(token!!,posSnapshot!!.branches,{activeModule="Administrator Dashboard"})
   user!=null && token!=null && posSnapshot!=null && activeModule in listOf("Customer Database","Supplier Database") && user!!.role=="admin" -> NativeCustomerSupplierDatabaseScreen(token!!,posSnapshot!!.branch,activeModule!!,{activeModule="Administrator Dashboard"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Document Settings" && user!!.role=="admin" -> NativeDocumentSettingsScreen(token!!,posSnapshot!!.branches,{activeModule="Administrator Dashboard"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Catalogue Management" && user!!.role=="admin" -> NativeCatalogueManagementScreen(token!!,posSnapshot!!.branch,{ scope.launch { try{posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,selectedBranch ?: posSnapshot!!.branch)}.also{cachePosSnapshot(appContext,it)}}catch(_:Exception){};activeModule="POS & Catalogue" } })
   user!=null && token!=null && posSnapshot!=null && activeModule=="Branch Management" && user!!.role=="admin" -> NativeBranchManagementScreen(token!!,posSnapshot!!.branches,{activeModule="Administrator Dashboard"},{ scope.launch { try { val fresh=withContext(Dispatchers.IO){getPosState(token!!,null)};branches=fresh.branches;selectedBranch=fresh.branch;posSnapshot=fresh;cachePosSnapshot(appContext,fresh) } catch(_:Exception) {} } })
   user!=null && token!=null && posSnapshot!=null && activeModule=="Fixed Assets & Depreciation" && user!!.role=="admin" -> NativeFixedAssetsScreen(token!!,{activeModule="Administrator Dashboard"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Currency & Exchange Rate" && user!!.role=="admin" -> NativeExchangeRateScreen(posSnapshot!!,token!!,{activeModule="Administrator Dashboard"},{ scope.launch { try { posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,selectedBranch ?: user!!.branch)}.also{cachePosSnapshot(appContext,it)} } catch(_:Exception) {} } })
   user!=null && token!=null && posSnapshot!=null && activeModule=="Bluetooth Devices" && user!!.role in listOf("admin","worker") -> NativePrinterScreen({activeModule=if(user!!.role=="admin") "Administrator Dashboard" else null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Receipt & Printer Settings" && user!!.role in listOf("admin","worker") -> NativeReceiptSettingsScreen(user!!,posSnapshot!!,token!!,{activeModule=if(user!!.role=="admin") "Administrator Dashboard" else null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Administrator Dashboard" && user!!.role=="admin" -> NativeWorkspaceScreen(user!!,null,{activeModule=it},{activeModule="Administrator Dashboard"},{ scope.launch { try { withContext(Dispatchers.IO){logout(token!!)} } catch(_:Exception) {};withContext(Dispatchers.IO){clearToken()};token=null;user=null;branches=emptyList();selectedBranch=null;posSnapshot=null;activeModule=null;identifier="";password="";message="You have signed out." } })
  user!=null && token!=null && posSnapshot!=null && activeModule=="Low Stock" && user!!.role=="worker" -> NativeLowStockScreen(posSnapshot!!,!hasValidatedNetwork(appContext),{activeModule=null},{ itemName -> selectedStockItem=itemName;activeModule="Stock Requests" })
  user!=null && token!=null && posSnapshot!=null && activeModule=="Branch Transfers" -> NativeBranchTransfersScreen(user!!,token!!,posSnapshot!!,{activeModule=if(user!!.role=="admin") "Administrator Dashboard" else null},{ branch -> scope.launch { try { posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,branch)} } catch(_:Exception) { } } })
  user!=null && token!=null && posSnapshot!=null && activeModule=="Stock Requests" && user!!.role=="manager" -> NativeManagerStockRequestsScreen(user!!,token!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Stock Requests" && user!!.role=="worker" -> NativeCashierStockRequestsScreen(user!!,token!!,{activeModule=null},selectedStockItem)
  user!=null && token!=null && posSnapshot!=null && activeModule=="Reports & Analytics" && user!!.role=="admin" -> NativeReportsScreen(user!!.copy(branch=posSnapshot!!.branch),token!!,{activeModule="Administrator Dashboard"})
  user!=null && token!=null && activeModule in listOf("Reports","Reports & Analytics") && user!!.role in listOf("manager","accountant") -> NativeReportsScreen(user!!,token!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null -> NativeWorkspaceScreen(user!!,activeModule,{activeModule=it},{activeModule=if(user!!.role=="admin") "Administrator Dashboard" else null},{
   scope.launch {
    busy=true
    try { withContext(Dispatchers.IO){logout(token!!)} } catch(_:Exception) {}
    withContext(Dispatchers.IO){clearToken()}
    token=null; user=null; branches=emptyList(); selectedBranch=null; posSnapshot=null; activeModule=null
    identifier=""; password=""; message="You have signed out."; busy=false
   }
  })
  else -> SignInScreen(identifier,{identifier=it},password,{password=it},message,busy) {
   if(identifier.isBlank()||password.isBlank()) message="Enter your username or email and password."
   else scope.launch {
    busy=true; message="Connecting securely…"
    try {
     val result=withContext(Dispatchers.IO){login(identifier.trim(),password)}
     withContext(Dispatchers.IO){saveToken(result.first)}
     token=result.first; user=result.second; password=""
     prepareWorkspace(result.first,result.second)
    } catch(e:Exception) { message=e.message ?: "Unable to sign in. Check your connection." }
    finally { busy=false }
   }
  }
 }
  popupNotification?.let { notice ->
   AlertDialog(onDismissRequest={popupNotification=null},title={Text(notice.title.ifBlank{"New notification"})},text={Text(notice.message.ifBlank{"You have a new Wimbrooke notification."})},confirmButton={TextButton(onClick={popupNotification=null;activeModule="Notifications"}){Text("VIEW NOTIFICATIONS")}},dismissButton={TextButton(onClick={popupNotification=null}){Text("DISMISS")}})
  }
}

private fun scheduleWimbrookeSystemSync(context:android.content.Context,user:StaffUser) {
 if(user.id.isBlank())return
 val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
 val periodic=PeriodicWorkRequestBuilder<WimbrookeSystemSyncWorker>(15,TimeUnit.MINUTES)
  .setInputData(androidx.work.workDataOf("userId" to user.id,"role" to user.role,"branch" to user.branch))
  .setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
 WorkManager.getInstance(context).enqueueUniquePeriodicWork("wimbrooke-system-sync-"+user.id,ExistingPeriodicWorkPolicy.KEEP,periodic)
 val immediate=OneTimeWorkRequestBuilder<WimbrookeSystemSyncWorker>()
  .setInputData(androidx.work.workDataOf("userId" to user.id,"role" to user.role,"branch" to user.branch))
  .setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
 WorkManager.getInstance(context).enqueueUniqueWork("wimbrooke-system-sync-now-"+user.id,ExistingWorkPolicy.KEEP,immediate)
}

private suspend fun getPosState(token:String,branch:String?):PosSnapshot = withContext(Dispatchers.IO) {
 val suffix=if(branch.isNullOrBlank()) "" else "?branch="+java.net.URLEncoder.encode(branch,"UTF-8")
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state"+suffix)
  .header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val state=JSONObject(raw).optJSONObject("state") ?: throw IOException("The production POS state is missing.")
  val list=state.optJSONArray("branches") ?: throw IOException("The production branch list is unavailable.")
  val branchNames=(0 until list.length()).mapNotNull { list.optString(it).takeIf(String::isNotBlank) }
  val array=state.optJSONArray("items") ?: org.json.JSONArray()
  val allActive=(0 until array.length()).mapNotNull { idx ->
   val item=array.optJSONObject(idx) ?: return@mapNotNull null
   if(!item.optBoolean("active",true)) return@mapNotNull null
   CatalogueItem(item.optString("id"),item.optString("name"),item.optString("type","ITEM"),item.optString("uom","each"),item.optDouble("price",0.0),item.optDouble("stock",0.0),item.optDouble("minStock",item.optDouble("minimumStock",5.0)))
  }
  val items=allActive.filter { candidate -> (0 until array.length()).any { idx ->
   val source=array.optJSONObject(idx)
   source!=null && source.optString("id")==candidate.id && source.optBoolean("saleable",true) && !source.optBoolean("internalUse",false)
  } }
  val transferItems=allActive.filter { candidate ->
   val kind=candidate.type.uppercase().replace(" ","-")
   kind !in listOf("SERVICE","SERVICES") && (kind=="STOCK" || kind in listOf("NON-STOCK","NONSTOCK","NON_STOCK","INTERNAL") ||
    (0 until array.length()).any { idx -> val item=array.optJSONObject(idx);item!=null && item.optString("id")==candidate.id && (item.optBoolean("internalUse",false)||!item.optBoolean("saleable",true)) })
  }
  val activeBranch=state.optString("activeBranch",branch.orEmpty())
  val walletRoot=state.optJSONObject("wallets")?:JSONObject()
  fun walletMap(x:JSONObject?):Map<String,Double>{
   val out=mutableMapOf<String,Double>()
   x?.keys()?.forEach{key->
    val raw=x.opt(key)
    val number=when(raw){is Number->raw.toDouble();is String->raw.trim().toDoubleOrNull();else->null}
    if(number!=null&&number.isFinite())out[key]=number
   }
   return out
  }
  val usdWallets=walletMap(walletRoot.optJSONObject("USD")?:walletRoot)
  val zigCurrencyRoot=state.optJSONObject("walletsByCurrency")?.optJSONObject("ZiG")
  val branchCurrencyRoot=state.optJSONObject("branchWalletsByCurrency")?.optJSONObject(activeBranch)
  val zigWalletSource=walletRoot.optJSONObject("ZiG")?:walletRoot.optJSONObject("ZWG")
   ?:zigCurrencyRoot?.optJSONObject("ZiG")?:zigCurrencyRoot?.optJSONObject("ZWG")?:zigCurrencyRoot
   ?:branchCurrencyRoot?.optJSONObject("ZiG")?:branchCurrencyRoot?.optJSONObject("ZWG")?:branchCurrencyRoot
  val zigWallets=walletMap(zigWalletSource)
  val settingsObject=state.optJSONObject("receiptSettings")?.optJSONObject(activeBranch) ?: JSONObject()
  val receiptSettings=NativeReceiptSettings(settingsObject.optString("name"),settingsObject.optString("address"),settingsObject.optString("phone"),settingsObject.optString("cell"),settingsObject.optString("tin"),settingsObject.optString("paperWidth","80").ifBlank{"80"},settingsObject.optString("footer"))
  PosSnapshot(activeBranch,branchNames,items,state.optDouble("exchangeRateZiGPerUSD",state.optJSONObject("currencySettings")?.optDouble("exchangeRateZiGPerUSD",0.0) ?: 0.0),transferItems,receiptSettings,usdWallets,zigWallets)
 }
}

private suspend fun updateProductionExchangeRate(token:String,rate:Double)=withContext(Dispatchers.IO) {
 val body=JSONObject().put("rate",rate).toString().toRequestBody(jsonType)
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/pos/exchange-rate").header("Authorization","Bearer "+token).post(body).build()
 request(req){raw->JSONObject(raw)}
}

private fun offlineCachePrefs(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_offline_workspace",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun paymentVerificationQueueKey(userId:String)="payment-verification-queue:"+userId
private fun readPaymentVerificationQueue(context:android.content.Context,userId:String):List<JSONObject> = try{
 val raw=offlineCachePrefs(context).getString(paymentVerificationQueueKey(userId),"[]")?:"[]";val a=org.json.JSONArray(raw)
 (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{v->JSONObject(v.toString())}}
}catch(_:Exception){emptyList()}
private fun writePaymentVerificationQueue(context:android.content.Context,userId:String,rows:List<JSONObject>){
 val a=org.json.JSONArray();rows.forEach{a.put(it)}
 offlineCachePrefs(context).edit().putString(paymentVerificationQueueKey(userId),a.toString()).apply()
}
private fun enqueuePaymentVerification(context:android.content.Context,user:StaffUser,saleId:String,paymentIndex:Int,reference:String):Boolean{
 val rows=readPaymentVerificationQueue(context,user.id).toMutableList()
 val existing=rows.indexOfFirst{it.optString("saleId")==saleId&&it.optInt("paymentIndex",-1)==paymentIndex}
 val item=JSONObject().put("saleId",saleId).put("paymentIndex",paymentIndex).put("reference",reference.trim()).put("branch",user.branch).put("createdAt",java.time.Instant.now().toString())
 if(existing>=0)rows[existing]=item else rows.add(item)
 writePaymentVerificationQueue(context,user.id,rows)
 return true
}
private fun schedulePaymentVerificationSync(context:android.content.Context,user:StaffUser){
 val constraints=androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build()
 val work=androidx.work.OneTimeWorkRequestBuilder<PaymentVerificationSyncWorker>().setInputData(androidx.work.workDataOf("userId" to user.id,"branch" to user.branch,"role" to user.role)).setConstraints(constraints).build()
 androidx.work.WorkManager.getInstance(context).enqueueUniqueWork("wimbrooke-payment-verification-"+user.id,androidx.work.ExistingWorkPolicy.REPLACE,work)
}

class PaymentVerificationSyncWorker(appContext:android.content.Context,params:androidx.work.WorkerParameters):androidx.work.CoroutineWorker(appContext,params){
 override suspend fun doWork():androidx.work.ListenableWorker.Result{
  val token=try{
   val key=androidx.security.crypto.MasterKey.Builder(applicationContext).setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM).build()
   androidx.security.crypto.EncryptedSharedPreferences.create(applicationContext,"wimbrooke_session",key,androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM).getString("token",null)
  }catch(_:Exception){null}?:return androidx.work.ListenableWorker.Result.success()
  val expectedUserId=inputData.getString("userId")?.takeIf{it.isNotBlank()}?:return androidx.work.ListenableWorker.Result.failure()
  val expectedRole=inputData.getString("role")?.takeIf{it.isNotBlank()}?:return androidx.work.ListenableWorker.Result.failure()
  val authenticated=try{getCurrentUser(token)}catch(e:Exception){return if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429)) androidx.work.ListenableWorker.Result.failure() else androidx.work.ListenableWorker.Result.retry()}
  if(authenticated.id!=expectedUserId || authenticated.role!=expectedRole || authenticated.role !in listOf("admin","manager"))return androidx.work.ListenableWorker.Result.retry()
  val staff=readCachedStaffUser(applicationContext)?:return androidx.work.ListenableWorker.Result.retry()
  if(staff.id!=expectedUserId || staff.role!=expectedRole || !staff.branch.equals(inputData.getString("branch").orEmpty(),true))return androidx.work.ListenableWorker.Result.retry()
  val pending=readPaymentVerificationQueue(applicationContext,staff.id).toMutableList()
  if(pending.isEmpty())return androidx.work.ListenableWorker.Result.success()
  fun samePayment(a:JSONObject,b:JSONObject)=a.optString("saleId")==b.optString("saleId") && a.optInt("paymentIndex",-1)==b.optInt("paymentIndex",-1)
  fun removeCompleted(item:JSONObject){
   val latest=readPaymentVerificationQueue(applicationContext,staff.id)
   writePaymentVerificationQueue(applicationContext,staff.id,latest.filterNot{samePayment(it,item)})
  }
  for(item in pending){
   try{
    val branch=if(staff.role=="manager")staff.branch else "ALL"
    val get=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/pending-payment-verifications?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
    val data=withContext(kotlinx.coroutines.Dispatchers.IO){request(get){JSONObject(it)}}
    val sales=data.optJSONArray("sales")?:org.json.JSONArray()
    val sale=(0 until sales.length()).mapNotNull{sales.optJSONObject(it)}.firstOrNull{it.optString("id")==item.optString("saleId")}
    val index=item.optInt("paymentIndex",-1)
    val legs=sale?.optJSONArray("payments")
    if(sale==null || legs==null)return androidx.work.ListenableWorker.Result.retry()
    val stillPending=(0 until legs.length()).any{legs.optJSONObject(it)?.optInt("paymentIndex",-1)==index}
    if(!stillPending){removeCompleted(item);continue}
    val body=JSONObject().put("paymentIndex",index).put("reference",item.optString("reference")).toString().toRequestBody(jsonType)
    val post=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/pending-payment-verifications/"+java.net.URLEncoder.encode(item.optString("saleId"),"UTF-8")+"/verify").header("Authorization","Bearer "+token).post(body).build()
    withContext(kotlinx.coroutines.Dispatchers.IO){request(post){JSONObject(it)}}
    removeCompleted(item)
   }catch(e:ApiHttpException){
    if(e.statusCode==409){
     try{
      val branch=if(staff.role=="manager")staff.branch else "ALL"
      val get=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/pending-payment-verifications?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
      val data=withContext(kotlinx.coroutines.Dispatchers.IO){request(get){JSONObject(it)}}
      val sales=data.optJSONArray("sales")?:org.json.JSONArray()
      val sale=(0 until sales.length()).mapNotNull{sales.optJSONObject(it)}.firstOrNull{it.optString("id")==item.optString("saleId")}
      val legs=sale?.optJSONArray("payments")
      if(sale==null || legs==null)return androidx.work.ListenableWorker.Result.retry()
      val stillPending=(0 until legs.length()).any{legs.optJSONObject(it)?.optInt("paymentIndex",-1)==item.optInt("paymentIndex",-1)}
      if(!stillPending)removeCompleted(item)
     }catch(_:Exception){return androidx.work.ListenableWorker.Result.retry()}
    }else if(e.statusCode in listOf(400,403,404)){
     item.put("lastError",e.message?: "Server rejected the queued verification.")
     val latest=readPaymentVerificationQueue(applicationContext,staff.id)
     val current=latest.firstOrNull{samePayment(it,item)}
     current?.put("lastError",item.optString("lastError"))
     writePaymentVerificationQueue(applicationContext,staff.id,latest)
    }else{return androidx.work.ListenableWorker.Result.retry()}
   }catch(_:Exception){
    return androidx.work.ListenableWorker.Result.retry()
   }
  }
  return androidx.work.ListenableWorker.Result.success()
 }
}

private fun cacheStaffUser(context:android.content.Context,user:StaffUser) {
 offlineCachePrefs(context).edit().putString("staff-profile",JSONObject().put("id",user.id).put("username",user.username).put("email",user.email).put("fullName",user.fullName).put("role",user.role).put("title",user.title).put("branch",user.branch).toString()).apply()
}
private fun readCachedStaffUser(context:android.content.Context):StaffUser? = try {
 offlineCachePrefs(context).getString("staff-profile",null)?.let{parseUser(JSONObject(it))}
} catch(_:Exception){null}
private fun posCacheKey(branch:String)="pos-state:"+branch.trim().lowercase()
private fun cachePosSnapshot(context:android.content.Context,snapshot:PosSnapshot) {
 val items=org.json.JSONArray();snapshot.items.forEach{items.put(JSONObject().put("id",it.id).put("name",it.name).put("type",it.type).put("uom",it.uom).put("price",it.price).put("stock",it.stock).put("minStock",it.minStock))}
 val transfer=org.json.JSONArray();snapshot.transferItems.forEach{transfer.put(JSONObject().put("id",it.id).put("name",it.name).put("type",it.type).put("uom",it.uom).put("price",it.price).put("stock",it.stock).put("minStock",it.minStock))}
 val branches=org.json.JSONArray();snapshot.branches.forEach{branches.put(it)}
 val rs=snapshot.receiptSettings
 val receiptSettings=JSONObject().put("name",rs.name).put("address",rs.address).put("phone",rs.phone).put("cell",rs.cell).put("tin",rs.tin).put("paperWidth",rs.paperWidth).put("footer",rs.footer)
 val usd=JSONObject();snapshot.usdWallets.forEach{(k,v)->usd.put(k,v)}
 val zig=JSONObject();snapshot.zigWallets.forEach{(k,v)->zig.put(k,v)}
 offlineCachePrefs(context).edit().putString(posCacheKey(snapshot.branch),JSONObject().put("branch",snapshot.branch).put("branches",branches).put("items",items).put("transferItems",transfer).put("exchangeRate",snapshot.exchangeRate).put("receiptSettings",receiptSettings).put("usdWallets",usd).put("zigWallets",zig).put("_savedAt",System.currentTimeMillis()).toString()).putString("branch-list",branches.toString()).apply()
}
private fun readCachedReceiptSettings(context:android.content.Context,branch:String):NativeReceiptSettings = try {
 val raw=offlineCachePrefs(context).getString(posCacheKey(branch),null)
 val settings=raw?.let{JSONObject(it).optJSONObject("receiptSettings")} ?: JSONObject()
 NativeReceiptSettings(settings.optString("name"),settings.optString("address"),settings.optString("phone"),settings.optString("cell"),settings.optString("tin"),settings.optString("paperWidth","80").ifBlank{"80"},settings.optString("footer"))
} catch(_:Exception){NativeReceiptSettings()}

private fun readCachedPosSnapshot(context:android.content.Context,branch:String):PosSnapshot? = try {
 val raw=offlineCachePrefs(context).getString(posCacheKey(branch),null)
 if(raw==null) null else {
  val o=JSONObject(raw)
  fun parse(a:org.json.JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{i->a?.optJSONObject(i)?.let{x->CatalogueItem(x.optString("id"),x.optString("name"),x.optString("type"),x.optString("uom"),x.optDouble("price"),x.optDouble("stock"),x.optDouble("minStock",5.0))}}
  val b=o.optJSONArray("branches")?:org.json.JSONArray()
  val r=o.optJSONObject("receiptSettings") ?: JSONObject()
  val settings=NativeReceiptSettings(r.optString("name"),r.optString("address"),r.optString("phone"),r.optString("cell"),r.optString("tin"),r.optString("paperWidth","80").ifBlank{"80"},r.optString("footer"))
  fun walletMap(x:JSONObject?):Map<String,Double>{val out=mutableMapOf<String,Double>();x?.keys()?.forEach{key->out[key]=x.optDouble(key)};return out}
  PosSnapshot(o.optString("branch",branch),(0 until b.length()).map{b.optString(it)},parse(o.optJSONArray("items")),o.optDouble("exchangeRate"),parse(o.optJSONArray("transferItems")),settings,walletMap(o.optJSONObject("usdWallets")),walletMap(o.optJSONObject("zigWallets")))
 }
} catch(_:Exception){null}
private fun readCachedBranches(context:android.content.Context):List<String> = try {
 val a=org.json.JSONArray(offlineCachePrefs(context).getString("branch-list","[]")?:"[]")
 (0 until a.length()).map{a.optString(it)}.filter{it.isNotBlank()}
} catch(_:Exception){emptyList()}

private fun parseUser(o:JSONObject)=StaffUser(
 o.optString("id"),o.optString("username"),o.optString("email"),
 o.optString("fullName",o.optString("full_name")),o.optString("role").lowercase(),
 o.optString("title"),o.optString("branch")
)
private class ApiHttpException(val statusCode:Int,message:String):IOException(message)
private fun workspaceDownloadFailure(error:Exception):String {
 val detail=error.message?.replace(Regex("[\\r\\n]+")," ")?.trim()?.take(180)
 return if(error is ApiHttpException) {
  "Could not download branch data from the server (HTTP ${error.statusCode})"+(if(!detail.isNullOrBlank()) ": ${detail}" else ".")
 } else {
  "Could not download branch data from the server"+(if(!detail.isNullOrBlank()) ": ${detail}" else " (${error.javaClass.simpleName}).")
 }
}
private fun <T> request(req:Request,parse:(String)->T):T {
 // Native Android POST/PUT requests must carry the same trusted Origin accepted by the API.
 val trustedRequest=if(req.method=="POST"||req.method=="PUT") req.newBuilder().header("Origin",BuildConfig.API_BASE_URL.trimEnd('/')).build() else req
 http.newCall(trustedRequest).execute().use { res ->
  val body=res.body?.string().orEmpty()
  if(!res.isSuccessful) {
   val error=try{JSONObject(body).optString("error")}catch(_:Exception){""}
   throw ApiHttpException(res.code,if(error.isNotBlank())error else "Server request failed ("+res.code+").")
  }
  return parse(body)
 }
}
private suspend fun login(identifier:String,password:String):Pair<String,StaffUser> = withContext(Dispatchers.IO) {
 val body=JSONObject().put("identifier",identifier).put("password",password).toString().toRequestBody(jsonType)
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/auth/login").post(body).build()
 request(req) { raw ->
  val o=JSONObject(raw); val t=o.optString("token")
  if(t.isBlank()) throw IOException(o.optString("error","Sign-in failed."))
  t to parseUser(o.getJSONObject("user"))
 }
}
private suspend fun getCurrentUser(token:String):StaffUser=withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/auth/me").header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val profile=JSONObject(raw).optJSONObject("user") ?: throw IOException("Session expired. Please sign in again.")
  parseUser(profile)
 }
}
private suspend fun logout(token:String)=withContext(Dispatchers.IO) {
 try { unregisterCurrentWimbrookeFcmToken(token) } catch(_:Exception) { }
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/auth/logout").header("Authorization","Bearer "+token).post("{}".toRequestBody(jsonType)).build()
 request(req){Unit}
}



private fun printerPreferences(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_printer_preferences",key,
  EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
  EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun readAutoPrintEnabled(context:android.content.Context,userId:String):Boolean =
 printerPreferences(context).getBoolean("auto-print:"+userId,false)
private fun saveAutoPrintEnabled(context:android.content.Context,userId:String,enabled:Boolean) {
 printerPreferences(context).edit().putBoolean("auto-print:"+userId,enabled).apply()
}
private fun receiptNumberOverrideKey(userId:String,receiptId:String)="receipt-number:"+userId+":"+receiptId
private fun readReceiptNumberOverride(context:android.content.Context,userId:String,receiptId:String):String =
 printerPreferences(context).getString(receiptNumberOverrideKey(userId,receiptId),"").orEmpty()
private fun saveReceiptNumberOverride(context:android.content.Context,userId:String,receiptId:String,value:String) {
 printerPreferences(context).edit().putString(receiptNumberOverrideKey(userId,receiptId),value.trim()).apply()
}

private fun receiptPaperWidthMm(settings:NativeReceiptSettings):Int = when(settings.paperWidth) { "58"->58;"110"->110;"A4"->210;else->80 }

private fun createCashierReceiptPdf(context:android.content.Context,receipt:NativeReceipt):ByteArray {
 val settings=readCachedReceiptSettings(context,receipt.branch)
 val paperMm=receiptPaperWidthMm(settings)
 val width=if(paperMm==210)595 else (paperMm*72f/25.4f).toInt()
 val margin=if(paperMm==210)42f else maxOf(6f,width*0.045f)
 val left=margin
 val right=width-margin
 val contentWidth=right-left
 val bodySize=when(paperMm){58->6.2f;80->7.4f;110->8.2f;else->9f}
 val smallSize=bodySize
 val currencyLabel=if(receipt.currency.equals("USD",true)) "$" else receipt.currency
 fun money(value:Double)=currencyLabel+String.format(java.util.Locale.US,"%.2f",value)
 val ink=android.graphics.Color.rgb(25,30,40)
 val muted=android.graphics.Color.rgb(70,70,70)
 val warning=android.graphics.Color.rgb(170,75,20)
 val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 fun setStyle(size:Float,bold:Boolean=false,color:Int=ink,align:Paint.Align=Paint.Align.LEFT) {
  paint.textSize=size
  paint.typeface=android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE,if(bold)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
  paint.color=color
  paint.textAlign=align
  paint.pathEffect=null
 }
 fun wrap(value:String,maxWidth:Float,size:Float,bold:Boolean=false):List<String> {
  if(value.isBlank()) return emptyList()
  setStyle(size,bold)
  val result=mutableListOf<String>()
  var line=""
  value.trim().split(Regex("\\s+")).forEach { word ->
   val candidate=if(line.isEmpty())word else "$line $word"
   if(line.isNotEmpty()&&paint.measureText(candidate)>maxWidth){result.add(line);line=word}
   else line=candidate
   while(paint.measureText(line)>maxWidth&&line.length>1){
    var cut=line.length
    while(cut>1&&paint.measureText(line.substring(0,cut))>maxWidth)cut--
    result.add(line.substring(0,cut))
    line=line.substring(cut)
   }
  }
  if(line.isNotBlank())result.add(line)
  return result
 }
 val company=settings.name.ifBlank{"WIMBROOKE INVESTMENTS (PVT) LTD"}
 val companyLines=if(company.equals("WIMBROOKE INVESTMENTS (PVT) LTD",true)) listOf("WIMBROOKE INVESTMENTS","(PVT) LTD") else wrap(company,contentWidth,bodySize+2f,true)
 val addressLines=wrap(settings.address,contentWidth,smallSize)
 val contactLines=listOf(settings.phone.takeIf{it.isNotBlank()}?.let{"Tel: $it"},settings.cell.takeIf{it.isNotBlank()}?.let{"Cell: $it"},settings.tin.takeIf{it.isNotBlank()}?.let{"TIN: $it"}).filterNotNull().flatMap{wrap(it,contentWidth,smallSize)}
 val details=mutableListOf(
  "RECEIPT #" to receipt.id,
  "DATE" to receipt.date,
  "CASHIER" to receipt.cashier,
  "CLIENT" to receipt.customer,
  "PAYMENT" to receipt.payments.joinToString(" + "){it.mode+" ("+money(it.amount)+")"}.ifBlank{"CASH"},
  "AMOUNT PAID" to money(receipt.amountPaid),
  "STATUS" to receipt.status
 )
 if(receipt.customerPhone.isNotBlank())details.add(4,"PHONE" to receipt.customerPhone)
 if(receipt.customerAddress.isNotBlank())details.add(5,"ADDRESS" to receipt.customerAddress)
 val detailRows=details.map{(label,value)->
  val valueWidth=contentWidth-paint.measureText(label+": ")-4f
  val wrapped=wrap(value,valueWidth.coerceAtLeast(contentWidth*0.45f),smallSize)
  label to wrapped
 }
 val itemRows=receipt.lines.map{item->
  item to wrap(item.name,contentWidth,smallSize)
 }
 val footer= settings.footer.ifBlank{"Thank you for your business."}
 val footerLines=wrap(footer,contentWidth,smallSize)
 val branchFooter=wrap("WIMBROOKE INVESTMENTS · "+receipt.branch,contentWidth,smallSize)
 val provisional=receipt.status.startsWith("PROVISIONAL",true)
 val pending=receipt.status.contains("PENDING PAYMENT VERIFICATION",true)||receipt.status.contains("PAYMENT VERIFICATION PENDING",true)
 val pendingAmount=if(pending)receipt.payments.filter{it.mode.uppercase() !in listOf("CASH","CREDIT")}.sumOf{it.amount}else 0.0
 val logoWidth=(contentWidth*0.58f).toInt().coerceAtLeast(42)
 val logoHeight=(logoWidth*160f/240f).toInt()
 val lineGap=bodySize+3f
 val headerHeight=16f+logoHeight+12f+companyLines.size*(bodySize+4f)+addressLines.size*lineGap+contactLines.size*lineGap+8f
 val detailsHeight=detailRows.sumOf{it.second.size.toDouble()}.toFloat()*lineGap+10f
 val itemHeight=itemRows.sumOf{it.second.size.toDouble()}.toFloat()*lineGap+itemRows.size*(bodySize+5f)+12f
 val totalsRows=2+(if(pending&&pendingAmount>0.005)1 else 0)+(if(receipt.creditPrincipal>0.005)2 else 0)+(if(provisional)1 else 0)
 val footerHeight=(footerLines.size+branchFooter.size)*lineGap+20f
 val contentHeight=headerHeight+detailsHeight+itemHeight+totalsRows*lineGap+footerHeight+70f
 val height=if(paperMm==210)842 else kotlin.math.ceil(contentHeight.toDouble()).toInt().coerceAtLeast(240)
 val doc=PdfDocument()
 val page=doc.startPage(PdfDocument.PageInfo.Builder(width,height,1).create())
 val canvas=page.canvas
 var y=if(paperMm==210)48f else 8f
 fun centeredLine(text:String,size:Float,bold:Boolean=false,color:Int=ink,spacing:Float=bodySize+3f){
  setStyle(size,bold,color,Paint.Align.CENTER)
  canvas.drawText(text,width/2f,y,paint)
  y+=spacing
 }
 fun dashedDivider(){
  paint.color=ink
  paint.strokeWidth=0.8f
  paint.pathEffect=android.graphics.DashPathEffect(floatArrayOf(2.5f,2f),0f)
  canvas.drawLine(left,y,right,y,paint)
  paint.pathEffect=null
  y+=bodySize+6f
 }
 fun detail(label:String,lines:List<String>){
  if(lines.isEmpty())return
  setStyle(smallSize,true,ink)
  val labelText="$label:"
  canvas.drawText(labelText,left,y,paint)
  setStyle(smallSize,false,ink,Paint.Align.RIGHT)
  val first=lines.first()
  val firstWidth=contentWidth-paint.measureText(labelText)-5f
  if(paint.measureText(first)<=firstWidth){
   canvas.drawText(first,right,y,paint)
   y+=lineGap
   lines.drop(1).forEach{canvas.drawText(it,right,y,paint);y+=lineGap}
  }else{
   y+=lineGap
   lines.forEach{setStyle(smallSize,false,ink);canvas.drawText(it,left+4f,y,paint);y+=lineGap}
  }
 }
 try {
  try{
   val logo=context.getDrawable(R.drawable.wimbrooke_logo)
   if(logo!=null){
    val w=logoWidth
    val h=logoHeight
    logo.setBounds((width-w)/2,y.toInt(),(width+w)/2,y.toInt()+h)
    logo.draw(canvas)
    y+=h+12f
   }
  }catch(_:Exception){}
  companyLines.forEach{centeredLine(it,bodySize+2f,true,ink,bodySize+4f)}
  addressLines.forEach{centeredLine(it,smallSize,false,muted,lineGap)}
  contactLines.forEach{centeredLine(it,smallSize,false,muted,lineGap)}
  y+=3f
  dashedDivider()
  detailRows.forEach{(label,lines)->detail(label,lines)}
  y+=2f
  dashedDivider()
  setStyle(smallSize,true,ink)
  canvas.drawText("ITEM",left,y,paint)
  setStyle(smallSize,true,ink,Paint.Align.RIGHT)
  canvas.drawText("TOTAL",right,y,paint)
  y+=lineGap
  itemRows.forEach{(item,descriptionLines)->
   descriptionLines.forEach{setStyle(smallSize,false,ink);canvas.drawText(it,left,y,paint);y+=lineGap}
   val qtyAndPrice=item.quantity+" "+item.unit+" x "+money(item.unitPrice)
   setStyle(smallSize,false,muted)
   canvas.drawText(qtyAndPrice,left,y,paint)
   setStyle(smallSize,false,ink,Paint.Align.RIGHT)
   canvas.drawText(money(item.total),right,y,paint)
   y+=lineGap+2f
  }
  y+=2f
  dashedDivider()
  fun amountRow(label:String,value:Double,bold:Boolean=false,size:Float=smallSize){
   setStyle(size,bold,ink)
   canvas.drawText(label,left,y,paint)
   setStyle(size,bold,ink,Paint.Align.RIGHT)
   canvas.drawText(money(value),right,y,paint)
   y+=lineGap
  }
  amountRow("SUBTOTAL",receipt.subtotal,true)
  amountRow("TOTAL",receipt.total,true,bodySize+2f)
  if(pending&&pendingAmount>0.005)amountRow("VERIFY PENDING",pendingAmount,true)
  if(receipt.creditPrincipal>0.005){
   val creditStatus=if(receipt.balanceDue<=0.005)"PAID" else if(receipt.creditPaid>0.005)"PARTIALLY PAID" else "UNPAID"
   setStyle(smallSize,true);canvas.drawText("CREDIT STATUS: "+creditStatus,left,y,paint);y+=lineGap
   amountRow("BALANCE DUE",receipt.balanceDue,true)
  }
  if(provisional){setStyle(smallSize,true,warning);canvas.drawText("PROVISIONAL — NOT SERVER VERIFIED",left,y,paint);y+=lineGap}
  y+=3f
  dashedDivider()
  footerLines.forEach{centeredLine(it,smallSize,false,ink,lineGap)}
  branchFooter.forEach{centeredLine(it,smallSize,true,ink,lineGap)}
  doc.finishPage(page)
  val out=java.io.ByteArrayOutputStream()
  doc.writeTo(out)
  return out.toByteArray()
 } finally { doc.close() }
}
private suspend fun printCashierReceiptToConnectedPrinter(context:android.content.Context,receipt:NativeReceipt) =
 kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
  val pdfBytes=createCashierReceiptPdf(context,receipt)
  val settings=readCachedReceiptSettings(context,receipt.branch)
  val paperMm=receiptPaperWidthMm(settings)
  val targetWidth=when(paperMm){58->384;110->832;210->1200;else->576}
  val temp=java.io.File.createTempFile("wimbrooke-receipt-", ".pdf", context.cacheDir)
  try {
   temp.writeBytes(pdfBytes)
   val descriptor=android.os.ParcelFileDescriptor.open(temp,android.os.ParcelFileDescriptor.MODE_READ_ONLY)
   try {
    val renderer=android.graphics.pdf.PdfRenderer(descriptor)
    try {
     for(pageIndex in 0 until renderer.pageCount) {
      val page=renderer.openPage(pageIndex)
      try {
       val width=targetWidth
       val height=((width.toDouble()*page.height.toDouble()/page.width.toDouble()).toInt()).coerceAtLeast(1)
       val bitmap=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888)
       try {
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
        val widthBytes=(width+7)/8
        // The PDF uses a safe fixed canvas; thermal paper must only receive rows
        // containing receipt content plus a small trailing margin.
        var lastContentRow=height-1
        scan@ for(y in height-1 downTo 0) {
         for(x in 0 until width) {
          val color=bitmap.getPixel(x,y)
          val lum=(android.graphics.Color.red(color)*299+android.graphics.Color.green(color)*587+android.graphics.Color.blue(color)*114)/1000
          if(lum<245) { lastContentRow=y; break@scan }
         }
        }
        val trailingMargin=((width.toFloat()/paperMm.toFloat())*4f).toInt().coerceAtLeast(8)
        val printHeight=(lastContentRow+1+trailingMargin).coerceIn(1,height)
        val raster=ByteArray(widthBytes*printHeight)
        for(y in 0 until printHeight) for(x in 0 until width) {
         val color=bitmap.getPixel(x,y)
         val lum=(android.graphics.Color.red(color)*299+android.graphics.Color.green(color)*587+android.graphics.Color.blue(color)*114)/1000
         if(lum<170) {
          val index=y*widthBytes+x/8
          raster[index]=(raster[index].toInt() or (0x80 ushr (x%8))).toByte()
         }
        }
        val output=java.io.ByteArrayOutputStream(raster.size+16)
        output.write(byteArrayOf(0x1B,0x40))
        output.write(byteArrayOf(0x1D,0x76,0x30,0x00,
         (widthBytes and 0xFF).toByte(),((widthBytes shr 8) and 0xFF).toByte(),
         (printHeight and 0xFF).toByte(),((printHeight shr 8) and 0xFF).toByte()))
        output.write(raster)
        output.write(byteArrayOf(0x0A,0x0A))
        NativePrinterSession.send(output.toByteArray())
       } finally { bitmap.recycle() }
      } finally { page.close() }
     }
     NativePrinterSession.send(byteArrayOf(0x0A,0x0A,0x0A))
    } finally { renderer.close() }
   } finally { descriptor.close() }
  } finally { temp.delete() }
 }

private fun printCashierReceipt(context:android.content.Context,receipt:NativeReceipt) {
 val manager=context.getSystemService(android.content.Context.PRINT_SERVICE) as android.print.PrintManager
 val bytes=createCashierReceiptPdf(context,receipt)
 val adapter=object:android.print.PrintDocumentAdapter() {
  override fun onLayout(oldAttributes:android.print.PrintAttributes?,newAttributes:android.print.PrintAttributes?,cancellationSignal:android.os.CancellationSignal,callback:LayoutResultCallback,extras:android.os.Bundle?) {
   if(cancellationSignal.isCanceled){callback.onLayoutCancelled();return}
   callback.onLayoutFinished(android.print.PrintDocumentInfo.Builder("Wimbrooke-Receipt-"+receipt.id+".pdf").setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(android.print.PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(),true)
  }
  override fun onWrite(pages:Array<out android.print.PageRange>,destination:android.os.ParcelFileDescriptor,cancellationSignal:android.os.CancellationSignal,callback:WriteResultCallback) {
   try { java.io.FileOutputStream(destination.fileDescriptor).use{it.write(bytes)};callback.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES)) }
   catch(e:Exception){callback.onWriteFailed(e.message)}
  }
 }
 val settings=readCachedReceiptSettings(context,receipt.branch)
 val paperMm=receiptPaperWidthMm(settings)
 val media=if(paperMm==210)android.print.PrintAttributes.MediaSize.ISO_A4 else android.print.PrintAttributes.MediaSize("WIMBROOKE_"+paperMm,"Wimbrooke "+paperMm+"mm",((paperMm/25.4f)*1000).toInt(),((220f/25.4f)*1000).toInt())
 manager.print("Wimbrooke Receipt "+receipt.id,adapter,android.print.PrintAttributes.Builder().setMediaSize(media).setColorMode(android.print.PrintAttributes.COLOR_MODE_COLOR).build())
}

private data class AdminCashierOption(val id:String,val name:String,val username:String,val branch:String)
private data class AdminCashierSale(val id:String,val date:String,val currency:String,val total:Double,val paymentMethods:String,val status:String)

private suspend fun loadAdminCashiers(token:String):List<AdminCashierOption> = withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/staff").header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val arr=JSONObject(raw).optJSONArray("staff")?:org.json.JSONArray()
  (0 until arr.length()).mapNotNull { i ->
   val o=arr.optJSONObject(i)?:return@mapNotNull null
   if(o.optString("role")!="worker")return@mapNotNull null
   AdminCashierOption(o.optString("id"),o.optString("full_name",o.optString("username")),o.optString("username"),o.optString("branch"))
  }.sortedBy { it.name.lowercase() }
 }
}

private suspend fun loadAdminCashierSales(token:String,cashierId:String,from:String,to:String):List<AdminCashierSale> = withContext(Dispatchers.IO) {
 val encoded=java.net.URLEncoder.encode(cashierId,"UTF-8")
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/cashier-sales?cashierId="+encoded+"&from="+from+"&to="+to).header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val arr=JSONObject(raw).optJSONArray("sales")?:org.json.JSONArray()
  (0 until arr.length()).mapNotNull { i ->
   val o=arr.optJSONObject(i)?:return@mapNotNull null
   val payments=o.optJSONArray("payments")?:org.json.JSONArray()
   val methods=(0 until payments.length()).mapNotNull { p -> payments.optJSONObject(p)?.optString("mode")?.takeIf { it.isNotBlank() } }.distinct().joinToString(" + ")
   AdminCashierSale(o.optString("id"),o.optString("reportDate",o.optString("date")).take(10),o.optString("currency","USD"),o.optDouble("total"),methods,o.optString("status","PAID"))
  }
 }
}

private fun buildAdminCashierSalesPdf(cashier:AdminCashierOption,from:String,to:String,sales:List<AdminCashierSale>):ByteArray {
 val doc=PdfDocument()
 val output=ByteArrayOutputStream()
 val width=595
 val height=842
 val pageSize=18
 val pages=maxOf(1,(sales.size+pageSize-1)/pageSize)
 val totals=sales.groupBy { it.currency.ifBlank{"USD"} }.mapValues { entry -> entry.value.sumOf { it.total } }
 val ink=android.graphics.Color.rgb(24,39,62)
 val muted=android.graphics.Color.rgb(85,101,124)
 val line=android.graphics.Color.rgb(218,226,237)
 fun money(value:Double)=String.format(java.util.Locale.US,"%,.2f",value)
 try {
  for(pageIndex in 0 until pages) {
   val page=doc.startPage(PdfDocument.PageInfo.Builder(width,height,pageIndex+1).create())
   val canvas=page.canvas
   val paint=Paint(Paint.ANTI_ALIAS_FLAG)
   fun draw(value:String,x:Float,y:Float,size:Float,bold:Boolean=false,color:Int=ink) {
    paint.color=color;paint.textSize=size;paint.typeface=if(bold)android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD) else android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.NORMAL);paint.textAlign=Paint.Align.LEFT
    canvas.drawText(value,x,y,paint)
   }
   fun rule(y:Float){paint.color=line;paint.strokeWidth=1f;canvas.drawLine(34f,y,561f,y,paint)}
   var y=46f
   draw("WIMBROOKE INVESTMENTS",34f,y,17f,true);y+=25f
   draw("CASHIER SALES REPORT",34f,y,13f,true);y+=19f
   draw("Cashier: "+cashier.name+" ("+cashier.username+")",34f,y,10f,true);y+=15f
   draw("Branch: "+cashier.branch+"     Period: "+from+" to "+to,34f,y,9f,false,muted);y+=18f
   if(pageIndex==0) {
    rule(y);y+=17f
    draw("OVERALL SUMMARY",34f,y,10f,true);y+=16f
    draw("Sales count: "+sales.size,34f,y,9f,false)
    var x=180f
    listOf("USD","ZiG").forEach { c -> if(totals.containsKey(c)){draw(c+": "+money(totals[c]?:0.0),x,y,9f,true);x+=150f} }
    y+=20f
   } else { y+=8f }
   rule(y);y+=17f
   draw("DATE",34f,y,8f,true)
   draw("RECEIPT NO.",155f,y,8f,true)
   draw("PAYMENT METHOD",290f,y,8f,true)
   draw("TOTAL",490f,y,8f,true)
   y+=9f;rule(y);y+=16f
   val start=pageIndex*pageSize
   val end=minOf(sales.size,start+pageSize)
   if(start==end) draw("No sales found for this cashier and date range.",34f,y,10f,false,muted)
   for(index in start until end) {
    val sale=sales[index]
    val date=sale.date.take(10)
    val receipt=if(sale.id.length>20)sale.id.take(20) else sale.id
    val method=if(sale.paymentMethods.length>26)sale.paymentMethods.take(23)+"..." else sale.paymentMethods.ifBlank{"Not recorded"}
    draw(date,34f,y,8f)
    draw(receipt,155f,y,8f)
    draw(method,290f,y,8f)
    val totalText=(sale.currency.ifBlank{"USD"})+" "+money(sale.total)
    paint.textSize=8f;paint.typeface=android.graphics.Typeface.DEFAULT_BOLD
    val totalWidth=paint.measureText(totalText)
    draw(totalText,561f-totalWidth,y,8f,true)
    y+=18f
    draw("Status: "+sale.status,155f,y-3f,7f,false,muted)
    rule(y+4f);y+=12f
   }
   draw("Generated by Wimbrooke Native App",34f,817f,7f,false,muted)
   draw("Page "+(pageIndex+1)+" of "+pages,500f,817f,7f,false,muted)
   doc.finishPage(page)
  }
  doc.writeTo(output)
  return output.toByteArray()
 } finally { doc.close() }
}

@Composable
private fun NativeCashierSalesReportScreen(token:String,onBack:()->Unit) {
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var cashiers by remember { mutableStateOf(emptyList<AdminCashierOption>()) }
 var selectedCashierId by remember { mutableStateOf("") }
 var cashierMenu by remember { mutableStateOf(false) }
 var preset by remember { mutableStateOf("LAST_3") }
 var from by remember { mutableStateOf(java.time.LocalDate.now().minusDays(2).toString()) }
 var to by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
 var sales by remember { mutableStateOf(emptyList<AdminCashierSale>()) }
 var busy by remember { mutableStateOf(false) }
 var message by remember { mutableStateOf<String?>(null) }
 var pendingPdf by remember { mutableStateOf<ByteArray?>(null) }
 val pdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri:Uri? ->
  val bytes=pendingPdf;pendingPdf=null
  if(uri!=null&&bytes!=null) scope.launch {
   try { withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected file location.")};message="Cashier sales PDF saved." }
   catch(e:Exception){message=e.message?:"Cashier sales PDF could not be saved."}
  }
 }
 LaunchedEffect(token) {
  try { cashiers=loadAdminCashiers(token);if(selectedCashierId.isBlank())selectedCashierId=cashiers.firstOrNull()?.id.orEmpty();if(cashiers.isEmpty())message="No cashier accounts were found." }
  catch(e:Exception){message=e.message?:"Could not load cashier accounts."}
 }
 val selected=cashiers.firstOrNull{it.id==selectedCashierId}
 fun setPreset(value:String) {
  preset=value
  val today=java.time.LocalDate.now()
  if(value=="LAST_3"){from=today.minusDays(2).toString();to=today.toString()}
  if(value=="LAST_7"){from=today.minusDays(6).toString();to=today.toString()}
 }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().padding(horizontal=PageGutter)) {
  NativeBackButton("Administrator Dashboard",onBack)
  Text("CASHIER SALES REPORT",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=10.dp))
  Text("Choose one cashier and a date range. The PDF lists each receipt, payment method and total.",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(top=4.dp,bottom=12.dp))
  Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
   Text("CASHIER",color=TextPrimary,fontSize=11.sp,fontWeight=FontWeight.Bold)
   Box {
    OutlinedButton(onClick={cashierMenu=true},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)) { Text(selected?.let{it.name+" · "+it.branch}?:if(cashiers.isEmpty())"Loading cashiers…" else "Choose cashier",maxLines=1,overflow=TextOverflow.Ellipsis) }
    DropdownMenu(expanded=cashierMenu,onDismissRequest={cashierMenu=false},modifier=Modifier.heightIn(max=300.dp)) {
     cashiers.forEach { cashier -> DropdownMenuItem(text={Column{Text(cashier.name,fontWeight=FontWeight.SemiBold);Text(cashier.branch,color=TextSecondary,fontSize=10.sp)}},onClick={selectedCashierId=cashier.id;cashierMenu=false;sales=emptyList()}) }
    }
   }
   Text("DATE RANGE",color=TextPrimary,fontSize=11.sp,fontWeight=FontWeight.Bold)
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
    FilterChip(selected=preset=="LAST_3",onClick={setPreset("LAST_3")},label={Text("Last 3 days")})
    FilterChip(selected=preset=="LAST_7",onClick={setPreset("LAST_7")},label={Text("Last 7 days")})
    FilterChip(selected=preset=="CUSTOM",onClick={preset="CUSTOM"},label={Text("Custom")})
   }
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    OutlinedTextField(from,{from=it;preset="CUSTOM"},Modifier.weight(1f),singleLine=true,label={Text("From (YYYY-MM-DD)")})
    OutlinedTextField(to,{to=it;preset="CUSTOM"},Modifier.weight(1f),singleLine=true,label={Text("To (YYYY-MM-DD)")})
   }
   Button(onClick={
    val valid=runCatching{java.time.LocalDate.parse(from);java.time.LocalDate.parse(to);from<=to}.getOrDefault(false)
    if(!valid)message="Enter valid dates in YYYY-MM-DD format, with From not after To."
    else if(selected==null)message="Choose a cashier first."
    else scope.launch {
     busy=true;message=null
     try {
      val loaded=loadAdminCashierSales(token,selected.id,from,to)
      sales=loaded
      val bytes=buildAdminCashierSalesPdf(selected,from,to,loaded)
      pendingPdf=bytes
      val safeName=selected.username.replace(Regex("[^A-Za-z0-9_-]"),"_")
      pdfLauncher.launch("Cashier_Sales_"+safeName+"_"+from+"_to_"+to+".pdf")
      message="Report generated: "+loaded.size+" sales."
     } catch(e:Exception){message=e.message?:"Could not generate the cashier sales report."}
     finally{busy=false}
    }
   },enabled=!busy&&selected!=null,modifier=Modifier.fillMaxWidth()) { if(busy)CircularProgressIndicator(Modifier.size(18.dp),color=Color.White,strokeWidth=2.dp) else Text("GENERATE & DOWNLOAD PDF",fontWeight=FontWeight.Bold) }
   message?.let{Text(it,color=if(it.contains("could not",true)||it.contains("valid",true))Color(0xFFB42318)else Accent,fontSize=11.sp)}
   if(sales.isNotEmpty()) {
    Text("REPORT PREVIEW · "+sales.size+" SALES",color=TextPrimary,fontSize=12.sp,fontWeight=FontWeight.Bold)
    sales.forEach { sale ->
     Surface(color=LightCard,shape=RoundedCornerShape(12.dp),border=BorderStroke(1.dp,Color(0xFFE2E8F0)),modifier=Modifier.fillMaxWidth()) {
      Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
       Text(sale.id,color=TextPrimary,fontSize=12.sp,fontWeight=FontWeight.Bold)
       Text(sale.date.take(10)+" · "+sale.paymentMethods.ifBlank{"Payment not recorded"},color=TextSecondary,fontSize=10.sp)
       Text((sale.currency.ifBlank{"USD"})+" "+String.format(java.util.Locale.US,"%,.2f",sale.total),color=TextPrimary,fontSize=13.sp,fontWeight=FontWeight.Bold)
      }
     }
    }
   } else if(message?.contains("0 sales")==true) Text("No sales in this date range.",color=TextSecondary,fontSize=12.sp)
  }
 }
}

@Composable
private fun NativeSavedOfflineSalesScreen(user:StaffUser,onBack:()->Unit) {
 val context=LocalContext.current
 var pending by remember { mutableStateOf(readPendingCashierSale(context,user)) }
 var queue by remember { mutableStateOf(readOfflineCashierQueue(context,user)) }
 var rejected by remember { mutableStateOf(readOfflineCashierRejections(context,user)) }
 var notice by remember { mutableStateOf<String?>(null) }
 fun refreshSaved() { pending=readPendingCashierSale(context,user);queue=readOfflineCashierQueue(context,user);rejected=readOfflineCashierRejections(context,user) }
 LaunchedEffect(user.id,user.branch) { while(true) { refreshSaved();kotlinx.coroutines.delay(5000) } }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().padding(horizontal=PageGutter)) {
  NativeBackButton("Workspace",onBack)
  Text("SAVED OFFLINE SALES",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("These sales remain on this device until the server confirms them. Provisional records are not official receipts.",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(top=4.dp,bottom=12.dp))
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
   OutlinedButton(onClick={refreshSaved();notice="Saved sales refreshed."},modifier=Modifier.weight(1f)){Text("REFRESH")}
   Button(onClick={refreshSaved(); if(pending.isNullOrBlank()&&queue.isEmpty())notice="No saved sales are waiting to sync." else if(!hasValidatedNetwork(context))notice="No verified internet connection. Your saved sales are safe on this device." else {enqueueOfflineCashierSync(context,user);notice="Sync queued. The app will retry safely."}},modifier=Modifier.weight(1f)){Text("SYNC SAVED SALES")}
  }
  notice?.let{Text(it,color=Accent,fontSize=11.sp,modifier=Modifier.padding(vertical=8.dp))}
  Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=8.dp,bottom=16.dp)) {
   val rate=readCachedPosSnapshot(context,user.branch)?.exchangeRate?:1.0
   val payloads=(if(!pending.isNullOrBlank())listOf(pending!!)else emptyList())+queue
   if(payloads.isEmpty()&&rejected.isEmpty()) Surface(color=LightCard,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()){Text("No offline sales are currently saved on this device.",color=TextSecondary,fontSize=13.sp,modifier=Modifier.padding(16.dp))}
   payloads.forEach{payload->
    val receipt=runCatching{offlineReceiptFromPayload(payload,user,user.branch,rate)}.getOrNull()
    val requestId=runCatching{JSONObject(payload).optString("clientRequestId")}.getOrDefault("")
    val reason=rejected[requestId]
    Surface(color=LightCard,shape=RoundedCornerShape(14.dp),border=BorderStroke(1.dp,Color(0xFFE2E8F0)),modifier=Modifier.fillMaxWidth().padding(bottom=9.dp)){
     Column(Modifier.fillMaxWidth().padding(13.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
      Text(receipt?.id?:"Saved sale",color=TextPrimary,fontSize=14.sp,fontWeight=FontWeight.Bold)
      Text(receipt?.customer?:"Customer details unavailable",color=TextSecondary,fontSize=12.sp)
      Text((receipt?.date?:"Date unavailable")+" · "+(receipt?.branch?:user.branch),color=TextSecondary,fontSize=11.sp)
      Text("Payment: "+(receipt?.payments?.joinToString(" + "){it.mode+" "+String.format(java.util.Locale.US,"%.2f",it.amount)}?:"Pending details"),color=TextSecondary,fontSize=11.sp)
      Text("Total: "+(receipt?.currency?:"USD")+" "+String.format(java.util.Locale.US,"%.2f",receipt?.total?:0.0),color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=13.sp)
      Text(if(reason!=null)"NEEDS REVIEW · "+reason else "AWAITING SERVER CONFIRMATION",color=if(reason!=null)Color(0xFFB42318)else Color(0xFF80520E),fontSize=10.sp,fontWeight=FontWeight.Bold)
     }
    }
   }
   rejected.filterKeys{id->payloads.none{p->runCatching{JSONObject(p).optString("clientRequestId")==id}.getOrDefault(false)}}.forEach{(id,reason)->
    Surface(color=Color(0xFFFDE8E7),shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(bottom=8.dp)){Column(Modifier.padding(12.dp)){Text(id,color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=12.sp);Text(reason,color=Color(0xFFB42318),fontSize=11.sp)}}
   }
  }
 }
}

@Composable
private fun NativePosScreen(user:StaffUser,snapshot:PosSnapshot,token:String,showHeader:Boolean,onSaleAccepted:()->Unit,onWorkspace:()->Unit,onNotifications:()->Unit,onSignOut:()->Unit) {
 val scope= rememberCoroutineScope()
 val context=LocalContext.current
 var pendingSaleJson by remember { mutableStateOf(readPendingCashierSale(context,user)) }
 var offlineQueue by remember { mutableStateOf(readOfflineCashierQueue(context,user)) }
 var rejectedOfflineSales by remember { mutableStateOf(readOfflineCashierRejections(context,user)) }
 var offlineToast by remember { mutableStateOf<String?>(null) }
 var onlineAvailable by remember { mutableStateOf(hasValidatedNetwork(context)) }
 var selectedCategory by remember { mutableStateOf("ALL") }
 var displayedItemLimit by remember { mutableStateOf(4) }
 var showAllProducts by remember { mutableStateOf(false) }
 var query by remember { mutableStateOf("") }
 var cart by remember { mutableStateOf(listOf<Pair<CatalogueItem,Double>>()) }
 var cartExpanded by remember { mutableStateOf(false) }
 var checkout by remember { mutableStateOf(false) }
 var customerName by remember { mutableStateOf("") }
 var customerPhone by remember { mutableStateOf("") }
 var customerAddress by remember { mutableStateOf("") }
 var currency by remember { mutableStateOf("USD") }
 var primaryMode by remember { mutableStateOf("CASH") }
 var splitMode by remember { mutableStateOf("NONE") }
 var splitAmount by remember { mutableStateOf("0.00") }
 var submitting by remember { mutableStateOf(false) }
 var statusMessage by remember { mutableStateOf<String?>(null) }
 var requestId by remember { mutableStateOf(runCatching { JSONObject(pendingSaleJson ?: "{}").optString("clientRequestId") }.getOrNull()?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString()) }
 var acceptedReceipt by remember { mutableStateOf<NativeReceipt?>(null) }
 var receiptNumberEdit by remember { mutableStateOf("") }
 var autoPrintEnabled by remember(user.id) { mutableStateOf(readAutoPrintEnabled(context,user.id)) }
 var paperWidth by remember(snapshot.branch,snapshot.receiptSettings.paperWidth){mutableStateOf(if(snapshot.receiptSettings.paperWidth in listOf("58","80","110","A4"))snapshot.receiptSettings.paperWidth else "80")}
 var paperWidthBusy by remember{mutableStateOf(false)}
 var showCalibrationConfirm by remember{mutableStateOf(false)}
 var calibrationBusy by remember{mutableStateOf(false)}
 var pendingReceiptPdf by remember { mutableStateOf<ByteArray?>(null) }
 val receiptPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri:Uri? ->
  val bytes=pendingReceiptPdf;pendingReceiptPdf=null
  if(uri!=null&&bytes!=null) scope.launch { try { withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected file location.")};statusMessage="Receipt PDF saved." } catch(e:Exception){statusMessage=e.message?:"Receipt PDF could not be saved."} }
 }
 LaunchedEffect(acceptedReceipt?.id) {
  val current=acceptedReceipt ?: return@LaunchedEffect
  val savedReceiptNumber=readReceiptNumberOverride(context,user.id,current.id).ifBlank{current.id}
  receiptNumberEdit=savedReceiptNumber
  if(autoPrintEnabled) {
   if(NativePrinterSession.connectedName()==null) statusMessage="Auto-print is enabled, but no Bluetooth/USB printer is connected. Connect a printer to print this receipt."
   else try {
    val printReceipt=current.copy(id=savedReceiptNumber)
    printCashierReceiptToConnectedPrinter(context,printReceipt)
    statusMessage="Auto-print: receipt data sent to the connected thermal printer."
   } catch(e:Exception) { statusMessage=e.message ?: "Auto-print could not send this receipt." }
  }
 }
 LaunchedEffect(offlineToast) { if(offlineToast!=null) { kotlinx.coroutines.delay(3500);offlineToast=null } }
 LaunchedEffect(user.id,user.branch,token) {
  while(true) {
   onlineAvailable=hasValidatedNetwork(context)
   val savedQueue=readOfflineCashierQueue(context,user)
   if(savedQueue!=offlineQueue) offlineQueue=savedQueue
   val savedRejections=readOfflineCashierRejections(context,user)
   if(savedRejections!=rejectedOfflineSales) rejectedOfflineSales=savedRejections
   kotlinx.coroutines.delay(5000)
  }
 }
 val visible=snapshot.items.filter { (it.name.contains(query,true)||it.uom.contains(query,true)) && (selectedCategory=="ALL"||when(selectedCategory){"SERVICES"->it.type.trim().uppercase() in listOf("SERVICE","SERVICES");else->it.type.trim().equals(selectedCategory,true)}) }
 val rate=snapshot.exchangeRate
 val total=cart.sumOf { kotlin.math.round(it.first.price*it.second*100.0)/100.0 }
 val factor=if(currency=="ZiG") rate else 1.0
 val receiptTotal=cart.sumOf { kotlin.math.round((kotlin.math.round(it.first.price*it.second*100.0)/100.0)*factor*100.0)/100.0 }
 val split=splitAmount.toDoubleOrNull()?.takeIf{it>=0.0} ?: 0.0
 val primaryAmount=(receiptTotal-split).coerceAtLeast(0.0)
 val paymentModes=listOf("CASH","ECOCASH","BANK / SWIPE","DIRECT DEPOSIT","CREDIT")
 val splitModes=paymentModes.filter{it!="CREDIT"}
 fun catalogueType(item:CatalogueItem):String = when(item.type.trim().uppercase()) { "SERVICE","SERVICES" -> "SERVICES"; "STOCK" -> "STOCK"; else -> item.type.trim().uppercase().ifBlank { "OTHER" } }
 val catalogueCategories=listOf("ALL")+snapshot.items.map{catalogueType(it)}.distinct().sorted()
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding(),horizontalAlignment=Alignment.CenterHorizontally) {
  if(!offlineToast.isNullOrBlank()) Surface(color=Color(0xFF173D2B),shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().widthIn(max=ContentMaxWidth).padding(horizontal=PageGutter,vertical=5.dp)) { Text(offlineToast.orEmpty(),color=Color.White,fontSize=12.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(horizontal=13.dp,vertical=10.dp)) }
  if(!checkout && showHeader) {
   Row(Modifier.fillMaxWidth().widthIn(max=ContentMaxWidth).padding(horizontal=PageGutter, vertical=3.dp),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
    FilledTonalButton(onClick=onWorkspace,contentPadding=PaddingValues(horizontal=7.dp,vertical=3.dp),colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0xFFE5EEFF),contentColor=Accent)){Text("☰  Menu",fontSize=10.sp,fontWeight=FontWeight.SemiBold)}
    FilledTonalButton(onClick=onNotifications,contentPadding=PaddingValues(horizontal=7.dp,vertical=3.dp),colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0xFFE5EEFF),contentColor=Accent)){Text("♢",fontSize=12.sp,fontWeight=FontWeight.Bold)}
    OutlinedButton(onClick=onSignOut,contentPadding=PaddingValues(horizontal=7.dp,vertical=3.dp),shape=RoundedCornerShape(10.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=Accent)){Text("Sign out",fontSize=9.sp,fontWeight=FontWeight.SemiBold)}
   }
  }
  if(!checkout) {
  Column(Modifier.weight(1f).widthIn(max=ContentMaxWidth).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=PageGutter)) {
  Surface(color=if(onlineAvailable)Color(0xFF176B45) else Color(0xFF80520E),shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(top=8.dp)) {
   Text(if(onlineAvailable) "ONLINE MODE · SERVER CONNECTED" else "OFFLINE MODE · LOCAL DEVICE RECORDS",color=Color.White,fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(10.dp))
  }
  if(user.role=="admin") Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)){
   Column(Modifier.padding(12.dp)){
    Text("VIRTUAL PAYMENT BALANCES"+if(onlineAvailable)" · LIVE" else " · LAST SAVED",color=TextPrimary,fontSize=11.sp,fontWeight=FontWeight.Bold)
    val walletModes=listOf("CASH","ECOCASH","BANK / SWIPE","DIRECT DEPOSIT")
    Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     Column(Modifier.weight(1f)){
      Text("USD",color=Accent,fontWeight=FontWeight.Bold,fontSize=12.sp)
      walletModes.forEach{mode->Row(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(mode,color=TextSecondary,fontSize=9.sp);Text(String.format(java.util.Locale.US,"%,.2f",snapshot.usdWallets[mode]?:0.0),color=TextPrimary,fontSize=10.sp,fontWeight=FontWeight.SemiBold)}}
     }
     Column(Modifier.weight(1f)){
      Text("ZiG",color=Accent,fontWeight=FontWeight.Bold,fontSize=12.sp)
      walletModes.forEach{mode->Row(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(mode,color=TextSecondary,fontSize=9.sp);Text(String.format(java.util.Locale.US,"%,.2f",snapshot.zigWallets[mode]?:0.0),color=TextPrimary,fontSize=10.sp,fontWeight=FontWeight.SemiBold)}}
     }
    }
   }
  }
  // Saved offline sales are displayed on their own menu screen, not in the POS catalogue.
  Spacer(Modifier.height(14.dp))
  Surface(color=Color(0xFFEAF1FF),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
   Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=17.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
    Column(Modifier.weight(1f)) {
     Text("SALES CATALOGUE",color=Accent,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp)
     Text("Find the right item",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.Bold)
     Text(snapshot.items.size.toString()+" items available",color=TextSecondary,fontSize=12.sp)
    }
    Box(Modifier.size(46.dp).background(Color(0xFFD8E5FF),RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center) {
     Text("▦",color=TextPrimary,fontSize=25.sp,fontWeight=FontWeight.Bold)
    }
   }
  }
  Spacer(Modifier.height(12.dp))
   OutlinedTextField(query,{query=it;displayedItemLimit=4},Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(14.dp),label={Text("Search products and services")},colors=OutlinedTextFieldDefaults.colors(focusedTextColor=TextPrimary,unfocusedTextColor=TextPrimary,focusedLabelColor=Accent,unfocusedLabelColor=TextSecondary,focusedBorderColor=Accent,unfocusedBorderColor=Color(0xFF9AAAC0),cursorColor=Accent))
   Spacer(Modifier.height(10.dp))
   Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    catalogueCategories.forEach{category->FilterChip(selected=selectedCategory==category,onClick={selectedCategory=category;displayedItemLimit=4},label={Text(if(category=="ALL")"All items" else category,color=if(selectedCategory==category)Color.White else TextPrimary)},colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Accent,selectedLabelColor=Color.White,containerColor=Color(0xFFE5ECF6),labelColor=TextPrimary))}
   }
   Spacer(Modifier.height(10.dp))
   Row(Modifier.fillMaxWidth().padding(top=4.dp,bottom=3.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("AVAILABLE PRODUCTS",color=TextPrimary,fontSize=11.sp,fontWeight=FontWeight.Bold,letterSpacing=0.5.sp);Text(visible.size.toString()+" items",color=TextSecondary,fontSize=11.sp)}
   if(visible.isEmpty()) Text("No active items match this search or category.",color=TextSecondary,modifier=Modifier.padding(16.dp))
   val displayedItems=visible.take(displayedItemLimit)
   BoxWithConstraints(Modifier.fillMaxWidth()) {
    val columns=2 // Keep product cards in a consistent two-column grid on phones and tablets.
    displayedItems.chunked(columns).forEach { rowItems ->
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
      rowItems.forEach { item ->
       Surface(color=LightCard,shape=RoundedCornerShape(16.dp),modifier=Modifier.weight(1f).padding(vertical=5.dp).heightIn(min=112.dp),onClick={
        if(user.role=="worker") cart=if(cart.any{it.first.id==item.id}) cart.map{if(it.first.id==item.id) it.first to (it.second+1.0) else it} else cart+(item to 1.0)
       }) {
        Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
         Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
          Box(Modifier.size(36.dp).background(Color(0xFFE5EEFF),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center){Text(item.name.trim().take(1).uppercase().ifBlank{"W"},color=Accent,fontSize=15.sp,fontWeight=FontWeight.Bold)}
          Column(Modifier.weight(1f)) {
           Text(item.name,color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
           Text(item.type+" · "+item.uom,color=TextSecondary,fontSize=10.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
          }
         }
         if(item.type=="STOCK")Text("IN STOCK  ·  "+String.format(java.util.Locale.US,"%.0f",item.stock),color=Color(0xFF176B45),fontSize=9.sp,fontWeight=FontWeight.SemiBold)
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
          Text(String.format(java.util.Locale.US,"%.2f",item.price),color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=15.sp)
          Text(if(user.role=="worker")"ADD +" else "CATALOGUE",color=Accent,fontSize=9.sp,fontWeight=FontWeight.Bold)
         }
        }
       }
      }
      repeat(columns-rowItems.size){Spacer(Modifier.weight(1f))}
     }
    }
   }
   if(visible.size>4) OutlinedButton(onClick={showAllProducts=true},modifier=Modifier.fillMaxWidth().padding(top=10.dp),shape=RoundedCornerShape(12.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=Accent,containerColor=Color(0xFFEAF1FF))){Text("BROWSE ALL "+visible.size+" PRODUCTS  →",fontWeight=FontWeight.Bold,fontSize=12.sp)}
  }
  }
  Spacer(Modifier.height(18.dp))
  if(showCalibrationConfirm){
  AlertDialog(onDismissRequest={if(!calibrationBusy)showCalibrationConfirm=false},title={Text("Printer calibration test")},text={Text("Print one sample receipt on the connected printer using "+(if(paperWidth=="A4")"A4" else paperWidth+"mm")+" paper? This is a test only; no sale or financial record will be created.")},confirmButton={TextButton(enabled=!calibrationBusy&&NativePrinterSession.connectedName()!=null,onClick={
   showCalibrationConfirm=false
   val test=NativeReceipt("TEST-PRINT-001",java.time.Instant.now().toString(),"Printer Calibration Test",snapshot.branch,"USD",10.0,"TEST PRINT",user.fullName,listOf(NativeReceiptLine("WP Thermal Alignment Check","1","each",10.0,10.0)),listOf(NativeReceiptPayment("CASH",10.0)),subtotal=10.0)
   scope.launch{calibrationBusy=true;try{printCashierReceiptToConnectedPrinter(context,test);statusMessage="Calibration receipt data sent to the connected printer. Check paper alignment and width."}catch(e:Exception){statusMessage=e.message?:"Could not print the calibration receipt."}finally{calibrationBusy=false}}
  }){Text("PRINT TEST")}},dismissButton={TextButton(onClick={showCalibrationConfirm=false},enabled=!calibrationBusy){Text("CANCEL")}})
 }
 if(user.role=="worker" && checkout) {

  Column(Modifier.weight(1f).fillMaxWidth().widthIn(max=ContentMaxWidth).verticalScroll(rememberScrollState()).padding(horizontal=PageGutter)) {

  TextButton(onClick={if(!submitting)checkout=false},colors=ButtonDefaults.textButtonColors(contentColor=Accent)){Text("‹ BACK TO CATALOGUE")}
   Text("PAYMENT DETAILS",color=TextPrimary,fontSize=19.sp,fontWeight=FontWeight.Bold)
   Text("Total: "+currency+" "+String.format(java.util.Locale.US,"%.2f",receiptTotal),color=Accent,fontWeight=FontWeight.Bold)
   Text("1 USD = "+String.format(java.util.Locale.US,"%.2f",rate)+" ZiG · administrator rate",color=TextSecondary,fontSize=11.sp)
   Spacer(Modifier.height(10.dp))
   OutlinedTextField(customerName,{customerName=it.take(120)},Modifier.fillMaxWidth(),singleLine=true,label={Text("Customer name")})
   Spacer(Modifier.height(8.dp))
   OutlinedTextField(customerPhone,{customerPhone=it.take(40)},Modifier.fillMaxWidth(),singleLine=true,label={Text("Customer phone (optional)")})
   Spacer(Modifier.height(8.dp))
   OutlinedTextField(customerAddress,{customerAddress=it.take(500)},Modifier.fillMaxWidth(),label={Text("Customer address (optional)")},minLines=2)
   Spacer(Modifier.height(10.dp))
   Text("RECEIPT CURRENCY",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold)
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    listOf("USD","ZiG").forEach { c -> FilterChip(selected=currency==c,onClick={currency=c;splitAmount="0.00"},label={Text(c)}) }
   }
   Spacer(Modifier.height(10.dp))
   Text("PRIMARY PAYMENT MODE",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold)
   paymentModes.forEach { mode -> Row(verticalAlignment=Alignment.CenterVertically) {
    RadioButton(selected=primaryMode==mode,onClick={primaryMode=mode})
    Text(mode,color=TextPrimary,fontSize=13.sp)
   } }
   Spacer(Modifier.height(8.dp))
   Text("SPLIT MODE (OPTIONAL)",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold)
   Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
    FilterChip(selected=splitMode=="NONE",onClick={splitMode="NONE";splitAmount="0.00"},label={Text("None")})
    splitModes.forEach { mode -> FilterChip(selected=splitMode==mode,onClick={splitMode=mode},label={Text(mode,fontSize=10.sp)}) }
   }
   if(splitMode!="NONE") {
    OutlinedTextField(splitAmount,{splitAmount=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Split amount")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
   }
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=8.dp)) {
    Column(Modifier.padding(12.dp)) {
     Text("Primary amount: "+currency+" "+String.format(java.util.Locale.US,"%.2f",primaryAmount),color=TextPrimary,fontWeight=FontWeight.Bold)
     if(splitMode!="NONE") Text("Split amount: "+currency+" "+String.format(java.util.Locale.US,"%.2f",split),color=TextSecondary)
     Text("Total: "+currency+" "+String.format(java.util.Locale.US,"%.2f",receiptTotal),color=Accent,fontWeight=FontWeight.Bold)
    }
   }
   statusMessage?.let { Text(it,color=Color(0xFFB42318),fontSize=12.sp) }
   val balanced=splitMode=="NONE" || (split>0.0 && kotlin.math.abs(primaryAmount+split-receiptTotal)<0.005)
   Button(onClick={
    if(currency=="ZiG" && rate<=0.0) statusMessage="ZiG checkout is unavailable because the administrator exchange rate has not loaded. Refresh the branch data before continuing."
    else if(cart.isEmpty()) statusMessage="Add at least one item."
    else if(splitMode!="NONE" && (split<=0.0 || split>=receiptTotal)) statusMessage="Split amount must be greater than zero and less than the sale total."
    else if(!balanced) statusMessage="Payment split must equal the sale total."
    else if((primaryMode=="CREDIT" || splitMode=="CREDIT") && customerName.isBlank()) statusMessage="A customer name is required for credit sales."
    else {
     submitting=true;statusMessage="Submitting sale securely…"
     val legs=mutableListOf<Pair<String,Double>>()
     if(primaryAmount>0.0)legs.add(primaryMode to primaryAmount)
     if(splitMode!="NONE" && split>0.0)legs.add(splitMode to split)
     scope.launch {
      var retryPayload:String?=null
      try {
       if(!hasValidatedNetwork(context)) {
        val exactPayload=buildCashierSalePayload(cart,currency,customerName,customerPhone,customerAddress,legs,requestId)
        val itemMap=snapshot.items.associateBy{it.id}
        val payloadObject=JSONObject(exactPayload)
        val lines=payloadObject.optJSONArray("lines")?:org.json.JSONArray()
        for(i in 0 until lines.length()) {
         val line=lines.optJSONObject(i)?:continue
         val item=itemMap[line.optString("id")]?:throw IOException("An item is missing from the saved branch catalogue.")
         line.put("name",item.name).put("uom",item.uom).put("unitPrice",item.price).put("total",Math.round(item.price*line.optDouble("qty")*100.0)/100.0)
        }
        val queuedPayments=payloadObject.optJSONArray("payments")?:org.json.JSONArray()
        val hasElectronicPayment=(0 until queuedPayments.length()).any{index->queuedPayments.optJSONObject(index)?.optString("mode","")?.uppercase() !in listOf("CASH","CREDIT")}
        if(hasElectronicPayment)payloadObject.put("offlinePendingVerification",true)
        if(currency=="ZiG")payloadObject.put("offlineExchangeRate",rate)
        payloadObject.put("localCreatedAt",java.time.OffsetDateTime.now().toString())
        val saved=payloadObject.toString()
        offlineQueue=offlineQueue+saved
        writeOfflineCashierQueue(context,user,offlineQueue)
        enqueueOfflineCashierSync(context,user)
        acceptedReceipt=offlineReceiptFromPayload(saved,user,snapshot.branch,rate)
        offlineToast="Sale saved offline. It will sync when internet returns."
        statusMessage="Sale saved locally as provisional. It is not an official server receipt."
        cart=emptyList();requestId=java.util.UUID.randomUUID().toString();checkout=false
       } else {
        // Every checkout gets its own request ID. A previous pending request must never block a new sale.
        val exactPayload=buildCashierSalePayload(cart,currency,customerName,customerPhone,customerAddress,legs,requestId)
        retryPayload=exactPayload
        savePendingCashierSale(context,user,exactPayload);pendingSaleJson=exactPayload
        acceptedReceipt=submitNativeCashierSale(token,exactPayload,requestId)
        clearPendingCashierSale(context,user);pendingSaleJson=null
        statusMessage="Sale accepted by production. Receipt "+(acceptedReceipt?.id ?: "")+" is confirmed."
        cart=emptyList();requestId=java.util.UUID.randomUUID().toString();checkout=false;onSaleAccepted()
       }
      } catch(e:Exception) {
       val failedPayload=retryPayload
       if(!failedPayload.isNullOrBlank()) {
        // Preserve the exact request and ID for idempotent background retry, then allow the next sale.
        val savedId=try{JSONObject(failedPayload).optString("clientRequestId")}catch(_:Exception){""}
        val latest=readOfflineCashierQueue(context,user)
        if(savedId.isNotBlank() && latest.none { runCatching { JSONObject(it).optString("clientRequestId")==savedId }.getOrDefault(false) }) {
         writeOfflineCashierQueue(context,user,latest+failedPayload)
        }
        clearPendingCashierSale(context,user);pendingSaleJson=null
        offlineQueue=readOfflineCashierQueue(context,user)
        acceptedReceipt=runCatching{offlineReceiptFromPayload(failedPayload,user,snapshot.branch,rate)}.getOrNull()
        enqueueOfflineCashierSync(context,user)
        offlineToast="Sale saved offline. A provisional receipt is ready; confirmation will sync automatically."
        statusMessage="Provisional receipt ready. Sale is safely queued and will be confirmed when the connection recovers."
        cart=emptyList();requestId=java.util.UUID.randomUUID().toString();checkout=false
       } else {
        statusMessage=e.message ?: "Sale was not confirmed. Retry safely when connected."
       }
      }
      finally { submitting=false }
     }
    }
   },enabled=!submitting && (currency!="ZiG" || rate>0.0),modifier=Modifier.fillMaxWidth().height(50.dp)) {
    Text(if(submitting)"PLEASE WAIT…" else "COMPLETE SALE",fontWeight=FontWeight.Bold)
   }
   }

  } else if(user.role=="worker" && acceptedReceipt==null) {

   Surface(color=Color(0xFFEAF1FF),shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp,bottom=8.dp)) {
    Column(Modifier.padding(10.dp)) {
     Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
      Column(Modifier.weight(1f)) {
       Text("CART · ${cart.size} item type(s)",color=TextPrimary,fontSize=12.sp,fontWeight=FontWeight.Bold)
       Text("Subtotal  "+String.format(java.util.Locale.US,"%.2f",total),color=Accent,fontSize=13.sp,fontWeight=FontWeight.Bold)
      }
      TextButton(onClick={cartExpanded=!cartExpanded},colors=ButtonDefaults.textButtonColors(contentColor=Accent),contentPadding=PaddingValues(horizontal=8.dp,vertical=4.dp)) { Text(if(cartExpanded)"HIDE ITEMS" else "VIEW ITEMS") }
     }
     if(cartExpanded) {
      if(cart.isEmpty()) Text("No items added yet.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(vertical=6.dp))
      cart.forEachIndexed { index,line ->
       Row(Modifier.fillMaxWidth().padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
         Text(line.first.name,color=TextPrimary,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
         Text(String.format(java.util.Locale.US,"%.2f × %.2f",line.second,line.first.price),color=TextSecondary,fontSize=10.sp)
        }
        TextButton(onClick={cart=cart.toMutableList().also{it.removeAt(index)}},colors=ButtonDefaults.textButtonColors(contentColor=Accent),contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text("REMOVE",fontSize=10.sp)}
       }
      }
     }
     Row(Modifier.fillMaxWidth().padding(top=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
      OutlinedButton(onClick={cart=emptyList();cartExpanded=false},enabled=cart.isNotEmpty(),modifier=Modifier.weight(1f),colors=ButtonDefaults.outlinedButtonColors(contentColor=Accent),contentPadding=PaddingValues(horizontal=8.dp,vertical=6.dp)){Text("CLEAR CART",fontSize=11.sp)}
      Button(onClick={checkout=true;statusMessage=null;requestId=java.util.UUID.randomUUID().toString()},enabled=cart.isNotEmpty()&&pendingSaleJson==null,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=8.dp,vertical=6.dp)){Text(if(pendingSaleJson==null)"CHECKOUT" else "PENDING SALE",fontSize=11.sp)}
     }
    }
   }
  }
  acceptedReceipt?.let { r ->
   val previewReceiptSettings=remember(r.branch){readCachedReceiptSettings(context,r.branch)}
   androidx.compose.ui.window.Dialog(onDismissRequest={acceptedReceipt=null},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
    Surface(color=LightCard,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxSize().padding(8.dp)) {
     Column(Modifier.fillMaxSize().padding(12.dp)) {
      Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
       Text("PROFESSIONAL RECEIPT PREVIEW",color=Accent,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.weight(1f))
       TextButton(onClick={acceptedReceipt=null},colors=ButtonDefaults.textButtonColors(contentColor=Accent)){Text("CLOSE ✕",fontWeight=FontWeight.Bold)}
      }
      Divider(color=Color(0xFFD7E0EC))
      Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=8.dp,bottom=12.dp)) {
       Image(painterResource(zw.co.wimbrooke.nativeapp.R.drawable.wimbrooke_logo),contentDescription="Wimbrooke receipt logo",modifier=Modifier.fillMaxWidth().height(68.dp),contentScale=ContentScale.Fit)
       Spacer(Modifier.height(9.dp))
       Text(previewReceiptSettings.name.ifBlank{"WIMBROOKE INVESTMENTS (PVT) LTD"},color=TextPrimary,fontSize=17.sp,fontWeight=FontWeight.Bold)
       if(previewReceiptSettings.address.isNotBlank())Text(previewReceiptSettings.address,color=TextSecondary,fontSize=10.sp)
       val receiptContacts=listOf(previewReceiptSettings.phone,previewReceiptSettings.cell).filter{it.isNotBlank()}.distinct().joinToString(" / ")
       if(receiptContacts.isNotBlank())Text(receiptContacts,color=TextSecondary,fontSize=10.sp)
       if(previewReceiptSettings.tin.isNotBlank())Text("TIN: "+previewReceiptSettings.tin,color=TextSecondary,fontSize=10.sp)
       Text("PAPER: "+(if(previewReceiptSettings.paperWidth=="A4")"A4" else previewReceiptSettings.paperWidth+"mm"),color=TextSecondary,fontSize=9.sp)
       OutlinedTextField(value=receiptNumberEdit,onValueChange={value->val cleaned=value.take(64);receiptNumberEdit=cleaned;saveReceiptNumberOverride(context,user.id,r.id,cleaned)},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Receipt number (cashier editable)")},colors=OutlinedTextFieldDefaults.colors(focusedTextColor=TextPrimary,unfocusedTextColor=TextPrimary,focusedLabelColor=Accent,unfocusedLabelColor=TextSecondary,focusedBorderColor=Accent,unfocusedBorderColor=Color(0xFF9AAAC0),cursorColor=Accent))
       Text("This changes the printed receipt number only. The original server transaction ID and sale record remain unchanged.",color=TextSecondary,fontSize=9.sp)
       if(r.date.isNotBlank()) Text("DATE: "+r.date,color=TextSecondary,fontSize=10.sp)
       if(r.branch.isNotBlank()) Text("BRANCH: "+r.branch,color=TextSecondary,fontSize=10.sp)
       if(r.cashier.isNotBlank()) Text("CASHIER: "+r.cashier,color=TextSecondary,fontSize=10.sp)
       Text("CLIENT: "+r.customer,color=TextPrimary,fontSize=11.sp)
       if(r.customerPhone.isNotBlank())Text("PHONE: "+r.customerPhone,color=TextSecondary,fontSize=10.sp)
       if(r.customerAddress.isNotBlank())Text("ADDRESS: "+r.customerAddress,color=TextSecondary,fontSize=10.sp)
       Divider(color=Color(0xFFD7E0EC),modifier=Modifier.padding(vertical=7.dp))
       r.lines.forEach { line ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
         Column(Modifier.weight(1f)) {
          Text(line.name,color=TextPrimary,fontSize=11.sp)
          Text(line.quantity+" "+line.unit+" × "+String.format(java.util.Locale.US,"%.2f",line.unitPrice),color=TextSecondary,fontSize=10.sp)
         }
         Text(String.format(java.util.Locale.US,"%.2f",line.total),color=TextPrimary,fontSize=11.sp)
        }
       }
       Divider(color=Color(0xFFD7E0EC),modifier=Modifier.padding(vertical=7.dp))
       Text("SUBTOTAL  "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.subtotal),color=TextSecondary,fontSize=11.sp)
       r.payments.forEach { payment -> Text(payment.mode+" · "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",payment.amount),color=TextSecondary,fontSize=10.sp) }
       Text("TOTAL  "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.total),color=TextPrimary,fontSize=17.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=8.dp))
       Text("Status: "+r.status,color=Accent,fontSize=10.sp)
       Text(previewReceiptSettings.footer.ifBlank{"Thank you for your business."},color=TextSecondary,fontSize=10.sp,modifier=Modifier.padding(top=6.dp))
       Text("Receipt printing and PDF export",color=TextSecondary,fontSize=10.sp,modifier=Modifier.padding(top=4.dp))
       val outputReceipt=r.copy(id=receiptNumberEdit.trim().ifBlank{r.id})
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={try{pendingReceiptPdf=createCashierReceiptPdf(context,outputReceipt);receiptPdfLauncher.launch("Wimbrooke-Receipt-"+outputReceipt.id+".pdf")}catch(e:Exception){statusMessage=e.message?:"Receipt PDF could not be prepared."}},modifier=Modifier.weight(1f),colors=ButtonDefaults.outlinedButtonColors(contentColor=Accent),contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)){Text("SAVE PDF",fontSize=10.sp)}
        Button(onClick={scope.launch{try{printCashierReceiptToConnectedPrinter(context,outputReceipt);statusMessage="Receipt data sent to connected thermal printer."}catch(e:Exception){statusMessage=e.message?:"Thermal printer could not receive the receipt."}}},modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)){Text("THERMAL PRINT",fontSize=10.sp)}
        OutlinedButton(onClick={try{printCashierReceipt(context,outputReceipt);statusMessage="Receipt sent to Android print service."}catch(e:Exception){statusMessage=e.message?:"Could not open Android printing."}},modifier=Modifier.weight(1f),colors=ButtonDefaults.outlinedButtonColors(contentColor=Accent),contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)){Text("ANDROID PRINT",fontSize=10.sp)}
       }
       statusMessage?.let{Text(it,color=Accent,fontSize=10.sp,modifier=Modifier.padding(top=8.dp))}
      }
     }
    }
   }
  }
 if(showAllProducts) Dialog(onDismissRequest={showAllProducts=false},properties=DialogProperties(usePlatformDefaultWidth=false)) {
  Surface(modifier=Modifier.fillMaxSize().padding(10.dp),color=LightPage,shape=RoundedCornerShape(18.dp)) {
   Column(Modifier.fillMaxSize().padding(14.dp)) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
     Column(Modifier.weight(1f)) {
      Text("ALL PRODUCTS & SERVICES",color=TextPrimary,fontSize=17.sp,fontWeight=FontWeight.Bold)
      Text("Search or choose a category to narrow the products shown.",color=TextSecondary,fontSize=11.sp)
     }
     TextButton(onClick={showAllProducts=false}) { Text("CLOSE",color=Accent,fontWeight=FontWeight.Bold) }
    }
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(12.dp),label={Text("Search products and services")},colors=OutlinedTextFieldDefaults.colors(focusedTextColor=TextPrimary,unfocusedTextColor=TextPrimary,focusedLabelColor=Accent,unfocusedLabelColor=TextSecondary,focusedBorderColor=Accent,unfocusedBorderColor=Color(0xFF9AAAC0),cursorColor=Accent))
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
     catalogueCategories.forEach { category -> FilterChip(selected=selectedCategory==category,onClick={selectedCategory=category},label={Text(if(category=="ALL")"All items" else category)},colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Accent,selectedLabelColor=Color.White,containerColor=Color(0xFFE5ECF6),labelColor=TextPrimary)) }
    }
    Text(visible.size.toString()+" matching items",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(vertical=8.dp))
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
     if(visible.isEmpty()) Text("No active items match this search or category.",color=TextSecondary,modifier=Modifier.padding(16.dp))
     visible.forEach { item ->
      Surface(color=LightCard,shape=RoundedCornerShape(13.dp),border=BorderStroke(1.dp,Color(0xFFE2E8F0)),modifier=Modifier.fillMaxWidth(),onClick={
       if(user.role=="worker") cart=if(cart.any{it.first.id==item.id}) cart.map{if(it.first.id==item.id) it.first to (it.second+1.0) else it} else cart+(item to 1.0)
      }) {
       Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(38.dp).background(Color(0xFFE5EEFF),RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center){Text(item.name.trim().take(1).uppercase().ifBlank{"W"},color=Accent,fontSize=15.sp,fontWeight=FontWeight.Bold)}
        Column(Modifier.weight(1f)) {
         Text(item.name,color=TextPrimary,fontSize=13.sp,fontWeight=FontWeight.Bold)
         Text(item.type+" · "+item.uom+(if(item.type=="STOCK")" · Stock "+String.format(java.util.Locale.US,"%.0f",item.stock) else ""),color=TextSecondary,fontSize=10.sp)
        }
        Column(horizontalAlignment=Alignment.End) {
         Text(String.format(java.util.Locale.US,"%.2f",item.price),color=TextPrimary,fontSize=13.sp,fontWeight=FontWeight.Bold)
         Text(if(user.role=="worker")"ADD +" else "VIEW",color=Accent,fontSize=9.sp,fontWeight=FontWeight.Bold)
        }
       }
      }
     }
    }
   }
  }
 }

 }
}
@Composable
private fun BranchSelectionScreen(branches:List<String>,error:String?,busy:Boolean,onSelect:(String)->Unit,onSignOut:()->Unit) {
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(22.dp),verticalArrangement=Arrangement.Center) {
  Text("Wimbrooke Investments",color=TextPrimary,fontSize=22.sp,fontWeight=FontWeight.Bold)
  Spacer(Modifier.height(8.dp))
  Text("Administrator · Select Branch",color=TextSecondary,fontSize=14.sp)
  Spacer(Modifier.height(22.dp))
  branches.forEach { branch ->
   Button(onClick={onSelect(branch)},enabled=!busy,modifier=Modifier.fillMaxWidth().padding(vertical=5.dp),shape=RoundedCornerShape(12.dp)) {
    Text(branch,modifier=Modifier.padding(8.dp))
   }
  }
  if(branches.isEmpty()) Text("No active branches were returned by production.",color=Color(0xFFB42318))
  if(error!=null) Text(error,color=Color(0xFFB42318),modifier=Modifier.padding(top=12.dp))
  if(busy) CircularProgressIndicator(color=Accent,modifier=Modifier.padding(top=14.dp))
  Spacer(Modifier.height(16.dp))
  OutlinedButton(onClick=onSignOut,shape=RoundedCornerShape(12.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=Accent)){Text("Sign out",fontSize=12.sp,fontWeight=FontWeight.SemiBold)}
 }
}

@Composable
private fun SignInScreen(identifier:String,onIdentifier:(String)->Unit,password:String,onPassword:(String)->Unit,message:String,busy:Boolean,onSignIn:()->Unit) {
 var showPassword by remember { mutableStateOf(false) }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
  Column(Modifier.fillMaxWidth().widthIn(max=460.dp).background(LightCard,RoundedCornerShape(22.dp)).padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
   Box(Modifier.size(88.dp).background(Color.White,RoundedCornerShape(50)).padding(5.dp),contentAlignment=Alignment.Center) {
    Image(painterResource(zw.co.wimbrooke.nativeapp.R.drawable.wimbrooke_logo),contentDescription="Wimbrooke Investments logo",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
   }
   Spacer(Modifier.height(20.dp))
   Text("Wimbrooke Investments",color=TextPrimary,fontSize=23.sp,fontWeight=FontWeight.Bold)
   Spacer(Modifier.height(5.dp))
   Text("PRIVATE LIMITED · POS & ERP",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.SemiBold)
   Spacer(Modifier.height(24.dp))
   Text(message,color=TextSecondary,fontSize=13.sp)
   Spacer(Modifier.height(20.dp))
   OutlinedTextField(identifier,onIdentifier,Modifier.fillMaxWidth(),singleLine=true,label={Text("Username or email")},colors=OutlinedTextFieldDefaults.colors(focusedTextColor=TextPrimary,unfocusedTextColor=TextPrimary,focusedLabelColor=Accent,unfocusedLabelColor=Color(0xFF52627A),focusedBorderColor=Accent,unfocusedBorderColor=Color(0xFF8292A8),cursorColor=Accent))
   Spacer(Modifier.height(12.dp))
   OutlinedTextField(password,onPassword,Modifier.fillMaxWidth(),singleLine=true,label={Text("Password")},visualTransformation=if(showPassword) VisualTransformation.None else PasswordVisualTransformation(),trailingIcon={ IconButton(onClick={showPassword=!showPassword},enabled=!busy){ Text(if(showPassword) "👁" else "◉",fontSize=18.sp,color=Accent) } },keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),colors=OutlinedTextFieldDefaults.colors(focusedTextColor=TextPrimary,unfocusedTextColor=TextPrimary,focusedLabelColor=Accent,unfocusedLabelColor=Color(0xFF52627A),focusedBorderColor=Accent,unfocusedBorderColor=Color(0xFF8292A8),cursorColor=Accent))
   Spacer(Modifier.height(20.dp))
   Button(onClick=onSignIn,enabled=!busy,modifier=Modifier.fillMaxWidth().height(52.dp),shape=RoundedCornerShape(12.dp)) {
    if(busy) CircularProgressIndicator(Modifier.size(20.dp),color=Color.White,strokeWidth=2.dp) else Text("SIGN IN",fontWeight=FontWeight.Bold,letterSpacing=1.sp)
   }
   Spacer(Modifier.height(22.dp))
   Text("Secure staff access",color=TextSecondary,fontSize=11.sp)
  }
 }
}

private data class CashierSaleRow(val id:String,val date:String,val customer:String,val branch:String,val total:Double,val currency:String,val status:String,val paymentSummary:String,val lineSummary:String,val lines:List<NativeReceiptLine> = emptyList(),val voidedAt:String="",val voidReason:String="")
private data class NativeReceiptLine(val name:String,val quantity:String,val unit:String,val unitPrice:Double,val total:Double)
private data class NativeReceiptPayment(val mode:String,val amount:Double)
private data class NativeReceipt(val id:String,val date:String,val customer:String,val branch:String,val currency:String,val total:Double,val status:String,val cashier:String,val lines:List<NativeReceiptLine>,val payments:List<NativeReceiptPayment>,val customerPhone:String="",val customerAddress:String="",val subtotal:Double=0.0,val exchangeRate:Double=1.0,val amountPaid:Double=payments.filter{it.mode.uppercase()!="CREDIT"}.sumOf{it.amount},val creditPrincipal:Double=payments.filter{it.mode.uppercase()=="CREDIT"}.sumOf{it.amount},val creditPaid:Double=0.0,val balanceDue:Double=(creditPrincipal-creditPaid).coerceAtLeast(0.0))


private fun buildCashierSalePayload(cart:List<Pair<CatalogueItem,Double>>,currency:String,customerName:String,customerPhone:String,customerAddress:String,payments:List<Pair<String,Double>>,requestId:String):String {
 if(cart.isEmpty()) throw IOException("Add sale items before checkout.")
 if(payments.isEmpty() || payments.size>2) throw IOException("Select one or two payment methods.")
 val lines=org.json.JSONArray()
 cart.forEach { (item,qty) -> lines.put(JSONObject().put("id",item.id).put("name",item.name).put("uom",item.uom).put("unitPrice",item.price).put("qty",qty)) }
 val legs=org.json.JSONArray()
 payments.forEach { (mode,amount) -> legs.put(JSONObject().put("mode",mode).put("amount",Math.round(amount*100.0)/100.0)) }
 return JSONObject().put("lines",lines).put("payments",legs).put("customerName",customerName.trim()).put("customerPhone",customerPhone.trim()).put("customerAddress",customerAddress.trim()).put("currency",currency).put("docType","CASH RECEIPT").put("clientRequestId",requestId).toString()
}
private fun offlineCashierQueuePrefs(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_offline_cashier_queue",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun offlineCashierQueueKey(user:StaffUser)="queue:"+user.id+":"+user.branch
private fun readOfflineCashierQueue(context:android.content.Context,user:StaffUser):List<String> = try {
 val a=org.json.JSONArray(offlineCashierQueuePrefs(context).getString(offlineCashierQueueKey(user),"[]")?:"[]")
 (0 until a.length()).mapNotNull{a.optString(it).takeIf{v->v.isNotBlank()}}
} catch(_:Exception){emptyList()}
private fun writeOfflineCashierQueue(context:android.content.Context,user:StaffUser,rows:List<String>) {
 offlineCashierQueuePrefs(context).edit().putString(offlineCashierQueueKey(user),org.json.JSONArray(rows).toString()).apply()
}
private fun offlineCashierRejectedKey(user:StaffUser)="rejected:"+user.id+":"+user.branch
private fun readOfflineCashierRejections(context:android.content.Context,user:StaffUser):Map<String,String> = try {
 val raw=offlineCashierQueuePrefs(context).getString(offlineCashierRejectedKey(user),"{}")?:"{}"
 val obj=JSONObject(raw);buildMap { val keys=obj.keys();while(keys.hasNext()){val key=keys.next();put(key,obj.optString(key))} }
} catch(_:Exception){emptyMap()}
private fun saveOfflineCashierRejection(context:android.content.Context,user:StaffUser,requestId:String,reason:String) {
 val prefs=offlineCashierQueuePrefs(context);val obj=try{JSONObject(prefs.getString(offlineCashierRejectedKey(user),"{}")?:"{}")}catch(_:Exception){JSONObject()}
 obj.put(requestId,reason.take(300));prefs.edit().putString(offlineCashierRejectedKey(user),obj.toString()).apply()
}
private fun clearOfflineCashierRejection(context:android.content.Context,user:StaffUser,requestId:String) {
 val prefs=offlineCashierQueuePrefs(context);val obj=try{JSONObject(prefs.getString(offlineCashierRejectedKey(user),"{}")?:"{}")}catch(_:Exception){JSONObject()}
 obj.remove(requestId);prefs.edit().putString(offlineCashierRejectedKey(user),obj.toString()).apply()
}
private fun isRecoverableCashierPosConflict(error:Exception):Boolean =
 error is ApiHttpException && error.statusCode==409 &&
  (error.message?: "").contains("POS data changed while this sale was being processed",ignoreCase=true)
private fun enqueueOfflineCashierSync(context:android.content.Context,user:StaffUser) {
 if(user.role!="worker" || user.id.isBlank() || user.branch.isBlank()) return
 val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
 val work=OneTimeWorkRequestBuilder<OfflineCashierSyncWorker>()
  .setInputData(androidx.work.workDataOf("userId" to user.id,"branch" to user.branch))
  .setConstraints(constraints)
  .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS)
  .build()
 val uniqueName="wimbrooke-offline-sales-"+user.id+"-"+user.branch
 WorkManager.getInstance(context).enqueueUniqueWork(uniqueName,ExistingWorkPolicy.APPEND_OR_REPLACE,work)
}
private fun offlineReceiptFromPayload(payload:String,user:StaffUser,branch:String,exchangeRate:Double):NativeReceipt {
 val o=JSONObject(payload);val lines=o.optJSONArray("lines")?:org.json.JSONArray()
 val currency=o.optString("currency","USD");val savedRate=o.optDouble("offlineExchangeRate",exchangeRate).takeIf{it.isFinite()&&it>0.0}?:exchangeRate;val factor=if(currency=="ZiG")savedRate else 1.0
 val receiptLines=(0 until lines.length()).mapNotNull{i->lines.optJSONObject(i)?.let{line->
  val qty=line.optDouble("qty",1.0);val unitPrice=line.optDouble("unitPrice")*factor
  NativeReceiptLine(line.optString("name","Item"),qty.toString(),line.optString("uom","each"),unitPrice,Math.round(unitPrice*qty*100.0)/100.0)
 }}
 val legs=o.optJSONArray("payments")?:org.json.JSONArray()
 val payments=(0 until legs.length()).mapNotNull{i->legs.optJSONObject(i)?.let{NativeReceiptPayment(it.optString("mode"),it.optDouble("amount"))}}
 val total=payments.sumOf{it.amount}
 val pendingElectronic=o.optBoolean("offlinePendingVerification")||payments.any{it.mode.uppercase() !in listOf("CASH","CREDIT")}
 val provisionalStatus=if(pendingElectronic)"PROVISIONAL — PAYMENT VERIFICATION PENDING · NOT SERVER VERIFIED" else "PROVISIONAL — NOT SERVER VERIFIED"
 val creditPrincipal=payments.filter{it.mode.uppercase()=="CREDIT"}.sumOf{it.amount}
 val amountPaid=payments.filter{it.mode.uppercase()!="CREDIT"&&(!pendingElectronic||it.mode.uppercase()=="CASH")}.sumOf{it.amount}
 return NativeReceipt("LOCAL-"+o.optString("clientRequestId").take(8),o.optString("localCreatedAt").ifBlank{java.time.OffsetDateTime.now().toString()},o.optString("customerName").ifBlank{"Walk-in Customer"},branch,currency,total,provisionalStatus,user.fullName.ifBlank{user.username},receiptLines,payments,o.optString("customerPhone"),o.optString("customerAddress"),receiptLines.sumOf{it.total},savedRate,amountPaid,creditPrincipal,0.0,creditPrincipal)
}

private fun offlineCashierRows(context:android.content.Context,user:StaffUser):List<CashierSaleRow> {
 val rate=readCachedPosSnapshot(context,user.branch)?.exchangeRate ?: 1.0
 return readOfflineCashierQueue(context,user).mapNotNull { payload ->
  try {
   val receipt=offlineReceiptFromPayload(payload,user,user.branch,rate)
   val verificationPending=receipt.status.contains("PAYMENT VERIFICATION PENDING",true)||receipt.status.contains("PENDING PAYMENT VERIFICATION",true)
   CashierSaleRow(receipt.id,receipt.date,receipt.customer,receipt.branch,receipt.total,receipt.currency,receipt.status,
    receipt.payments.joinToString(" + ") { payment ->
     payment.mode+" "+String.format(java.util.Locale.US,"%.2f",payment.amount)+
      if(verificationPending&&payment.mode.uppercase() !in listOf("CASH","CREDIT")) " · VERIFY PENDING" else ""
    },
    receipt.lines.joinToString(", ") { it.name+" × "+it.quantity },receipt.lines)
  } catch(_:Exception){null}
 }
}

private fun pendingCashierSalePrefs(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_pending_cashier_sales",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun pendingCashierSaleKey(user:StaffUser)="pending:"+user.id+":"+user.branch
private fun readPendingCashierSale(context:android.content.Context,user:StaffUser):String?=pendingCashierSalePrefs(context).getString(pendingCashierSaleKey(user),null)
private fun savePendingCashierSale(context:android.content.Context,user:StaffUser,payload:String){pendingCashierSalePrefs(context).edit().putString(pendingCashierSaleKey(user),payload).apply()}
private fun clearPendingCashierSale(context:android.content.Context,user:StaffUser){pendingCashierSalePrefs(context).edit().remove(pendingCashierSaleKey(user)).apply()}

private suspend fun submitNativeCashierSale(token:String,requestPayload:String,requestId:String):NativeReceipt = withContext(Dispatchers.IO) {
 val payload=JSONObject(requestPayload)
 val currency=payload.optString("currency","USD")
 val customerName=payload.optString("customerName")
 val customerPhone=payload.optString("customerPhone")
 val customerAddress=payload.optString("customerAddress")
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/cashier/sales").header("Authorization","Bearer "+token).header("Idempotency-Key",requestId).post(requestPayload.toRequestBody(jsonType)).build()
 request(req) { raw ->
  val root=JSONObject(raw)
  val sale=root.optJSONObject("sale") ?: throw IOException("The server did not return a confirmed sale receipt.")
  val linesJson=sale.optJSONArray("lines") ?: org.json.JSONArray()
  val receiptLines=(0 until linesJson.length()).mapNotNull { i ->
   val item=linesJson.optJSONObject(i) ?: return@mapNotNull null
   NativeReceiptLine(item.optString("name",item.optString("itemName","Item")),item.optString("qty",item.optString("quantity","1")),item.optString("uom",item.optString("unit","each")),item.optDouble("unitPrice"),item.optDouble("total",item.optDouble("lineTotal")))
  }
  val payJson=sale.optJSONArray("payments") ?: org.json.JSONArray()
  val receiptPayments=(0 until payJson.length()).mapNotNull { i -> payJson.optJSONObject(i)?.let { NativeReceiptPayment(it.optString("mode"),it.optDouble("amount")) } }
  val creditPrincipal=receiptPayments.filter{it.mode.uppercase()=="CREDIT"}.sumOf{it.amount}
  val history=sale.optJSONArray("paymentHistory")?:org.json.JSONArray()
  val creditPaid=(0 until history.length()).sumOf{history.optJSONObject(it)?.optDouble("amount")?:0.0}
  val saleStatusForVerification=sale.optString("status");val paymentVerificationPending=sale.optBoolean("paymentVerificationPending")||saleStatusForVerification.contains("PENDING PAYMENT VERIFICATION",true)||saleStatusForVerification.contains("PAYMENT VERIFICATION PENDING",true)
  val amountPaid=receiptPayments.filter{mode->val normalized=mode.mode.uppercase();if(paymentVerificationPending)normalized=="CASH" else normalized!="CREDIT"}.sumOf{it.amount}+creditPaid
  val balanceDue=(creditPrincipal-creditPaid).coerceAtLeast(0.0)
  NativeReceipt(sale.optString("id"),sale.optString("date"),sale.optString("customer",customerName.ifBlank{"Walk-in Customer"}),sale.optString("branch"),sale.optString("currency",currency),sale.optDouble("total"),sale.optString("status","PAID"),sale.optString("cashierName",sale.optString("cashierUsername")),receiptLines,receiptPayments,sale.optString("customerPhone",customerPhone),sale.optString("customerAddress",customerAddress),sale.optDouble("subtotal",receiptLines.sumOf{it.total}),sale.optDouble("exchangeRate",1.0),amountPaid,creditPrincipal,creditPaid,balanceDue)
 }
}


class OfflineCashierSyncWorker(appContext:android.content.Context,params:WorkerParameters):CoroutineWorker(appContext,params) {
 override suspend fun doWork():Result {
  val token=try {
   val key=MasterKey.Builder(applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
   EncryptedSharedPreferences.create(applicationContext,"wimbrooke_session",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM).getString("token",null)
  } catch(_:Exception){null} ?: return Result.success()
  val expectedUserId=inputData.getString("userId")?.takeIf{it.isNotBlank()} ?: return Result.failure()
  val expectedBranch=inputData.getString("branch")?.takeIf{it.isNotBlank()} ?: return Result.failure()
  val authenticatedStaff=try { getCurrentUser(token) } catch(e:Exception) {
   return if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429)) Result.failure() else Result.retry()
  }
  if(authenticatedStaff.role!="worker" || authenticatedStaff.id!=expectedUserId || !authenticatedStaff.branch.equals(expectedBranch,true)) return Result.retry()
  val staff=readCachedStaffUser(applicationContext) ?: return Result.retry()
  if(staff.role!="worker" || staff.id!=expectedUserId || !staff.branch.equals(expectedBranch,true)) return Result.retry()
  // Recover the legacy single pending-sale slot before processing the normal queue.
  // The request ID is retained so a retry cannot create a duplicate sale.
  val legacyPending=readPendingCashierSale(applicationContext,staff)
  if(!legacyPending.isNullOrBlank()) {
   val legacyId=try{JSONObject(legacyPending).optString("clientRequestId")}catch(_:Exception){""}
   if(legacyId.isBlank()) return Result.retry()
   try {
    submitNativeCashierSale(token,legacyPending,legacyId)
    clearPendingCashierSale(applicationContext,staff)
   } catch(e:Exception) {
    if(isRecoverableCashierPosConflict(e)) return Result.retry()
    if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,409,425,429)) {
     saveOfflineCashierRejection(applicationContext,staff,legacyId,e.message ?: "Server rejected saved sale (HTTP "+e.statusCode+").")
     return Result.failure()
    }
    return Result.retry()
   }
  }
  val queued=readOfflineCashierQueue(applicationContext,staff)
  if(queued.isEmpty()) return Result.success()
  val oldRejections=readOfflineCashierRejections(applicationContext,staff)
  oldRejections.forEach { (id,reason) ->
   if(reason.contains("POS data changed while this sale was being processed",ignoreCase=true))
    clearOfflineCashierRejection(applicationContext,staff,id)
  }
  val rejected=readOfflineCashierRejections(applicationContext,staff)
  val pending=queued.filterNot { saved -> runCatching { rejected.containsKey(JSONObject(saved).optString("clientRequestId")) }.getOrDefault(false) }
  if(pending.isEmpty()) return Result.success()
  for(payload in pending) {
   val requestId=try{JSONObject(payload).optString("clientRequestId")}catch(_:Exception){""}
   if(requestId.isBlank()) { saveOfflineCashierRejection(applicationContext,staff,"UNKNOWN-REQUEST-ID","Saved sale has no request ID. It was kept on this device and was not submitted.");return Result.failure() }
   val queuedSale=try{JSONObject(payload)}catch(_:Exception){saveOfflineCashierRejection(applicationContext,staff,requestId,"Saved sale data could not be read. It was kept on this device for review.");return Result.failure()}
   if(queuedSale.optString("currency","USD")=="ZiG") {
    val savedRate=queuedSale.optDouble("offlineExchangeRate",0.0)
    if(!savedRate.isFinite()||savedRate<=0.0){saveOfflineCashierRejection(applicationContext,staff,requestId,"The saved ZiG sale has no valid exchange-rate snapshot. It was kept on this device and needs review.");return Result.failure()}
    val currentRate=try{getPosState(token,expectedBranch).exchangeRate}catch(_:Exception){return Result.retry()}
    if(kotlin.math.abs(currentRate-savedRate)>0.000001){saveOfflineCashierRejection(applicationContext,staff,requestId,"The administrator exchange rate changed while this ZiG sale was offline (saved "+String.format(java.util.Locale.US,"%.4f",savedRate)+", current "+String.format(java.util.Locale.US,"%.4f",currentRate)+"). The sale was not submitted. Review the saved receipt and reconcile it before creating a replacement.");return Result.failure()}
   }
   try {
    submitNativeCashierSale(token,payload,requestId)
    val latestQueue=readOfflineCashierQueue(applicationContext,staff)
    val updatedQueue=latestQueue.filterNot { saved ->
     runCatching { JSONObject(saved).optString("clientRequestId")==requestId }.getOrDefault(false)
    }
    writeOfflineCashierQueue(applicationContext,staff,updatedQueue)
   } catch(e:Exception) {
    if(isRecoverableCashierPosConflict(e)) return Result.retry()
    if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,409,425,429)) { saveOfflineCashierRejection(applicationContext,staff,requestId,e.message ?: "Server rejected this sale (HTTP "+e.statusCode+"). Sale remains saved and will not be retried automatically.");return Result.failure() }
    return Result.retry()
   }
  }
  val rejectedAfterSync=readOfflineCashierRejections(applicationContext,staff)
  val unsent=readOfflineCashierQueue(applicationContext,staff).any { saved -> runCatching { !rejectedAfterSync.containsKey(JSONObject(saved).optString("clientRequestId")) }.getOrDefault(true) }
  return if(unsent) Result.retry() else Result.success()
 }
}

private fun enqueueOfflineManagerStockRequestSync(context:android.content.Context,user:StaffUser) {
 if(user.role!="manager" || user.id.isBlank() || user.branch.isBlank())return
 val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
 val work=OneTimeWorkRequestBuilder<OfflineManagerStockRequestSyncWorker>().setInputData(androidx.work.workDataOf("userId" to user.id,"branch" to user.branch)).setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
 WorkManager.getInstance(context).enqueueUniqueWork("wimbrooke-manager-stock-requests-"+user.id+"-"+user.branch,ExistingWorkPolicy.REPLACE,work)
}
class OfflineManagerStockRequestSyncWorker(appContext:android.content.Context,params:WorkerParameters):CoroutineWorker(appContext,params) {
 override suspend fun doWork():Result {
  val key=try{MasterKey.Builder(applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()}catch(_:Exception){return Result.retry()}
  val token=try{EncryptedSharedPreferences.create(applicationContext,"wimbrooke_session",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM).getString("token",null)}catch(_:Exception){null}?:return Result.retry()
  val expectedUserId=inputData.getString("userId")?.takeIf{it.isNotBlank()}?:return Result.failure()
  val expectedBranch=inputData.getString("branch")?.takeIf{it.isNotBlank()}?:return Result.failure()
  val authenticated=try{getCurrentUser(token)}catch(e:Exception){return if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429)) Result.failure() else Result.retry()}
  if(authenticated.role!="manager" || authenticated.id!=expectedUserId || !authenticated.branch.equals(expectedBranch,true))return Result.retry()
  val staff=readCachedStaffUser(applicationContext)?:return Result.retry()
  if(staff.role!="manager" || staff.id!=expectedUserId || !staff.branch.equals(expectedBranch,true))return Result.retry()
  var remaining=pendingStockRequestUpdates(applicationContext,staff)
  if(remaining.isEmpty())return Result.success()
  for(action in remaining.toList()) {
   try {
    updateManagedStockRequest(token,action.id,action.quantity,action.note,action.status)
    val latest=pendingStockRequestUpdates(applicationContext,staff)
    remaining=latest.filterNot{it.id==action.id && it.quantity==action.quantity && it.note==action.note && it.status==action.status}
    savePendingStockRequestUpdates(applicationContext,staff,remaining)
   } catch(e:Exception) {
    if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429))return Result.failure()
    return Result.retry()
   }
  }
  return if(pendingStockRequestUpdates(applicationContext,staff).isEmpty())Result.success() else Result.retry()
 }
}


class WimbrookeSystemSyncWorker(appContext:android.content.Context,params:WorkerParameters):CoroutineWorker(appContext,params) {
 override suspend fun doWork():Result {
  val key=try{MasterKey.Builder(applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()}catch(_:Exception){return Result.retry()}
  val session=try{EncryptedSharedPreferences.create(applicationContext,"wimbrooke_session",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)}catch(_:Exception){return Result.retry()}
  val token=session.getString("token",null) ?: return Result.success()
  val expectedUserId=inputData.getString("userId")?.takeIf{it.isNotBlank()} ?: return Result.failure()
  val expectedRole=inputData.getString("role")?.takeIf{it.isNotBlank()} ?: return Result.failure()
  val expectedBranch=inputData.getString("branch").orEmpty()
  val authenticated=try{getCurrentUser(token)}catch(e:Exception){
   return if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429)) Result.failure() else Result.retry()
  }
  if(authenticated.id!=expectedUserId || authenticated.role!=expectedRole || authenticated.role !in listOf("admin","manager","worker"))return Result.failure()
  val cached=readCachedStaffUser(applicationContext) ?: return Result.retry()
  if(cached.id!=expectedUserId || cached.role!=expectedRole || !cached.branch.equals(expectedBranch,true))return Result.failure()
  try {
   if(authenticated.role=="admin") {
    val overview=getPosState(token,null)
    cachePosSnapshot(applicationContext,overview)
    for(branch in overview.branches.distinct()) {
     if(branch.isBlank())continue
     cachePosSnapshot(applicationContext,getPosState(token,branch))
    }
   } else {
    if(authenticated.branch.isBlank())return Result.failure()
    cachePosSnapshot(applicationContext,getPosState(token,authenticated.branch))
   }
   saveNotificationCache(applicationContext,authenticated,visibleNotifications(applicationContext,authenticated,loadNativeNotifications(token)))
   when(authenticated.role) {
    "worker" -> enqueueOfflineCashierSync(applicationContext,authenticated)
    "manager" -> {
     enqueueOfflineManagerStockRequestSync(applicationContext,authenticated)
     if(readPaymentVerificationQueue(applicationContext,authenticated.id).isNotEmpty())schedulePaymentVerificationSync(applicationContext,authenticated)
    }
    "admin" -> if(readPaymentVerificationQueue(applicationContext,authenticated.id).isNotEmpty())schedulePaymentVerificationSync(applicationContext,authenticated)
   }
   return Result.success()
  } catch(e:Exception) {
   return if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429)) Result.failure() else Result.retry()
  }
 }
}

private fun cashierSalesCachePrefs(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_cashier_sales_cache",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun cashierSalesCacheKey(user:StaffUser)="sales:"+user.id+":"+user.branch
private fun saveCashierSalesCache(context:android.content.Context,user:StaffUser,rows:List<CashierSaleRow>) {
 val array=org.json.JSONArray()
 rows.forEach { sale ->
  val lines=org.json.JSONArray();sale.lines.forEach { line -> lines.put(JSONObject().put("name",line.name).put("quantity",line.quantity).put("unit",line.unit).put("unitPrice",line.unitPrice).put("total",line.total)) }
  array.put(JSONObject().put("id",sale.id).put("date",sale.date).put("customer",sale.customer).put("branch",sale.branch).put("total",sale.total).put("currency",sale.currency).put("status",sale.status).put("paymentSummary",sale.paymentSummary).put("lineSummary",sale.lineSummary).put("lines",lines).put("voidedAt",sale.voidedAt).put("voidReason",sale.voidReason))
 }
 cashierSalesCachePrefs(context).edit().putString(cashierSalesCacheKey(user),array.toString()).apply()
}
private fun readCashierSalesCache(context:android.content.Context,user:StaffUser):List<CashierSaleRow> = try {
 val array=org.json.JSONArray(cashierSalesCachePrefs(context).getString(cashierSalesCacheKey(user),"[]")?:"[]")
 (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let { o ->
  val rawLines=o.optJSONArray("lines")?:org.json.JSONArray()
  val lines=(0 until rawLines.length()).mapNotNull { j -> rawLines.optJSONObject(j)?.let { l -> NativeReceiptLine(l.optString("name","Item"),l.optString("quantity","1"),l.optString("unit","each"),l.optDouble("unitPrice"),l.optDouble("total")) } }
  CashierSaleRow(o.optString("id"),o.optString("date"),o.optString("customer"),o.optString("branch"),o.optDouble("total"),o.optString("currency","USD"),o.optString("status"),o.optString("paymentSummary"),o.optString("lineSummary"),lines,o.optString("voidedAt"),o.optString("voidReason"))
 } }
} catch(_:Exception) { emptyList() }
private fun combineCashierSales(official:List<CashierSaleRow>,local:List<CashierSaleRow>):List<CashierSaleRow> {
 val seen=official.map{it.id}.toMutableSet()
 return official+local.filter{it.id !in seen}
}
private suspend fun loadCashierSales(token:String):List<CashierSaleRow> = withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/cashier/sales").header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val array=JSONObject(raw).optJSONArray("sales") ?: org.json.JSONArray()
  (0 until array.length()).mapNotNull { i ->
   val o=array.optJSONObject(i) ?: return@mapNotNull null
   val payments=o.optJSONArray("payments") ?: org.json.JSONArray()
   val saleStatus=o.optString("status","PAID")
   val verificationPending=o.optBoolean("paymentVerificationPending")||
    saleStatus.contains("PENDING PAYMENT VERIFICATION",true)||saleStatus.contains("PAYMENT VERIFICATION PENDING",true)
   val paymentText=(0 until payments.length()).mapNotNull { p -> payments.optJSONObject(p)?.let { payment ->
    val mode=payment.optString("mode")
    mode+" "+String.format(java.util.Locale.US,"%.2f",payment.optDouble("amount"))+
     if(verificationPending&&mode.uppercase() !in listOf("CASH","CREDIT")) " · VERIFY PENDING" else ""
   } }.joinToString(" · ")
   val lines=o.optJSONArray("lines") ?: org.json.JSONArray()
   val parsedLines=(0 until lines.length()).mapNotNull { p -> lines.optJSONObject(p)?.let { item -> NativeReceiptLine(item.optString("name",item.optString("itemName","Item")),item.optString("qty",item.optString("quantity","1")),item.optString("uom",item.optString("unit","each")),item.optDouble("unitPrice"),item.optDouble("total",item.optDouble("lineTotal"))) } }
   val lineText=parsedLines.joinToString(", ") { it.name+" × "+it.quantity }
   CashierSaleRow(o.optString("id"),o.optString("date"),o.optString("customer","Walk-in customer"),o.optString("branch"),o.optDouble("total"),o.optString("currency","USD"),saleStatus,paymentText,lineText,parsedLines,o.optString("voidedAt",o.optString("voided_at")),o.optString("voidReason",o.optString("void_reason")))
  }
 }
}

private suspend fun voidCashierSale(token:String,receiptId:String,reason:String):JSONObject = withContext(Dispatchers.IO) {
 val encoded=java.net.URLEncoder.encode(receiptId,"UTF-8")
 val payload=JSONObject().put("reason",reason.trim().take(240))
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/cashier/receipts/"+encoded+"/void")
  .header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
 request(req) { raw -> JSONObject(raw) }
}

private suspend fun reprintCashierReceipt(token:String,receiptId:String):NativeReceipt = withContext(Dispatchers.IO) {
 val encoded=java.net.URLEncoder.encode(receiptId,"UTF-8")
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/cashier/receipts/"+encoded+"/reprint").header("Authorization","Bearer "+token).post("".toRequestBody(jsonType)).build()
 request(req) { raw ->
  val sale=JSONObject(raw).optJSONObject("sale") ?: throw IOException("The server did not return the receipt.")
  val lineArray=sale.optJSONArray("lines") ?: org.json.JSONArray()
  val lines=(0 until lineArray.length()).mapNotNull { i ->
   val item=lineArray.optJSONObject(i) ?: return@mapNotNull null
   NativeReceiptLine(item.optString("name",item.optString("itemName","Item")),item.optString("qty",item.optString("quantity","1")),item.optString("uom",item.optString("unit","each")),item.optDouble("unitPrice"),item.optDouble("total",item.optDouble("lineTotal")))
  }
  val paymentArray=sale.optJSONArray("payments") ?: org.json.JSONArray()
  val payments=(0 until paymentArray.length()).mapNotNull { i -> paymentArray.optJSONObject(i)?.let { NativeReceiptPayment(it.optString("mode"),it.optDouble("amount")) } }
  NativeReceipt(sale.optString("id",receiptId),sale.optString("date"),sale.optString("customer","Walk-in customer"),sale.optString("branch"),sale.optString("currency","USD"),sale.optDouble("total"),sale.optString("status","PAID"),sale.optString("cashierName",sale.optString("cashierUsername")),lines,payments,sale.optString("customerPhone"),sale.optString("customerAddress"),sale.optDouble("subtotal",lines.sumOf{it.total}),sale.optDouble("exchangeRate",1.0))
 }
}

private fun cashierPeriodBounds(period:String,now:java.util.Calendar=java.util.Calendar.getInstance(),selectedDayMillis:Long?=null):Pair<Long,Long> {
 val start=(if(period=="selected"&&selectedDayMillis!=null) java.util.Calendar.getInstance().apply{timeInMillis=selectedDayMillis} else now.clone() as java.util.Calendar).apply { set(java.util.Calendar.HOUR_OF_DAY,0);set(java.util.Calendar.MINUTE,0);set(java.util.Calendar.SECOND,0);set(java.util.Calendar.MILLISECOND,0) }
 when(period) {
  "weekly" -> { val day=(start.get(java.util.Calendar.DAY_OF_WEEK)+5)%7;start.add(java.util.Calendar.DAY_OF_MONTH,-day) }
  "monthly" -> start.set(java.util.Calendar.DAY_OF_MONTH,1)
  "yearly" -> { start.set(java.util.Calendar.MONTH,java.util.Calendar.JANUARY);start.set(java.util.Calendar.DAY_OF_MONTH,1) }
 }
 val end=(start.clone() as java.util.Calendar)
 when(period) { "daily","selected"->end.add(java.util.Calendar.DAY_OF_MONTH,1);"weekly"->end.add(java.util.Calendar.DAY_OF_MONTH,7);"monthly"->end.add(java.util.Calendar.MONTH,1);"yearly"->end.add(java.util.Calendar.YEAR,1) }
 return start.timeInMillis to end.timeInMillis
}
private fun cashierSaleTime(value:String):Long? {
 if(value.isBlank()) return null
 return try { java.time.Instant.parse(value).toEpochMilli() } catch(_:Exception) {
  try { java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli() } catch(_:Exception) {
   try { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",java.util.Locale.US).parse(value)?.time ?: java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).parse(value)?.time } catch(_:Exception) { null }
  }
 }
}
private fun createCashierTransactionsPdf(rows:List<CashierSaleRow>,period:String,cashier:String,branch:String,selectedDayMillis:Long?=null):ByteArray {
 val bounds=cashierPeriodBounds(period,selectedDayMillis=selectedDayMillis)
 val periodLabel=if(period=="selected")"SELECTED DAY" else period.uppercase()
 val selected=rows.filter { val t=cashierSaleTime(it.date);t!=null&&t>=bounds.first&&t<bounds.second }.sortedBy { cashierSaleTime(it.date) }
 if(selected.isEmpty()) throw IOException("No transactions found for this $period period.")
 val doc=PdfDocument()
 val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 val pageWidth=595
 val pageHeight=842
 val left=40f
 val right=555f
 var pageNo=0
 var y=0f
 var page:PdfDocument.Page?=null
 var canvas:android.graphics.Canvas?=null
 val generated=java.text.SimpleDateFormat("dd MMM yyyy, HH:mm",java.util.Locale.getDefault()).format(java.util.Date())
 val dateFmt=java.text.SimpleDateFormat("dd MMM yyyy",java.util.Locale.getDefault())
 fun setText(size:Float,bold:Boolean=false,color:Int=android.graphics.Color.rgb(25,30,40),align:Paint.Align=Paint.Align.LEFT) {
  paint.color=color
  paint.textSize=size
  paint.typeface=android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,if(bold)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
  paint.textAlign=align
 }
 fun beginPage() {
  if(page!=null) doc.finishPage(page!!)
  pageNo++
  page=doc.startPage(PdfDocument.PageInfo.Builder(pageWidth,pageHeight,pageNo).create())
  canvas=page!!.canvas
  y=40f
  setText(17f,true,android.graphics.Color.rgb(9,13,22))
  canvas!!.drawText("WIMBROOKE INVESTMENTS (PVT) LTD",left,y,paint)
  y+=20f
  setText(11f,true,android.graphics.Color.rgb(9,13,22))
  canvas!!.drawText(periodLabel+" CASHIER TRANSACTION REPORT",left,y,paint)
  y+=15f
  setText(9f)
  canvas!!.drawText("Cashier: "+cashier+" | Branch: "+branch,left,y,paint)
  y+=13f
  canvas!!.drawText("Period: "+dateFmt.format(java.util.Date(bounds.first))+" - "+dateFmt.format(java.util.Date(bounds.second-1)),left,y,paint)
  y+=13f
  canvas!!.drawText("Generated: "+generated+" | Page "+pageNo,left,y,paint)
  y+=10f
  paint.color=android.graphics.Color.rgb(0,34,120)
  paint.strokeWidth=1.2f
  canvas!!.drawLine(left,y,right,y,paint)
  y+=23f
 }
 fun pageBreak(required:Float) {
  if(y+required>790f) beginPage()
 }
 fun drawWrapped(value:String,x:Float,maxWidth:Float,baseline:Float,lineHeight:Float,size:Float=9f,bold:Boolean=false,color:Int=android.graphics.Color.rgb(25,30,40)):Float {
  setText(size,bold,color)
  val text=value.ifBlank{"—"}
  var remaining=text
  var currentY=baseline
  while(remaining.isNotEmpty()) {
   val count=paint.breakText(remaining,true,maxWidth,null).coerceAtLeast(1)
   val piece=remaining.take(count)
   canvas!!.drawText(piece,x,currentY,paint)
   remaining=remaining.drop(count).trimStart()
   currentY+=lineHeight
  }
  return currentY-baseline
 }
 fun textLine(label:String,value:String) {
  val prefix=label
  val text=prefix+(value.ifBlank{"—"})
  setText(9f)
  pageBreak(16f)
  val height=drawWrapped(text,left,right-left,y,12f,9f)
  y+=height+2f
 }
 fun drawItemHeader() {
  setText(8f,true,android.graphics.Color.rgb(25,30,40))
  canvas!!.drawText("ITEM / SERVICE",left,y,paint)
  setText(8f,true,android.graphics.Color.rgb(25,30,40),Paint.Align.RIGHT)
  canvas!!.drawText("QTY",385f,y,paint)
  canvas!!.drawText("UNIT PRICE",470f,y,paint)
  canvas!!.drawText("LINE TOTAL",right,y,paint)
  paint.textAlign=Paint.Align.LEFT
  y+=12f
 }
 try {
  beginPage()
  var usd=0.0
  var zig=0.0
  var voided=0
  selected.forEach { sale ->
   val isVoid=sale.status.equals("VOIDED",true)
   val currency=if(sale.currency.equals("ZiG",true))"ZiG" else "USD"
   if(isVoid) voided++ else if(currency=="ZiG") zig+=sale.total else usd+=sale.total
   pageBreak(66f)
   paint.color=android.graphics.Color.rgb(238,242,248)
   canvas!!.drawRect(left,y-13f,right,y+5f,paint)
   val statusColor=if(isVoid)android.graphics.Color.rgb(170,35,35) else android.graphics.Color.rgb(9,13,22)
   setText(10f,true,statusColor)
   canvas!!.drawText("RECEIPT "+sale.id,left,y,paint)
   setText(9f,true,statusColor,Paint.Align.RIGHT)
   canvas!!.drawText(if(isVoid)"VOIDED" else sale.status.ifBlank{"PAID"},right,y,paint)
   y+=20f
   textLine("Date: ",sale.date)
   textLine("Customer: ",sale.customer.ifBlank{"Walk-in"})
   textLine("Cashier: ",cashier)
   textLine("Branch / Currency: ",(sale.branch.ifBlank{branch})+" / "+currency)
   if(sale.lines.isNotEmpty()) {
    pageBreak(20f)
    drawItemHeader()
    sale.lines.forEach { item ->
     setText(8f)
     val nameHeightEstimate=maxOf(1, kotlin.math.ceil(paint.measureText(item.name.ifBlank{"Item"})/260f).toInt())*10f
     val needed=maxOf(12f,nameHeightEstimate)+2f
     val pageBefore=pageNo
     pageBreak(needed+12f)
     if(pageNo!=pageBefore) drawItemHeader()
     val actual=drawWrapped(item.name.ifBlank{"Item"},left,260f,y,10f,8f)
     setText(8f,false,android.graphics.Color.rgb(25,30,40),Paint.Align.RIGHT)
     canvas!!.drawText(item.quantity+" "+item.unit,385f,y,paint)
     canvas!!.drawText(String.format(java.util.Locale.US,"%.2f",item.unitPrice),470f,y,paint)
     canvas!!.drawText(String.format(java.util.Locale.US,"%.2f",item.total),right,y,paint)
     paint.textAlign=Paint.Align.LEFT
     y+=maxOf(10f,actual)+2f
    }
   } else if(sale.lineSummary.isNotBlank()) textLine("Items: ",sale.lineSummary)
   if(sale.paymentSummary.isNotBlank()) textLine("Payment: ",sale.paymentSummary)
   textLine("Total: ",(if(currency=="ZiG")"ZiG " else "$")+String.format(java.util.Locale.US,"%.2f",sale.total))
   if(isVoid) {
    textLine("Void date: ",sale.voidedAt.ifBlank{"—"})
    textLine("Void reason: ",sale.voidReason.ifBlank{"Not recorded"})
   }
   y+=5f
   pageBreak(8f)
   paint.color=android.graphics.Color.rgb(210,215,225)
   canvas!!.drawLine(left,y,right,y,paint)
   y+=9f
  }
  pageBreak(55f)
  setText(12f,true,android.graphics.Color.rgb(9,13,22))
  canvas!!.drawText("REGISTER SUMMARY",left,y,paint)
  y+=18f
  setText(9f)
  canvas!!.drawText("Total recorded transactions: "+selected.size,left,y,paint);y+=14f
  canvas!!.drawText("Voided transactions: "+voided,left,y,paint);y+=14f
  canvas!!.drawText("Active USD sales: $"+String.format(java.util.Locale.US,"%.2f",usd),left,y,paint);y+=14f
  canvas!!.drawText("Active ZiG sales: ZiG "+String.format(java.util.Locale.US,"%.2f",zig),left,y,paint)
  if(page!=null) doc.finishPage(page!!)
  val output=java.io.ByteArrayOutputStream()
  doc.writeTo(output)
  return output.toByteArray()
 } finally { doc.close() }
}

@Composable
private fun cashierSaleDateMillis(value:String):Long? {
 val raw=value.trim()
 if(raw.isBlank()) return null
 try { return java.time.Instant.parse(raw).toEpochMilli() } catch(_:Exception) {}
 try { return java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli() } catch(_:Exception) {}
 try { return java.time.LocalDateTime.parse(raw).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() } catch(_:Exception) {}
 try { return java.time.LocalDate.parse(raw.take(10)).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() } catch(_:Exception) {}
 val patterns=listOf("yyyy-MM-dd HH:mm:ss","yyyy-MM-dd'T'HH:mm:ss","dd/MM/yyyy HH:mm:ss","dd/MM/yyyy","MM/dd/yyyy")
 for(pattern in patterns) try { return java.text.SimpleDateFormat(pattern,java.util.Locale.US).apply{isLenient=false}.parse(raw)?.time } catch(_:Exception) {}
 return null
}

@Composable
private fun NativeCashierSalesHistoryScreen(user:StaffUser,token:String,onBack:()->Unit,onNewSale:()->Unit) {
 val scope= rememberCoroutineScope();val context= LocalContext.current
 var sales by remember { mutableStateOf<List<CashierSaleRow>>(emptyList()) }
 var receipt by remember { mutableStateOf<NativeReceipt?>(null) }
 var historyReceiptNumber by remember { mutableStateOf("") }
 var refreshing by remember { mutableStateOf(false) };var exporting by remember { mutableStateOf(false) };var loadingReceipt by remember { mutableStateOf(false) };var savingPdf by remember { mutableStateOf(false) };var message by remember { mutableStateOf("Only your own cashier transactions are shown here.") }
 var pendingHistoryReceiptPdf by remember { mutableStateOf<ByteArray?>(null)}
 val historyReceiptPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri:Uri? ->
  val bytes=pendingHistoryReceiptPdf;pendingHistoryReceiptPdf=null
  if(uri!=null&&bytes!=null) scope.launch { try { withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected file location.")};message="Receipt PDF saved." } catch(e:Exception){message=e.message?:"Receipt PDF could not be saved."} }
 }
 var view by remember { mutableStateOf("home") };var pendingPdf by remember { mutableStateOf<ByteArray?>(null) };var selectedDayMillis by remember { mutableStateOf<Long?>(null) }
 var voidTarget by remember { mutableStateOf<CashierSaleRow?>(null) };var voidReason by remember { mutableStateOf("") };var voidingSale by remember { mutableStateOf(false) };
 var fromDateMillis by remember { mutableStateOf<Long?>(null) };var toDateMillis by remember { mutableStateOf<Long?>(null) }
 var appliedFromMillis by remember { mutableStateOf<Long?>(null) };var appliedToMillis by remember { mutableStateOf<Long?>(null) }
 val pdfLauncher= rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri:Uri? ->
  val bytes=pendingPdf;pendingPdf=null
  if(uri!=null&&bytes!=null) scope.launch { savingPdf=true;try { withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected file location.")};message="PDF saved successfully." } catch(e:Exception){message=e.message?: "PDF could not be saved."} finally{savingPdf=false} }
 }
 fun refresh() { if(refreshing)return;scope.launch { refreshing=true;try{val official=loadCashierSales(token);saveCashierSalesCache(context,user,official);sales=combineCashierSales(official,offlineCashierRows(context,user));message="Sales history updated. Provisional offline sales are listed separately."}catch(e:Exception){sales=combineCashierSales(readCashierSalesCache(context,user),offlineCashierRows(context,user));message=(e.message?: "Could not load server sales.")+" Showing cached confirmed sales and saved provisional offline sales."}finally{refreshing=false} } }
 fun export(period:String,dayMillis:Long?=null) { if(exporting)return;scope.launch { exporting=true;try { val official=try{loadCashierSales(token).also{saveCashierSalesCache(context,user,it)}}catch(_:Exception){readCashierSalesCache(context,user)};val fresh=combineCashierSales(official,offlineCashierRows(context,user));sales=fresh;val who=user.fullName.ifBlank{user.username};val bytes=withContext(Dispatchers.IO){createCashierTransactionsPdf(fresh,period,who,user.branch,dayMillis)};pendingPdf=bytes;val stamp=java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).format(java.util.Date(dayMillis?:System.currentTimeMillis()));pdfLauncher.launch("Wimbrooke-Cashier-"+period+"-"+stamp+".pdf");message=(if(period=="selected")"Selected-day" else period.replaceFirstChar{it.uppercase()})+" report ready. Choose where to save it." } catch(e:Exception){message=e.message?:"PDF export failed."}finally{exporting=false} } }
 LaunchedEffect(token) { refresh() }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  TextButton(onClick={if(view=="home")onBack() else {view="home";receipt=null}}){Text(if(view=="home")"‹ BACK TO WORKSPACE" else "‹ BACK TO MY SALES")}
  Text(if(view=="home")"MY SALES" else if(view=="transactions")"SALES TRANSACTIONS" else "CASHIER TRANSACTION PDFs",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.Bold)
  Text(message,color=TextSecondary,fontSize=12.sp)
  if(view=="home") {
   Button(onClick=onNewSale,modifier=Modifier.fillMaxWidth().padding(top=12.dp)){Text("＋ NEW SALE")}
   Surface(color=LightCard,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)) { Column(Modifier.padding(16.dp)) { Text("SALES TRANSACTIONS",color=TextPrimary,fontWeight=FontWeight.Bold);Text("View your recorded sales",color=TextSecondary,fontSize=12.sp);Text(sales.size.toString(),color=TextSecondary,fontSize=26.sp);Button(onClick={view="transactions"},modifier=Modifier.fillMaxWidth()){Text("OPEN SALES TRANSACTIONS")} } }
   Surface(color=LightCard,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)) { Column(Modifier.padding(16.dp)) { Text("CASHIER TRANSACTION PDFs",color=TextPrimary,fontWeight=FontWeight.Bold);Text("Export all your transactions by reporting period",color=TextSecondary,fontSize=12.sp);Button(onClick={view="pdfs"},modifier=Modifier.fillMaxWidth()){Text("OPEN PDF REPORTS")} } }
   OutlinedButton(onClick={refresh()},enabled=!refreshing,modifier=Modifier.fillMaxWidth()){Text(if(refreshing)"REFRESHING…" else "REFRESH")}
  } else if(view=="pdfs") {
   Text(sales.size.toString()+" recorded transaction(s) available.",color=TextSecondary,modifier=Modifier.padding(vertical=12.dp))
   val chosenDay=selectedDayMillis?.let{java.text.SimpleDateFormat("EEEE, dd MMM yyyy",java.util.Locale.getDefault()).format(java.util.Date(it))}
   OutlinedButton(onClick={
    val today=java.util.Calendar.getInstance()
    android.app.DatePickerDialog(context,{_,year,month,day->
     val picked=java.util.Calendar.getInstance().apply{set(java.util.Calendar.DAY_OF_MONTH,1);set(java.util.Calendar.YEAR,year);set(java.util.Calendar.MONTH,month);set(java.util.Calendar.DAY_OF_MONTH,day);set(java.util.Calendar.HOUR_OF_DAY,0);set(java.util.Calendar.MINUTE,0);set(java.util.Calendar.SECOND,0);set(java.util.Calendar.MILLISECOND,0)}
     selectedDayMillis=picked.timeInMillis
    },today.get(java.util.Calendar.YEAR),today.get(java.util.Calendar.MONTH),today.get(java.util.Calendar.DAY_OF_MONTH)).apply{datePicker.maxDate=System.currentTimeMillis()}.show()
   },modifier=Modifier.fillMaxWidth()){Text(if(chosenDay==null)"SELECT A DATE" else "DATE: "+chosenDay)}
   Button(onClick={selectedDayMillis?.let{export("selected",it)}},enabled=!exporting&&selectedDayMillis!=null,modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Text("SAVE SELECTED-DAY PDF")}
   listOf("daily" to "DAILY PDF","weekly" to "WEEKLY PDF","monthly" to "MONTHLY PDF","yearly" to "YEARLY PDF").forEach { (period,label) -> Button(onClick={export(period)},enabled=!exporting,modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Text(if(exporting)"PREPARING REPORT…" else label)} }
   Text("Each report contains only your transactions in that period. Your original sales remain unchanged.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=8.dp))
  } else {
   OutlinedButton(onClick={refresh()},enabled=!refreshing,modifier=Modifier.fillMaxWidth()){Text(if(refreshing)"REFRESHING…" else "REFRESH TRANSACTIONS")}
   fun chooseRangeDate(isFrom:Boolean) {
    val current=if(isFrom)fromDateMillis else toDateMillis
    val calendar=java.util.Calendar.getInstance().apply{timeInMillis=current?:System.currentTimeMillis()}
    android.app.DatePickerDialog(context,{_,year,month,day->
     val picked=java.util.Calendar.getInstance().apply{set(java.util.Calendar.YEAR,year);set(java.util.Calendar.MONTH,month);set(java.util.Calendar.DAY_OF_MONTH,day);set(java.util.Calendar.HOUR_OF_DAY,0);set(java.util.Calendar.MINUTE,0);set(java.util.Calendar.SECOND,0);set(java.util.Calendar.MILLISECOND,0)}.timeInMillis
     if(isFrom)fromDateMillis=picked else toDateMillis=picked
    },calendar.get(java.util.Calendar.YEAR),calendar.get(java.util.Calendar.MONTH),calendar.get(java.util.Calendar.DAY_OF_MONTH)).apply{datePicker.maxDate=System.currentTimeMillis()}.show()
   }
   fun rangeLabel(value:Long?):String = value?.let{java.text.SimpleDateFormat("dd MMM yyyy",java.util.Locale.getDefault()).format(java.util.Date(it))} ?: "SELECT DATE"
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    OutlinedButton(onClick={chooseRangeDate(true)},modifier=Modifier.weight(1f)){Text("FROM: "+rangeLabel(fromDateMillis),fontSize=11.sp)}
    OutlinedButton(onClick={chooseRangeDate(false)},modifier=Modifier.weight(1f)){Text("TO: "+rangeLabel(toDateMillis),fontSize=11.sp)}
   }
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    Button(onClick={
     if(fromDateMillis==null||toDateMillis==null)message="Select both From and To dates."
     else if(fromDateMillis!!>toDateMillis!!)message="The From date must not be after the To date."
     else {appliedFromMillis=fromDateMillis;appliedToMillis=toDateMillis;message="Showing transactions from "+rangeLabel(fromDateMillis)+" to "+rangeLabel(toDateMillis)+"."}
    },modifier=Modifier.weight(1f)){Text("APPLY FILTER")}
    OutlinedButton(onClick={fromDateMillis=null;toDateMillis=null;appliedFromMillis=null;appliedToMillis=null;message="Date filter cleared. Showing all your transactions."},modifier=Modifier.weight(1f)){Text("CLEAR")}
   }
   val visibleSales=if(appliedFromMillis==null||appliedToMillis==null)sales else sales.filter{sale->
    val time=cashierSaleDateMillis(sale.date)
    time!=null&&time>=appliedFromMillis!!&&time<appliedToMillis!!+24L*60L*60L*1000L
   }
   Text("VISIBLE TRANSACTIONS: "+visibleSales.size+" / "+sales.size,color=TextSecondary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(vertical=10.dp))
   if(visibleSales.isEmpty()) Text(if(sales.isEmpty())"No sales transactions found." else "No transactions match this date range.",color=TextSecondary,modifier=Modifier.padding(12.dp))
   visibleSales.forEach { sale -> Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) { Column(Modifier.padding(14.dp)) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text(sale.id,color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));Text(sale.status,color=TextSecondary,fontSize=10.sp) }
    Text(sale.customer,color=TextSecondary,fontSize=13.sp);if(sale.date.isNotBlank())Text(sale.date,color=TextSecondary,fontSize=10.sp)
    if(sale.lineSummary.isNotBlank())Text(sale.lineSummary,color=TextSecondary,fontSize=12.sp)
    Text(sale.currency+" "+String.format(java.util.Locale.US,"%.2f",sale.total),color=TextPrimary,fontSize=18.sp,fontWeight=FontWeight.Bold)
    if(sale.paymentSummary.isNotBlank())Text(sale.paymentSummary,color=TextSecondary,fontSize=11.sp)
    OutlinedButton(onClick={if(loadingReceipt)return@OutlinedButton;scope.launch{loadingReceipt=true;try{val loaded=if(sale.status.startsWith("PROVISIONAL")){val rate=readCachedPosSnapshot(context,user.branch)?.exchangeRate?:1.0;val payload=readOfflineCashierQueue(context,user).firstOrNull{runCatching{offlineReceiptFromPayload(it,user,user.branch,rate).id==sale.id}.getOrDefault(false)}?:throw IOException("The provisional sale is no longer in the local queue.");offlineReceiptFromPayload(payload,user,user.branch,rate)}else reprintCashierReceipt(token,sale.id);receipt=loaded;historyReceiptNumber=readReceiptNumberOverride(context,user.id,loaded.id).ifBlank{loaded.id};message=if(sale.status.startsWith("PROVISIONAL"))"Local provisional receipt. Not server verified." else "Receipt retrieved from production."}catch(e:Exception){message=e.message?:"Receipt could not be retrieved."}finally{loadingReceipt=false}}},enabled=!loadingReceipt&&(sale.status.startsWith("PROVISIONAL")||hasValidatedNetwork(context)),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(loadingReceipt)"LOADING RECEIPT…" else if(sale.status.startsWith("PROVISIONAL"))"VIEW LOCAL RECEIPT" else "REPRINT RECEIPT · ONLINE ONLY")}
    if(!sale.status.equals("VOIDED",true)&&!sale.status.startsWith("PROVISIONAL",true)) OutlinedButton(
     onClick={voidTarget=sale;voidReason=""},
     enabled=!voidingSale&&hasValidatedNetwork(context),
     modifier=Modifier.fillMaxWidth().padding(top=6.dp)
    ){Text(if(hasValidatedNetwork(context))"VOID SALE · ONLINE ONLY" else "VOID SALE · CONNECT TO INTERNET")}

   } } }
   receipt?.let { r -> Surface(color=Color(0xFF0A1647),shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(top=12.dp)){Column(Modifier.padding(16.dp)){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("RECEIPT PREVIEW",color=TextSecondary,fontWeight=FontWeight.Bold);TextButton(onClick={receipt=null}){Text("CLOSE")}}
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
     Image(painterResource(zw.co.wimbrooke.nativeapp.R.drawable.wimbrooke_logo),contentDescription="Wimbrooke Investments logo",modifier=Modifier.width(112.dp).height(75.dp),contentScale=ContentScale.Fit)
     Text("Wimbrooke Investments",color=TextPrimary,fontSize=18.sp,fontWeight=FontWeight.Bold)
     OutlinedTextField(value=historyReceiptNumber,onValueChange={value->val cleaned=value.take(64);historyReceiptNumber=cleaned;saveReceiptNumberOverride(context,user.id,r.id,cleaned)},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Receipt number (cashier editable)")})
     Text("Printed number only; original sale record and server transaction ID are unchanged.",color=Color(0xFF80520E),fontSize=9.sp)
    }
    if(r.date.isNotBlank())Text(r.date,color=TextSecondary,fontSize=11.sp);Text("Customer: "+r.customer,color=TextPrimary,fontSize=12.sp)
    if(r.customerPhone.isNotBlank())Text("Phone: "+r.customerPhone,color=TextSecondary,fontSize=10.sp);if(r.customerAddress.isNotBlank())Text("Address: "+r.customerAddress,color=TextSecondary,fontSize=10.sp)
    if(r.branch.isNotBlank())Text("Branch: "+r.branch,color=TextSecondary,fontSize=11.sp);if(r.cashier.isNotBlank())Text("Cashier: "+r.cashier,color=TextSecondary,fontSize=10.sp)
    Divider(color=Color(0xFFD7E0EC),modifier=Modifier.padding(vertical=8.dp));r.lines.forEach{line->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(line.name,color=TextPrimary,fontSize=12.sp);Text(line.quantity+" "+line.unit+" × "+String.format(java.util.Locale.US,"%.2f",line.unitPrice),color=TextSecondary,fontSize=10.sp)};Text(String.format(java.util.Locale.US,"%.2f",line.total),color=TextPrimary,fontSize=12.sp)}}
    Divider(color=Color(0xFFD7E0EC),modifier=Modifier.padding(vertical=8.dp));Text("Subtotal: "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.subtotal),color=TextSecondary,fontSize=11.sp);r.payments.forEach{payment->Text(payment.mode+" · "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",payment.amount),color=TextSecondary,fontSize=11.sp)}
    Text("TOTAL  "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.total),color=TextPrimary,fontSize=18.sp,fontWeight=FontWeight.Bold)
    Text("STATUS: "+r.status,color=TextSecondary,fontSize=10.sp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
     val outputReceipt=r.copy(id=historyReceiptNumber.trim().ifBlank{r.id})
     OutlinedButton(onClick={try{pendingHistoryReceiptPdf=createCashierReceiptPdf(context,outputReceipt);historyReceiptPdfLauncher.launch("Wimbrooke-Receipt-"+outputReceipt.id+".pdf")}catch(e:Exception){message=e.message?:"Receipt PDF could not be prepared."}},modifier=Modifier.weight(1f)){Text("SAVE RECEIPT PDF")}
     Button(onClick={scope.launch{try{printCashierReceiptToConnectedPrinter(context,outputReceipt);message="Receipt data sent to connected thermal printer."}catch(e:Exception){message=e.message?:"Thermal printer could not receive the receipt."}}},modifier=Modifier.weight(1f)){Text("THERMAL PRINT")}
      OutlinedButton(onClick={try{printCashierReceipt(context,outputReceipt);message="Receipt sent to Android print service."}catch(e:Exception){message=e.message?:"Could not open Android printing."}},modifier=Modifier.weight(1f)){Text("ANDROID PRINT")}
    }
   }} }
  }
 }
 if(voidTarget!=null) androidx.compose.material3.AlertDialog(
  onDismissRequest={if(!voidingSale)voidTarget=null},
  title={Text("Void sale?")},
  text={
   Column {
    Text("This asks the server to reverse the sale, restore eligible stock and reverse its financial/customer effects. Voiding is not available offline.")
    Spacer(Modifier.height(10.dp))
    Text("Receipt: "+(voidTarget?.id.orEmpty()),fontWeight=FontWeight.SemiBold)
    OutlinedTextField(value=voidReason,onValueChange={voidReason=it.take(240)},label={Text("Reason for voiding")},placeholder={Text("Enter a clear reason")},modifier=Modifier.fillMaxWidth(),minLines=2,maxLines=4)
   }
  },
  confirmButton={TextButton(enabled=!voidingSale&&voidReason.trim().isNotEmpty()&&hasValidatedNetwork(context),onClick={
   val target=voidTarget?:return@TextButton
   scope.launch {
    voidingSale=true
    try {
     voidCashierSale(token,target.id,voidReason)
     message="Sale "+target.id+" was voided by the server."
     voidTarget=null;receipt=null
     try {
      val official=loadCashierSales(token)
      saveCashierSalesCache(context,user,official)
      sales=combineCashierSales(official,offlineCashierRows(context,user))
     } catch(refreshError:Exception) {
      message="Sale "+target.id+" was voided successfully. Refresh failed: "+(refreshError.message?: "please refresh sales history.")
     }
    } catch(e:Exception) {
     message=e.message?: "Sale could not be voided. Refresh and check its status before retrying."
    } finally { voidingSale=false }
   }
  }){Text(if(voidingSale)"VOIDING…" else "CONFIRM VOID")}},
  dismissButton={TextButton(enabled=!voidingSale,onClick={voidTarget=null}){Text("CANCEL")}}
 )

}

private data class NativeNotificationRow(val id:String,val title:String,val message:String,val createdAt:String,val isRead:Boolean)
private fun notificationCachePreferences(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_notification_cache",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun notificationCacheKey(user:StaffUser)="notifications:"+user.id+":"+user.role+":"+user.branch
private fun saveNotificationCache(context:android.content.Context,user:StaffUser,rows:List<NativeNotificationRow>){
 val a=org.json.JSONArray();rows.forEach{x->a.put(JSONObject().put("id",x.id).put("title",x.title).put("message",x.message).put("createdAt",x.createdAt).put("isRead",x.isRead))}
 notificationCachePreferences(context).edit().putString(notificationCacheKey(user),a.toString()).apply()
}
private fun readClearedNotificationIds(context:android.content.Context,user:StaffUser):Set<String> = try {
 val raw=notificationCachePreferences(context).getString("cleared:"+notificationCacheKey(user),"[]")?:"[]"
 val a=org.json.JSONArray(raw);(0 until a.length()).mapNotNull{i->a.optString(i).takeIf{it.isNotBlank()}}.toSet()
}catch(_:Exception){emptySet()}
private fun clearVisibleNotificationIds(context:android.content.Context,user:StaffUser,rows:List<NativeNotificationRow>) {
 val ids=readClearedNotificationIds(context,user)+rows.map{it.id}.filter{it.isNotBlank()}
 val a=org.json.JSONArray();ids.forEach{a.put(it)}
 notificationCachePreferences(context).edit().putString("cleared:"+notificationCacheKey(user),a.toString()).putString(notificationCacheKey(user),"[]").apply()
}
private fun isSaleCreatedNotification(row:NativeNotificationRow):Boolean {
 val text=(row.title+" "+row.message).lowercase().replace('_',' ').replace('-',' ')
 return text.contains("cashier.sale.created") ||
  text.contains("sale.created") ||
  text.contains("sale made") ||
  text.contains("new sale recorded") ||
  text.contains("new sale received") ||
  text.contains("cashier completed a sale")
}
private fun visibleNotifications(context:android.content.Context,user:StaffUser,rows:List<NativeNotificationRow>):List<NativeNotificationRow> {
 val cleared=readClearedNotificationIds(context,user)
 return rows.filter{!isSaleCreatedNotification(it) && (it.id.isBlank()||it.id !in cleared)}
}
private fun readNotificationCache(context:android.content.Context,user:StaffUser):List<NativeNotificationRow> = try{
 val a=org.json.JSONArray(notificationCachePreferences(context).getString(notificationCacheKey(user),"[]")?:"[]")
 (0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{o->NativeNotificationRow(o.optString("id"),o.optString("title"),o.optString("message"),o.optString("createdAt"),o.optBoolean("isRead"))}}
}catch(_:Exception){emptyList()}

private data class NativeTransferLine(val name:String,val type:String,val quantity:String,val unit:String)
private data class NativeTransfer(val id:String,val fromBranch:String,val toBranch:String,val status:String,val createdBy:String,val createdAt:String,val receivedBy:String,val archivedAt:String,val lines:List<NativeTransferLine>)

private fun parseNativeTransfers(raw:String):List<NativeTransfer> {
 val array=JSONObject(raw).optJSONArray("transfers") ?: org.json.JSONArray()
 return (0 until array.length()).mapNotNull { i ->
  val o=array.optJSONObject(i) ?: return@mapNotNull null
  val lineArray=o.optJSONArray("lines") ?: org.json.JSONArray()
  val lines=(0 until lineArray.length()).mapNotNull { j ->
   val l=lineArray.optJSONObject(j) ?: return@mapNotNull null
   NativeTransferLine(l.optString("name",l.optString("itemName","Item")),l.optString("type","STOCK"),l.optString("quantity","0"),l.optString("unit",l.optString("uom","each")))
  }
  NativeTransfer(o.optString("id"),o.optString("from_branch",o.optString("fromBranch")),o.optString("to_branch",o.optString("toBranch")),o.optString("status","IN_TRANSIT"),o.optString("created_by_name",o.optString("createdByName","Staff")),o.optString("created_at",o.optString("createdAt")),o.optString("received_by_name",o.optString("receivedByName")),o.optString("archived_at",o.optString("archivedAt")),lines)
 }
}

private data class OfflineBranchTransferDraft(val localId:String,val fromBranch:String,val toBranch:String,val createdAt:String,val lines:List<NativeTransferLine>,val status:String="PENDING_LOCAL")
private fun offlineTransferPreferences(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_offline_transfers",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun offlineTransferKey(user:StaffUser)="drafts:"+user.id+":"+user.role+":"+user.branch
private fun readOfflineTransferDrafts(context:android.content.Context,user:StaffUser):List<OfflineBranchTransferDraft> = try {
 val a=org.json.JSONArray(offlineTransferPreferences(context).getString(offlineTransferKey(user),"[]")?:"[]")
 (0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{o->
  val ls=o.optJSONArray("lines")?:org.json.JSONArray()
  val lines=(0 until ls.length()).mapNotNull{j->ls.optJSONObject(j)?.let{x->NativeTransferLine(x.optString("name"),x.optString("type"),x.optString("quantity"),x.optString("unit"))}}
  OfflineBranchTransferDraft(o.optString("localId"),o.optString("fromBranch"),o.optString("toBranch"),o.optString("createdAt"),lines,o.optString("status","PENDING_LOCAL"))
 }}
}catch(_:Exception){emptyList()}
private fun writeOfflineTransferDrafts(context:android.content.Context,user:StaffUser,rows:List<OfflineBranchTransferDraft>){
 val a=org.json.JSONArray()
 rows.forEach{x->a.put(JSONObject().put("localId",x.localId).put("fromBranch",x.fromBranch).put("toBranch",x.toBranch).put("createdAt",x.createdAt).put("status",x.status).put("lines",org.json.JSONArray().also{ls->x.lines.forEach{line->ls.put(JSONObject().put("name",line.name).put("type",line.type).put("quantity",line.quantity).put("unit",line.unit))}}))}
 offlineTransferPreferences(context).edit().putString(offlineTransferKey(user),a.toString()).apply()
}

private fun transferCachePreferences(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_transfer_cache",key,
  EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
  EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun readCachedNativeTransfers(context:android.content.Context,user:StaffUser):List<NativeTransfer> {
 val branch=user.branch.ifBlank{"all"}
 val cacheKey="transfers_"+user.id+"_"+user.role+"_"+branch
 val raw=transferCachePreferences(context).getString(cacheKey,null) ?: return emptyList()
 return runCatching { parseNativeTransfers(raw) }.getOrDefault(emptyList())
}

private suspend fun loadNativeTransfers(token:String,context:android.content.Context,user:StaffUser):List<NativeTransfer> = withContext(Dispatchers.IO) {
 val branch=user.branch.ifBlank{"all"}
 val cacheKey="transfers_"+user.id+"_"+user.role+"_"+branch
 if(hasValidatedNetwork(context)) {
  val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/branch-transfers").header("Authorization","Bearer "+token).get().build()
  request(req) { raw ->
   transferCachePreferences(context).edit().putString(cacheKey,raw).apply()
   parseNativeTransfers(raw)
  }
 } else {
  val cached=transferCachePreferences(context).getString(cacheKey,null)
   ?: throw IOException("No saved transfer history is available offline. Open this section while online once to cache it.")
  parseNativeTransfers(cached)
 }
}

private suspend fun updateNativeTransfer(token:String,id:String,action:String,reason:String="") = withContext(Dispatchers.IO) {
 val encoded=java.net.URLEncoder.encode(id,"UTF-8")
 val body=if(action=="reject") JSONObject().put("reason",reason) else JSONObject()
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/branch-transfers/"+encoded+"/"+action)
  .header("Authorization","Bearer "+token).post(body.toString().toRequestBody(jsonType)).build()
 request(req) { JSONObject(it) }
}

private suspend fun createNativeTransfer(token:String,fromBranch:String,toBranch:String,lines:List<Pair<String,Double>>) = withContext(Dispatchers.IO) {
 val payload=JSONObject().put("fromBranch",fromBranch).put("toBranch",toBranch)
 val rows=org.json.JSONArray()
 lines.forEach { (itemId,quantity) -> rows.put(JSONObject().put("itemId",itemId).put("quantity",quantity)) }
 payload.put("lines",rows)
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/branch-transfers")
  .header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
 request(req) { JSONObject(it) }
}



private suspend fun loadNativeNotifications(token:String):List<NativeNotificationRow> = withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/notifications?filter=all").header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val root=JSONObject(raw)
  val array=root.optJSONArray("notifications") ?: org.json.JSONArray()
  (0 until array.length()).mapNotNull { i ->
   val o=array.optJSONObject(i) ?: return@mapNotNull null
   NativeNotificationRow(
    o.optString("id"),
    o.optString("title",o.optString("type","Notification").replace('_',' ')),
    o.optString("message",o.optString("description",o.optString("body"))),
    o.optString("createdAt",o.optString("created_at")),
    o.optBoolean("read",o.optBoolean("isRead",o.optBoolean("is_read",false)))
   )
  }
 }
}

private suspend fun markNativeNotificationRead(token:String,id:String?=null,all:Boolean=false) = withContext(Dispatchers.IO) {
 val body=if(all) JSONObject().put("all",true) else JSONObject().put("id",id.orEmpty())
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/notifications/read").header("Authorization","Bearer "+token).post(body.toString().toRequestBody(jsonType)).build()
 request(req) { raw -> JSONObject(raw) }
}

private fun hasValidatedNetwork(context:android.content.Context):Boolean {
 val manager=context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
 val network=manager.activeNetwork ?: return false
 val capabilities=manager.getNetworkCapabilities(network) ?: return false
 // INTERNET means Android has an internet-capable network. Do not require VALIDATED:
 // some working Wi-Fi/mobile networks leave VALIDATED unset, but must still try the live API.
 // Actual API failures are handled by the existing online/offline fallback.
 return capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
}


@Composable
private fun NativeBranchTransfersScreen(user:StaffUser,token:String,snapshot:PosSnapshot,onBack:()->Unit,onRefreshBranch:(String)->Unit) {
 val scope= rememberCoroutineScope()
 val context=LocalContext.current
 var transfers by remember { mutableStateOf(readCachedNativeTransfers(context,user)) }
 var offlineDrafts by remember { mutableStateOf(readOfflineTransferDrafts(context,user)) }
 var busy by remember { mutableStateOf(false) }
 var message by remember { mutableStateOf("Transfers are loaded using your production role and branch permissions.") }
 var rejecting by remember { mutableStateOf<String?>(null) }
 var reason by remember { mutableStateOf("") }
 fun refresh() { scope.launch { busy=true;try { transfers=loadNativeTransfers(token,context,user);message=if(hasValidatedNetwork(context)) "Transfer history updated." else "Showing saved transfer history. Actions are disabled offline." } catch(e:Exception) { message=e.message ?: "Could not load transfer history." } finally { busy=false } } }
 LaunchedEffect(token) { refresh() }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {

  NativeBackButton("Workspace",onBack)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Text("BRANCH TRANSFERS",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
   TextButton(onClick={refresh()},enabled=!busy){Text("REFRESH")}
  }
  Text(user.branch.ifBlank{"All permitted branches"},color=TextSecondary,fontSize=12.sp)
  Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  val canCreate=user.role=="admin"||user.role=="manager"||user.role=="worker"
  var fromBranch by remember(user.id,snapshot.branch) { mutableStateOf(if(user.role=="admin") snapshot.branch else user.branch) }
  var toBranch by remember(user.id,snapshot.branch) { mutableStateOf("") }
  var fromExpanded by remember { mutableStateOf(false) }
  var toExpanded by remember { mutableStateOf(false) }
  var itemExpanded by remember { mutableStateOf(false) }
  var selectedItem by remember { mutableStateOf(snapshot.transferItems.firstOrNull()) }
  var quantity by remember { mutableStateOf("1") }
  var draft by remember { mutableStateOf<List<Pair<CatalogueItem,Double>>>(emptyList()) }
  val destinations=snapshot.branches.filter { it!=fromBranch }
  LaunchedEffect(fromBranch,destinations) {
   if(toBranch !in destinations) toBranch=destinations.firstOrNull().orEmpty()
  }
  if(canCreate) {
   Surface(color=LightCard,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(vertical=8.dp)) {
    Column(Modifier.padding(14.dp)) {
     Text("NEW TRANSFER",color=TextPrimary,fontWeight=FontWeight.Bold)
     Text("Send goods to another branch for receiving confirmation.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=3.dp,bottom=10.dp))
     Box {
      OutlinedTextField(value=fromBranch,onValueChange={},readOnly=true,label={Text("From branch")},modifier=Modifier.fillMaxWidth(),trailingIcon={TextButton(onClick={fromExpanded=true},enabled=user.role=="admin"){Text("CHANGE")}})
      DropdownMenu(expanded=fromExpanded,onDismissRequest={fromExpanded=false}) {
       snapshot.branches.forEach { b -> DropdownMenuItem(text={Text(b)},onClick={fromBranch=b;fromExpanded=false;toBranch=""}) }
      }
     }
     Box {
      OutlinedTextField(value=toBranch,onValueChange={},readOnly=true,label={Text("To branch")},modifier=Modifier.fillMaxWidth(),trailingIcon={TextButton(onClick={toExpanded=true}){Text("SELECT")}})
      DropdownMenu(expanded=toExpanded,onDismissRequest={toExpanded=false}) {
       destinations.forEach { b -> DropdownMenuItem(text={Text(b)},onClick={toBranch=b;toExpanded=false}) }
      }
     }
     Box {
      OutlinedTextField(value=selectedItem?.name.orEmpty(),onValueChange={},readOnly=true,label={Text("Item / goods")},modifier=Modifier.fillMaxWidth(),trailingIcon={TextButton(onClick={itemExpanded=true}){Text("SELECT")}})
      DropdownMenu(expanded=itemExpanded,onDismissRequest={itemExpanded=false}) {
       snapshot.transferItems.forEach { item -> DropdownMenuItem(text={Text(item.name+" · "+item.type)},onClick={selectedItem=item;itemExpanded=false}) }
      }
     }
     OutlinedTextField(value=quantity,onValueChange={quantity=it},label={Text("Quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
     Button(onClick={
      val q=quantity.toDoubleOrNull()
      if(selectedItem==null) message="Select an item."
      else if(q==null||!q.isFinite()||q<=0.0) message="Enter a valid quantity greater than zero."
      else {
       val old=draft.indexOfFirst { it.first.id==selectedItem!!.id }
       draft=if(old>=0) draft.mapIndexed { i,row -> if(i==old) row.first to (row.second+q) else row } else draft+(selectedItem!! to q)
       quantity="1";message="Item added to transfer draft."
      }
     },enabled=selectedItem!=null&&snapshot.transferItems.isNotEmpty(),modifier=Modifier.fillMaxWidth().padding(top=6.dp)){Text("ADD ITEM")}
     draft.forEachIndexed { index,row ->
      Row(Modifier.fillMaxWidth().padding(vertical=4.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
       Text(row.first.name+" · "+row.first.type+" · "+row.second+" "+row.first.uom,color=TextPrimary,fontSize=11.sp,modifier=Modifier.weight(1f))
       TextButton(onClick={draft=draft.filterIndexed { i,_->i!=index }}){Text("REMOVE")}
      }
     }
     Button(onClick={
      if(fromBranch.isBlank()||toBranch.isBlank()||fromBranch==toBranch) message="Choose two different branches."
      else if(draft.isEmpty()) message="Add at least one item."
      else if(!hasValidatedNetwork(context)) {
       val saved=OfflineBranchTransferDraft("local-transfer-"+java.util.UUID.randomUUID(),fromBranch,toBranch,java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date()),draft.map{NativeTransferLine(it.first.name,it.first.type,it.second.toString(),it.first.uom)})
       offlineDrafts=offlineDrafts+saved;writeOfflineTransferDrafts(context,user,offlineDrafts);draft=emptyList()
       message="Transfer draft saved securely on this device. It has NOT been sent and no stock has moved."
      } else scope.launch { busy=true;try {
       createNativeTransfer(token,fromBranch,toBranch,draft.map { it.first.id to it.second })
       draft=emptyList();transfers=loadNativeTransfers(token,context,user);onRefreshBranch(fromBranch);message="Transfer sent. It is awaiting receiving-branch confirmation."
      } catch(e:Exception){val saved=OfflineBranchTransferDraft("local-transfer-"+java.util.UUID.randomUUID(),fromBranch,toBranch,java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date()),draft.map{NativeTransferLine(it.first.name,it.first.type,it.second.toString(),it.first.uom)},"CHECK_REQUIRED");offlineDrafts=offlineDrafts+saved;writeOfflineTransferDrafts(context,user,offlineDrafts);message=(e.message ?: "Could not confirm transfer submission.")+" A CHECK REQUIRED local record was saved. Verify official transfer history before retrying."} finally{busy=false} }
     },enabled=!busy&&toBranch.isNotBlank()&&draft.isNotEmpty(),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(!hasValidatedNetwork(context))"SAVE TRANSFER DRAFT OFFLINE" else if(busy)"PLEASE WAIT…" else "SEND FOR RECEIVING CONFIRMATION")}
     Text("Offline drafts do not reserve stock or create official transfers. Only the server can confirm and reserve stock.",color=TextSecondary,fontSize=10.sp,modifier=Modifier.padding(top=7.dp))
    }
   }
  }
  if(offlineDrafts.isNotEmpty()) {
   Text("SAVED TRANSFER DRAFTS — NOT SENT",color=Color(0xFF80520E),fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp))
   Text("These drafts are stored only on this device. They have no official transfer number and have not moved stock.",color=Color(0xFF80520E),fontSize=11.sp)
   offlineDrafts.forEach { saved ->
    Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)) {
     Column(Modifier.padding(12.dp)) {
      Text(saved.fromBranch+"  →  "+saved.toBranch,color=TextPrimary,fontWeight=FontWeight.Bold)
      Text(saved.createdAt+" · "+saved.status.replace('_',' '),color=if(saved.status=="CHECK_REQUIRED")Color(0xFFFFD180) else Color(0xFF9EABC2),fontSize=10.sp)
      if(saved.status=="CHECK_REQUIRED")Text("Check the official transfer history before retrying. Do not submit this draft again until you confirm the official list.",color=Color(0xFF80520E),fontSize=10.sp)
      saved.lines.forEach { line -> Text(line.name+" · "+line.quantity+" "+line.unit,color=TextSecondary,fontSize=12.sp) }
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
       Button(onClick={
        if(!hasValidatedNetwork(context)){message="Connect to the internet before submitting this saved transfer.";return@Button}
        scope.launch { busy=true;try {
         val matched=snapshot.transferItems.associateBy{it.name.trim().lowercase()}
         val resolved=saved.lines.map { line -> val item=matched[line.name.trim().lowercase()] ?: throw IOException("Item '"+line.name+"' is not available in the current catalogue. Keep this draft for review.");item.id to (line.quantity.toDoubleOrNull() ?: throw IOException("Invalid saved quantity.")) }
         createNativeTransfer(token,saved.fromBranch,saved.toBranch,resolved)
         offlineDrafts=offlineDrafts.filterNot{it.localId==saved.localId};writeOfflineTransferDrafts(context,user,offlineDrafts)
         transfers=loadNativeTransfers(token,context,user);onRefreshBranch(saved.fromBranch);message="Saved transfer submitted and confirmed by the server."
        } catch(e:Exception){offlineDrafts=offlineDrafts.map{if(it.localId==saved.localId)it.copy(status="CHECK_REQUIRED")else it};writeOfflineTransferDrafts(context,user,offlineDrafts);message=(e.message ?: "Submission outcome is uncertain.")+" The draft is now CHECK REQUIRED and cannot be resubmitted until the official transfer history is checked."} finally{busy=false} }
       },enabled=!busy&&hasValidatedNetwork(context)&&saved.status=="PENDING_LOCAL"){Text("SUBMIT SAVED DRAFT")}
       TextButton(onClick={offlineDrafts=offlineDrafts.filterNot{it.localId==saved.localId};writeOfflineTransferDrafts(context,user,offlineDrafts);message="Local draft removed. No server record was changed."},enabled=!busy){Text("DELETE LOCAL DRAFT")}
      }
     }
    }
   }
  }
  if(transfers.isEmpty()&&!busy) Text("No transfers found.",color=TextSecondary,modifier=Modifier.padding(16.dp))
  transfers.forEach { transfer ->
   val status=transfer.status.uppercase()
   val canProcess=hasValidatedNetwork(context)&&status=="IN_TRANSIT"&&(user.role=="admin"||(user.role=="accountant"&&user.branch==transfer.toBranch))
   Surface(color=LightCard,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(vertical=6.dp)) {
    Column(Modifier.padding(14.dp)) {
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
      Text("TRANSFER "+transfer.id,color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=13.sp,modifier=Modifier.weight(1f))
      Text(status.replace('_',' '),color=if(status=="IN_TRANSIT")Color(0xFFFFD166) else Color(0xFF9EABC2),fontSize=10.sp,fontWeight=FontWeight.Bold)
     }
     Text(transfer.fromBranch+"  →  "+transfer.toBranch,color=TextSecondary,fontSize=13.sp,modifier=Modifier.padding(top=5.dp))
     transfer.lines.forEach { line ->
      Row(Modifier.fillMaxWidth().padding(top=6.dp),horizontalArrangement=Arrangement.SpaceBetween) {
       Text(line.name+" · "+line.type,color=TextSecondary,fontSize=12.sp,modifier=Modifier.weight(1f))
       Text(line.quantity+" "+line.unit,color=TextPrimary,fontSize=12.sp)
      }
     }
     Text("Sent by "+transfer.createdBy+" · "+transfer.createdAt,color=TextSecondary,fontSize=10.sp,modifier=Modifier.padding(top=8.dp))
     if(transfer.receivedBy.isNotBlank()) Text("Received by "+transfer.receivedBy,color=Color(0xFF176B45),fontSize=10.sp)
     if(hasValidatedNetwork(context)&&user.role=="admin"&&status!="IN_TRANSIT"&&transfer.archivedAt.isBlank()) {
      TextButton(onClick={scope.launch { busy=true;try { updateNativeTransfer(token,transfer.id,"archive");transfers=loadNativeTransfers(token,context,user);message="Transfer archived. Its production record and audit trail are retained." } catch(e:Exception){message=e.message ?: "Could not archive transfer."} finally{busy=false} }},enabled=!busy){Text("ARCHIVE COMPLETED TRANSFER")}
     }
     if(canProcess) {
      if(rejecting==transfer.id) {
       OutlinedTextField(reason,{reason=it},Modifier.fillMaxWidth(),label={Text("Rejection reason")},minLines=2)
       Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        TextButton(onClick={rejecting=null;reason=""}){Text("CANCEL")}
        Button(onClick={
         if(reason.isBlank()) message="Enter a rejection reason."
         else scope.launch { busy=true;try { updateNativeTransfer(token,transfer.id,"reject",reason.trim());rejecting=null;reason="";transfers=loadNativeTransfers(token,context,user);onRefreshBranch(transfer.fromBranch);message="Transfer rejected; production has processed the stock reversal." } catch(e:Exception){message=e.message ?: "Could not reject transfer."} finally{busy=false} }
        },enabled=!busy){Text("CONFIRM REJECTION")}
       }
      } else {
       Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.padding(top=10.dp)) {
        Button(onClick={scope.launch { busy=true;try { updateNativeTransfer(token,transfer.id,"receive");transfers=loadNativeTransfers(token,context,user);onRefreshBranch(transfer.toBranch);message="Transfer receipt confirmed by production." } catch(e:Exception){message=e.message ?: "Could not confirm transfer."} finally{busy=false} }},enabled=!busy,modifier=Modifier.weight(1f)){Text("CONFIRM RECEIVED")}
        OutlinedButton(onClick={rejecting=transfer.id;reason=""},enabled=!busy){Text("REJECT")}
       }
      }
     }
    }
   }
  }
 }

}

@Composable
private fun NativeNotificationsScreen(user:StaffUser,token:String,onBack:()->Unit) {
 val scope= rememberCoroutineScope();val context=LocalContext.current
 var rows by remember { mutableStateOf(readNotificationCache(context,user)) }
 var busy by remember { mutableStateOf(false) }
 var showClearConfirmation by remember { mutableStateOf(false) }
 var message by remember { mutableStateOf(if(rows.isEmpty())"No saved notifications yet. Connect while online to load them." else "Showing your saved notifications.") }
 fun refresh() { scope.launch { if(!hasValidatedNetwork(context)){rows=readNotificationCache(context,user);message=if(rows.isEmpty())"Offline: no notifications have been cached on this device yet." else "Offline: showing securely saved notifications. Read status is from the last online refresh.";return@launch};busy=true;try{rows=visibleNotifications(context,user,loadNativeNotifications(token));saveNotificationCache(context,user,rows);message="Notifications updated from the server."}catch(e:Exception){rows=readNotificationCache(context,user);message=(e.message?:"Could not load notifications.")+" Showing saved notifications where available."}finally{busy=false} } }
 LaunchedEffect(token,user.id,user.role,user.branch){
  refresh()
  while(true){kotlinx.coroutines.delay(5000);if(hasValidatedNetwork(context)){try{val fresh=visibleNotifications(context,user,loadNativeNotifications(token));rows=fresh;saveNotificationCache(context,user,fresh)}catch(_:Exception){}}}
 }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Workspace",onBack)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("NOTIFICATIONS",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.Bold);TextButton(onClick={refresh()},enabled=!busy){Text("REFRESH")}}
  Text(message,color=TextSecondary,fontSize=12.sp)
  if(rows.isNotEmpty()) { Spacer(Modifier.height(6.dp)); OutlinedButton(onClick={showClearConfirmation=true},enabled=!busy){Text("CLEAR NOTIFICATIONS ON THIS DEVICE")} }
  val unread=rows.count{!it.isRead}
  if(unread>0){Spacer(Modifier.height(8.dp));OutlinedButton(onClick={scope.launch{if(!hasValidatedNetwork(context)){message="Connect to the internet to mark notifications as read.";return@launch};busy=true;try{markNativeNotificationRead(token,all=true);rows=visibleNotifications(context,user,loadNativeNotifications(token));saveNotificationCache(context,user,rows);message="All visible notifications marked as read on the server."}catch(e:Exception){message=e.message?:"Could not update read status."}finally{busy=false}}},enabled=!busy&&hasValidatedNetwork(context)){Text("MARK ALL READ ($unread)")}}
  Spacer(Modifier.height(12.dp))
  if(rows.isEmpty())Text("No notifications in the saved account history.",color=TextSecondary,modifier=Modifier.padding(12.dp))
  rows.forEach{item->Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Column(Modifier.padding(14.dp)){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text(item.title.ifBlank{"Notification"},color=TextPrimary,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f));if(!item.isRead)Text("NEW",color=TextSecondary,fontSize=10.sp,fontWeight=FontWeight.Bold)}
   if(item.message.isNotBlank())Text(item.message,color=TextSecondary,fontSize=13.sp)
   if(item.createdAt.isNotBlank())Text(item.createdAt,color=TextSecondary,fontSize=10.sp)
   if(!item.isRead&&item.id.isNotBlank())TextButton(onClick={scope.launch{if(!hasValidatedNetwork(context)){message="Connect to the internet to mark this notification as read.";return@launch};busy=true;try{markNativeNotificationRead(token,id=item.id);rows=visibleNotifications(context,user,loadNativeNotifications(token));saveNotificationCache(context,user,rows)}catch(e:Exception){message=e.message?:"Could not mark notification read."}finally{busy=false}}},enabled=!busy&&hasValidatedNetwork(context)){Text("MARK AS READ")}
  }}}
 }
 if(showClearConfirmation) androidx.compose.material3.AlertDialog(
  onDismissRequest={showClearConfirmation=false},
  title={Text("Clear notifications?")},
  text={Text("This hides the notifications currently listed on this device. New notifications will still appear. Nothing is deleted from the Wimbrooke server.")},
  confirmButton={TextButton(onClick={clearVisibleNotificationIds(context,user,rows);rows=emptyList();message="Current notifications hidden on this device. New notifications will still appear.";showClearConfirmation=false}){Text("CLEAR HERE")}},
  dismissButton={TextButton(onClick={showClearConfirmation=false}){Text("CANCEL")}}
 )
}


private data class StockRequestRow(val id:String,val itemName:String,val quantity:Double,val unit:String,val priority:String,val status:String)
private data class OfflineCashierStockRequest(val localId:String,val itemName:String,val quantity:Double,val unit:String,val priority:String,val reason:String,val status:String="PENDING_LOCAL")
private fun cashierStockRequestPrefs(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_cashier_stock_requests",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun cashierStockRequestKey(user:StaffUser)="queue:"+user.id+":"+user.branch
private fun readOfflineCashierStockRequests(context:android.content.Context,user:StaffUser):List<OfflineCashierStockRequest> = try {
 val a=org.json.JSONArray(cashierStockRequestPrefs(context).getString(cashierStockRequestKey(user),"[]")?:"[]")
 (0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{o->OfflineCashierStockRequest(o.optString("localId"),o.optString("itemName"),o.optDouble("quantity"),o.optString("unit"),o.optString("priority"),o.optString("reason"),o.optString("status","PENDING_LOCAL"))}}
}catch(_:Exception){emptyList()}
private fun writeOfflineCashierStockRequests(context:android.content.Context,user:StaffUser,rows:List<OfflineCashierStockRequest>){
 val a=org.json.JSONArray();rows.forEach{x->a.put(JSONObject().put("localId",x.localId).put("itemName",x.itemName).put("quantity",x.quantity).put("unit",x.unit).put("priority",x.priority).put("reason",x.reason).put("status",x.status))}
 cashierStockRequestPrefs(context).edit().putString(cashierStockRequestKey(user),a.toString()).apply()
}


private fun saveOfficialCashierStockRequests(context:android.content.Context,user:StaffUser,rows:List<StockRequestRow>){
 val a=org.json.JSONArray();rows.forEach{x->a.put(JSONObject().put("id",x.id).put("itemName",x.itemName).put("quantity",x.quantity).put("unit",x.unit).put("priority",x.priority).put("status",x.status))}
 cashierStockRequestPrefs(context).edit().putString("official:"+user.id+":"+user.branch,a.toString()).apply()
}
private fun readOfficialCashierStockRequests(context:android.content.Context,user:StaffUser):List<StockRequestRow> = try {
 val a=org.json.JSONArray(cashierStockRequestPrefs(context).getString("official:"+user.id+":"+user.branch,null)?:return emptyList())
 (0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{o->StockRequestRow(o.optString("id"),o.optString("itemName"),o.optDouble("quantity"),o.optString("unit","each"),o.optString("priority","NORMAL"),o.optString("status","PENDING"))}}
}catch(_:Exception){emptyList()}

private suspend fun loadCashierStockRequests(token:String):List<StockRequestRow> = withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/cashier/stock-requests").header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val array=JSONObject(raw).optJSONArray("requests") ?: org.json.JSONArray()
  (0 until array.length()).mapNotNull { i ->
   val o=array.optJSONObject(i) ?: return@mapNotNull null
   StockRequestRow(o.optString("id"),o.optString("item_name",o.optString("itemName")),o.optDouble("quantity"),o.optString("unit","each"),o.optString("priority","NORMAL"),o.optString("status","PENDING"))
  }
 }
}

private suspend fun createCashierStockRequest(token:String,itemName:String,quantity:Double,unit:String,priority:String,reason:String) = withContext(Dispatchers.IO) {
 val body=JSONObject().put("itemName",itemName.trim()).put("quantity",quantity).put("unit",unit.trim().ifBlank{"each"}).put("priority",priority).put("reason",reason.trim()).toString().toRequestBody(jsonType)
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/cashier/stock-requests").header("Authorization","Bearer "+token).post(body).build()
 request(req) { raw -> JSONObject(raw) }
}

@Composable
private fun NativeLowStockScreen(snapshot:PosSnapshot,isOffline:Boolean,onBack:()->Unit,onRequest:(String)->Unit) {
 val lowItems=snapshot.items.filter { it.type.equals("STOCK",true) && it.stock<=it.minStock }.sortedBy { it.stock }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  NativeBackButton("Workspace",onBack)
  Text("LOW STOCK",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.Bold)
  Text("Branch: "+snapshot.branch,color=TextSecondary,fontSize=12.sp)
  Text("Items at or below their minimum stock level (default minimum: 5).",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(top=5.dp,bottom=14.dp))
   Text(if(isOffline)"OFFLINE — using the last saved branch catalogue. Stock may have changed since it was saved." else "Using the branch catalogue loaded from the server.",color=if(isOffline)Color(0xFFFFD180)else Color(0xFF9EABC2),fontSize=11.sp,modifier=Modifier.padding(bottom=12.dp))
  if(lowItems.isEmpty()) {
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth()) {
    Text("No low-stock items found in the loaded catalogue.",color=TextSecondary,modifier=Modifier.padding(16.dp))
   }
  }
  lowItems.forEach { item ->
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) {
    Column(Modifier.padding(14.dp)) {
     Text(item.name,color=TextPrimary,fontWeight=FontWeight.SemiBold)
     Text("Available: "+item.stock+" "+item.uom+"  ·  Minimum: "+item.minStock+" "+item.uom,color=TextSecondary,fontSize=12.sp)
     Spacer(Modifier.height(8.dp))
     Button(onClick={onRequest(item.name)},modifier=Modifier.fillMaxWidth()){Text("REQUEST THIS ITEM")}
    }
   }
  }
 }
}

@Composable
private fun NativeCashierStockRequestsScreen(user:StaffUser,token:String,onBack:()->Unit,initialItemName:String="") {
 val scope= rememberCoroutineScope();val context=LocalContext.current
 var rows by remember { mutableStateOf(readOfficialCashierStockRequests(context,user)) }
 var offlineDrafts by remember{mutableStateOf(readOfflineCashierStockRequests(context,user))}
 var itemName by remember { mutableStateOf(initialItemName) };var quantity by remember { mutableStateOf("1") };var unit by remember { mutableStateOf("each") };var priority by remember { mutableStateOf("NORMAL") };var reason by remember { mutableStateOf("") }
 var busy by remember { mutableStateOf(false) };var offline by remember{mutableStateOf(!hasValidatedNetwork(context))}
 var message by remember { mutableStateOf("Your requests are linked to your assigned branch.") }
 fun refresh() { scope.launch { busy=true;offline=!hasValidatedNetwork(context);try {if(!offline){rows=loadCashierStockRequests(token);saveOfficialCashierStockRequests(context,user,rows);message="Official requests updated. Offline drafts remain separate until submitted."}else {rows=readOfficialCashierStockRequests(context,user);message=if(rows.isEmpty())"Offline: no previously cached official request history. New requests can be saved on this device." else "OFFLINE: showing previously loaded official requests. New drafts are listed separately."}} catch(e:Exception) {rows=readOfficialCashierStockRequests(context,user);message=(e.message?:"Could not refresh requests.")+" Showing saved official history if available."}finally{offlineDrafts=readOfflineCashierStockRequests(context,user);busy=false} } }
 fun saveDraft(name:String,qty:Double,u:String,p:String,why:String){
  val draft=OfflineCashierStockRequest(java.util.UUID.randomUUID().toString(),name.trim(),qty,u.trim().ifBlank{"each"},p,why.trim())
  offlineDrafts=offlineDrafts+draft;writeOfflineCashierStockRequests(context,user,offlineDrafts);message="Request saved securely on this device. It has NOT been sent to management."
 }
 fun submitDraft(draft:OfflineCashierStockRequest){
  if(draft.status=="CHECK_REQUIRED"){message="Check MY OFFICIAL REQUESTS first. This request may already have reached management.";return}
  if(!hasValidatedNetwork(context)){message="Connect to the internet before submitting this saved request.";return}
  scope.launch{busy=true;try{createCashierStockRequest(token,draft.itemName,draft.quantity,draft.unit,draft.priority,draft.reason);offlineDrafts=offlineDrafts.filterNot{it.localId==draft.localId};writeOfflineCashierStockRequests(context,user,offlineDrafts);rows=loadCashierStockRequests(token);message="Request submitted and confirmed by the server."}catch(e:Exception){offlineDrafts=offlineDrafts.map{if(it.localId==draft.localId)it.copy(status="CHECK_REQUIRED")else it};writeOfflineCashierStockRequests(context,user,offlineDrafts);message=(e.message?:"Submission outcome is uncertain.")+" The draft is now CHECK REQUIRED. Verify the official request list before retrying."}finally{busy=false}}
 }
 LaunchedEffect(token,user.id,user.branch){refresh()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Workspace",onBack);Text("STOCK REQUESTS",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.Bold)
  Text("Assigned branch: "+user.branch,color=TextSecondary,fontSize=11.sp)
  Text(message,color=if(offline)Color(0xFFFFD180)else Color(0xFF9EABC2),fontSize=12.sp)
  OutlinedTextField(itemName,{itemName=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Item name")})
  Spacer(Modifier.height(8.dp));OutlinedTextField(quantity,{quantity=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
  Spacer(Modifier.height(8.dp));OutlinedTextField(unit,{unit=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Unit (e.g. each, box, kg)")})
  Text("Priority",color=TextSecondary,fontSize=12.sp);Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("NORMAL","HIGH","URGENT").forEach{p->FilterChip(selected=priority==p,onClick={priority=p},label={Text(p)})}}
  OutlinedTextField(reason,{reason=it},Modifier.fillMaxWidth(),label={Text("Reason (optional)")},minLines=2)
  Button(onClick={
   val qty=quantity.toDoubleOrNull()
   if(itemName.trim().length<2||qty==null||!qty.isFinite()||qty<=0.0||qty>1000000.0)message="Enter an item name and a valid quantity."
   else if(!hasValidatedNetwork(context)){saveDraft(itemName,qty,unit,priority,reason);itemName="";quantity="1";reason=""}
   else scope.launch{busy=true;try{createCashierStockRequest(token,itemName,qty,unit,priority,reason);itemName="";quantity="1";reason="";rows=loadCashierStockRequests(token);message="Stock request submitted and confirmed by the server."}catch(e:Exception){saveDraft(itemName,qty,unit,priority,reason);offlineDrafts=offlineDrafts.map{if(it.localId==offlineDrafts.lastOrNull()?.localId)it.copy(status="CHECK_REQUIRED")else it};writeOfflineCashierStockRequests(context,user,offlineDrafts);message=(e.message?:"Submission outcome is uncertain.")+" A CHECK REQUIRED local draft was saved. Check official requests before retrying."}finally{busy=false}}
  },enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(offline)"SAVE REQUEST OFFLINE" else "SUBMIT STOCK REQUEST")}
  Spacer(Modifier.height(16.dp))
  if(offlineDrafts.isNotEmpty()){
   Text("SAVED ON THIS DEVICE — NOT SUBMITTED",color=Color(0xFF80520E),fontWeight=FontWeight.Bold)
   offlineDrafts.forEach{draft->Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Column(Modifier.padding(12.dp)){
    Text(draft.itemName,color=TextPrimary,fontWeight=FontWeight.SemiBold);Text(draft.quantity.toString()+" "+draft.unit+" · "+draft.priority+" · "+draft.status.replace('_',' '),color=if(draft.status=="CHECK_REQUIRED")Color(0xFFFFD180)else Color(0xFFB8C2D4),fontSize=12.sp)
    if(draft.status=="CHECK_REQUIRED")Text("Check official request history before retrying. Delete this local note only after confirming whether the request exists.",color=Color(0xFF80520E),fontSize=10.sp)
    if(draft.reason.isNotBlank())Text(draft.reason,color=TextSecondary,fontSize=11.sp)
    Button(onClick={submitDraft(draft)},enabled=!busy&&hasValidatedNetwork(context)&&draft.status=="PENDING_LOCAL",modifier=Modifier.fillMaxWidth()){Text("SUBMIT THIS SAVED REQUEST")}
   }}}
  }
  Spacer(Modifier.height(14.dp))
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("MY OFFICIAL REQUESTS",color=TextPrimary,fontWeight=FontWeight.Bold);TextButton(onClick={refresh()},enabled=!busy){Text("REFRESH")}}
  if(rows.isEmpty())Text(if(offline)"Official request history is unavailable offline unless previously loaded." else "No official requests found.",color=TextSecondary,modifier=Modifier.padding(12.dp))
  rows.forEach{requestRow->Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Column(Modifier.padding(13.dp)){
   Text(requestRow.itemName,color=TextPrimary,fontWeight=FontWeight.SemiBold);Text(requestRow.quantity.toString()+" "+requestRow.unit+" · "+requestRow.priority,color=TextSecondary,fontSize=12.sp);Text(requestRow.status.replace('_',' '),color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold)
  }}}
 }
}


private data class NativeBusinessDocument(val id:String,val number:String,val type:String,val status:String,val customer:String,val issueDate:String,val dueDate:String,val currency:String,val total:Double,val convertedTo:String="",val branch:String="",val payloadJson:String="")
private data class NativeDocumentLine(val name:String,val quantity:Double,val unit:String,val unitPrice:Double)
private data class NativeDocumentDraft(val id:String,val type:String,val customer:String,val issueDate:String,val dueDate:String,val currency:String,val lines:List<NativeDocumentLine>,val discount:Double,val status:String,val lastError:String="")
private fun documentPreferences(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_documents",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun documentDraftKey(user:StaffUser)="drafts:${user.id}:${user.branch}"
private fun readDocumentDrafts(context:android.content.Context,user:StaffUser):List<NativeDocumentDraft> {
 val raw=documentPreferences(context).getString(documentDraftKey(user),"[]") ?: "[]"
 val a=try{org.json.JSONArray(raw)}catch(_:Exception){org.json.JSONArray()}
 return (0 until a.length()).mapNotNull { i -> try { val o=a.getJSONObject(i);NativeDocumentDraft(o.getString("id"),o.getString("type"),o.getString("customer"),o.getString("issueDate"),o.getString("dueDate"),o.getString("currency"),(o.optJSONArray("lines")?.let{a->(0 until a.length()).mapNotNull{j->a.optJSONObject(j)?.let{x->NativeDocumentLine(x.optString("name"),x.optDouble("quantity"),x.optString("unit","each"),x.optDouble("unitPrice"))}}} ?: listOf(NativeDocumentLine(o.optString("itemName"),o.optDouble("quantity"),o.optString("unit","each"),o.optDouble("unitPrice")))),o.getDouble("discount"),o.getString("status"),o.optString("lastError")) }catch(_:Exception){null} }
}
private fun writeDocumentDrafts(context:android.content.Context,user:StaffUser,rows:List<NativeDocumentDraft>) {
 val a=org.json.JSONArray()
 rows.forEach { x -> a.put(JSONObject().put("id",x.id).put("type",x.type).put("customer",x.customer).put("issueDate",x.issueDate).put("dueDate",x.dueDate).put("currency",x.currency).put("lines",org.json.JSONArray().also{a->x.lines.forEach{line->a.put(JSONObject().put("name",line.name).put("quantity",line.quantity).put("unit",line.unit).put("unitPrice",line.unitPrice))}}).put("discount",x.discount).put("status",x.status).put("lastError",x.lastError)) }
 documentPreferences(context).edit().putString(documentDraftKey(user),a.toString()).apply()
}
private suspend fun loadBusinessDocuments(token:String,branch:String):List<NativeBusinessDocument> = withContext(Dispatchers.IO) {
 val encoded=java.net.URLEncoder.encode(branch,"UTF-8")
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/documents?branch="+encoded).header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val a=JSONObject(raw).optJSONArray("documents") ?: org.json.JSONArray()
  (0 until a.length()).mapNotNull { i -> val o=a.optJSONObject(i) ?: return@mapNotNull null;val p=o.optJSONObject("payload") ?: JSONObject()
   NativeBusinessDocument(o.optString("id",p.optString("id")),o.optString("doc_number",p.optString("number")),o.optString("doc_type",p.optString("type")),o.optString("status",p.optString("status")),p.optString("customer"),p.optString("issueDate"),p.optString("dueDate"),p.optString("currency","USD"),p.optDouble("total"),p.optString("convertedTo"),o.optString("branch",p.optString("branch")),p.toString())
  }
 }
}
private data class NativeDocumentPendingAction(val action:String,val id:String,val number:String)
private fun documentRegisterKey(user:StaffUser)="register:${user.id}:${user.branch}"
private fun documentActionsKey(user:StaffUser)="pending-actions:${user.id}:${user.branch}"
private fun readCachedDocumentRegister(context:android.content.Context,user:StaffUser):List<NativeBusinessDocument>{
 val raw=documentPreferences(context).getString(documentRegisterKey(user),"[]")?: "[]";val a=try{org.json.JSONArray(raw)}catch(_:Exception){org.json.JSONArray()}
 return (0 until a.length()).mapNotNull{i->try{val o=a.getJSONObject(i);NativeBusinessDocument(o.getString("id"),o.getString("number"),o.getString("type"),o.getString("status"),o.getString("customer"),o.getString("issueDate"),o.getString("dueDate"),o.getString("currency"),o.getDouble("total"),o.optString("convertedTo"),o.optString("branch"),o.optString("payloadJson"))}catch(_:Exception){null}}
}
private fun cacheDocumentRegister(context:android.content.Context,user:StaffUser,rows:List<NativeBusinessDocument>){
 val a=org.json.JSONArray();rows.forEach{x->a.put(JSONObject().put("id",x.id).put("number",x.number).put("type",x.type).put("status",x.status).put("customer",x.customer).put("issueDate",x.issueDate).put("dueDate",x.dueDate).put("currency",x.currency).put("total",x.total).put("convertedTo",x.convertedTo).put("branch",x.branch).put("payloadJson",x.payloadJson))}
 documentPreferences(context).edit().putString(documentRegisterKey(user),a.toString()).apply()
}
private fun readPendingDocumentActions(context:android.content.Context,user:StaffUser):List<NativeDocumentPendingAction>{
 val a=try{org.json.JSONArray(documentPreferences(context).getString(documentActionsKey(user),"[]")?:"[]")}catch(_:Exception){org.json.JSONArray()}
 return (0 until a.length()).mapNotNull{i->try{val o=a.getJSONObject(i);NativeDocumentPendingAction(o.getString("action"),o.getString("id"),o.optString("number"))}catch(_:Exception){null}}
}
private fun writePendingDocumentActions(context:android.content.Context,user:StaffUser,rows:List<NativeDocumentPendingAction>){
 val a=org.json.JSONArray();rows.forEach{x->a.put(JSONObject().put("action",x.action).put("id",x.id).put("number",x.number))}
 documentPreferences(context).edit().putString(documentActionsKey(user),a.toString()).apply()
}


private fun enqueueOfflineDocumentActionsSync(context:android.content.Context,user:StaffUser){
 val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
 val work=OneTimeWorkRequestBuilder<OfflineDocumentActionsSyncWorker>().setInputData(androidx.work.workDataOf("userId" to user.id,"branch" to user.branch)).setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
 WorkManager.getInstance(context).enqueueUniqueWork("wimbrooke-document-actions-"+user.id+"-"+user.branch,ExistingWorkPolicy.REPLACE,work)
}
class OfflineDocumentActionsSyncWorker(appContext:android.content.Context,params:WorkerParameters):CoroutineWorker(appContext,params){
 override suspend fun doWork():Result{
  val key=try{MasterKey.Builder(applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()}catch(_:Exception){return Result.retry()}
  val token=try{EncryptedSharedPreferences.create(applicationContext,"wimbrooke_session",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM).getString("token",null)}catch(_:Exception){null}?:return Result.retry()
  val expectedUserId=inputData.getString("userId")?.takeIf{it.isNotBlank()}?:return Result.failure()
  val expectedBranch=inputData.getString("branch")?.takeIf{it.isNotBlank()}?:return Result.failure()
  val authenticated=try{getCurrentUser(token)}catch(e:Exception){return if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429)) Result.failure() else Result.retry()}
  if(authenticated.id!=expectedUserId || (authenticated.role!="admin" && !authenticated.branch.equals(expectedBranch,true)))return Result.retry()
  val staff=readCachedStaffUser(applicationContext)?:return Result.retry()
  if(staff.id!=expectedUserId || (staff.role!="admin" && !staff.branch.equals(expectedBranch,true)))return Result.retry()
  var pending=readPendingDocumentActions(applicationContext,staff)
  if(pending.isEmpty())return Result.success()
  for(action in pending.toList()){
   try{
    var register=loadBusinessDocuments(token,staff.branch)
    if(action.action=="DELETE"){
     if(register.any{it.id==action.id})removeNativeBusinessDocument(token,action.id)
     register=loadBusinessDocuments(token,staff.branch)
     if(register.any{it.id==action.id})return Result.retry()
    }else if(action.action=="CONVERT"){
     val source=register.firstOrNull{it.id==action.id}?:return Result.retry()
     if(source.convertedTo.isBlank()){
      try{convertNativeBusinessQuote(token,action.id)}catch(_:Exception){
       register=loadBusinessDocuments(token,staff.branch)
       if(register.firstOrNull{it.id==action.id}?.convertedTo.isNullOrBlank())return Result.retry()
      }
     }
     register=loadBusinessDocuments(token,staff.branch)
     if(register.firstOrNull{it.id==action.id}?.convertedTo.isNullOrBlank())return Result.retry()
    }
    val latest=readPendingDocumentActions(applicationContext,staff)
    pending=latest.filterNot{it.action==action.action&&it.id==action.id&&it.number==action.number}
    writePendingDocumentActions(applicationContext,staff,pending)
    cacheDocumentRegister(applicationContext,staff,register)
   }catch(_:Exception){return Result.retry()}
  }
  return if(readPendingDocumentActions(applicationContext,staff).isEmpty())Result.success() else Result.retry()
 }
}
private suspend fun convertNativeBusinessQuote(token:String,id:String):NativeBusinessDocument = withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/documents/"+java.net.URLEncoder.encode(id,"UTF-8")+"/convert").header("Authorization","Bearer "+token).post("{}".toRequestBody(jsonType)).build()
 request(req){raw->val root=JSONObject(raw);val o=root.optJSONObject("document")?:root;val payload=o.optJSONObject("payload")?:o
  val number=payload.optString("number",o.optString("number",o.optString("doc_number")))
  val docId=payload.optString("id",o.optString("id"))
  if(number.isBlank()||docId.isBlank())throw IOException("The server did not confirm the new invoice number.")
  NativeBusinessDocument(docId,number,"INVOICE",payload.optString("status","ISSUED"),payload.optString("customer"),payload.optString("issueDate"),payload.optString("dueDate"),payload.optString("currency","USD"),payload.optDouble("total"),"",payload.optString("branch"),payload.toString())
 }
}
private suspend fun removeNativeBusinessDocument(token:String,id:String) = withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/documents/"+java.net.URLEncoder.encode(id,"UTF-8")).header("Authorization","Bearer "+token).delete().build()
 request(req){raw->JSONObject(raw)}
}
private suspend fun submitBusinessDocumentDraft(token:String,branch:String,draft:NativeDocumentDraft):NativeBusinessDocument = withContext(Dispatchers.IO) {
 val payloadLines=org.json.JSONArray();var lineTotal=0.0
 draft.lines.forEach{line->val total=kotlin.math.round(line.quantity*line.unitPrice*100.0)/100.0;lineTotal+=total;payloadLines.put(JSONObject().put("name",line.name.trim()).put("description","").put("qty",line.quantity).put("unit",line.unit).put("unitPrice",line.unitPrice).put("total",total))}
 lineTotal=kotlin.math.round(lineTotal*100.0)/100.0
 val discount=draft.discount.coerceIn(0.0,lineTotal)
 val payload=JSONObject().put("type",draft.type).put("customer",draft.customer.trim()).put("customerPhone","").put("customerEmail","").put("issueDate",draft.issueDate).put("dueDate",draft.dueDate).put("currency",draft.currency)
  .put("lines",payloadLines).put("subtotal",lineTotal).put("discount",discount).put("total",kotlin.math.round((lineTotal-discount)*100.0)/100.0)
 val encoded=java.net.URLEncoder.encode(branch,"UTF-8")
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/documents?branch="+encoded).header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
 request(req) { raw ->
  val root=JSONObject(raw);val o=root.optJSONObject("document") ?: root;val id=o.optString("id");val number=o.optString("number",o.optString("doc_number"))
  if(id.isBlank()||number.isBlank()) throw IOException("The server did not confirm the document ID and official number.")
  val p=o.optJSONObject("payload") ?: JSONObject()
  NativeBusinessDocument(id,number,o.optString("doc_type",draft.type),o.optString("status","ISSUED"),p.optString("customer",draft.customer),p.optString("issueDate",draft.issueDate),p.optString("dueDate",draft.dueDate),p.optString("currency",draft.currency),p.optDouble("total",lineTotal-discount),"",branch,p.toString())
 }
}

private fun createNativeBusinessDocumentPdf(context:android.content.Context,doc:NativeBusinessDocument):ByteArray {
 val payload=JSONObject(doc.payloadJson)
 val width=595;val height=842;val left=42f;val right=553f;val bottom=790f
 val pdf=PdfDocument();val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 val ink=android.graphics.Color.rgb(18,24,38);val muted=android.graphics.Color.rgb(92,104,122)
 val blue=android.graphics.Color.rgb(0,34,120);val pale=android.graphics.Color.rgb(240,244,250)
 var pageNo=0;var page:PdfDocument.Page?=null;var canvas:android.graphics.Canvas?=null;var y=0f
 fun style(size:Float,bold:Boolean=false,color:Int=ink,align:Paint.Align=Paint.Align.LEFT){paint.textSize=size;paint.typeface=android.graphics.Typeface.create("sans-serif",if(bold)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL);paint.color=color;paint.textAlign=align}
 fun newPage(first:Boolean=false){
  if(page!=null)pdf.finishPage(page!!)
  pageNo++;page=pdf.startPage(PdfDocument.PageInfo.Builder(width,height,pageNo).create());canvas=page!!.canvas;y=42f
  if(first){
   try{val logo=context.getDrawable(R.drawable.wimbrooke_logo);if(logo!=null){logo.setBounds(left.toInt(),18,112,80);logo.draw(canvas!!)}}catch(_:Exception){}
   style(15f,true);canvas!!.drawText("WIMBROOKE INVESTMENTS (PVT) LTD",126f,39f,paint)
   style(8f,false,muted);canvas!!.drawText("OFFICIAL BUSINESS DOCUMENT",126f,55f,paint)
   paint.color=blue;canvas!!.drawRect(left,91f,right,94f,paint);y=124f
   val heading=if(doc.type.equals("QUOTE",true)||doc.type.equals("QUOTATION",true))"QUOTATION" else "INVOICE"
   style(20f,true,blue);canvas!!.drawText(heading,left,y,paint);y+=26f
   style(10f,true);canvas!!.drawText("DOCUMENT NO.",left,y,paint);style(11f,true,blue);style(11f,true,blue,Paint.Align.RIGHT);canvas!!.drawText(doc.number,right,y,paint);y+=22f
   style(9f,false,muted);canvas!!.drawText("STATUS: "+doc.status.replace('_',' '),left,y,paint);y+=24f
   paint.color=pale;canvas!!.drawRoundRect(left,y-13f,right,y+62f,7f,7f,paint)
   style(8f,true,muted);canvas!!.drawText("BILL TO",left+12f,y+3f,paint)
   style(11f,true);canvas!!.drawText(doc.customer.take(75),left+12f,y+20f,paint)
   style(8.5f,false,muted);canvas!!.drawText("Branch: "+doc.branch.take(65),left+12f,y+37f,paint)
   canvas!!.drawText("Issue date: "+doc.issueDate+"     Due date: "+doc.dueDate,left+12f,y+51f,paint);y+=91f
  }else{
   style(9f,true,muted);canvas!!.drawText("WIMBROOKE INVESTMENTS  ·  "+doc.number,left,y,paint);y+=25f
  }
 }
 fun ensure(space:Float){if(y+space>bottom){newPage(false)}}
 fun line(value:String,size:Float=9f,bold:Boolean=false,color:Int=ink){ensure(size+8f);style(size,bold,color);canvas!!.drawText(value.take(115),left,y,paint);y+=size+7f}
 fun wrapped(value:String,maxChars:Int=92,size:Float=9f){
  val words=value.split(Regex("\\s+"));var row=""
  words.forEach{word->if(row.isNotEmpty()&&(row+" "+word).length>maxChars){line(row,size);row=word}else row=if(row.isEmpty())word else row+" "+word}
  if(row.isNotEmpty())line(row,size)
 }
 newPage(true)
 line("ITEM / SERVICE",9f,true,muted)
 val qtyX=left+350f;val priceX=left+425f
 style(8f,true,muted);canvas!!.drawText("QTY",qtyX,y,paint);canvas!!.drawText("UNIT PRICE",priceX,y,paint);style(8f,true,muted,Paint.Align.RIGHT);canvas!!.drawText("TOTAL",right,y,paint);y+=12f
 paint.color=blue;canvas!!.drawRect(left,y,right,y+1.2f,paint);y+=14f
 val rows=payload.optJSONArray("lines")?:payload.optJSONArray("items")?:org.json.JSONArray()
 for(i in 0 until rows.length()){
  val item=rows.optJSONObject(i)?:continue
  ensure(34f)
  val name=item.optString("name",item.optString("description","Item / service"))
  style(9f,true);canvas!!.drawText(name.take(48),left,y,paint)
  style(8.5f);canvas!!.drawText(String.format(java.util.Locale.US,"%.2f",item.optDouble("qty",item.optDouble("quantity",0.0))),qtyX,y,paint)
  canvas!!.drawText(String.format(java.util.Locale.US,"%.2f",item.optDouble("unitPrice",item.optDouble("price",0.0))),priceX,y,paint)
  style(8.5f,true,ink,Paint.Align.RIGHT);canvas!!.drawText(String.format(java.util.Locale.US,"%.2f",item.optDouble("total",item.optDouble("lineTotal",0.0))),right,y,paint);y+=18f
  val desc=item.optString("description");if(desc.isNotBlank()&&desc!=name){style(7.5f,false,muted);canvas!!.drawText(desc.take(90),left,y,paint);y+=12f}
 }
 ensure(125f);y+=12f;paint.color=pale;canvas!!.drawRoundRect(left+300f,y-12f,right,y+96f,6f,6f,paint)
 val currency=doc.currency
 fun totalRow(label:String,value:Double,bold:Boolean=false){
  style(if(bold)11f else 9f,bold,if(bold)blue else ink)
  canvas!!.drawText(label,left+312f,y,paint)
  style(if(bold)11f else 9f,bold,if(bold)blue else ink,Paint.Align.RIGHT)
  canvas!!.drawText(currency+" "+String.format(java.util.Locale.US,"%,.2f",value),right-10f,y,paint);y+=19f
 }
 totalRow("SUBTOTAL",payload.optDouble("subtotal",doc.total+payload.optDouble("discount")))
 totalRow("DISCOUNT",payload.optDouble("discount"))
 totalRow("TOTAL",doc.total,true)
 y+=28f
 val notes=payload.optString("notes",payload.optString("terms"))
 if(notes.isNotBlank()){line("NOTES / TERMS",9f,true,blue);wrapped(notes)}
 ensure(35f);paint.color=muted;paint.strokeWidth=.7f;canvas!!.drawLine(left,bottom,right,bottom,paint)
 style(7.5f,false,muted);canvas!!.drawText("Generated from Wimbrooke document register",left,bottom+16f,paint)
 style(7.5f,false,muted,Paint.Align.RIGHT);canvas!!.drawText("Page "+pageNo,right,bottom+16f,paint)
 if(page!=null)pdf.finishPage(page!!)
 val out=ByteArrayOutputStream();pdf.writeTo(out);pdf.close();return out.toByteArray()
}

@Composable
private fun NativeDocumentsScreen(user:StaffUser,token:String,onBack:()->Unit) {
 val context=LocalContext.current;val scope= rememberCoroutineScope()
 var documents by remember { mutableStateOf(readCachedDocumentRegister(context,user)) }
 var drafts by remember { mutableStateOf(readDocumentDrafts(context,user)) }
 var busy by remember { mutableStateOf(false) };var showForm by remember { mutableStateOf(false) }
 var reconciliation by remember { mutableStateOf<Map<String,List<NativeBusinessDocument>>>(emptyMap()) };var pendingDelete by remember { mutableStateOf<NativeBusinessDocument?>(null) };var pendingActions by remember { mutableStateOf(readPendingDocumentActions(context,user)) }
 var type by remember { mutableStateOf("QUOTE") };var customer by remember { mutableStateOf("") }
 var issueDate by remember { mutableStateOf(java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).format(java.util.Date())) };var dueDate by remember { mutableStateOf(issueDate) }
 var currency by remember { mutableStateOf("USD") };var lines by remember { mutableStateOf(listOf(NativeDocumentLine("","1".toDouble(),"each",0.0))) };var discount by remember { mutableStateOf("0.00") }
 var message by remember { mutableStateOf("Documents are branch-scoped. Offline documents remain local drafts until submitted online.") }
 var pendingDocumentPdf by remember { mutableStateOf<ByteArray?>(null) }
 val documentPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri:Uri? ->
  val bytes=pendingDocumentPdf;pendingDocumentPdf=null
  if(uri!=null&&bytes!=null) scope.launch { try { withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected PDF destination.")};message="Document PDF saved successfully." } catch(e:Exception){message=e.message?:"Could not save document PDF."} }
 }
 fun exportDocumentPdf(doc:NativeBusinessDocument){
  try {
   if(doc.payloadJson.isBlank())throw IOException("Full document details are not in the saved copy. Refresh the document register while online, then download again.")
   val bytes=createNativeBusinessDocumentPdf(context,doc)
   pendingDocumentPdf=bytes
   val kind=if(doc.type.equals("QUOTE",true)||doc.type.equals("QUOTATION",true))"Quotation" else "Invoice"
   val safe=doc.number.ifBlank{doc.id}.replace(Regex("[^A-Za-z0-9_-]"),"_")
   documentPdfLauncher.launch("Wimbrooke-"+kind+"-"+safe+".pdf")
  }catch(e:Exception){message=e.message?:"Could not prepare document PDF."}
 }
 fun refresh(){scope.launch{busy=true;try{
 if(!hasValidatedNetwork(context)){documents=readCachedDocumentRegister(context,user);pendingActions=readPendingDocumentActions(context,user);message="OFFLINE: showing the last saved register. New drafts and action requests are stored securely on this device.";return@launch}
 var latest=loadBusinessDocuments(token,user.branch)
 val remaining=mutableListOf<NativeDocumentPendingAction>()
 for(action in readPendingDocumentActions(context,user)){
  try{
   if(action.action=="DELETE"){removeNativeBusinessDocument(token,action.id)}
   else if(action.action=="CONVERT"){
    val source=latest.firstOrNull{it.id==action.id}
    if(source==null)remaining.add(action) else if(source.convertedTo.isBlank())convertNativeBusinessQuote(token,action.id)
   }
  }catch(e:Exception){
   val verified=try{loadBusinessDocuments(token,user.branch)}catch(_:Exception){latest}
   val present=verified.any{it.id==action.id}
   val completed=if(action.action=="DELETE")!present else verified.firstOrNull{it.id==action.id}?.convertedTo?.isNotBlank()==true
   if(!completed)remaining.add(action)
   latest=verified
  }
 }
 pendingActions=remaining;writePendingDocumentActions(context,user,remaining)
 latest=loadBusinessDocuments(token,user.branch);documents=latest;cacheDocumentRegister(context,user,latest)
 message=if(remaining.isEmpty())"Document register synchronized. All queued actions were checked." else "${remaining.size} document action(s) still need server confirmation."
 }catch(e:Exception){documents=readCachedDocumentRegister(context,user);message="Showing saved register. Sync when internet returns. "+(e.message?:"") }finally{busy=false}}}
 LaunchedEffect(token,user.branch){refresh()}
 LaunchedEffect(token,user.branch,pendingActions){while(pendingActions.isNotEmpty()){kotlinx.coroutines.delay(5000);if(hasValidatedNetwork(context)&&!busy)refresh()}}
 val subtotal=lines.sumOf{it.quantity*it.unitPrice};val discountValue=discount.toDoubleOrNull()?:0.0
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Workspace",onBack);Text("QUOTATIONS & INVOICES",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.Bold);Text("Assigned branch: "+user.branch,color=TextSecondary,fontSize=12.sp);Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  if(!showForm){
   Button(onClick={showForm=true},modifier=Modifier.fillMaxWidth()){Text("＋ NEW QUOTATION / INVOICE")};OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("REFRESH DOCUMENT REGISTER")}
   Text("SERVER DOCUMENTS",color=TextSecondary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=14.dp,bottom=6.dp));if(pendingActions.isNotEmpty())Text(pendingActions.size.toString()+" action(s) queued securely for automatic sync when internet returns.",color=Color(0xFF80520E),fontSize=11.sp)
   if(documents.isEmpty())Text("No issued documents are currently loaded.",color=TextSecondary,modifier=Modifier.padding(10.dp))
   documents.forEach{doc->Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Column(Modifier.padding(13.dp)){Text(doc.number.ifBlank{doc.id},color=TextPrimary,fontWeight=FontWeight.Bold);Text(doc.type+" · "+doc.status,color=TextSecondary,fontSize=11.sp);if(pendingActions.any{it.id==doc.id})Text("PENDING SYNC — "+pendingActions.filter{it.id==doc.id}.joinToString{it.action},color=Color(0xFF80520E),fontSize=11.sp);Text(doc.customer+" · "+doc.issueDate,color=TextSecondary,fontSize=12.sp);Text(doc.currency+" "+String.format(java.util.Locale.US,"%.2f",doc.total),color=TextPrimary,fontWeight=FontWeight.Bold);OutlinedButton(onClick={exportDocumentPdf(doc)},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(doc.type.equals("QUOTE",true)||doc.type.equals("QUOTATION",true))"DOWNLOAD QUOTATION PDF" else "DOWNLOAD INVOICE PDF")};if(doc.type=="QUOTE"&&doc.convertedTo.isBlank()&&pendingActions.none{it.id==doc.id&&it.action=="CONVERT"})Button(onClick={if(!hasValidatedNetwork(context)){val next=pendingActions+NativeDocumentPendingAction("CONVERT",doc.id,doc.number);pendingActions=next;writePendingDocumentActions(context,user,next);enqueueOfflineDocumentActionsSync(context,user);message="CONVERSION QUEUED — PENDING SYNC. The official invoice number will be assigned by the server."}else scope.launch{busy=true;try{val created=convertNativeBusinessQuote(token,doc.id);documents=loadBusinessDocuments(token,user.branch);cacheDocumentRegister(context,user,documents);message="Invoice "+created.number+" was created from quotation "+doc.number+"."}catch(e:Exception){message=e.message?:"Quotation conversion failed."}finally{busy=false}}},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(!hasValidatedNetwork(context))"QUEUE CONVERSION — OFFLINE" else "CONVERT TO INVOICE")};OutlinedButton(onClick={pendingDelete=doc},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("REMOVE DOCUMENT")}}}}
   Text("SAVED ON THIS DEVICE",color=TextSecondary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=16.dp,bottom=6.dp))
   if(drafts.isEmpty())Text("No local document drafts.",color=TextSecondary,modifier=Modifier.padding(10.dp))
   drafts.forEach{draft->Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Column(Modifier.padding(13.dp)){
    Text(draft.type+" · "+draft.customer,color=TextPrimary,fontWeight=FontWeight.Bold);Text(draft.lines.joinToString(" · "){it.name+" × "+it.quantity}+" · "+draft.status,color=TextSecondary,fontSize=11.sp);if(draft.lastError.isNotBlank())Text(draft.lastError,color=Color(0xFFB42318),fontSize=11.sp)
    if(draft.status=="LOCAL DRAFT") Button(onClick={if(!hasValidatedNetwork(context)){message="Saved safely on this device. Connect to the internet to issue it."}else scope.launch{busy=true;val changed=drafts.map{if(it.id==draft.id)it.copy(status="SUBMISSION OUTCOME UNKNOWN",lastError="Submission started. Check the server register if the response is lost.")else it};drafts=changed;writeDocumentDrafts(context,user,changed)
     try{val result=submitBusinessDocumentDraft(token,user.branch,draft);val remaining=drafts.filter{it.id!=draft.id};drafts=remaining;writeDocumentDrafts(context,user,remaining);documents=listOf(result)+documents;reconciliation=reconciliation-draft.id;message="Document "+result.number+" was confirmed by the server."}
     catch(e:Exception){val revised=drafts.map{if(it.id==draft.id)it.copy(status="SUBMISSION OUTCOME UNKNOWN",lastError=e.message?:"Check the register before retrying.")else it};drafts=revised;writeDocumentDrafts(context,user,revised);message=e.message?:"Submission needs review."}finally{busy=false}
    }},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth()){Text(if(hasValidatedNetwork(context))"SUBMIT ONLINE" else "SAVED OFFLINE — WAITING FOR INTERNET")}
    else {
     OutlinedButton(onClick={scope.launch{busy=true;try{val latest=loadBusinessDocuments(token,user.branch);documents=latest;val expected= (draft.lines.sumOf{it.quantity*it.unitPrice}-draft.discount).coerceAtLeast(0.0);val matches=latest.filter{it.type.equals(draft.type,true)&&it.customer.trim().equals(draft.customer.trim(),true)&&it.issueDate==draft.issueDate&&it.currency.equals(draft.currency,true)&&kotlin.math.abs(it.total-expected)<0.011};reconciliation=reconciliation+(draft.id to matches);message=if(matches.isEmpty())"No exact register match found. The draft remains blocked from resubmission; check the register again or ask an administrator to verify."else "Possible matching server document(s) found below. Compare the official number before taking further action."}catch(e:Exception){message=e.message?:"Could not check the server register."}finally{busy=false}}},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("CHECK SERVER REGISTER — DO NOT RESEND")}
     reconciliation[draft.id]?.let{matches->if(matches.isEmpty())Text("No exact match for type, customer, issue date, currency and total.",color=Color(0xFF80520E),fontSize=11.sp)else matches.forEach{match->Text("POSSIBLE MATCH: "+match.number+" · "+match.type+" · "+match.status+" · "+match.currency+" "+String.format(java.util.Locale.US,"%.2f",match.total),color=TextSecondary,fontSize=11.sp)}}
    }
   }}}
  }else{
   TextButton(onClick={showForm=false}){Text("‹ BACK TO DOCUMENT REGISTER")};Text("NEW DOCUMENT",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=17.sp)
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=type=="QUOTE",onClick={type="QUOTE"},label={Text("QUOTATION")});FilterChip(selected=type=="INVOICE",onClick={type="INVOICE"},label={Text("INVOICE")})}
    OutlinedTextField(customer,{customer=it.take(160)},Modifier.fillMaxWidth(),label={Text("Customer name")},singleLine=true);OutlinedButton(onClick={val initial=runCatching{java.time.LocalDate.parse(issueDate)}.getOrElse{java.time.LocalDate.now()};android.app.DatePickerDialog(context,{_,year,month,day->issueDate=java.time.LocalDate.of(year,month+1,day).toString();if(runCatching{java.time.LocalDate.parse(dueDate)}.getOrNull()?.isBefore(java.time.LocalDate.parse(issueDate))==true)dueDate=issueDate},initial.year,initial.monthValue-1,initial.dayOfMonth).show()},modifier=Modifier.fillMaxWidth()){Text("ISSUE DATE · "+issueDate)};OutlinedButton(onClick={val initial=runCatching{java.time.LocalDate.parse(dueDate)}.getOrElse{runCatching{java.time.LocalDate.parse(issueDate)}.getOrElse{java.time.LocalDate.now()}};android.app.DatePickerDialog(context,{_,year,month,day->dueDate=java.time.LocalDate.of(year,month+1,day).toString()},initial.year,initial.monthValue-1,initial.dayOfMonth).show()},modifier=Modifier.fillMaxWidth()){Text("DUE DATE · "+dueDate)}
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=currency=="USD",onClick={currency="USD"},label={Text("USD")});FilterChip(selected=currency=="ZiG",onClick={currency="ZiG"},label={Text("ZiG")})}
   lines.forEachIndexed{index,line->Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Column(Modifier.padding(10.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("LINE "+(index+1),color=TextSecondary,fontWeight=FontWeight.Bold);if(lines.size>1)TextButton(onClick={lines=lines.filterIndexed{j,_->j!=index}}){Text("REMOVE")}};OutlinedTextField(line.name,{v->lines=lines.mapIndexed{j,x->if(j==index)x.copy(name=v.take(180))else x}},Modifier.fillMaxWidth(),label={Text("Item / service description")});OutlinedTextField(line.quantity.toString(),{v->val n=v.toDoubleOrNull();if(n!=null)lines=lines.mapIndexed{j,x->if(j==index)x.copy(quantity=n)else x}},Modifier.fillMaxWidth(),label={Text("Quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(line.unit,{v->lines=lines.mapIndexed{j,x->if(j==index)x.copy(unit=v.take(30))else x}},Modifier.fillMaxWidth(),label={Text("Unit")});OutlinedTextField(line.unitPrice.toString(),{v->val n=v.toDoubleOrNull();if(n!=null)lines=lines.mapIndexed{j,x->if(j==index)x.copy(unitPrice=n)else x}},Modifier.fillMaxWidth(),label={Text("Unit price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}}};OutlinedButton(onClick={if(lines.size<100)lines=lines+NativeDocumentLine("",1.0,"each",0.0)},enabled=lines.size<100,modifier=Modifier.fillMaxWidth()){Text("＋ ADD ANOTHER LINE (MAX 100)") };OutlinedTextField(discount,{discount=it},Modifier.fillMaxWidth(),label={Text("Discount")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
   Text("Subtotal: "+String.format(java.util.Locale.US,"%.2f",subtotal)+" · Total: "+String.format(java.util.Locale.US,"%.2f",(subtotal-discountValue).coerceAtLeast(0.0)),color=TextSecondary,fontWeight=FontWeight.Bold)
   Button(onClick={val parsedIssueDate=runCatching{java.time.LocalDate.parse(issueDate)}.getOrNull();val parsedDueDate=runCatching{java.time.LocalDate.parse(dueDate)}.getOrNull();if(customer.trim().isEmpty()||parsedIssueDate==null||parsedDueDate==null||parsedDueDate.isBefore(parsedIssueDate)||lines.isEmpty()||lines.size>100||lines.any{it.name.trim().isEmpty()||it.quantity<=0.0||!it.quantity.isFinite()||it.unitPrice<0.0||!it.unitPrice.isFinite()}||discountValue<0.0||!discountValue.isFinite())message="Check the customer, valid dates (due date cannot be before issue date), every line, quantity, price and discount."else{val draft=NativeDocumentDraft("local-document-"+java.util.UUID.randomUUID(),type,customer.trim(),issueDate,dueDate,currency,lines.map{it.copy(unit=it.unit.ifBlank{"each"})},discountValue.coerceAtMost(subtotal),"LOCAL DRAFT");drafts=drafts+draft;writeDocumentDrafts(context,user,drafts);showForm=false;message="Saved securely on this device. No official document number has been assigned."}},modifier=Modifier.fillMaxWidth()){Text("SAVE LOCAL DRAFT")}
   Text("A local draft is not an issued document. The official number is assigned only by the server after successful submission.",color=TextSecondary,fontSize=11.sp)
  }
 }
 if(pendingDelete!=null) AlertDialog(onDismissRequest={pendingDelete=null},title={Text("Remove document?")},text={Text(if(hasValidatedNetwork(context))"This permanently removes "+pendingDelete!!.type+" "+pendingDelete!!.number+" from the branch register. This cannot be undone." else "This queues the removal securely. The server document remains until the removal is confirmed after internet returns.")},confirmButton={TextButton(onClick={val target=pendingDelete!!;pendingDelete=null;scope.launch{busy=true;try{if(hasValidatedNetwork(context)){removeNativeBusinessDocument(token,target.id);documents=documents.filterNot{it.id==target.id};cacheDocumentRegister(context,user,documents);message="Document "+target.number+" was removed by the server."}else{val next=pendingActions+NativeDocumentPendingAction("DELETE",target.id,target.number);pendingActions=next;writePendingDocumentActions(context,user,next);enqueueOfflineDocumentActionsSync(context,user);message="REMOVAL QUEUED — PENDING SYNC. The document remains on the server until confirmed online."}}catch(e:Exception){message=e.message?:"Could not remove document."}finally{busy=false}}}){Text(if(hasValidatedNetwork(context))"REMOVE" else "QUEUE REMOVAL")}},dismissButton={TextButton(onClick={pendingDelete=null}){Text("CANCEL")}})

}


private data class NativeManagedStockRequest(val id:String,val itemName:String,val quantity:Double,val unit:String,val branch:String,val requestedBy:String,val createdAt:String,val priority:String,val reason:String,val status:String,val managementNote:String)
private fun stockRequestCache(context:android.content.Context):android.content.SharedPreferences {
 val key=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
 return EncryptedSharedPreferences.create(context,"wimbrooke_manager_stock_requests",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
}
private fun stockRequestCacheKey(user:StaffUser)="requests:${user.id}:${user.branch}"
private data class PendingStockRequestUpdate(val id:String,val quantity:Double,val note:String,val status:String?)
private fun pendingStockRequestUpdates(context:android.content.Context,user:StaffUser):List<PendingStockRequestUpdate> = try {
 val raw=stockRequestCache(context).getString("pending:"+user.id+":"+user.branch,"[]")?:"[]"
 val a=org.json.JSONArray(raw);(0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{o->PendingStockRequestUpdate(o.optString("id"),o.optDouble("quantity"),o.optString("note"),o.optString("status").takeIf{it.isNotBlank()})}}
} catch(_:Exception){emptyList()}
private fun savePendingStockRequestUpdates(context:android.content.Context,user:StaffUser,rows:List<PendingStockRequestUpdate>) {
 val a=org.json.JSONArray();rows.forEach{x->a.put(JSONObject().put("id",x.id).put("quantity",x.quantity).put("note",x.note).put("status",x.status?: ""))}
 stockRequestCache(context).edit().putString("pending:"+user.id+":"+user.branch,a.toString()).apply()
}
private fun readCachedManagedStockRequests(context:android.content.Context,user:StaffUser):List<NativeManagedStockRequest> = try {
 val raw=stockRequestCache(context).getString(stockRequestCacheKey(user),null) ?: return emptyList()
 val a=org.json.JSONArray(raw)
 (0 until a.length()).mapNotNull{i->
  val o=a.optJSONObject(i)?:return@mapNotNull null
  NativeManagedStockRequest(o.optString("id"),o.optString("item_name"),o.optDouble("quantity"),o.optString("unit","each"),o.optString("branch",user.branch),o.optString("requested_by_name"),o.optString("created_at"),o.optString("priority","NORMAL"),o.optString("reason"),o.optString("status","PENDING"),o.optString("management_note"))
 }
} catch(_:Exception){emptyList()}

private suspend fun loadManagedStockRequests(context:android.content.Context,user:StaffUser,token:String):Pair<List<NativeManagedStockRequest>,Boolean> = withContext(Dispatchers.IO) {
 val prefs=stockRequestCache(context)
 try {
  val branch=java.net.URLEncoder.encode(user.branch,"UTF-8")
  val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/stock-requests?branch="+branch).header("Authorization","Bearer "+token).get().build()
  val rows=request(req){raw->val a=JSONObject(raw).optJSONArray("requests")?:org.json.JSONArray();(0 until a.length()).mapNotNull{i->val o=a.optJSONObject(i)?:return@mapNotNull null;NativeManagedStockRequest(o.optString("id"),o.optString("item_name"),o.optDouble("quantity"),o.optString("unit","each"),o.optString("branch",user.branch),o.optString("requested_by_name"),o.optString("created_at"),o.optString("priority","NORMAL"),o.optString("reason"),o.optString("status","PENDING"),o.optString("management_note"))}}
  val a=org.json.JSONArray();rows.forEach{x->a.put(JSONObject().put("id",x.id).put("item_name",x.itemName).put("quantity",x.quantity).put("unit",x.unit).put("branch",x.branch).put("requested_by_name",x.requestedBy).put("created_at",x.createdAt).put("priority",x.priority).put("reason",x.reason).put("status",x.status).put("management_note",x.managementNote))}
  prefs.edit().putString(stockRequestCacheKey(user),a.toString()).apply();rows to false
 }catch(e:Exception){
  val raw=prefs.getString(stockRequestCacheKey(user),null)?:throw e;val a=org.json.JSONArray(raw)
  val rows=(0 until a.length()).mapNotNull{i->val o=a.optJSONObject(i)?:return@mapNotNull null;NativeManagedStockRequest(o.optString("id"),o.optString("item_name"),o.optDouble("quantity"),o.optString("unit","each"),o.optString("branch",user.branch),o.optString("requested_by_name"),o.optString("created_at"),o.optString("priority","NORMAL"),o.optString("reason"),o.optString("status","PENDING"),o.optString("management_note"))}
  rows to true
 }
}
private suspend fun updateManagedStockRequest(token:String,id:String,quantity:Double,note:String,status:String?)=withContext(Dispatchers.IO){
 val body=JSONObject().put("quantity",quantity).put("managementNote",note.take(500));if(status!=null)body.put("status",status)
 val encoded=java.net.URLEncoder.encode(id,"UTF-8")
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/stock-requests/"+encoded).header("Authorization","Bearer "+token).patch(body.toString().toRequestBody(jsonType)).build()
 request(req){raw->JSONObject(raw)}
}
@Composable
private fun NativeManagerStockRequestsScreen(user:StaffUser,token:String,onBack:()->Unit){
 val context=LocalContext.current;val scope= rememberCoroutineScope()
 var rows by remember{mutableStateOf(readCachedManagedStockRequests(context,user))};var quantities by remember{mutableStateOf<Map<String,String>>(emptyMap())};var notes by remember{mutableStateOf<Map<String,String>>(emptyMap())}
 var pending by remember{mutableStateOf(pendingStockRequestUpdates(context,user))}
 var busy by remember{mutableStateOf(false)};var offline by remember{mutableStateOf(!hasValidatedNetwork(context))};var message by remember{mutableStateOf("Requests are restricted to your assigned branch.")}
 fun refresh(){scope.launch{busy=true;try{
  offline=!hasValidatedNetwork(context)
  if(!offline&&pending.isNotEmpty()){
   var remaining=pending
   for(action in pending){
    try{updateManagedStockRequest(token,action.id,action.quantity,action.note,action.status);remaining=remaining.filterNot{it.id==action.id};savePendingStockRequestUpdates(context,user,remaining)}
    catch(_:Exception){break}
   }
   pending=remaining
  }
  val result=loadManagedStockRequests(context,user,token);rows=result.first;offline=result.second||!hasValidatedNetwork(context)
  pending=pendingStockRequestUpdates(context,user)
  quantities=rows.associate{it.id to (pending.lastOrNull{p->p.id==it.id}?.quantity?:it.quantity).toString()}
  notes=rows.associate{it.id to (pending.lastOrNull{p->p.id==it.id}?.note?:it.managementNote)}
  message=when{pending.isNotEmpty()&&offline->"Offline: "+pending.size+" change(s) saved on this device and waiting to sync.";pending.isNotEmpty()->"Some changes remain queued. Refresh when connected to retry.";offline->"Showing the last saved branch requests. You can queue changes offline.";else->"Branch stock requests updated."}
 }catch(e:Exception){message=e.message?:"Could not load branch stock requests."}finally{busy=false}}}
 fun saveUpdate(item:NativeManagedStockRequest,status:String?){
  val qty=(quantities[item.id]?:item.quantity.toString()).toDoubleOrNull()
  if(qty==null||!qty.isFinite()||qty<=0.0||qty>1000000.0){message="Enter a valid quantity.";return}
  val note=notes[item.id]?:item.managementNote
  scope.launch{busy=true;try{
   if(!hasValidatedNetwork(context)){
    val action=PendingStockRequestUpdate(item.id,qty,note,status)
    pending=(pending.filterNot{it.id==item.id}+action);savePendingStockRequestUpdates(context,user,pending)
    enqueueOfflineManagerStockRequestSync(context,user)
    rows=rows.map{if(it.id==item.id)it.copy(quantity=qty,managementNote=note,status=status?:it.status)else it}
    message="Saved on this device. This change is not yet confirmed by the server. It will sync automatically when internet is available."
   }else{
    updateManagedStockRequest(token,item.id,qty,note,status)
    message=if(status==null)"Request quantity and note saved by the server." else "Request marked "+status+" by the server."
    refresh()
   }
  }catch(e:Exception){message=e.message?:"Could not update request."}finally{busy=false}}
 }
 LaunchedEffect(token,user.branch){refresh()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Workspace",onBack);Text("STOCK REQUESTS",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.Bold);Text("Assigned branch: "+user.branch,color=TextSecondary,fontSize=12.sp)
  Text(message,color=if(offline||pending.isNotEmpty())Color(0xFFFFD180)else Color(0xFFB8C2D4),fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  if(pending.isNotEmpty())Surface(color=Color(0xFFFFF4D6),shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(bottom=8.dp)){Column(Modifier.padding(10.dp)){Text("PENDING OFFLINE CHANGES: "+pending.size,color=Color(0xFF80520E),fontWeight=FontWeight.Bold);Text("These updates are local until the server confirms them.",color=TextPrimary,fontSize=11.sp)}}
  OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(offline)"REFRESH SAVED REQUESTS" else "REFRESH / SYNC REQUESTS")}
  if(rows.isEmpty())Text("No stock requests found for this branch.",color=TextSecondary,modifier=Modifier.padding(12.dp))
  rows.forEach{item->Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)){Column(Modifier.padding(13.dp)){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(item.itemName,color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));Text(item.status.replace('_',' '),color=TextSecondary,fontSize=10.sp,fontWeight=FontWeight.Bold)}
   Text("Requested: "+item.quantity+" "+item.unit+" · "+item.priority,color=TextSecondary,fontSize=12.sp);Text("By: "+item.requestedBy+" · "+item.createdAt,color=TextSecondary,fontSize=10.sp)
   if(item.reason.isNotBlank())Text("Reason: "+item.reason,color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=4.dp))
   OutlinedTextField(quantities[item.id]?:item.quantity.toString(),{v->quantities=quantities+(item.id to v)},Modifier.fillMaxWidth(),label={Text("Approved quantity")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy&&item.status.uppercase() in listOf("PENDING","APPROVED"))
   OutlinedTextField(notes[item.id]?:item.managementNote,{v->notes=notes+(item.id to v.take(500))},Modifier.fillMaxWidth(),label={Text("Management note")},minLines=2,enabled=!busy&&item.status.uppercase() in listOf("PENDING","APPROVED","REJECTED"))
   Button(onClick={saveUpdate(item,null)},enabled=!busy&&item.status.uppercase() in listOf("PENDING","APPROVED"),modifier=Modifier.fillMaxWidth()){Text(if(offline)"SAVE QUANTITY & NOTE OFFLINE" else "SAVE QUANTITY & NOTE")}
   Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxWidth()){listOf("APPROVED","REJECTED","ORDERED","SUPPLIED").forEach{status->Button(onClick={saveUpdate(item,status)},enabled=!busy&&item.status.uppercase()!="SUPPLIED",modifier=Modifier.weight(1f)){Text(status.take(4),fontSize=9.sp)}}}
  }}}
  Text("Approving a request records its management status only. It does not receive stock or make a payment.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=10.dp))
 }
}

@Composable
private fun NativeAccountantDashboardScreen(user:StaffUser,onTransfers:()->Unit,onReports:()->Unit) {
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp)) {
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Column(Modifier.weight(1f)) {
    Text("Wimbrooke Investments",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
    Text("Accountant",color=TextSecondary,fontSize=13.sp)
   }
   TextButton(onClick={onReports()}) { Text("REPORTS",color=TextPrimary) }
  }
  Spacer(Modifier.height(22.dp))
  Text("FINANCE & CONTROL",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold)
  Text("Accountant Dashboard",color=TextPrimary,fontSize=23.sp,fontWeight=FontWeight.Bold)
  Spacer(Modifier.height(6.dp))
  Text(user.branch.ifBlank{"Assigned branch"},color=TextSecondary,fontSize=13.sp)
  Spacer(Modifier.height(20.dp))
  Surface(onClick=onTransfers,modifier=Modifier.fillMaxWidth(),color=LightCard,shape=RoundedCornerShape(14.dp)) {
   Column(Modifier.padding(18.dp)) {
    Text("Branch Transfers",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=16.sp)
    Spacer(Modifier.height(6.dp))
    Text("Review transfers arriving at your assigned branch.",color=TextSecondary,fontSize=13.sp)
    Spacer(Modifier.height(10.dp))
    Text("OPEN  ›",color=Accent,fontSize=11.sp,fontWeight=FontWeight.Bold)
   }
  }
  Spacer(Modifier.height(10.dp))
  Surface(onClick=onReports,modifier=Modifier.fillMaxWidth(),color=LightCard,shape=RoundedCornerShape(14.dp)) {
   Column(Modifier.padding(18.dp)) {
    Text("Reports & Analytics",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=16.sp)
    Spacer(Modifier.height(6.dp))
    Text("View available business reports.",color=TextSecondary,fontSize=13.sp)
    Spacer(Modifier.height(10.dp))
    Text("OPEN  ›",color=Accent,fontSize=11.sp,fontWeight=FontWeight.Bold)
   }
  }
 }
}


data class NativeReportPayment(val mode:String,val amount:Double)
data class NativeReportSale(val id:String,val date:String,val branch:String,val customer:String,val currency:String,val total:Double,val status:String,val voided:Boolean,val exchangeRate:Double=1.0,val payments:List<NativeReportPayment> = emptyList(),val cashier:String="",val balanceDue:Double=0.0)
private data class NativeReportCompany(val name:String="Wimbrooke Investments (Pvt) Ltd",val address:String="Stand 420, Commercial Hub, Bulawayo",val phone:String="+263 29 220 4410",val tin:String="2000873930")
private fun reportCompany(o:JSONObject?):NativeReportCompany = NativeReportCompany(o?.optString("name").orEmpty().ifBlank{"Wimbrooke Investments (Pvt) Ltd"},o?.optString("address").orEmpty().ifBlank{"Stand 420, Commercial Hub, Bulawayo"},o?.optString("phone").orEmpty().ifBlank{"+263 29 220 4410"},o?.optString("tin").orEmpty().ifBlank{"2000873930"})
private fun nativeReportDay(value:String):String {
 return try {
  val v=value.trim()
  if(v.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) v else {
   val date=if(v.matches(Regex("\\d{10,13}"))) {
    val n=v.toLong();java.util.Date(if(v.length==10)n*1000L else n)
   } else {
    val patterns=listOf("yyyy-MM-dd'T'HH:mm:ss.SSSX","yyyy-MM-dd'T'HH:mm:ssX","yyyy-MM-dd'T'HH:mm:ss.SSSXXX","yyyy-MM-dd'T'HH:mm:ssXXX")
    var parsed:java.util.Date?=null
    for(pattern in patterns) {
     try {
      val parser=java.text.SimpleDateFormat(pattern,java.util.Locale.US)
      parser.isLenient=false
      parser.timeZone=java.util.TimeZone.getTimeZone("UTC")
      parsed=parser.parse(v)
      if(parsed!=null) break
     } catch(_:Exception) {}
    }
    parsed ?: throw IllegalArgumentException("Unsupported report date")
   }
   java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("UTC")}.format(date)
  }
 } catch(_:Exception) { "" }
}


private fun reportCacheKey(user:StaffUser)="reports-state:"+user.id+":"+user.branch.trim().lowercase()
private fun cacheReportState(context:android.content.Context,user:StaffUser,raw:String) {
 offlineCachePrefs(context).edit().putString(reportCacheKey(user),raw).putLong(reportCacheKey(user)+":savedAt",System.currentTimeMillis()).apply()
}
private fun readCachedReportState(context:android.content.Context,user:StaffUser):Pair<String,Long>? = try {
 val p=offlineCachePrefs(context);val raw=p.getString(reportCacheKey(user),null) ?: return null
 raw to p.getLong(reportCacheKey(user)+":savedAt",0L)
} catch(_:Exception){null}

private suspend fun loadNativeReportSales(context:android.content.Context,token:String,user:StaffUser):List<NativeReportSale> = withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/state")
  .header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val root=JSONObject(raw).optJSONObject("state") ?: throw IOException("The production report data is unavailable.")
  val sales=root.optJSONArray("sales") ?: org.json.JSONArray()
  val branchSales=org.json.JSONArray()
  val result=(0 until sales.length()).mapNotNull { i ->
   val o=sales.optJSONObject(i) ?: return@mapNotNull null
   val branch=o.optString("branch")
   if(user.role!="admin"&&branch!=user.branch) return@mapNotNull null
   branchSales.put(o)
   val status=o.optString("status","").uppercase()
   val voided=o.optBoolean("voided",false) || o.optString("voidedAt").isNotBlank() || status=="VOIDED"
   val paymentsJson=o.optJSONArray("payments") ?: org.json.JSONArray()
   val payments=(0 until paymentsJson.length()).mapNotNull { pIndex -> paymentsJson.optJSONObject(pIndex)?.let { p -> NativeReportPayment(p.optString("mode"),p.optDouble("amount",0.0)) } }
   NativeReportSale(o.optString("id",o.optString("receiptNo","Sale")),o.optString("date"),branch,o.optString("customer",o.optString("customerName","Walk-in customer")),o.optString("currency","USD").ifBlank{"USD"},o.optDouble("total",0.0),status,voided,o.optDouble("exchangeRate",1.0),payments,o.optString("cashierName",o.optString("cashierUsername")),o.optDouble("balanceDue",o.optDouble("creditBalance",0.0)))
  }
  val cachedBranches=if(user.role=="admin") (0 until (root.optJSONArray("branches")?.length() ?: 0)).mapNotNull{root.optJSONArray("branches")?.optString(it)?.takeIf{v->v.isNotBlank()}} else listOf(user.branch)
   val branchOnly=JSONObject().put("state",JSONObject().put("sales",branchSales).put("branches",org.json.JSONArray().apply{cachedBranches.forEach{put(it)}}).put("company",root.optJSONObject("company") ?: JSONObject()))
  cacheReportState(context,user,branchOnly.toString())
  result
 }
}


private fun xlsxXmlSafe(value:String):String {
 val out=StringBuilder(value.length)
 var index=0
 while(index<value.length) {
  val ch=value[index]
  when {
   ch=='\t'||ch=='\n'||ch=='\r'||ch in '\u0020'..'\uD7FF'||ch in '\uE000'..'\uFFFD' -> out.append(ch)
   ch in '\uD800'..'\uDBFF' && index+1<value.length && value[index+1] in '\uDC00'..'\uDFFF' -> {
    out.append(ch);out.append(value[index+1]);index++
   }
  }
  index++
 }
 return out.toString()
}
private fun xlsxEscape(value:String):String = xlsxXmlSafe(value)
 .replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;")
private fun xlsxColumn(index:Int):String {
 var n=index+1;var out=""
 while(n>0){val r=(n-1)%26;out=('A'.code+r).toChar()+out;n=(n-1)/26}
 return out
}
private fun buildNativeXlsx(sheets:List<Pair<String,List<List<Any?>>>>):ByteArray {
 val out=ByteArrayOutputStream()
 ZipOutputStream(out).use { zip ->
  fun entry(path:String,content:String){zip.putNextEntry(ZipEntry(path));zip.write(content.toByteArray(Charsets.UTF_8));zip.closeEntry()}
  val types=StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
  sheets.indices.forEach{types.append("<Override PartName=\"/xl/worksheets/sheet${it+1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")}
  types.append("</Types>")
  entry("[Content_Types].xml",types.toString())
  entry("_rels/.rels","""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
  val wb=StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
  sheets.forEachIndexed{index,sheet->wb.append("<sheet name=\"${xlsxEscape(sheet.first.take(31))}\" sheetId=\"${index+1}\" r:id=\"rId${index+1}\"/>")}
  wb.append("</sheets></workbook>");entry("xl/workbook.xml",wb.toString())
  val rel=StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
  sheets.indices.forEach{rel.append("<Relationship Id=\"rId${it+1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${it+1}.xml\"/>")}
  rel.append("</Relationships>");entry("xl/_rels/workbook.xml.rels",rel.toString())
  sheets.forEachIndexed{sheetIndex,sheet->
   val xml=StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
   sheet.second.forEachIndexed{rowIndex,row->
    xml.append("<row r=\"${rowIndex+1}\">")
    row.forEachIndexed{colIndex,value->
     val ref=xlsxColumn(colIndex)+(rowIndex+1)
     when(value){
      null->xml.append("<c r=\"$ref\" t=\"inlineStr\"><is><t></t></is></c>")
      is Number->xml.append("<c r=\"$ref\"><v>$value</v></c>")
      else->xml.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xlsxEscape(value.toString())}</t></is></c>")
     }
    }
    xml.append("</row>")
   }
   xml.append("</sheetData></worksheet>")
   entry("xl/worksheets/sheet${sheetIndex+1}.xml",xml.toString())
  }
 }
 return out.toByteArray()
}


private fun buildNativeReportPdf(context:android.content.Context,sales:List<NativeReportSale>,company:NativeReportCompany,from:String,to:String,analyticsRows:List<List<String>>):ByteArray {
 val doc=PdfDocument()
 val pageW=595;val pageH=842
 val ink=android.graphics.Color.rgb(9,13,22);val blue=android.graphics.Color.rgb(0,34,238)
 val grey=android.graphics.Color.rgb(95,105,120);val line=android.graphics.Color.rgb(215,221,232)
 val p=Paint(Paint.ANTI_ALIAS_FLAG)
 var pageNo=0;var page:PdfDocument.Page?=null;var c:android.graphics.Canvas?=null;var y=0f;var currentTableTitle=""
 fun text(value:String,x:Float,yy:Float,size:Float=10f,color:Int=ink,bold:Boolean=false) {
  p.color=color;p.textSize=size;p.typeface=if(bold) android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD) else android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.NORMAL)
  c?.drawText(value.take(110),x,yy,p)
 }
 fun newPage(first:Boolean=false) {
  pageNo++;val info=PdfDocument.PageInfo.Builder(pageW,pageH,pageNo).create();page=doc.startPage(info);c=page!!.canvas
  if(first) {
   p.color=ink;c!!.drawRect(0f,0f,pageW.toFloat(),99f,p);p.color=blue;c!!.drawRect(0f,93f,pageW.toFloat(),99f,p)
   try {
    val drawable=context.getDrawable(zw.co.wimbrooke.nativeapp.R.drawable.wimbrooke_logo)
    if(drawable!=null){val bmp=android.graphics.Bitmap.createBitmap(76,54,android.graphics.Bitmap.Config.ARGB_8888);val bc=android.graphics.Canvas(bmp);drawable.setBounds(0,0,76,54);drawable.draw(bc);c!!.drawBitmap(bmp,34f,20f,null);bmp.recycle()}
   } catch(_:Exception) {}
   text(company.name,127f,40f,18f,android.graphics.Color.WHITE,true)
   text(company.address,127f,60f,10f,android.graphics.Color.WHITE)
   text("Tel: "+company.phone+"  |  TIN: "+company.tin,127f,77f,9f,android.graphics.Color.WHITE)
   y=133f
  } else y=51f
 }
 fun finishPage() {
  if(page==null)return
  p.color=blue;p.strokeWidth=1f;c!!.drawLine(34f,804f,561f,804f,p)
  text("Wimbrooke Investments Pvt Ltd",34f,824f,9f,grey)
  p.textAlign=Paint.Align.RIGHT;text("Page "+pageNo,561f,824f,9f,grey);p.textAlign=Paint.Align.LEFT
  doc.finishPage(page!!);page=null;c=null
 }
 fun ensure(height:Float) { if(y+height>785f){finishPage();newPage()} }
 fun heading(label:String) { ensure(34f);currentTableTitle=label;text(label,34f,y,13f,ink,true);y+=20f }
 fun table(headers:List<String>,rows:List<List<String>>,widths:List<Float>) {
  ensure(24f)
  fun header(){var x=34f;headers.forEachIndexed{i,h->p.color=blue;c!!.drawRect(x,y,x+widths[i],22f+y,p);text(h,x+5f,y+15f,8f,android.graphics.Color.WHITE,true);x+=widths[i]};y+=22f}
  fun wrapCell(value:String,maxWidth:Float):List<String> {
   p.textSize=7.5f
   p.typeface=android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.NORMAL)
   val result=mutableListOf<String>()
   var line=""
   value.ifBlank{"—"}.split(Regex("\\s+")).forEach { word ->
    val candidate=if(line.isEmpty())word else "$line $word"
    if(p.measureText(candidate)<=maxWidth) line=candidate
    else {
     if(line.isNotEmpty()){result.add(line);line=""}
     if(p.measureText(word)<=maxWidth) line=word
     else {
      var part=""
      word.forEach { ch ->
       if(part.isNotEmpty()&&p.measureText(part+ch)>maxWidth){result.add(part);part=""}
       part+=ch
      }
      line=part
     }
    }
   }
   if(line.isNotEmpty())result.add(line)
   return result.ifEmpty{listOf("—")}
  }
  header()
  val data=if(rows.isEmpty()) listOf(headers.indices.map{if(it==0)"—" else if(it==headers.lastIndex)"No records found" else "—"}) else rows
  data.forEachIndexed{idx,row->
   val cells=headers.indices.map{i->wrapCell(row.getOrElse(i){"—"},(widths[i]-12f).coerceAtLeast(12f))}
   val lineCount=cells.maxOfOrNull{it.size}?:1
   val h=maxOf(24f,12f+lineCount*10f)
   if(y+h+3f>785f){finishPage();newPage();text(currentTableTitle,34f,y,13f,ink,true);y+=20f;header()}
   var x=34f
   cells.forEachIndexed{i,cell->
    p.color=if(idx%2==0)android.graphics.Color.rgb(246,248,252) else android.graphics.Color.WHITE
    c!!.drawRect(x,y,x+widths[i],y+h,p)
    p.color=line;p.style=Paint.Style.STROKE;c!!.drawRect(x,y,x+widths[i],y+h,p);p.style=Paint.Style.FILL
    cell.forEachIndexed{lineIndex,value->text(value,x+5f,y+13f+lineIndex*10f,7.5f,ink)}
    x+=widths[i]
   }
   y+=h
  }
  y+=18f
 }
 fun money(v:Double,currency:String)=if(currency=="ZiG")"ZiG "+String.format(java.util.Locale.US,"%,.2f",v) else "$"+String.format(java.util.Locale.US,"%,.2f",v)
 fun day(v:String):String=try { val d=nativeReportDay(v);if(d.isBlank())"—" else java.text.SimpleDateFormat("dd/MM/yyyy",java.util.Locale.UK).format(java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).parse(d)!!) } catch(_:Exception){"—"}
 try {
  val sorted=sales.sortedBy{it.date}
  val usd=sorted.filter{it.currency!="ZiG"};val zig=sorted.filter{it.currency=="ZiG"}
  val usdTotal=usd.sumOf{it.total};val zigTotal=zig.sumOf{it.total}
  val usdPaid=usd.sumOf{it.payments.sumOf{p->p.amount}};val zigPaid=zig.sumOf{it.payments.sumOf{p->p.amount}}
  newPage(true)
  text("SALES SUMMARY REPORT",34f,y,17f,ink,true);y+=17f
  val generated=java.text.SimpleDateFormat("dd/MM/yyyy, HH:mm",java.util.Locale.UK).format(java.util.Date())
  text("Filtered sales  •  Period: "+(from.ifBlank{"All dates"})+" to "+(to.ifBlank{"All dates"})+"  •  Generated: "+generated,34f,y,8f,grey);y+=22f
  val cards=listOf("USD SALES" to money(usdTotal,"USD"),"ZiG SALES" to money(zigTotal,"ZiG"),"USD RECEIVED" to money(usdPaid,"USD"),"ZiG RECEIVED" to money(zigPaid,"ZiG"))
  cards.forEachIndexed{i,item->val x=34f+i*133f;p.color=android.graphics.Color.rgb(243,245,250);c!!.drawRoundRect(x,y,x+123f,y+62f,7f,7f,p);text(item.first,x+9f,y+21f,8f,grey,true);text(item.second,x+9f,y+44f,10f,blue,true)}
  y+=82f
  val branches=sorted.map{it.branch}.distinct().sorted()
  heading("BRANCH SUMMARY BY CURRENCY")
  val branchRows=branches.flatMap{b->listOf("USD","ZiG").map{cur->val list=sorted.filter{it.branch==b&&it.currency==cur};listOf(b,cur,list.size.toString(),money(list.sumOf{it.total},cur),money(list.sumOf{it.payments.sumOf{p->p.amount}},cur),money((list.sumOf{it.total}-list.sumOf{it.payments.sumOf{p->p.amount}}).coerceAtLeast(0.0),cur))}}
  table(listOf("Branch","Currency","Receipts","Sales","Received","Balance"),branchRows,listOf(118f,58f,58f,95f,95f,103f))
  heading("DAILY SALES BY CURRENCY")
  val daily=sorted.groupBy{day(it.date)}.toSortedMap()
  val dailyRows=daily.flatMap{(d,list)->listOf("USD","ZiG").mapNotNull{cur->val group=list.filter{it.currency==cur};if(group.isEmpty())null else listOf(d,cur,group.size.toString(),money(group.sumOf{it.total},cur))}}
  table(listOf("Date","Currency","Sales","Total"),dailyRows,listOf(130f,100f,100f,197f))
  heading("SALES TRANSACTIONS")
  val saleRows=sorted.map{listOf(day(it.date),it.id,it.branch,it.customer,it.currency,money(it.total,it.currency))}
  table(listOf("Date","Receipt","Branch","Customer","Currency","Total"),saleRows,listOf(68f,86f,88f,130f,65f,90f))
  heading("ADDITIONAL ANALYTICS")
  table(listOf("Section","Name / Category","Records","Amount / Details"),analyticsRows,listOf(105f,145f,65f,199f))
  while(page!=null)finishPage()
  val out=ByteArrayOutputStream();doc.writeTo(out);doc.close();return out.toByteArray()
 } catch(e:Exception){doc.close();throw e}
}

@Composable
private fun NativeReportsScreen(user:StaffUser,token:String,onBack:()->Unit) {
 val context=LocalContext.current
 var rows by remember { mutableStateOf<List<NativeReportSale>>(emptyList()) }
 var from by remember { mutableStateOf("") }
 var to by remember { mutableStateOf("") }
 var loading by remember { mutableStateOf(false) }
 var error by remember { mutableStateOf("") }
 var offline by remember { mutableStateOf(false) }
 var savedAt by remember { mutableStateOf(0L) }
 var reloadKey by remember { mutableStateOf(0) }
 var pendingExcel by remember { mutableStateOf<ByteArray?>(null) }
 var pendingPdf by remember { mutableStateOf<ByteArray?>(null) }
 var company by remember { mutableStateOf(NativeReportCompany()) }
 var financialReport by remember { mutableStateOf<JSONObject?>(null) }
 var financialLoading by remember { mutableStateOf(false) }
 var financialError by remember { mutableStateOf("") }
 var stockMovements by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
 var stockMovementError by remember { mutableStateOf("") }
 var stockMovementLoading by remember { mutableStateOf(false) }
 var exportMessage by remember { mutableStateOf("") }
 LaunchedEffect(user.id,user.branch,from,to,reloadKey) {
  stockMovementLoading=true;stockMovementError=""
  try {
   val branch=if(user.role=="admin")"ALL" else user.branch
   val url=BuildConfig.API_BASE_URL+"api/admin/stock-movements?branch="+java.net.URLEncoder.encode(branch,"UTF-8")+"&from="+(from.ifBlank{"0001-01-01"})+"&to="+(to.ifBlank{java.time.LocalDate.now().toString()})
   val req=Request.Builder().url(url).header("Authorization","Bearer "+token).get().build()
   val data=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
   val a=data.optJSONArray("movements") ?: org.json.JSONArray()
   stockMovements=(0 until a.length()).mapNotNull{a.optJSONObject(it)}
  } catch(e:Exception){stockMovements=emptyList();stockMovementError=e.message ?: "Could not load stock movement history."}
  finally{stockMovementLoading=false}
 }
 LaunchedEffect(user.id,user.branch,from,to,reloadKey) {
  if(user.role=="admin") {
   financialLoading=true;financialError=""
   try {
    val start=from.ifBlank{"0001-01-01"}
    val end=to.ifBlank{java.time.LocalDate.now().toString()}
    val branch=if(user.role=="admin")"ALL" else user.branch
    val url=BuildConfig.API_BASE_URL+"api/admin/accounting/reports?branch="+java.net.URLEncoder.encode(branch,"UTF-8")+"&from="+start+"&to="+end
    val req=Request.Builder().url(url).header("Authorization","Bearer "+token).get().build()
    val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    financialReport=result;financialError=""
   } catch(e:Exception){financialError=e.message ?: "Could not load posted accounting report.";financialReport=null}
   finally{financialLoading=false}
  } else { financialReport=null;financialError="Full Profit & Loss is available to Administrators only." }
 }
 val pdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
  val bytes=pendingPdf
  if(uri!=null&&bytes!=null) try { context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)} ?: throw IOException("Could not open the selected file.");exportMessage="PDF report saved." } catch(e:Exception){exportMessage=e.message ?: "Could not save PDF report."}
  pendingPdf=null
 }
 val excelLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
  val bytes=pendingExcel
  if(uri!=null&&bytes!=null) try { context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)} ?: throw IOException("Could not open the selected file.");exportMessage="Excel report saved." } catch(e:Exception){exportMessage=e.message ?: "Could not save Excel report."}
  pendingExcel=null
 }
 fun chooseDate(current:String,onSelected:(String)->Unit) {
  val calendar=java.util.Calendar.getInstance()
  if(current.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) try {
   val parts=current.split("-");calendar.set(parts[0].toInt(),parts[1].toInt()-1,parts[2].toInt())
  } catch(_:Exception) {}
  android.app.DatePickerDialog(context,{_,year,month,day ->
   onSelected(String.format(java.util.Locale.US,"%04d-%02d-%02d",year,month+1,day))
  },calendar.get(java.util.Calendar.YEAR),calendar.get(java.util.Calendar.MONTH),calendar.get(java.util.Calendar.DAY_OF_MONTH)).show()
 }
 LaunchedEffect(user.id,user.branch,reloadKey) {
  readCachedReportState(context,user)?.let { cached ->
   savedAt=cached.second
   try {
    val root=JSONObject(cached.first).optJSONObject("state") ?: JSONObject()
    company=reportCompany(root.optJSONObject("company"))
    val a=root.optJSONArray("sales") ?: org.json.JSONArray()
    rows=(0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o ->
     val b=o.optString("branch")
     if(b!=user.branch) null else {
      val status=o.optString("status","").uppercase()
      NativeReportSale(o.optString("id",o.optString("receiptNo","Sale")),o.optString("date"),b,o.optString("customer",o.optString("customerName","Walk-in customer")),o.optString("currency","USD").ifBlank{"USD"},o.optDouble("total"),status,o.optBoolean("voided")||o.optString("voidedAt").isNotBlank()||status=="VOIDED",o.optDouble("exchangeRate",1.0),(0 until (o.optJSONArray("payments")?.length() ?: 0)).mapNotNull { pi -> o.optJSONArray("payments")?.optJSONObject(pi)?.let { p -> NativeReportPayment(p.optString("mode"),p.optDouble("amount",0.0)) } },o.optString("cashierName",o.optString("cashierUsername")),o.optDouble("balanceDue",o.optDouble("creditBalance",0.0)))
     }
    } }
    offline=true
   } catch(_:Exception) {}
  }
  loading=true
  try {
   rows=loadNativeReportSales(context,token,user)
   readCachedReportState(context,user)?.first?.let { cachedRaw -> company=reportCompany(JSONObject(cachedRaw).optJSONObject("state")?.optJSONObject("company")) }
   offline=false;error=""
   savedAt=System.currentTimeMillis()
  } catch(e:Exception) {
   error=if(rows.isEmpty()) (e.message ?: "Could not load report data.") else "Could not refresh. Showing the last saved report snapshot."
   offline=true
  } finally { loading=false }
 }
 val invalidRange=from.isNotBlank()&&to.isNotBlank()&&from>to
 val filtered=rows.filter { sale ->
  if(sale.voided||invalidRange) false else {
   val day=nativeReportDay(sale.date)
   day.isNotBlank()&&(from.isBlank()||day>=from)&&(to.isBlank()||day<=to)
  }
 }
 val usd=filtered.filter{it.currency!="ZiG"}.sumOf{it.total}
 val zig=filtered.filter{it.currency=="ZiG"}.sumOf{it.total}
 val branchPerformance=filtered.groupBy{it.branch}.toSortedMap()
 val cashierPerformance=filtered.filter{it.cashier.isNotBlank()}.groupBy{it.cashier}.toSortedMap()
 val paymentPerformance=filtered.flatMap{it.payments}.groupBy{it.mode.ifBlank{"Unspecified"}}.toSortedMap()
 val customerBalances=filtered.filter{it.balanceDue>0.005}.groupBy{it.customer.ifBlank{"Walk-in Customer"}}
 val inventorySnapshot=readCachedPosSnapshot(context,user.branch)?.items.orEmpty()
 val lowStockItems=inventorySnapshot.filter{it.type.equals("STOCK",true)&&it.stock<=it.minStock}.sortedBy{it.stock}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  NativeBackButton("Workspace",onBack)
  Text("REPORTS & ANALYTICS",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text(if(user.role=="admin")"Branch: All branches" else "Branch: "+user.branch,color=TextSecondary,fontSize=12.sp)
  Spacer(Modifier.height(12.dp))
  Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth()) {
   Column(Modifier.padding(14.dp)) {
    Text(if(offline) "SAVED REPORT SNAPSHOT" else "SERVER REPORT DATA",color=if(offline) Color(0xFFFFC66D) else Color(0xFF8BD5A5),fontSize=11.sp,fontWeight=FontWeight.Bold)
    if(savedAt>0L) Text("Last saved: "+java.text.SimpleDateFormat("dd MMM yyyy, HH:mm",java.util.Locale.getDefault()).format(java.util.Date(savedAt)),color=TextSecondary,fontSize=11.sp)
    if(loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
    if(error.isNotBlank()) Text(error,color=Color(0xFF80520E),fontSize=12.sp)
    TextButton(enabled=!loading,onClick={reloadKey++}){Text("↻ REFRESH REPORT")}
   }
  }
  Spacer(Modifier.height(12.dp))
  Text("Filter completed sales by date",color=TextPrimary,fontWeight=FontWeight.SemiBold,fontSize=13.sp)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()) {
   OutlinedButton(onClick={chooseDate(from){from=it}},modifier=Modifier.weight(1f)){Text(if(from.isBlank())"FROM DATE" else from)}
   OutlinedButton(onClick={chooseDate(to){to=it}},modifier=Modifier.weight(1f)){Text(if(to.isBlank())"TO DATE" else to)}
  }
  Row(horizontalArrangement=Arrangement.SpaceBetween,modifier=Modifier.fillMaxWidth()) {
   TextButton(onClick={from="";to=""}){Text("CLEAR DATES")}
   if(invalidRange) Text("End date is before start date",color=Color(0xFFB42318),fontSize=11.sp)
  }
  Spacer(Modifier.height(10.dp))
  Text("Completed sales",color=TextPrimary,fontWeight=FontWeight.SemiBold)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()) {
   Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.weight(1f)) { Column(Modifier.padding(12.dp)){Text("USD SALES",color=TextSecondary,fontSize=10.sp);Text("\$"+"%.2f".format(usd),color=TextPrimary,fontWeight=FontWeight.Bold)} }
   Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.weight(1f)) { Column(Modifier.padding(12.dp)){Text("ZiG SALES",color=TextSecondary,fontSize=10.sp);Text("ZiG "+"%,.2f".format(zig),color=TextPrimary,fontWeight=FontWeight.Bold)} }
  }
  Text("Transactions: "+filtered.size,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=10.dp))
  Text("PROFIT & LOSS — POSTED ACCOUNTING",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.padding(top=14.dp,bottom=6.dp))
  if(user.role!="admin") Text("Administrator access is required for the full financial statement.",color=TextSecondary,fontSize=12.sp)
  else if(financialLoading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
  else if(financialReport==null) Text(financialError.ifBlank{"Financial statement unavailable."},color=Color(0xFF80520E),fontSize=12.sp)
  else {
   val currencies=financialReport?.optJSONArray("currencies") ?: org.json.JSONArray()
   if(currencies.length()==0) Text("No posted accounting entries in this period.",color=TextSecondary,fontSize=12.sp)
   for(ci in 0 until currencies.length()) {
    val currency=currencies.optJSONObject(ci) ?: continue
    val code=currency.optString("currency","USD")
    val income=currency.optDouble("income",0.0)
    val expenses=currency.optDouble("expenses",0.0)
    val profit=currency.optDouble("netProfit",income-expenses)
    Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) {
     Column(Modifier.padding(12.dp)) {
      Text(code+" · "+(financialReport?.optString("branch") ?: "ALL BRANCHES"),color=TextPrimary,fontWeight=FontWeight.Bold)
      Text("Income: "+String.format(java.util.Locale.US,"%,.2f",income),color=Color(0xFF176B45),fontSize=13.sp)
      Text("Expenses: "+String.format(java.util.Locale.US,"%,.2f",expenses),color=Color(0xFF80520E),fontSize=13.sp)
      Text((if(profit>=0)"Net profit: " else "Net loss: ")+String.format(java.util.Locale.US,"%,.2f",kotlin.math.abs(profit)),color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=14.sp)
      val lines=currency.optJSONArray("lines") ?: org.json.JSONArray()
      for(li in 0 until lines.length()) {
       val line=lines.optJSONObject(li) ?: continue
       if(line.optString("type")=="EXPENSE" || line.optString("type")=="INCOME") {
        Text(line.optString("code")+" · "+line.optString("name")+" · "+String.format(java.util.Locale.US,"%,.2f",line.optDouble("periodBalance",0.0)),color=TextSecondary,fontSize=11.sp)
       }
      }
     }
    }
   }
   Text("Figures use posted journal entries from the accounting ledger. Draft journals are excluded.",color=TextSecondary,fontSize=10.sp)
  }
  Text("STOCK MOVEMENT HISTORY",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.padding(top=14.dp,bottom=6.dp))
  if(stockMovementLoading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
  if(stockMovementError.isNotBlank()) Text(stockMovementError,color=Color(0xFF80520E),fontSize=12.sp)
  if(!stockMovementLoading&&stockMovements.isEmpty()&&stockMovementError.isBlank()) Text("No recorded stock movements for this date range yet.",color=TextSecondary,fontSize=12.sp)
  stockMovements.forEach{movement->
   val delta=movement.optDouble("quantity_change",0.0)
   Surface(color=LightCard,shape=RoundedCornerShape(9.dp),modifier=Modifier.fillMaxWidth().padding(vertical=3.dp)) { Column(Modifier.padding(10.dp)) {
    Text(movement.optString("item_name","Item")+" · "+movement.optString("movement_type"),color=TextPrimary,fontWeight=FontWeight.SemiBold,fontSize=12.sp)
    Text(movement.optString("created_at")+" · "+movement.optString("branch"),color=TextSecondary,fontSize=10.sp)
    Text((if(delta>=0)"+" else "")+String.format(java.util.Locale.US,"%.2f",delta)+" "+movement.optString("unit")+" · "+String.format(java.util.Locale.US,"%.2f",movement.optDouble("quantity_before"))+" → "+String.format(java.util.Locale.US,"%.2f",movement.optDouble("quantity_after")),color=if(delta>=0)Color(0xFF8BD5A5) else Color(0xFFFFC66D),fontSize=11.sp)
    Text(movement.optString("reference")+" · "+movement.optString("performed_by_name"),color=TextSecondary,fontSize=10.sp)
   }}
  }
  Text("BRANCH PERFORMANCE",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.padding(top=10.dp,bottom=6.dp))
  if(branchPerformance.isEmpty()) Text("No branch sales in this period.",color=TextSecondary,fontSize=12.sp)
  branchPerformance.forEach{(branch,sales)->Text(branch+" · "+sales.size+" receipts · "+sales.sumOf{it.total}.let{String.format(java.util.Locale.US,"%,.2f",it)},color=TextPrimary,fontSize=12.sp,modifier=Modifier.padding(vertical=3.dp))}
  Text("CASHIER PERFORMANCE",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.padding(top=12.dp,bottom=6.dp))
  if(cashierPerformance.isEmpty()) Text("Cashier names are not available in the loaded sales records.",color=TextSecondary,fontSize=12.sp)
  cashierPerformance.forEach{(cashier,sales)->Text(cashier+" · "+sales.size+" receipts · "+String.format(java.util.Locale.US,"%,.2f",sales.sumOf{it.total}),color=TextPrimary,fontSize=12.sp,modifier=Modifier.padding(vertical=3.dp))}
  Text("PAYMENT METHOD BREAKDOWN",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.padding(top=12.dp,bottom=6.dp))
  if(paymentPerformance.isEmpty()) Text("No payment details recorded for this period.",color=TextSecondary,fontSize=12.sp)
  paymentPerformance.forEach{(mode,payments)->Text(mode+" · "+payments.size+" entries · "+String.format(java.util.Locale.US,"%,.2f",payments.sumOf{it.amount}),color=TextPrimary,fontSize=12.sp,modifier=Modifier.padding(vertical=3.dp))}
  Text("CUSTOMER CREDIT BALANCES",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.padding(top=12.dp,bottom=6.dp))
  if(customerBalances.isEmpty()) Text("No outstanding balances are recorded in the filtered sales.",color=TextSecondary,fontSize=12.sp)
  customerBalances.forEach{(customer,sales)->Text(customer+" · Outstanding: "+String.format(java.util.Locale.US,"%,.2f",sales.sumOf{it.balanceDue})+" "+sales.first().currency,color=TextPrimary,fontSize=12.sp,modifier=Modifier.padding(vertical=3.dp))}
  Text("LOW STOCK — "+user.branch,color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=14.sp,modifier=Modifier.padding(top=12.dp,bottom=6.dp))
  Text("Based on the last saved catalogue snapshot.",color=TextSecondary,fontSize=10.sp)
  if(lowStockItems.isEmpty()) Text("No low-stock items in the saved snapshot, or no catalogue snapshot is available.",color=TextSecondary,fontSize=12.sp)
  lowStockItems.forEach{item->Text(item.name+" · "+item.stock+" "+item.uom+" remaining (minimum "+item.minStock+")",color=TextPrimary,fontSize=12.sp,modifier=Modifier.padding(vertical=3.dp))}

  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
   OutlinedButton(enabled=(filtered.isNotEmpty()||stockMovements.isNotEmpty()||financialReport!=null)&&!loading&&!invalidRange,onClick={
    try { val pdfAnalytics=mutableListOf<List<String>>()
    branchPerformance.forEach{(name,list)->pdfAnalytics.add(listOf("Branch performance",name,list.size.toString(),listOf("USD","ZiG").joinToString(" | "){cur->cur+": "+String.format(java.util.Locale.US,"%,.2f",list.filter{it.currency==cur}.sumOf{it.total})}))}
    cashierPerformance.forEach{(name,list)->pdfAnalytics.add(listOf("Cashier performance",name,list.size.toString(),String.format(java.util.Locale.US,"%,.2f",list.sumOf{it.total})+" "+list.first().currency))}
    paymentPerformance.forEach{(mode,list)->pdfAnalytics.add(listOf("Payment methods",mode,list.size.toString(),String.format(java.util.Locale.US,"%,.2f",list.sumOf{it.amount})))}
    customerBalances.forEach{(name,list)->pdfAnalytics.add(listOf("Customer credit",name,list.size.toString(),String.format(java.util.Locale.US,"%,.2f",list.sumOf{it.balanceDue})+" "+list.first().currency))}
    lowStockItems.forEach{item->pdfAnalytics.add(listOf("Low stock",item.name,"1",item.stock.toString()+" "+item.uom+" remaining; minimum "+item.minStock+"; branch "+user.branch))}
    stockMovements.forEach{m->pdfAnalytics.add(listOf("Stock movement",m.optString("item_name"),m.optString("movement_type"),m.optString("created_at")+" · "+m.optString("branch")+" · "+m.optDouble("quantity_change")+" "+m.optString("unit")+" · "+m.optString("reference")))}
    val financialCurrencies=financialReport?.optJSONArray("currencies") ?: org.json.JSONArray()
    for(fi in 0 until financialCurrencies.length()){val f=financialCurrencies.optJSONObject(fi) ?: continue;val cur=f.optString("currency","USD");pdfAnalytics.add(listOf("Profit & Loss",cur+" income","",String.format(java.util.Locale.US,"%,.2f",f.optDouble("income"))));pdfAnalytics.add(listOf("Profit & Loss",cur+" expenses","",String.format(java.util.Locale.US,"%,.2f",f.optDouble("expenses"))));pdfAnalytics.add(listOf("Profit & Loss",cur+" net profit/loss","",String.format(java.util.Locale.US,"%,.2f",f.optDouble("netProfit"))))}
    pendingPdf=buildNativeReportPdf(context,filtered,company,from,to,pdfAnalytics);pdfLauncher.launch("Wimbrooke-Sales-Report.pdf") } catch(e:Exception){exportMessage=e.message ?: "Could not prepare PDF report."}
   },modifier=Modifier.weight(1f)){Text("SAVE PDF (.pdf)")}
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
   OutlinedButton(enabled=(filtered.isNotEmpty()||stockMovements.isNotEmpty()||financialReport!=null)&&!loading&&!invalidRange,onClick={
    val daily=filtered.groupBy{nativeReportDay(it.date)}.filterKeys{it.isNotBlank()}.toSortedMap()
    val salesRows=mutableListOf<List<Any?>>()
    salesRows.add(listOf("Receipt_No","Date","Branch","Customer","Status","Currency","Exchange_Rate","Total","Payments"))
    filtered.forEach{sale->salesRows.add(listOf(sale.id,sale.date,sale.branch,sale.customer,sale.status,sale.currency,sale.exchangeRate,sale.total,sale.payments.joinToString("; "){it.mode+": "+it.amount}))}
    val dailyRows=mutableListOf<List<Any?>>()
    dailyRows.add(listOf("Date","Transactions","Total","USDTransactions","ZiGTransactions","USDTotal","ZiGTotal","CASH","ECOCASH","BANK / SWIPE","DIRECT DEPOSIT","CREDIT"))
    daily.forEach{(day,list)->
     val usdList=list.filter{it.currency!="ZiG"};val zigList=list.filter{it.currency=="ZiG"}
     val paymentTotals=list.flatMap{it.payments}.groupBy{it.mode.uppercase()}.mapValues{entry->entry.value.sumOf{it.amount}}
     dailyRows.add(listOf(day,list.size,list.sumOf{it.total},usdList.size,zigList.size,usdList.sumOf{it.total},zigList.sumOf{it.total},paymentTotals["CASH"]?:0.0,paymentTotals["ECOCASH"]?:0.0,paymentTotals["BANK / SWIPE"]?:0.0,paymentTotals["DIRECT DEPOSIT"]?:0.0,paymentTotals["CREDIT"]?:0.0))
    }
    val customers=filtered.groupBy{Triple(it.customer.ifBlank{"Walk-in Customer"},it.branch,it.currency.ifBlank{"USD"})}
    val customerRows=mutableListOf<List<Any?>>();customerRows.add(listOf("Customer","Branch","Currency","Transactions","Sales_Total"))
    customers.forEach{(key,list)->customerRows.add(listOf(key.first,key.second,key.third,list.size,list.sumOf{it.total}))}
    val inventory=readCachedPosSnapshot(context,user.branch)?.items.orEmpty()
    val inventoryRows=mutableListOf<List<Any?>>();inventoryRows.add(listOf("Item_ID","Item","Type","Unit","Price","Branch_Stock","Minimum_Stock","Branch"))
    inventory.forEach{item->inventoryRows.add(listOf(item.id,item.name,item.type,item.uom,item.price,item.stock,item.minStock,user.branch))}
    val branchRows=mutableListOf<List<Any?>>();branchRows.add(listOf("Branch","Receipts","Sales_Total"))
    branchPerformance.forEach{(name,list)->branchRows.add(listOf(name,list.size,list.sumOf{it.total}))}
    val cashierRows=mutableListOf<List<Any?>>();cashierRows.add(listOf("Cashier","Receipts","Sales_Total"))
    cashierPerformance.forEach{(name,list)->cashierRows.add(listOf(name,list.size,list.sumOf{it.total}))}
    val paymentRows=mutableListOf<List<Any?>>();paymentRows.add(listOf("Payment_Mode","Entries","Amount"))
    paymentPerformance.forEach{(mode,list)->paymentRows.add(listOf(mode,list.size,list.sumOf{it.amount}))}
    val creditRows=mutableListOf<List<Any?>>();creditRows.add(listOf("Customer","Currency","Outstanding"))
    customerBalances.forEach{(name,list)->creditRows.add(listOf(name,list.first().currency,list.sumOf{it.balanceDue}))}
    val lowStockRows=mutableListOf<List<Any?>>();lowStockRows.add(listOf("Item","Stock","Unit","Minimum","Branch"))
    lowStockItems.forEach{item->lowStockRows.add(listOf(item.name,item.stock,item.uom,item.minStock,user.branch))}
    val stockMovementRows=mutableListOf<List<Any?>>();stockMovementRows.add(listOf("Date","Branch","Item_ID","Item","Movement_Type","Before","Change","After","Unit","Reference","Notes","Performed_By"))
    stockMovements.forEach{m->stockMovementRows.add(listOf(m.optString("created_at"),m.optString("branch"),m.optString("item_id"),m.optString("item_name"),m.optString("movement_type"),m.optDouble("quantity_before"),m.optDouble("quantity_change"),m.optDouble("quantity_after"),m.optString("unit"),m.optString("reference"),m.optString("notes"),m.optString("performed_by_name")))}
    val profitLossRows=mutableListOf<List<Any?>>();profitLossRows.add(listOf("Currency","Account_Code","Account","Type","Amount"))
    val plCurrencies=financialReport?.optJSONArray("currencies") ?: org.json.JSONArray()
    for(fi in 0 until plCurrencies.length()){val f=plCurrencies.optJSONObject(fi) ?: continue;val cur=f.optString("currency","USD");profitLossRows.add(listOf(cur,"","TOTAL INCOME","INCOME",f.optDouble("income")));profitLossRows.add(listOf(cur,"","TOTAL EXPENSES","EXPENSE",f.optDouble("expenses")));profitLossRows.add(listOf(cur,"","NET PROFIT / LOSS","NET",f.optDouble("netProfit")));val lines=f.optJSONArray("lines") ?: org.json.JSONArray();for(li in 0 until lines.length()){val line=lines.optJSONObject(li) ?: continue;if(line.optString("type")=="EXPENSE"||line.optString("type")=="INCOME")profitLossRows.add(listOf(cur,line.optString("code"),line.optString("name"),line.optString("type"),line.optDouble("periodBalance")))}}
    pendingExcel=buildNativeXlsx(listOf("Filtered_Sales" to salesRows,"Daily_Summary" to dailyRows,"Customer_Sales" to customerRows,"Inventory_Report" to inventoryRows,"Branch_Performance" to branchRows,"Cashier_Performance" to cashierRows,"Payment_Methods" to paymentRows,"Customer_Credit" to creditRows,"Low_Stock" to lowStockRows,"Profit_Loss" to profitLossRows,"Stock_Movements" to stockMovementRows))
    excelLauncher.launch("Wimbrooke-Filtered-Sales-Reports.xlsx")
   },modifier=Modifier.weight(1f)){Text("SAVE EXCEL (.xlsx)")}
  }
  Text("Excel includes Filtered Sales, Daily Summary, Customer Sales and Inventory Report. Inventory figures come from the last saved catalogue for this branch and may be outdated while offline.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=6.dp))
  if(exportMessage.isNotBlank()) Text(exportMessage,color=Color(0xFF176B45),fontSize=11.sp)
  filtered.sortedByDescending{it.date}.forEach { sale ->
   Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) {
    Column(Modifier.padding(12.dp)) {
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
      Text(sale.customer,color=TextPrimary,fontWeight=FontWeight.SemiBold)
      Text(if(sale.currency=="ZiG") "ZiG "+"%,.2f".format(sale.total) else "\$"+"%.2f".format(sale.total),color=TextPrimary,fontWeight=FontWeight.Bold)
     }
     Text(sale.date+"  •  "+sale.status,color=TextSecondary,fontSize=11.sp)
    }
   }
  }
  if(filtered.isEmpty()) Text("No completed sales match these dates.",color=TextSecondary,fontSize=12.sp)
  Text("This screen is read-only. Administrator-only financial statements are not included here.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=12.dp))
 }
}

private fun adminOrdersVouchersCacheKey(branch:String)="admin-orders-vouchers:"+branch.trim().lowercase()
private fun saveAdminOrdersVouchersCache(context:android.content.Context,branch:String,orders:List<JSONObject>,vouchers:List<JSONObject>){
 val a=org.json.JSONArray();orders.forEach{a.put(JSONObject(it.toString()))}
 val b=org.json.JSONArray();vouchers.forEach{b.put(JSONObject(it.toString()))}
 val saved=JSONObject().put("orders",a).put("vouchers",b).put("savedAt",System.currentTimeMillis())
 offlineCachePrefs(context).edit().putString(adminOrdersVouchersCacheKey(branch),saved.toString()).apply()
}
private fun readAdminOrdersVouchersCache(context:android.content.Context,branch:String):JSONObject?=try{
 offlineCachePrefs(context).getString(adminOrdersVouchersCacheKey(branch),null)?.let{JSONObject(it)}
}catch(_:Exception){null}

@Composable
private fun NativeOrdersVouchersScreen(user:StaffUser,token:String,branches:List<String>,initialBranch:String,onBack:()->Unit) {
 val context=androidx.compose.ui.platform.LocalContext.current
 var branch by remember{mutableStateOf(initialBranch.ifBlank{branches.firstOrNull().orEmpty()})}
 var cached by remember(branch){mutableStateOf(readAdminOrdersVouchersCache(context,branch))}
 var orders by remember(branch){mutableStateOf((0 until (cached?.optJSONArray("orders")?.length()?:0)).mapNotNull{cached?.optJSONArray("orders")?.optJSONObject(it)?.let{row->JSONObject(row.toString())}})}
 var vouchers by remember(branch){mutableStateOf((0 until (cached?.optJSONArray("vouchers")?.length()?:0)).mapNotNull{cached?.optJSONArray("vouchers")?.optJSONObject(it)?.let{row->JSONObject(row.toString())}})}
 var tab by remember{mutableStateOf("ORDERS")}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var receiveTarget by remember{mutableStateOf<JSONObject?>(null)}
 var receiveQuantity by remember{mutableStateOf("")}
 var voucherTarget by remember{mutableStateOf<JSONObject?>(null)}
 var voucherAction by remember{mutableStateOf("")}
 var rejectionReason by remember{mutableStateOf("")}
 var showNewOrder by remember{mutableStateOf(false)}
 var newSupplier by remember{mutableStateOf("")}
 var newItem by remember{mutableStateOf("")}
 var newInvoiceRef by remember{mutableStateOf("")}
 var newQuantity by remember{mutableStateOf("")}
 var newUnitCost by remember{mutableStateOf("")}
 var invoiceTarget by remember{mutableStateOf<JSONObject?>(null)}
 var invoiceReference by remember{mutableStateOf("")}
 var deleteTarget by remember{mutableStateOf<JSONObject?>(null)}
 var deleteKind by remember{mutableStateOf("")}
 var clearTarget by remember{mutableStateOf("")}
 val scope=rememberCoroutineScope()
 fun applyProjection(state:JSONObject){
  val orderRows=state.optJSONArray("orders")?:org.json.JSONArray()
  val voucherRows=state.optJSONArray("vouchers")?:org.json.JSONArray()
  orders=(0 until orderRows.length()).mapNotNull{orderRows.optJSONObject(it)?.let{row->JSONObject(row.toString())}}
  vouchers=(0 until voucherRows.length()).mapNotNull{voucherRows.optJSONObject(it)?.let{row->JSONObject(row.toString())}}
  saveAdminOrdersVouchersCache(context,branch,orders,vouchers);cached=readAdminOrdersVouchersCache(context,branch)
 }
 fun mutateProjection(success:String,change:(JSONObject)->Unit){
  if(user.role!="admin"){message="Administrator access required.";return}
  if(!hasValidatedNetwork(context)){message="Connect to the internet before changing purchase orders or vouchers.";return}
  scope.launch{busy=true;message="";try{
   val url=BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")
   val get=Request.Builder().url(url).header("Authorization","Bearer "+token).get().build()
   val root=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
   val state=root.optJSONObject("state")?:throw IOException("The production branch state is unavailable.")
   val baseline=JSONObject(state.toString())
   change(state)
   val payload=JSONObject().put("state",state).put("expectedUpdatedAt",root.optString("updatedAt")).put("baselineState",baseline)
   val put=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(payload.toString().toRequestBody(jsonType)).build()
   withContext(Dispatchers.IO){request(put){JSONObject(it)}}
   val latest=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
   val fresh=latest.optJSONObject("state")?:throw IOException("The change was saved, but the register could not be refreshed. Refresh before retrying.")
   applyProjection(fresh);message=success
  }catch(e:ApiHttpException){message=if(e.statusCode==409)"Business records changed on another device. Refresh and review before retrying." else e.message?:"The server rejected the change."}
  catch(e:Exception){message=e.message?:"Could not save the change. Refresh to check the server state."}
  finally{busy=false}}
 }
 fun createPurchaseOrder(){
  val supplier=newSupplier.trim();val item=newItem.trim();val qty=newQuantity.toDoubleOrNull();val cost=newUnitCost.toDoubleOrNull()
  if(supplier.isBlank()||item.isBlank()||qty==null||!qty.isFinite()||qty<=0||cost==null||!cost.isFinite()||cost<=0){message="Enter supplier, item, a positive quantity and a positive USD unit cost.";return}
  val id="PO-"+java.lang.Long.toString(System.currentTimeMillis(),36).uppercase()
  mutateProjection("Purchase order "+id+" created and saved for administrator approval."){state->
   val rows=state.optJSONArray("orders")?:org.json.JSONArray()
   rows.put(JSONObject().put("id",id).put("supplier",supplier).put("branch",branch).put("item",item).put("invoiceRef",newInvoiceRef.trim()).put("qty",qty).put("uom","each").put("unitCost",cost).put("total",Math.round(qty*cost*100.0)/100.0).put("status","PENDING_APPROVAL").put("created_at",java.time.Instant.now().toString()))
   state.put("orders",rows)
  }
  showNewOrder=false;newSupplier="";newItem="";newInvoiceRef="";newQuantity="";newUnitCost=""
 }
 fun approvePurchaseOrder(order:JSONObject){
  if(order.optString("status")!="PENDING_APPROVAL")return
  mutateProjection("Purchase order approved. Its supplier payment voucher is awaiting administrator authorisation."){state->
   val rows=state.optJSONArray("orders")?:org.json.JSONArray()
   var found=false
   for(i in 0 until rows.length()){val row=rows.optJSONObject(i);if(row?.optString("id")==order.optString("id")){row.put("status","APPROVED_UNPAID");found=true}}
   if(!found)throw IOException("This purchase order is no longer pending.")
   val vouchers=state.optJSONArray("vouchers")?:org.json.JSONArray()
   vouchers.put(0,JSONObject().put("id","PV-"+java.util.UUID.randomUUID().toString().replace("-","").take(8).uppercase()).put("poId",order.optString("id")).put("payee",order.optString("supplier")).put("branch",branch).put("amount",order.optDouble("total")).put("mode","CASH").put("status","PENDING_AUTHORIZATION").put("note","Payment request for "+order.optString("id")).put("invoiceRef",order.optString("invoiceRef")).put("created_at",java.time.Instant.now().toString()))
   state.put("orders",rows).put("vouchers",vouchers)
  }
 }

 var pendingVoucherPdf by remember{mutableStateOf<ByteArray?>(null)}
 val voucherPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->
  val bytes=pendingVoucherPdf
  if(uri!=null&&bytes!=null){
   try{context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected PDF destination.");message="Payment voucher PDF saved successfully."}
   catch(e:Exception){message=e.message?:"Could not save payment voucher PDF."}
  }else if(uri==null)message="Payment voucher PDF export cancelled."
  pendingVoucherPdf=null
 }
 fun exportVoucherPdf(v:JSONObject){
  try{
   val order=orders.firstOrNull{it.optString("id")==v.optString("poId")}
   val bytes=createPaymentVoucherPdf(context,v,order)
   pendingVoucherPdf=bytes
   val safe=v.optString("id","payment-voucher").replace(Regex("[^A-Za-z0-9_-]"),"_")
   voucherPdfLauncher.launch("Wimbrooke-Payment-Voucher-"+safe+".pdf")
  }catch(e:Exception){message=e.message?:"Could not prepare payment voucher PDF."}
 }
 fun refresh(){
  if(!hasValidatedNetwork(context)){
   cached=readAdminOrdersVouchersCache(context,branch)
   val saved=cached
   orders=(0 until (saved?.optJSONArray("orders")?.length()?:0)).mapNotNull{saved?.optJSONArray("orders")?.optJSONObject(it)?.let{row->JSONObject(row.toString())}}
   vouchers=(0 until (saved?.optJSONArray("vouchers")?.length()?:0)).mapNotNull{saved?.optJSONArray("vouchers")?.optJSONObject(it)?.let{row->JSONObject(row.toString())}}
   val stamp=saved?.optLong("savedAt",0L)?:0L
   message=if(saved==null) "OFFLINE: no saved purchase-order or voucher records for this branch yet." else "OFFLINE · showing last saved records from "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(stamp))+". These may be outdated; actions require internet."
   return
  }
  if(branch.isBlank()){message="No branch is available.";return}
  scope.launch {
   busy=true;message=""
   try {
    val url=BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")
    val req=Request.Builder().url(url).header("Authorization","Bearer "+token).get().build()
    val data=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    val state=data.optJSONObject("state")?:throw IOException("The production branch state is unavailable.")
    fun rows(root:String,projectedKey:String):List<JSONObject>{val map=state.optJSONObject(root)?:JSONObject();val a=map.optJSONArray(branch)?:state.optJSONArray(projectedKey)?:org.json.JSONArray();return (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{row->JSONObject(row.toString())}}}
    orders=rows("branchOrders","orders");vouchers=rows("branchVouchers","vouchers")
    saveAdminOrdersVouchersCache(context,branch,orders,vouchers)
    cached=readAdminOrdersVouchersCache(context,branch)
    message="Loaded "+orders.size+" purchase orders and "+vouchers.size+" payment vouchers for "+branch+"."
   }catch(e:Exception){
    cached=readAdminOrdersVouchersCache(context,branch)
    if(cached!=null){
     orders=(0 until (cached?.optJSONArray("orders")?.length()?:0)).mapNotNull{cached?.optJSONArray("orders")?.optJSONObject(it)?.let{row->JSONObject(row.toString())}}
     vouchers=(0 until (cached?.optJSONArray("vouchers")?.length()?:0)).mapNotNull{cached?.optJSONArray("vouchers")?.optJSONObject(it)?.let{row->JSONObject(row.toString())}}
     val stamp=cached?.optLong("savedAt",0L)?:0L
     message=(e.message?:"Could not refresh.")+" Showing saved records from "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(stamp))+"; actions remain unavailable offline."
    }else message=e.message?:"Could not load orders and vouchers."
   }
   finally{busy=false}
  }
 }
 fun updateVoucherMode(voucher:JSONObject,mode:String){
  if(user.role!="admin"){message="Only an administrator can select the payment method.";return}
  if(!hasValidatedNetwork(context)){message="Connect before changing a payment voucher.";return}
  if(mode !in listOf("CASH","ECOCASH","BANK / SWIPE","DIRECT DEPOSIT"))return
  scope.launch{busy=true;try{
   val url=BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")
   val get=Request.Builder().url(url).header("Authorization","Bearer "+token).get().build()
   val root=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
   val state=root.optJSONObject("state")?:throw IOException("The production branch state is unavailable.")
   val baseline=JSONObject(state.toString())
   val map=state.optJSONObject("branchVouchers")?:JSONObject()
   val rows=map.optJSONArray(branch)?:state.optJSONArray("vouchers")?:org.json.JSONArray()
   var found=false
   for(i in 0 until rows.length()){val row=rows.optJSONObject(i);if(row?.optString("id")==voucher.optString("id")&&row.optString("status")=="PENDING_AUTHORIZATION"){row.put("mode",mode);found=true}}
   if(!found)throw IOException("This voucher is no longer pending. Refresh the authorisation queue.")
   val payload=JSONObject().put("state",state).put("expectedUpdatedAt",root.optString("updatedAt")).put("baselineState",baseline)
   val put=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(payload.toString().toRequestBody(jsonType)).build()
   withContext(Dispatchers.IO){request(put){JSONObject(it)}}
   message="Payment method updated to "+mode+". The payment has not yet been authorised."
   refresh()
  }catch(e:ApiHttpException){message=if(e.statusCode==409)"Voucher data changed on another device. Refresh before changing the payment method." else e.message?:"Could not update the payment method."}
  catch(e:Exception){message=e.message?:"Could not update the payment method."}
  finally{busy=false}}
 }
 fun postAction(path:String,payload:JSONObject,success:String){
  if(!hasValidatedNetwork(context)){message="Connect to the internet before making this financial or stock change.";return}
  scope.launch{
   busy=true;message=""
   try{
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+path).header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
    withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    message=success
    refresh()
   }catch(e:Exception){message=e.message?: "The server rejected this action."}
   finally{busy=false}
  }
 }
 LaunchedEffect(branch){refresh()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  TextButton(onClick=onBack){Text(if(user.role=="admin")"‹ BACK TO ADMINISTRATOR DASHBOARD" else "‹ BACK TO MANAGER WORKSPACE")}
  Text("ORDERS & VOUCHERS",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text(if(user.role=="admin")"Administrator · Review and process server records" else "Manager · Receive paid purchase orders for your assigned branch",color=TextSecondary,fontSize=12.sp)
  Text("BRANCH",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=14.dp))
  Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   branches.forEach{name->OutlinedButton(onClick={branch=name},enabled=!busy){Text(name)}}
  }
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.padding(top=12.dp)){
   OutlinedButton(onClick={tab="ORDERS"}){Text("ORDERS ("+orders.size+")")}
   if(user.role=="admin"){
    OutlinedButton(onClick={tab="AUTHORISATIONS"}){Text("PAYMENT AUTHORISATIONS ("+vouchers.count{it.optString("status")=="PENDING_AUTHORIZATION"}+")")}
    OutlinedButton(onClick={tab="VOUCHERS"}){Text("ALL VOUCHERS ("+vouchers.size+")")}
   }
   OutlinedButton(onClick={refresh()},enabled=!busy){Text(if(busy)"…" else "REFRESH")}
  }
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  if(tab=="ORDERS"){
   if(user.role=="admin"){
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth().padding(vertical=8.dp)){
     Button(onClick={showNewOrder=true},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.weight(1f)){Text("+ CREATE PURCHASE ORDER")}
     OutlinedButton(onClick={clearTarget="ORDERS"},enabled=!busy&&orders.any{it.optString("status").equals("PENDING_APPROVAL",true)}&&hasValidatedNetwork(context)){Text("CLEAR PENDING")}
    }
   }
   orders.forEach{o->
    val status=o.optString("status").uppercase()
    val remaining=(o.optDouble("qty")-o.optDouble("receivedQty")).coerceAtLeast(0.0)
    Column(Modifier.fillMaxWidth().padding(vertical=9.dp)){
     Text(o.optString("item","Purchase order"),color=TextPrimary,fontWeight=FontWeight.SemiBold)
     Text(o.optString("id")+" · "+status,color=TextSecondary,fontSize=11.sp)
     Text("Quantity: "+o.optDouble("qty")+" · Received: "+o.optDouble("receivedQty")+" · Remaining: "+remaining+" · Unit cost: "+o.optDouble("unitCost"),color=TextSecondary,fontSize=12.sp)
     Text("Supplier: "+o.optString("supplier")+" · "+o.optString("created_at"),color=TextSecondary,fontSize=11.sp)
     if(user.role=="admin"){
      Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxWidth()){
       OutlinedButton(onClick={invoiceTarget=o;invoiceReference=o.optString("invoiceRef")},enabled=!busy&&hasValidatedNetwork(context)){Text("INVOICE REF")}
       if(status=="PENDING_APPROVAL"){
        Button(onClick={approvePurchaseOrder(o)},enabled=!busy&&hasValidatedNetwork(context)){Text("APPROVE")}
        TextButton(onClick={deleteKind="ORDER";deleteTarget=o},enabled=!busy&&hasValidatedNetwork(context)){Text("DELETE")}
       }
      }
     }
     if(status=="PAID"||status=="PARTIALLY_RECEIVED"){
      OutlinedButton(onClick={receiveTarget=o;receiveQuantity=remaining.toString()},enabled=!busy&&remaining>0&&hasValidatedNetwork(context),modifier=Modifier.padding(top=6.dp)){Text("RECEIVE GOODS")}
     }
    }
    Divider(color=Color(0xFFD7E0EC))
   }
  } else {
   if(user.role=="admin"&&tab=="VOUCHERS"){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){OutlinedButton(onClick={clearTarget="VOUCHERS"},enabled=!busy&&vouchers.any{it.optString("status").equals("PENDING_AUTHORIZATION",true)}&&hasValidatedNetwork(context)){Text("CLEAR PENDING")}}
   }
   val visibleVouchers=if(tab=="AUTHORISATIONS")vouchers.filter{it.optString("status").uppercase() in listOf("PENDING_AUTHORIZATION","PAID")} else vouchers
   visibleVouchers.forEach{v->
    val status=v.optString("status").uppercase()
    Column(Modifier.fillMaxWidth().padding(vertical=9.dp)){
     Text(v.optString("payee","Payment voucher"),color=TextPrimary,fontWeight=FontWeight.SemiBold)
     Text(v.optString("id")+" · "+status,color=TextSecondary,fontSize=11.sp)
     Text(v.optString("currency","USD")+" "+v.optDouble("amount")+" · "+v.optString("mode"),color=TextSecondary,fontSize=12.sp)
     Text("Branch: "+branch+" · PO: "+v.optString("poId"),color=TextSecondary,fontSize=11.sp)
     if(v.optString("requested_by").isNotBlank())Text("Requested by: "+v.optString("requested_by"),color=TextSecondary,fontSize=11.sp)
     if(user.role=="admin"){
      Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxWidth()){
       OutlinedButton(onClick={exportVoucherPdf(v)},enabled=!busy){Text("DOWNLOAD VOUCHER PDF")}
       if(status=="PENDING_AUTHORIZATION")TextButton(onClick={deleteKind="VOUCHER";deleteTarget=v},enabled=!busy&&hasValidatedNetwork(context)){Text("DELETE PENDING")}
      }
     }
     if(status=="PENDING_AUTHORIZATION"&&user.role=="admin"){
      var modeExpanded by remember(v.optString("id")){mutableStateOf(false)}
      OutlinedButton(onClick={modeExpanded=true},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.padding(top=6.dp)){
       Text("PAYMENT METHOD · "+v.optString("mode","CASH"))
      }
      DropdownMenu(expanded=modeExpanded,onDismissRequest={modeExpanded=false}){
       listOf("CASH","ECOCASH","BANK / SWIPE","DIRECT DEPOSIT").forEach{mode->
        DropdownMenuItem(text={Text(mode)},onClick={modeExpanded=false;updateVoucherMode(v,mode)})
       }
      }
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.padding(top=6.dp)){
       Button(onClick={voucherTarget=v;voucherAction="AUTHORIZE"},enabled=!busy&&hasValidatedNetwork(context)){Text("AUTHORISE")}
       OutlinedButton(onClick={voucherTarget=v;voucherAction="REJECT";rejectionReason=""},enabled=!busy&&hasValidatedNetwork(context)){Text("REJECT")}
      }
     }
    }
    Divider(color=Color(0xFFD7E0EC))
   }
  }
 }
 if(showNewOrder){
  AlertDialog(onDismissRequest={if(!busy)showNewOrder=false},title={Text("Create Purchase Order")},text={
   Column(Modifier.verticalScroll(rememberScrollState())){
    Text("Branch: "+branch+" · New orders await administrator approval.",fontSize=11.sp,color=TextSecondary)
    OutlinedTextField(value=newSupplier,onValueChange={newSupplier=it},label={Text("Supplier name *")},enabled=!busy)
    OutlinedTextField(value=newItem,onValueChange={newItem=it},label={Text("Item / product name *")},enabled=!busy)
    OutlinedTextField(value=newInvoiceRef,onValueChange={newInvoiceRef=it},label={Text("Supplier invoice / reference")},enabled=!busy)
    OutlinedTextField(value=newQuantity,onValueChange={newQuantity=it},label={Text("Quantity *")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy)
    OutlinedTextField(value=newUnitCost,onValueChange={newUnitCost=it},label={Text("Unit cost (USD) *")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy)
    val q=newQuantity.toDoubleOrNull()?:0.0;val c=newUnitCost.toDoubleOrNull()?:0.0
    Text("Order total: USD "+String.format(java.util.Locale.US,"%.2f",q*c),fontWeight=FontWeight.Bold,color=TextPrimary)
   }
  },confirmButton={TextButton(enabled=!busy&&newSupplier.isNotBlank()&&newItem.isNotBlank()&&(newQuantity.toDoubleOrNull()?:0.0)>0&&(newUnitCost.toDoubleOrNull()?:0.0)>0&&hasValidatedNetwork(context),onClick={createPurchaseOrder()}){Text("RAISE PURCHASE ORDER")}},dismissButton={TextButton(onClick={showNewOrder=false},enabled=!busy){Text("CANCEL")}})
 }
 if(invoiceTarget!=null){
  val target=invoiceTarget!!
  AlertDialog(onDismissRequest={if(!busy)invoiceTarget=null},title={Text("Edit supplier invoice reference")},text={
   Column{
    Text("Purchase order "+target.optString("id"))
    OutlinedTextField(value=invoiceReference,onValueChange={invoiceReference=it},label={Text("Invoice / reference number")},enabled=!busy)
   }
  },confirmButton={TextButton(enabled=!busy&&hasValidatedNetwork(context),onClick={
   val id=target.optString("id");val value=invoiceReference.trim()
   mutateProjection("Invoice reference saved for "+id+"."){state->
    val rows=state.optJSONArray("orders")?:org.json.JSONArray()
    for(i in 0 until rows.length()){val row=rows.optJSONObject(i);if(row?.optString("id")==id)row.put("invoiceRef",value)}
    val pay=state.optJSONArray("vouchers")?:org.json.JSONArray()
    for(i in 0 until pay.length()){val row=pay.optJSONObject(i);if(row?.optString("poId")==id)row.put("invoiceRef",value)}
    state.put("orders",rows).put("vouchers",pay)
   }
   invoiceTarget=null
  }){Text("SAVE REFERENCE")}},dismissButton={TextButton(onClick={invoiceTarget=null},enabled=!busy){Text("CANCEL")}})
 }
 if(deleteTarget!=null){
  val target=deleteTarget!!
  val kind=deleteKind
  AlertDialog(onDismissRequest={if(!busy){deleteTarget=null;deleteKind=""}},title={Text(if(kind=="ORDER")"Delete pending purchase order?" else "Delete pending payment voucher?")},text={Text(if(kind=="ORDER")"Delete "+target.optString("id")+"? Only orders awaiting approval can be deleted. Approved, paid or received orders are retained." else "Delete pending voucher "+target.optString("id")+"? This will not move money or change any account balance.")},confirmButton={TextButton(enabled=!busy&&hasValidatedNetwork(context),onClick={
   val id=target.optString("id")
   mutateProjection(if(kind=="ORDER")"Pending purchase order deleted." else "Pending payment voucher deleted. No balance was changed."){state->
    val key=if(kind=="ORDER")"orders" else "vouchers"
    val old=state.optJSONArray(key)?:org.json.JSONArray();val next=org.json.JSONArray();var found=false
    for(i in 0 until old.length()){val row=old.optJSONObject(i);if(row!=null){if(row.optString("id")==id){if(kind=="ORDER"&&row.optString("status")!="PENDING_APPROVAL")throw IOException("Only pending purchase orders can be deleted.");if(kind=="VOUCHER"&&row.optString("status")!="PENDING_AUTHORIZATION")throw IOException("Only pending payment vouchers can be deleted.");found=true}else next.put(row)}}
    if(!found)throw IOException("This record no longer exists. Refresh the register.")
    state.put(key,next)
   }
   deleteTarget=null;deleteKind=""
  }){Text("DELETE")}},dismissButton={TextButton(onClick={deleteTarget=null;deleteKind=""},enabled=!busy){Text("CANCEL")}})
 }
 if(clearTarget.isNotBlank()){
  val kind=clearTarget
  val count=if(kind=="ORDERS")orders.count{it.optString("status").equals("PENDING_APPROVAL",true)} else vouchers.count{it.optString("status").equals("PENDING_AUTHORIZATION",true)}
  AlertDialog(onDismissRequest={if(!busy)clearTarget=""},title={Text(if(kind=="ORDERS")"Clear pending purchase orders?" else "Clear pending payment vouchers?")},text={Text(if(kind=="ORDERS")"Remove only the "+count+" purchase orders still awaiting approval from "+branch+"? Approved, paid and received order history will be retained." else "Remove only the "+count+" vouchers still awaiting authorisation from "+branch+"? Paid and rejected voucher history will be retained. No account balance will change.")},confirmButton={TextButton(enabled=!busy&&hasValidatedNetwork(context),onClick={
   mutateProjection(if(kind=="ORDERS")"Pending purchase orders cleared. Approved and received history was retained." else "Pending payment vouchers cleared. Paid and rejected history was retained."){state->
    val key=if(kind=="ORDERS")"orders" else "vouchers";val old=state.optJSONArray(key)?:org.json.JSONArray();val kept=org.json.JSONArray()
    for(i in 0 until old.length()){val row=old.optJSONObject(i)?:continue;val pending=if(kind=="ORDERS")row.optString("status").equals("PENDING_APPROVAL",true) else row.optString("status").equals("PENDING_AUTHORIZATION",true);if(!pending)kept.put(row)}
    state.put(key,kept)
   }
   clearTarget=""
  }){Text("CLEAR REGISTER")}},dismissButton={TextButton(onClick={clearTarget=""},enabled=!busy){Text("CANCEL")}})
 }
 receiveTarget?.let{o->
  AlertDialog(onDismissRequest={if(!busy)receiveTarget=null},title={Text("Receive purchase order goods")},text={
   Column{
    Text(o.optString("item")+" · Remaining "+(o.optDouble("qty")-o.optDouble("receivedQty")).coerceAtLeast(0.0))
    OutlinedTextField(value=receiveQuantity,onValueChange={receiveQuantity=it},label={Text("Quantity physically received")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
    Text("The server will update the branch stock and received quantity.",fontSize=12.sp)
   }
  },confirmButton={TextButton(enabled=!busy,onClick={
   val qty=receiveQuantity.toDoubleOrNull()
   val remaining=(o.optDouble("qty")-o.optDouble("receivedQty")).coerceAtLeast(0.0)
   if(qty==null||!qty.isFinite()||qty<=0||qty>remaining)message="Enter a quantity greater than zero and no more than the remaining quantity."
   else{receiveTarget=null;postAction("api/admin/orders/"+java.net.URLEncoder.encode(o.optString("id"),"UTF-8")+"/receive",JSONObject().put("branch",branch).put("quantity",qty),"Goods received. The server has updated branch stock.")}
  }){Text("CONFIRM RECEIPT")}},dismissButton={TextButton(onClick={receiveTarget=null},enabled=!busy){Text("CANCEL")}})
 }
 voucherTarget?.let{v->
  AlertDialog(onDismissRequest={if(!busy){voucherTarget=null;voucherAction=""}},title={Text(if(voucherAction=="AUTHORIZE")"Authorise payment voucher" else "Reject payment request")},text={
   Column{
    Text(v.optString("payee")+" · "+v.optString("currency","USD")+" "+v.optDouble("amount"))
    if(voucherAction=="AUTHORIZE")Text("The server checks the branch wallet balance, records the payment, updates a linked purchase order and creates the accounting journal.")
    else OutlinedTextField(value=rejectionReason,onValueChange={rejectionReason=it},label={Text("Reason for rejection")},minLines=2)
   }
  },confirmButton={TextButton(enabled=!busy,onClick={
   val action=voucherAction
   if(action=="AUTHORIZE"){
    voucherTarget=null;voucherAction=""
    postAction("api/admin/vouchers/"+java.net.URLEncoder.encode(v.optString("id"),"UTF-8")+"/authorize",JSONObject().put("branch",branch),"Voucher authorised and payment processed by the server.")
   }else{
    voucherTarget=null;voucherAction=""
    postAction("api/admin/vouchers/"+java.net.URLEncoder.encode(v.optString("id"),"UTF-8")+"/reject",JSONObject().put("branch",branch).put("reason",rejectionReason.trim()),"Payment request rejected.")
   }
  }){Text(if(voucherAction=="AUTHORIZE")"AUTHORISE PAYMENT" else "CONFIRM REJECTION")}},dismissButton={TextButton(onClick={voucherTarget=null;voucherAction=""},enabled=!busy){Text("CANCEL")}})
 }
}

@Composable
private fun NativeStaffActivityScreen(token:String,onBack:()->Unit) {
 val context=androidx.compose.ui.platform.LocalContext.current
 var staff by remember{mutableStateOf(listOf<JSONObject>())}
 var activities by remember{mutableStateOf(listOf<JSONObject>())}
 var tab by remember{mutableStateOf("STAFF")}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var showingOfflineCache by remember{mutableStateOf(false)}
 var newUsername by remember{mutableStateOf("")}
 var newFullName by remember{mutableStateOf("")}
 var newEmail by remember{mutableStateOf("")}
 var newPassword by remember{mutableStateOf("")}
 var newBranch by remember{mutableStateOf("")}
 var newRole by remember{mutableStateOf("worker")}
 var creatingStaff by remember{mutableStateOf(false)}
 var editingStaffId by remember{mutableStateOf("")}
 var editFullName by remember{mutableStateOf("")}
 var editBranch by remember{mutableStateOf("")}
 var editRole by remember{mutableStateOf("worker")}
 var editPassword by remember{mutableStateOf("")}
 var savingStaffEdit by remember{mutableStateOf(false)}
 var confirmStaffAction by remember{mutableStateOf("")}
 var confirmStaffId by remember{mutableStateOf("")}
 var confirmStaffName by remember{mutableStateOf("")}
 var staffActionBusy by remember{mutableStateOf(false)}
 val scope=rememberCoroutineScope()
 fun cachedRows(key:String):List<JSONObject> = try {
  val a=org.json.JSONArray(offlineCachePrefs(context).getString(key,"[]")?:"[]")
  (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{v->JSONObject(v.toString())}}
 }catch(_:Exception){emptyList()}
 fun loadCache(){
  staff=cachedRows("admin-staff-cache")
  activities=cachedRows("admin-activity-cache")
  showingOfflineCache=true
  message=if(staff.isEmpty()&&activities.isEmpty()) "OFFLINE: no saved staff or audit records are available on this device yet." else "OFFLINE · Showing encrypted saved records. These may be out of date; no changes can be made here."
 }
 fun refresh(){
  if(!hasValidatedNetwork(context)){loadCache();return}
  scope.launch {
   busy=true;message=""
   try {
    val staffReq=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/staff").header("Authorization","Bearer "+token).get().build()
    val activityReq=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/activity").header("Authorization","Bearer "+token).get().build()
    val results=withContext(Dispatchers.IO){listOf(request(staffReq){JSONObject(it)},request(activityReq){JSONObject(it)})}
    fun rows(data:JSONObject,key:String):List<JSONObject>{val a=data.optJSONArray(key)?:org.json.JSONArray();return (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{v->JSONObject(v.toString())}}}
    staff=rows(results[0],"staff");activities=rows(results[1],"activities")
    offlineCachePrefs(context).edit()
     .putString("admin-staff-cache",org.json.JSONArray(staff).toString())
     .putString("admin-activity-cache",org.json.JSONArray(activities).toString()).apply()
    showingOfflineCache=false
    message="Loaded "+staff.size+" staff accounts and "+activities.size+" recent audit events."
   }catch(e:Exception){
    loadCache()
    if(staff.isEmpty()&&activities.isEmpty())message=e.message?:"Could not load staff activity."
   }
   finally{busy=false}
  }
 }
 LaunchedEffect(Unit){refresh()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  NativeBackButton("Administrator dashboard",onBack)
  Text("STAFF & ACTIVITY",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Administrator-only staff register and audit history.",color=TextSecondary,fontSize=12.sp)
  if(showingOfflineCache) Text("OFFLINE · SAVED DEVICE COPY",color=Color(0xFF80520E),fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=6.dp))
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.padding(top=12.dp)){
   OutlinedButton(onClick={tab="STAFF"}){Text("STAFF ("+staff.size+")")}
   OutlinedButton(onClick={tab="ACTIVITY"}){Text("ACTIVITY ("+activities.size+")")}
   OutlinedButton(onClick={refresh()},enabled=!busy){Text(if(busy)"…" else "REFRESH")}
  }
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  if(tab=="STAFF"){
   Text("CREATE STAFF ACCOUNT",color=TextPrimary,fontSize=15.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=10.dp))
   Text("The server creates the account ID and securely stores the password. Account creation requires internet.",color=TextSecondary,fontSize=11.sp)
   OutlinedTextField(value=newUsername,onValueChange={newUsername=it.lowercase().filter{c->c.isLetterOrDigit()||c=='.'||c=='_'||c=='-'}.take(32)},label={Text("Username")},singleLine=true,enabled=!creatingStaff,modifier=Modifier.fillMaxWidth())
   OutlinedTextField(value=newFullName,onValueChange={newFullName=it.take(100)},label={Text("Full name")},singleLine=true,enabled=!creatingStaff,modifier=Modifier.fillMaxWidth())
   OutlinedTextField(value=newEmail,onValueChange={newEmail=it.take(160)},label={Text("Email (optional)")},singleLine=true,enabled=!creatingStaff,modifier=Modifier.fillMaxWidth())
   OutlinedTextField(value=newPassword,onValueChange={newPassword=it.take(4096)},label={Text("Temporary password")},singleLine=true,enabled=!creatingStaff,modifier=Modifier.fillMaxWidth())
   OutlinedTextField(value=newBranch,onValueChange={newBranch=it.take(100)},label={Text("Assigned branch")},singleLine=true,enabled=!creatingStaff,modifier=Modifier.fillMaxWidth())
   Text("ROLE",color=TextSecondary,fontSize=10.sp,modifier=Modifier.padding(top=6.dp))
   Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){
    listOf("worker","manager","accountant","admin").forEach{r->OutlinedButton(onClick={newRole=r},enabled=!creatingStaff){Text(if(newRole==r)"✓ "+r.uppercase() else r.uppercase())}}
   }
   OutlinedButton(onClick={
    val username=newUsername.trim();val fullName=newFullName.trim();val branch=newBranch.trim();val password=newPassword
    if(!username.matches(Regex("[a-z0-9._-]{3,32}")))message="Username must be 3–32 lowercase letters, numbers, dots, underscores or hyphens."
    else if(fullName.length !in 2..100)message="Enter the staff member's full name."
    else if(password.isEmpty())message="Enter a temporary password."
    else if(branch.isBlank())message="Enter the staff member's assigned branch."
    else if(!hasValidatedNetwork(context))message="OFFLINE: staff accounts can only be created by the production server."
    else scope.launch {
     creatingStaff=true;message=""
     try {
      val payload=JSONObject().put("username",username).put("fullName",fullName).put("password",password).put("role",newRole).put("branch",branch)
      if(newEmail.trim().isNotBlank())payload.put("email",newEmail.trim())
      val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/staff").header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
      withContext(Dispatchers.IO){request(req){JSONObject(it)}}
      newUsername="";newFullName="";newEmail="";newPassword="";newBranch="";newRole="worker"
      message="The production server created the staff account. Refreshing the staff register."
      refresh()
     }catch(e:ApiHttpException){message=if(e.statusCode==409)"That username or email is already in use. Choose different details." else e.message?:"The server rejected the staff account."}
     catch(e:Exception){message=e.message?:"Could not confirm account creation. Refresh the staff register before trying again."}
     finally{creatingStaff=false}
    }
   },enabled=!creatingStaff&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(creatingStaff)"CREATING ACCOUNT…" else "CREATE STAFF ACCOUNT")}
   Divider(color=Color(0xFFD7E0EC),modifier=Modifier.padding(vertical=12.dp))
   staff.forEach{u->
    val uid=u.optString("id")
    val isActive=u.opt("active")?.toString() in listOf("true","1")
    Column(Modifier.fillMaxWidth().padding(vertical=9.dp)){
     Text(u.optString("full_name",u.optString("username")),color=TextPrimary,fontWeight=FontWeight.SemiBold)
     Text("@"+u.optString("username")+" · "+u.optString("role").uppercase()+" · "+u.optString("branch"),color=TextSecondary,fontSize=12.sp)
     Text((if(isActive)"ACTIVE" else "INACTIVE")+" · "+u.optString("email"),color=if(isActive)Color(0xFF77D6A0) else Color(0xFFFF9A9A),fontSize=11.sp)
     Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
      TextButton(onClick={editingStaffId=uid;editFullName=u.optString("full_name");editBranch=u.optString("branch");editRole=u.optString("role").ifBlank{"worker"};editPassword=""},enabled=!showingOfflineCache&&!staffActionBusy){Text("EDIT")}
      TextButton(onClick={confirmStaffId=uid;confirmStaffName=u.optString("full_name",u.optString("username"));confirmStaffAction=if(isActive)"DEACTIVATE" else "ACTIVATE"},enabled=!showingOfflineCache&&!staffActionBusy){Text(if(isActive)"DEACTIVATE" else "ACTIVATE")}
      TextButton(onClick={confirmStaffId=uid;confirmStaffName=u.optString("full_name",u.optString("username"));confirmStaffAction="DELETE"},enabled=!showingOfflineCache&&!staffActionBusy){Text("PERMANENT DELETE",color=Color(0xFFB42318))}
     }
     if(editingStaffId==uid){
      Divider(color=Color(0xFFD7E0EC))
      Text("EDIT STAFF ACCOUNT",color=TextPrimary,fontWeight=FontWeight.Bold)
      OutlinedTextField(value=editFullName,onValueChange={editFullName=it.take(100)},label={Text("Full name")},singleLine=true,enabled=!savingStaffEdit,modifier=Modifier.fillMaxWidth())
      OutlinedTextField(value=editBranch,onValueChange={editBranch=it.take(100)},label={Text("Assigned branch")},singleLine=true,enabled=!savingStaffEdit,modifier=Modifier.fillMaxWidth())
      Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){
       listOf("worker","manager","accountant","admin").forEach{r->OutlinedButton(onClick={editRole=r},enabled=!savingStaffEdit){Text(if(editRole==r)"✓ "+r.uppercase() else r.uppercase())}}
      }
      OutlinedTextField(value=editPassword,onValueChange={editPassword=it.take(4096)},label={Text("New password (leave blank to keep current)")},singleLine=true,enabled=!savingStaffEdit,modifier=Modifier.fillMaxWidth())
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
       OutlinedButton(onClick={editingStaffId=""},enabled=!savingStaffEdit){Text("CANCEL")}
       Button(onClick={
        val full=editFullName.trim();val branch=editBranch.trim()
        if(full.length !in 2..100)message="Full name must be 2–100 characters."
        else if(branch.isBlank())message="Assigned branch is required."
        else if(!hasValidatedNetwork(context))message="OFFLINE: staff changes require the production server."
        else scope.launch {
         savingStaffEdit=true;message=""
         try{
          val payload=JSONObject().put("fullName",full).put("branch",branch).put("role",editRole)
          if(editPassword.isNotEmpty())payload.put("password",editPassword)
          val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/staff/"+java.net.URLEncoder.encode(uid,"UTF-8")).header("Authorization","Bearer "+token).put(payload.toString().toRequestBody(jsonType)).build()
          withContext(Dispatchers.IO){request(req){JSONObject(it)}}
          editingStaffId="";editPassword="";message="Staff account updated by the server.";refresh()
         }catch(e:ApiHttpException){message=if(e.statusCode==409)"The server blocked this change to protect the last active administrator." else e.message?:"The server rejected the staff update."}
         catch(e:Exception){message=e.message?:"Could not confirm the staff update. Refresh before retrying."}
         finally{savingStaffEdit=false}
        }
       },enabled=!savingStaffEdit&&hasValidatedNetwork(context)){Text(if(savingStaffEdit)"SAVING…" else "SAVE CHANGES")}
      }
     }
    }
    Divider(color=Color(0xFFD7E0EC))
   }
  } else {
   activities.forEach{a->
    Column(Modifier.fillMaxWidth().padding(vertical=9.dp)){
     Text(a.optString("action").replace('_',' ').uppercase(),color=TextPrimary,fontWeight=FontWeight.SemiBold)
     Text(a.optString("full_name",a.optString("username"))+" · "+a.optString("branch"),color=TextSecondary,fontSize=12.sp)
     Text(a.optString("record_type")+" · "+a.optString("record_id"),color=TextSecondary,fontSize=11.sp)
     Text(a.optString("created_at"),color=TextSecondary,fontSize=10.sp)
     if(a.optString("details").isNotBlank())Text(a.optString("details"),color=TextSecondary,fontSize=11.sp)
    }
    Divider(color=Color(0xFFD7E0EC))
   }
  }
 }
 if(confirmStaffAction.isNotBlank()){
  val action=confirmStaffAction
  AlertDialog(
   onDismissRequest={if(!staffActionBusy)confirmStaffAction=""},
   title={Text(if(action=="DELETE")"Permanently delete staff account?" else if(action=="DEACTIVATE")"Deactivate staff account?" else "Activate staff account?")},
   text={Text(if(action=="DELETE")"This permanently removes "+confirmStaffName+"'s login and sessions. Financial transactions and audit history are retained. This cannot be undone." else if(action=="DEACTIVATE")"This disables "+confirmStaffName+"'s login and revokes their sessions." else "This reactivates "+confirmStaffName+"'s account.")},
   confirmButton={TextButton(enabled=!staffActionBusy,onClick={
    val idToChange=confirmStaffId
    scope.launch {
     staffActionBusy=true
     try{
      if(!hasValidatedNetwork(context))throw IllegalStateException("OFFLINE: staff account changes require the production server.")
      val req=if(action=="DELETE") Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/staff/"+java.net.URLEncoder.encode(idToChange,"UTF-8")).header("Authorization","Bearer "+token).delete().build()
       else Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/staff/"+java.net.URLEncoder.encode(idToChange,"UTF-8")).header("Authorization","Bearer "+token).put(JSONObject().put("active",action=="ACTIVATE").toString().toRequestBody(jsonType)).build()
      withContext(Dispatchers.IO){request(req){JSONObject(it)}}
      confirmStaffAction="";message=if(action=="DELETE")"Staff account permanently deleted by the server. Historical records are retained." else if(action=="DEACTIVATE")"Staff account deactivated; server sessions revoked." else "Staff account activated by the server."
      refresh()
     }catch(e:ApiHttpException){message=if(e.statusCode==409)"The server blocked this action: you cannot remove or deactivate yourself or the last active administrator." else e.message?:"The server rejected the staff action."}
     catch(e:Exception){message=e.message?:"Could not confirm the staff action. Refresh the register before retrying."}
     finally{staffActionBusy=false}
    }
   }){Text(if(staffActionBusy)"PLEASE WAIT…" else if(action=="DELETE")"PERMANENTLY DELETE" else "CONFIRM")}},
   dismissButton={TextButton(enabled=!staffActionBusy,onClick={confirmStaffAction=""}){Text("CANCEL")}}
  )
 }
}

private fun adminAccountingCacheKey(branch:String)="admin-accounting:"+branch.trim().lowercase()
private fun saveAdminAccountingCache(context:android.content.Context,branch:String,data:JSONObject){
 val saved=JSONObject(data.toString()).put("_savedAt",System.currentTimeMillis())
 offlineCachePrefs(context).edit().putString(adminAccountingCacheKey(branch),saved.toString()).apply()
}
private fun readAdminAccountingCache(context:android.content.Context,branch:String):JSONObject?=try{
 offlineCachePrefs(context).getString(adminAccountingCacheKey(branch),null)?.let{JSONObject(it)}
}catch(_:Exception){null}

@Composable
private fun NativeAccountingOverviewScreen(token:String,branches:List<String>,onBack:()->Unit) {
 val context=androidx.compose.ui.platform.LocalContext.current
 var branch by remember{mutableStateOf("ALL")}
 var accounts by remember{mutableStateOf(listOf<JSONObject>())}
 var journals by remember{mutableStateOf(listOf<JSONObject>())}
 var trial by remember{mutableStateOf(listOf<JSONObject>())}
 var accountCount by remember{mutableStateOf(0)}
 var postedCount by remember{mutableStateOf(0)}
 var draftCount by remember{mutableStateOf(0)}
 var showingCachedAccounting by remember{mutableStateOf(false)}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var newAccountCode by remember{mutableStateOf("")}
 var newAccountName by remember{mutableStateOf("")}
 var newAccountType by remember{mutableStateOf("ASSET")}
 var savingAccount by remember{mutableStateOf(false)}
 var journalDate by remember{mutableStateOf(java.time.LocalDate.now().toString())}
 var journalBranch by remember(branch,branches){mutableStateOf(if(branch!="ALL")branch else branches.firstOrNull().orEmpty())}
 var journalCurrency by remember{mutableStateOf("USD")}
 var journalRate by remember{mutableStateOf("1")}
 var journalDescription by remember{mutableStateOf("")}
 var journalLines by remember{mutableStateOf(listOf(JSONObject().put("accountId","").put("debit","").put("credit","").put("memo",""),JSONObject().put("accountId","").put("debit","").put("credit","").put("memo","")))}
 var savingJournal by remember{mutableStateOf(false)}
 var trialDeleteTarget by remember{mutableStateOf<JSONObject?>(null)}
 var clearTrialConfirm by remember{mutableStateOf(false)}
 var selectedTrialKeys by remember{mutableStateOf(setOf<String>())}
 var deleteSelectedConfirm by remember{mutableStateOf(false)}
 var showTrialScreen by remember{mutableStateOf(false)}
 val scope=rememberCoroutineScope()
 fun applyAccountingData(data:JSONObject){
  fun rows(key:String):List<JSONObject>{val a=data.optJSONArray(key)?:org.json.JSONArray();return (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{row->JSONObject(row.toString())}}}
  accounts=rows("accounts");journals=rows("journals");trial=rows("trialBalance")
  val summary=data.optJSONObject("summary")?:JSONObject()
  accountCount=summary.optInt("accountCount",accounts.size);postedCount=summary.optInt("postedCount");draftCount=summary.optInt("draftCount")
 }
 fun loadAccountingCache(){
  val saved=readAdminAccountingCache(context,branch)
  if(saved==null){showingCachedAccounting=false;message="OFFLINE: no saved accounting overview for this branch scope yet.";return}
  applyAccountingData(saved);showingCachedAccounting=true
  val stamp=saved.optLong("_savedAt",0L)
  message="OFFLINE · Showing saved accounting data from "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(stamp))+". Figures may be outdated. Draft creation remains unavailable offline."
 }
 fun refresh() {
  if(!hasValidatedNetwork(context)){loadAccountingCache();return}
  scope.launch {
   busy=true;message=""
   try {
    val suffix="?branch="+java.net.URLEncoder.encode(branch,"UTF-8")
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/bootstrap"+suffix).header("Authorization","Bearer "+token).get().build()
    val data=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    applyAccountingData(data)
    saveAdminAccountingCache(context,branch,data)
    showingCachedAccounting=false
    message="Accounting data loaded from the production server and saved securely for offline viewing."
   } catch(e:Exception){
    val saved=readAdminAccountingCache(context,branch)
    if(saved!=null){loadAccountingCache();message=(e.message?:"Could not refresh accounting records.")+" "+message}
    else message=e.message?:"Could not load accounting records."
   }
   finally{busy=false}
  }
 }
 LaunchedEffect(Unit){refresh()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  if(!showTrialScreen){
  NativeBackButton("Administrator dashboard",onBack)
  Text("LEDGERS & ACCOUNTS",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Read-only accounting overview · Administrator",color=TextSecondary,fontSize=12.sp)
  if(showingCachedAccounting) Text("OFFLINE · SAVED DEVICE COPY · NOT LIVE SERVER FIGURES",color=Color(0xFF80520E),fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=6.dp))
  Spacer(Modifier.height(12.dp))
  Text("BRANCH SCOPE",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold)
  Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.horizontalScroll(rememberScrollState())) {
   (listOf("ALL")+branches).distinct().forEach { name ->
    OutlinedButton(onClick={branch=name},enabled=!busy){Text(name)}
   }
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
   listOf("Accounts" to accountCount,"Posted" to postedCount,"Drafts" to draftCount).forEach{(label,count)->
    Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.weight(1f).padding(top=10.dp)){Column(Modifier.padding(10.dp)){Text(label,color=TextSecondary,fontSize=11.sp);Text(count.toString(),color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)}}
   }
  }
  OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.fillMaxWidth().padding(top=10.dp)){Text(if(busy)"REFRESHING…" else "REFRESH ACCOUNTING DATA")}
  if(message.isNotBlank()) Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  Text("CHART OF ACCOUNTS",color=TextPrimary,fontSize=15.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=14.dp))
  Text("ADD ACCOUNT",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=10.dp))
  OutlinedTextField(value=newAccountCode,onValueChange={newAccountCode=it.uppercase().take(20)},label={Text("Account code")},singleLine=true,enabled=!savingAccount,modifier=Modifier.fillMaxWidth())
  OutlinedTextField(value=newAccountName,onValueChange={newAccountName=it.take(100)},label={Text("Account name")},singleLine=true,enabled=!savingAccount,modifier=Modifier.fillMaxWidth())
  Text("ACCOUNT TYPE",color=TextSecondary,fontSize=10.sp,modifier=Modifier.padding(top=6.dp))
  Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
   listOf("ASSET","LIABILITY","EQUITY","INCOME","EXPENSE").forEach{kind->
    OutlinedButton(onClick={newAccountType=kind},enabled=!savingAccount){Text(if(newAccountType==kind)"✓ $kind" else kind)}
   }
  }
  OutlinedButton(onClick={
   val code=newAccountCode.trim();val name=newAccountName.trim()
   if(!code.matches(Regex("[A-Za-z0-9-]{2,20}"))||name.length !in 2..100) message="Enter a 2–20 character account code and a 2–100 character name."
   else if(!hasValidatedNetwork(context)) message="OFFLINE: account creation requires the live server."
   else scope.launch {
    savingAccount=true;message=""
    try {
     val payload=JSONObject().put("code",code).put("name",name).put("accountType",newAccountType)
     val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/accounts").header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
     withContext(Dispatchers.IO){request(req){JSONObject(it)}}
     newAccountCode="";newAccountName="";message="Account created by the server.";refresh()
    } catch(e:ApiHttpException){message=if(e.statusCode==409)"That account code already exists. Refresh the chart and choose a different code." else e.message?:"The server rejected the account."}
    catch(e:Exception){message=e.message?:"Could not create the account. Refresh before retrying."}
    finally{savingAccount=false}
   }
  },enabled=!savingAccount&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth()){Text(if(savingAccount)"SAVING ACCOUNT…" else "CREATE ACCOUNT")}

  Text("CREATE JOURNAL DRAFT",color=TextPrimary,fontSize=15.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=18.dp))
  Text("A balanced journal is saved as a draft. It does not post or change official balances.",color=TextSecondary,fontSize=11.sp)
  OutlinedTextField(value=journalDate,onValueChange={journalDate=it.take(10)},label={Text("Entry date (YYYY-MM-DD)")},singleLine=true,enabled=!savingJournal,modifier=Modifier.fillMaxWidth())
  Text("BRANCH",color=TextSecondary,fontSize=10.sp)
  Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){
   branches.distinct().forEach{b->OutlinedButton(onClick={journalBranch=b},enabled=!savingJournal){Text(if(journalBranch==b)"✓ $b" else b)}}
  }
  Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
   listOf("USD","ZiG").forEach{c->OutlinedButton(onClick={journalCurrency=c},enabled=!savingJournal){Text(if(journalCurrency==c)"✓ $c" else c)}}
  }
  OutlinedTextField(value=journalRate,onValueChange={journalRate=it},label={Text("Exchange rate")},singleLine=true,enabled=!savingJournal,modifier=Modifier.fillMaxWidth())
  OutlinedTextField(value=journalDescription,onValueChange={journalDescription=it.take(300)},label={Text("Journal description")},enabled=!savingJournal,modifier=Modifier.fillMaxWidth())
  journalLines.forEachIndexed{idx,line->
   Column(Modifier.fillMaxWidth().padding(vertical=7.dp).background(LightPage, RoundedCornerShape(8.dp)).padding(9.dp)){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("LINE ${idx+1}",color=TextPrimary,fontWeight=FontWeight.Bold);if(journalLines.size>2)TextButton(onClick={journalLines=journalLines.filterIndexed{n,_->n!=idx}},enabled=!savingJournal){Text("REMOVE")}}
    Text("ACCOUNT",color=TextSecondary,fontSize=10.sp)
    Column(Modifier.heightIn(max=120.dp).verticalScroll(rememberScrollState())){
     accounts.filter{it.opt("is_active")?.toString() in listOf("true","1")}.forEach{a->
      val id=a.optString("id")
      TextButton(onClick={journalLines=journalLines.mapIndexed{n,v->if(n==idx)JSONObject(v.toString()).put("accountId",id) else v}},enabled=!savingJournal){
       Text((if(line.optString("accountId")==id)"✓ " else "")+a.optString("code")+" · "+a.optString("name"),color=TextPrimary)
      }
     }
    }
    OutlinedTextField(value=line.optString("debit"),onValueChange={v->journalLines=journalLines.mapIndexed{n,x->if(n==idx)JSONObject(x.toString()).put("debit",v).put("credit","") else x}},label={Text("Debit")},singleLine=true,enabled=!savingJournal,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(value=line.optString("credit"),onValueChange={v->journalLines=journalLines.mapIndexed{n,x->if(n==idx)JSONObject(x.toString()).put("credit",v).put("debit","") else x}},label={Text("Credit")},singleLine=true,enabled=!savingJournal,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(value=line.optString("memo"),onValueChange={v->journalLines=journalLines.mapIndexed{n,x->if(n==idx)JSONObject(x.toString()).put("memo",v.take(200)) else x}},label={Text("Line memo (optional)")},singleLine=true,enabled=!savingJournal,modifier=Modifier.fillMaxWidth())
   }
  }
  OutlinedButton(onClick={journalLines=journalLines+JSONObject().put("accountId","").put("debit","").put("credit","").put("memo","")},enabled=!savingJournal&&journalLines.size<20,modifier=Modifier.fillMaxWidth()){Text("ADD JOURNAL LINE")}
  OutlinedButton(onClick={
   val rate=journalRate.toDoubleOrNull()
   val dateOk=runCatching{java.time.LocalDate.parse(journalDate)}.isSuccess
   val lines=org.json.JSONArray()
   var debitTotal=0.0;var creditTotal=0.0;var valid=true
   journalLines.forEach{line->
    val accountId=line.optString("accountId")
    val debit=line.optString("debit").toDoubleOrNull()?:0.0
    val credit=line.optString("credit").toDoubleOrNull()?:0.0
    if(accountId.isBlank()||debit<0||credit<0||(debit>0&&credit>0)||(debit==0.0&&credit==0.0))valid=false
    debitTotal+=debit;creditTotal+=credit
    lines.put(JSONObject().put("accountId",accountId).put("debit",debit).put("credit",credit).put("memo",line.optString("memo")))
   }
   when{
    !dateOk->message="Enter a valid journal date in YYYY-MM-DD format."
    journalBranch.isBlank()->message="Select a branch before creating a journal."
    journalDescription.trim().length<3->message="Enter a clear journal description."
    rate==null||!rate.isFinite()||rate<=0->message="Enter a valid positive exchange rate."
    !valid||debitTotal<=0||kotlin.math.abs(debitTotal-creditTotal)>0.005->message="Each line needs one account and either a debit or credit; total debits and credits must balance."
    !hasValidatedNetwork(context)->message="OFFLINE: journal drafts must be saved to the server. No local journal was created."
    else->scope.launch{
     savingJournal=true;message=""
     try{
      val payload=JSONObject().put("entryDate",journalDate).put("branch",journalBranch).put("currency",journalCurrency).put("exchangeRate",rate).put("description",journalDescription.trim()).put("sourceType","MANUAL").put("lines",lines)
      val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/journals").header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
      val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
      journalDescription="";journalLines=listOf(JSONObject().put("accountId","").put("debit","").put("credit","").put("memo",""),JSONObject().put("accountId","").put("debit","").put("credit","").put("memo",""))
      message="Journal draft ${result.optString("entryNo")} saved by the server. It is not posted."
      refresh()
     }catch(e:Exception){message=e.message?:"Could not save journal draft. Check the journal register before retrying."}
     finally{savingJournal=false}
    }
   }
  },enabled=!savingJournal&&accounts.any{it.opt("is_active")?.toString() in listOf("true","1")},modifier=Modifier.fillMaxWidth()){Text(if(savingJournal)"SAVING JOURNAL DRAFT…" else "SAVE JOURNAL DRAFT")}

  if(accounts.isEmpty()) Text("No account rows loaded.",color=TextSecondary,fontSize=12.sp)
  accounts.forEach{a->Column(Modifier.fillMaxWidth().padding(vertical=6.dp)){Text(a.optString("code")+" · "+a.optString("name"),color=TextPrimary,fontWeight=FontWeight.SemiBold);Text(a.optString("account_type")+" · "+a.optString("normal_balance")+" · "+if(a.opt("is_active")?.toString() in listOf("true","1"))"ACTIVE" else "INACTIVE",color=TextSecondary,fontSize=11.sp)};Divider(color=Color(0xFFD7E0EC))}
  OutlinedButton(onClick={showTrialScreen=true},enabled=!busy,modifier=Modifier.fillMaxWidth().padding(top=18.dp)){Text("OPEN TRIAL BALANCE")}
  Spacer(Modifier.height(24.dp))
  Text("RECENT JOURNALS",color=TextPrimary,fontSize=17.sp,fontWeight=FontWeight.Bold)
  journals.forEach{j->
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)){
    Column(Modifier.fillMaxWidth().padding(12.dp)){
     Text(j.optString("entry_no")+" · "+j.optString("description"),color=TextPrimary,fontWeight=FontWeight.SemiBold)
     Text(j.optString("entry_date")+" · "+j.optString("branch")+" · "+j.optString("currency")+" · "+j.optString("status"),color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=4.dp))
     Text("Debit "+String.format(java.util.Locale.US,"%.2f",j.optDouble("total_debit"))+"   Credit "+String.format(java.util.Locale.US,"%.2f",j.optDouble("total_credit")),color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(top=5.dp))
    }
   }
  }
  } else {
   OutlinedButton(onClick={showTrialScreen=false;selectedTrialKeys=emptySet()},modifier=Modifier.fillMaxWidth()){Text("‹ BACK TO LEDGERS & ACCOUNTS")}
   Text("TRIAL BALANCE",color=TextPrimary,fontSize=22.sp,fontWeight=FontWeight.Bold)
   Text("Posted journal balances · "+branch,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(bottom=12.dp))
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
    OutlinedButton(onClick={selectedTrialKeys=trial.map{it.optString("code")+"|"+it.optString("currency")}.toSet()},enabled=!busy&&!showingCachedAccounting,modifier=Modifier.weight(1f)){Text("SELECT ALL")}
    OutlinedButton(onClick={selectedTrialKeys=emptySet()},enabled=selectedTrialKeys.isNotEmpty(),modifier=Modifier.weight(1f)){Text("CLEAR SELECTION")}
   }
   OutlinedButton(onClick={deleteSelectedConfirm=true},enabled=selectedTrialKeys.isNotEmpty()&&!busy&&!showingCachedAccounting&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth().padding(top=6.dp)){Text("DELETE SELECTED ("+selectedTrialKeys.size+")")}
   OutlinedButton(onClick={clearTrialConfirm=true},enabled=trial.isNotEmpty()&&!busy&&!showingCachedAccounting&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth().padding(top=6.dp)){Text("CLEAR ALL POSTED JOURNALS")}
   if(trial.isEmpty())Text("No posted trial-balance rows for this branch scope.",color=TextSecondary,modifier=Modifier.padding(top=16.dp))
   trial.forEach{t->
    val rowKey=t.optString("code")+"|"+t.optString("currency")
    val chosen=rowKey in selectedTrialKeys
    Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)){
     Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
      FilterChip(selected=chosen,onClick={selectedTrialKeys=if(chosen)selectedTrialKeys-rowKey else selectedTrialKeys+rowKey},enabled=!busy&&!showingCachedAccounting,label={Text(if(chosen)"SELECTED" else "SELECT")})
      Column(Modifier.weight(1f)){
       Text(t.optString("code")+" · "+t.optString("name")+" ("+t.optString("currency")+")",color=TextPrimary,fontWeight=FontWeight.SemiBold)
       Text("Debit "+String.format(java.util.Locale.US,"%.2f",t.optDouble("debit"))+"   Credit "+String.format(java.util.Locale.US,"%.2f",t.optDouble("credit")),color=TextSecondary,fontSize=12.sp)
      }
     }
    }
   }
  }
 }
 if(deleteSelectedConfirm){
  val targets=trial.filter{it.optString("code")+"|"+it.optString("currency") in selectedTrialKeys}
  AlertDialog(onDismissRequest={if(!busy)deleteSelectedConfirm=false},title={Text("Delete selected posted journals?")},text={Text("This removes complete posted journal entries affecting "+targets.size+" selected account/currency row(s), in "+(if(branch=="ALL")"all branches" else branch)+". Other account balances in those journals are removed too to preserve double-entry integrity. Draft journals are not included.")},confirmButton={TextButton(enabled=!busy&&hasValidatedNetwork(context),onClick={
   scope.launch{busy=true;var deleted=0
    try{
     targets.forEach{target->
      val query="code="+java.net.URLEncoder.encode(target.optString("code"),"UTF-8")+"&currency="+java.net.URLEncoder.encode(target.optString("currency"),"UTF-8")+"&branch="+java.net.URLEncoder.encode(branch,"UTF-8")
      val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/trial-balance?"+query).header("Authorization","Bearer "+token).delete().build()
      val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
      deleted+=result.optInt("deletedCount")
     }
     selectedTrialKeys=emptySet();deleteSelectedConfirm=false;message=deleted.toString()+" complete posted journal entries deleted.";refresh()
    }catch(e:Exception){message=e.message?:"Could not delete all selected posted journals. Refresh and review the remaining balances."}
    finally{busy=false}
   }
  }){Text("DELETE SELECTED")}},dismissButton={TextButton(onClick={deleteSelectedConfirm=false},enabled=!busy){Text("CANCEL")}})
 }
 if(trialDeleteTarget!=null){
  val target=trialDeleteTarget!!
  AlertDialog(onDismissRequest={if(!busy)trialDeleteTarget=null},title={Text("Delete trial balance entries?")},text={Text("This permanently deletes complete posted journal entries affecting account "+target.optString("code")+" in "+target.optString("currency")+". Other account balances in those journals will also be removed to preserve double-entry integrity.")},confirmButton={TextButton(enabled=!busy,onClick={
   val query="code="+java.net.URLEncoder.encode(target.optString("code"),"UTF-8")+"&currency="+java.net.URLEncoder.encode(target.optString("currency"),"UTF-8")+"&branch="+java.net.URLEncoder.encode(branch,"UTF-8")
   scope.launch{busy=true;try{
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/trial-balance?"+query).header("Authorization","Bearer "+token).delete().build()
    val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    message=result.optInt("deletedCount").toString()+" complete posted journal entries deleted.";trialDeleteTarget=null;refresh()
   }catch(e:Exception){message=e.message?:"Could not delete trial balance entries."}finally{busy=false}}
  }){Text("DELETE COMPLETE JOURNALS")}},dismissButton={TextButton(onClick={trialDeleteTarget=null},enabled=!busy){Text("CANCEL")}})
 }
 if(clearTrialConfirm){
  AlertDialog(onDismissRequest={if(!busy)clearTrialConfirm=false},title={Text("Clear posted trial balance?")},text={Text("Permanently delete all posted journal entries in "+(if(branch=="ALL")"all branches" else branch)+". Draft journals are not included.")},confirmButton={TextButton(enabled=!busy,onClick={
   scope.launch{busy=true;try{
    val query="all=1&branch="+java.net.URLEncoder.encode(branch,"UTF-8")
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/trial-balance?"+query).header("Authorization","Bearer "+token).delete().build()
    val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    message=result.optInt("deletedCount").toString()+" posted journal entries deleted.";clearTrialConfirm=false;refresh()
   }catch(e:Exception){message=e.message?:"Could not clear the trial balance."}finally{busy=false}}
  }){Text("CLEAR POSTED ENTRIES")}},dismissButton={TextButton(onClick={clearTrialConfirm=false},enabled=!busy){Text("CANCEL")}})
 }
}

private fun readPosSnapshotSavedAt(context:android.content.Context,branch:String):Long {
 return try { val raw=offlineCachePrefs(context).getString(posCacheKey(branch),null); if(raw.isNullOrBlank()) 0L else JSONObject(raw).optLong("_savedAt",0L) } catch(_:Exception) { 0L }
}


@Composable
private fun NativeCustomerSupplierDatabaseScreen(token:String,branch:String,section:String,onBack:()->Unit) {
 val context=androidx.compose.ui.platform.LocalContext.current
 val scope=rememberCoroutineScope()
 var records by remember(section,branch){mutableStateOf<List<JSONObject>>(emptyList())}
 var sales by remember(section,branch){mutableStateOf<List<JSONObject>>(emptyList())}
 var search by remember{mutableStateOf("")}
 var loading by remember{mutableStateOf(false)}
 var offline by remember{mutableStateOf(false)}
 var savedAt by remember{mutableLongStateOf(0L)}
 var message by remember{mutableStateOf("")}
 var currentState by remember{mutableStateOf(JSONObject())}
 var stateRevision by remember{mutableStateOf("")}
 var profileDialog by remember{mutableStateOf(false)}
 var profileId by remember{mutableStateOf("")}
 var profileName by remember{mutableStateOf("")}
 var profilePhone by remember{mutableStateOf("")}
 var profileEmail by remember{mutableStateOf("")}
 var profileAddress by remember{mutableStateOf("")}
 var profileContact by remember{mutableStateOf("")}
 var profileCatalogue by remember{mutableStateOf("")}
 var profileBusy by remember{mutableStateOf(false)}
 var profileDeleteTarget by remember{mutableStateOf<JSONObject?>(null)}
 var creditTarget by remember{mutableStateOf<JSONObject?>(null)}
 var creditAmount by remember{mutableStateOf("")}
 var creditMode by remember{mutableStateOf("CASH")}
 var creditBusy by remember{mutableStateOf(false)}
 var creditMessage by remember{mutableStateOf("")}
 val cacheKey=if(section=="Customer Database") "admin-customer-database:"+branch.trim().lowercase() else "admin-supplier-database"
 fun restoreCache():Boolean {
  return try {
   val raw=offlineCachePrefs(context).getString(cacheKey,null) ?: return false
   val root=JSONObject(raw);val a=root.optJSONArray("records")?:org.json.JSONArray()
   records=(0 until a.length()).mapNotNull{a.optJSONObject(it)}
   val sa=root.optJSONArray("sales")?:org.json.JSONArray()
   sales=(0 until sa.length()).mapNotNull{sa.optJSONObject(it)}
   savedAt=root.optLong("savedAt",0L);offline=true;true
  } catch(_:Exception){false}
 }
 fun refresh() {
  if(!hasValidatedNetwork(context)){if(!restoreCache())message="No saved records are available on this device yet." else message="Showing the last saved copy. It may be outdated.";return}
  loading=true;message=""
  val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
  scope.launch {
   try {
    val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    val state=root.optJSONObject("state")?:throw IOException("The server did not return branch data.")
    currentState=JSONObject(state.toString());stateRevision=root.optString("updatedAt")
    val field=if(section=="Customer Database") "customers" else "suppliers"
    val a=state.optJSONArray(field)?:org.json.JSONArray()
    val next=(0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{obj->JSONObject(obj.toString())}}
    val saleArray=state.optJSONArray("sales")?:org.json.JSONArray()
    val nextSales=(0 until saleArray.length()).mapNotNull{saleArray.optJSONObject(it)?.let{obj->JSONObject(obj.toString())}}
    records=next;sales=nextSales
    val saved=System.currentTimeMillis();savedAt=saved;offline=false
    val recordArray=org.json.JSONArray();next.forEach{recordArray.put(it)}
    val salesJson=org.json.JSONArray();nextSales.forEach{salesJson.put(it)}
    offlineCachePrefs(context).edit().putString(cacheKey,JSONObject().put("records",recordArray).put("sales",salesJson).put("savedAt",saved).put("branch",branch).toString()).apply()
    message="Loaded "+next.size+" records from the server."
   } catch(e:Exception) {
    if(restoreCache())message="Could not refresh. Showing the last saved copy; figures may be outdated."
    else message=e.message ?: "Could not load database records."
   } finally {loading=false}
  }
 }
 LaunchedEffect(section,branch){refresh()}
 val filtered=records.filter { r ->
  val haystack=listOf("name","id","phone","email","contact","address").joinToString(" "){r.optString(it)}
  haystack.contains(search.trim(),ignoreCase=true)
 }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  NativeBackButton("Administrator dashboard",onBack)
  Text(section.uppercase(),color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text(if(section=="Customer Database") "Branch: "+branch+" · Customer records are branch-specific" else "Shared supplier records · Branch view: "+branch,color=TextSecondary,fontSize=12.sp)
  if(offline) Text(if(savedAt>0L) "OFFLINE · SAVED DEVICE COPY · "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(savedAt))+" · NOT LIVE" else "OFFLINE · NOT LIVE",color=Color(0xFF80520E),fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=8.dp))
  Row(Modifier.fillMaxWidth().padding(top=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
   OutlinedTextField(value=search,onValueChange={search=it},label={Text("Search by name, ID, phone or email")},singleLine=true,modifier=Modifier.weight(1f))
   Button(onClick={profileId="";profileName="";profilePhone="";profileEmail="";profileAddress="";profileContact="";profileCatalogue="";profileDialog=true},enabled=!offline&&!loading&&hasValidatedNetwork(context)){Text("+ ADD")}
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Text(filtered.size.toString()+" records",color=TextPrimary,fontWeight=FontWeight.SemiBold)
   TextButton(onClick={refresh()},enabled=!loading){Text(if(loading)"LOADING…" else "REFRESH")}
  }
  if(message.isNotBlank()) Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=6.dp))
  if(section=="Customer Database"){
   val openCredits=sales.mapNotNull{sale->
    val payments=sale.optJSONArray("payments")?:org.json.JSONArray()
    val history=sale.optJSONArray("paymentHistory")?:org.json.JSONArray()
    var principal=0.0;var paid=0.0
    for(i in 0 until payments.length()){val p=payments.optJSONObject(i);if(p?.optString("mode")=="CREDIT")principal+=p.optDouble("amount")}
    for(i in 0 until history.length())paid+=history.optJSONObject(i)?.optDouble("amount")?:0.0
    val due=kotlin.math.round((principal-paid)*100.0)/100.0
    if(principal>0.0&&due>0.005)JSONObject(sale.toString()).put("_nativeCreditDue",due) else null
   }
   Text("OPEN CREDIT RECEIPTS · "+openCredits.size,color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=14.dp))
   openCredits.forEach{sale->
    val due=sale.optDouble("_nativeCreditDue")
    Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){
     Column(Modifier.padding(10.dp)){
      Text(sale.optString("id")+" · "+sale.optString("customer","Customer"),color=TextPrimary,fontWeight=FontWeight.SemiBold)
      Text(sale.optString("branch")+" · "+sale.optString("date")+" · "+sale.optString("currency","USD"),color=TextSecondary,fontSize=10.sp)
      Text("Outstanding: "+sale.optString("currency","USD")+" "+String.format(java.util.Locale.US,"%.2f",due),color=Color(0xFF80520E),fontWeight=FontWeight.Bold)
      Button(onClick={creditTarget=sale;creditAmount=due.toString();creditMode="CASH";creditMessage=""},enabled=!offline&&!loading&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth().padding(top=6.dp)){Text("RECEIVE CREDIT PAYMENT")}
     }
    }
   }
  }
  filtered.forEach { r ->
   val id=r.optString("id","—");val name=r.optString("name","Unnamed")
   val linked=if(section=="Customer Database") sales.filter { sale ->
    val status=sale.optString("status","").uppercase()
    val voided=sale.optBoolean("voided")||sale.optString("voidedAt").isNotBlank()||status=="VOIDED"
    !voided && (sale.optString("customerId")==id || sale.optString("customer").equals(name,true) || sale.optString("customerName").equals(name,true))
   } else emptyList()
   val total=linked.sumOf{it.optDouble("total",0.0)}
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)) {
    Column(Modifier.padding(14.dp)) {
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
      Text(name,color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
      Text(if(r.optBoolean("active",true)) "ACTIVE" else "INACTIVE",color=if(r.optBoolean("active",true)) Color(0xFF8ED6A5) else Color(0xFFFF9B9B),fontSize=10.sp,fontWeight=FontWeight.Bold)
     }
     Text("ID: "+id,color=TextSecondary,fontSize=11.sp)
     Row(horizontalArrangement=Arrangement.spacedBy(4.dp),modifier=Modifier.fillMaxWidth()){
      TextButton(onClick={profileId=id;profileName=r.optString("name");profilePhone=r.optString("phone");profileEmail=r.optString("email");profileAddress=r.optString("address");profileContact=r.optString("contact");profileCatalogue=r.optString("catalogue");profileDialog=true},enabled=!offline&&!loading&&hasValidatedNetwork(context)){Text("EDIT")}
      TextButton(onClick={
       if(!hasValidatedNetwork(context))message="Reconnect before changing profile status."
       else{
        val next=JSONObject(currentState.toString());val key=if(section=="Customer Database")"customers" else "suppliers";val arr=next.optJSONArray(key)?:org.json.JSONArray()
        for(i in 0 until arr.length()){val row=arr.optJSONObject(i);if(row?.optString("id")==id)row.put("active",!row.optBoolean("active",true))}
        profileBusy=true;val body=JSONObject().put("state",next).put("expectedUpdatedAt",stateRevision).put("baselineState",currentState)
        val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(body.toString().toRequestBody(jsonType)).build()
        scope.launch{try{val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}};currentState=result.optJSONObject("state")?:next;stateRevision=result.optString("updatedAt",stateRevision);message="Profile status updated.";refresh()}catch(e:Exception){message=e.message?:"Could not update profile status."}finally{profileBusy=false}}
       }
      },enabled=!offline&&!loading&&!profileBusy&&hasValidatedNetwork(context)){Text(if(r.optBoolean("active",true))"DEACTIVATE" else "ACTIVATE")}
      TextButton(onClick={profileDeleteTarget=r},enabled=!offline&&!loading&&!profileBusy&&hasValidatedNetwork(context)){Text("DELETE",color=Color(0xFFB42318))}
     }
     if(section=="Customer Database") {
      listOf("phone" to "Phone","email" to "Email","address" to "Address").forEach{(key,label)->if(r.optString(key).isNotBlank())Text(label+": "+r.optString(key),color=TextSecondary,fontSize=12.sp)}
      Text("Balance: "+r.optString("balance","0")+" · Non-voided sales: "+linked.size+" · Sales total: "+String.format(java.util.Locale.US,"%.2f",total),color=TextSecondary,fontSize=12.sp)
     } else {
      listOf("contact" to "Contact","phone" to "Phone","email" to "Email","address" to "Address","catalogue" to "Catalogue").forEach{(key,label)->if(r.optString(key).isNotBlank())Text(label+": "+r.optString(key),color=TextSecondary,fontSize=12.sp)}
      Text("Balance: "+r.optString("balance","0"),color=TextSecondary,fontSize=12.sp)
     }
    }
   }
  }
  if(filtered.isEmpty()&&!loading) Text(if(search.isBlank())"No records in this saved view." else "No matching records.",color=TextSecondary,modifier=Modifier.padding(12.dp))
  Text(if(section=="Customer Database")"Credit settlements are posted by the production server and create a draft accounting journal." else "Supplier profile changes remain separate from this read-only supplier register.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=10.dp))
 }
 if(profileDialog){
  AlertDialog(onDismissRequest={if(!profileBusy)profileDialog=false},title={Text((if(profileId.isBlank())"Add " else "Edit ")+if(section=="Customer Database")"Customer" else "Supplier")},text={
   Column(Modifier.verticalScroll(rememberScrollState())){
    OutlinedTextField(value=profileName,onValueChange={profileName=it},label={Text("Name")},enabled=!profileBusy)
    if(section=="Supplier Database")OutlinedTextField(value=profileContact,onValueChange={profileContact=it},label={Text("Contact person")},enabled=!profileBusy)
    OutlinedTextField(value=profilePhone,onValueChange={profilePhone=it},label={Text("Phone")},enabled=!profileBusy)
    OutlinedTextField(value=profileEmail,onValueChange={profileEmail=it},label={Text("Email")},enabled=!profileBusy)
    OutlinedTextField(value=profileAddress,onValueChange={profileAddress=it},label={Text("Address")},enabled=!profileBusy)
    if(section=="Supplier Database")OutlinedTextField(value=profileCatalogue,onValueChange={profileCatalogue=it},label={Text("Goods / services supplied")},enabled=!profileBusy)
   }
  },confirmButton={TextButton(enabled=!profileBusy&&profileName.isNotBlank()&&hasValidatedNetwork(context),onClick={
   val clean=profileName.trim();val key=if(section=="Customer Database")"customers" else "suppliers"
   val next=JSONObject(currentState.toString());val old=next.optJSONArray(key)?:org.json.JSONArray();val arr=org.json.JSONArray();var found=false
   for(i in 0 until old.length()){
    val row=old.optJSONObject(i)
    if(row!=null){
     if(row.optString("id")==profileId&&profileId.isNotBlank()){
      row.put("name",clean).put("phone",profilePhone.trim()).put("email",profileEmail.trim()).put("address",profileAddress.trim()).put("updatedAt",java.time.Instant.now().toString())
      if(section=="Supplier Database")row.put("contact",profileContact.trim()).put("catalogue",profileCatalogue.trim())
      found=true
     }
     arr.put(row)
    }
   }
   val duplicate=section=="Customer Database"&&(0 until arr.length()).any{i->val row=arr.optJSONObject(i);row!=null&&row.optString("id")!=profileId&&row.optString("name").trim().equals(clean,true)}
   if(duplicate)message="A customer with this name already exists."
   else{
    if(!found){
     val id=(if(section=="Customer Database")"CUST-" else "SUP-")+java.util.UUID.randomUUID().toString().take(8).uppercase()
     val row=JSONObject().put("id",id).put("name",clean).put("balance",0).put("active",true).put("createdAt",java.time.Instant.now().toString()).put("updatedAt",java.time.Instant.now().toString()).put("phone",profilePhone.trim()).put("email",profileEmail.trim()).put("address",profileAddress.trim())
     if(section=="Supplier Database")row.put("contact",profileContact.trim()).put("catalogue",profileCatalogue.trim())
     arr.put(row)
    }
    next.put(key,arr);profileBusy=true
    val body=JSONObject().put("state",next).put("expectedUpdatedAt",stateRevision).put("baselineState",currentState)
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(body.toString().toRequestBody(jsonType)).build()
    scope.launch{try{
     val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
     currentState=result.optJSONObject("state")?:next;stateRevision=result.optString("updatedAt",stateRevision)
     message=if(found)"Profile updated." else "Profile created."
     profileDialog=false;refresh()
    }catch(e:ApiHttpException){message=if(e.statusCode==409)"Business records changed on another device. Refresh and try again." else e.message?:"The server rejected the profile change."}
    catch(e:Exception){message=e.message?:"Could not save the profile. Refresh before retrying."}
    finally{profileBusy=false}}
   }
  }){Text("SAVE")}},dismissButton={TextButton(onClick={profileDialog=false},enabled=!profileBusy){Text("CANCEL")}})
 }
 if(profileDeleteTarget!=null){
  val target=profileDeleteTarget!!
  val targetId=target.optString("id")
  val linkedCustomer=section=="Customer Database"&&(sales.any{it.optString("customerId")==targetId||it.optString("customer").equals(target.optString("name"),true)}||kotlin.math.abs(target.optDouble("balance"))>0.000001)
  AlertDialog(onDismissRequest={if(!profileBusy)profileDeleteTarget=null},title={Text("Delete profile?")},text={Text(if(section=="Customer Database"&&linkedCustomer)"This customer has sales or an outstanding balance. Deactivate the customer instead; historical financial records must remain linked." else if(section=="Supplier Database")"Delete "+target.optString("name")+"? Linked purchase orders, vouchers and balances remain in their original records." else "Permanently delete this unused customer profile?")},confirmButton={TextButton(enabled=!profileBusy&&!(section=="Customer Database"&&linkedCustomer),onClick={
   val key=if(section=="Customer Database")"customers" else "suppliers";val next=JSONObject(currentState.toString());val old=next.optJSONArray(key)?:org.json.JSONArray();val filtered=org.json.JSONArray()
   for(i in 0 until old.length()){val row=old.optJSONObject(i);if(row!=null&&row.optString("id")!=targetId)filtered.put(row)}
   next.put(key,filtered);profileBusy=true
   val body=JSONObject().put("state",next).put("expectedUpdatedAt",stateRevision).put("baselineState",currentState)
   val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(body.toString().toRequestBody(jsonType)).build()
   scope.launch{try{val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}};currentState=result.optJSONObject("state")?:next;stateRevision=result.optString("updatedAt",stateRevision);profileDeleteTarget=null;message="Profile deleted. Historical transactions remain unchanged.";refresh()}catch(e:Exception){message=e.message?:"Could not delete profile."}finally{profileBusy=false}}
  }){Text("DELETE")}},dismissButton={TextButton(onClick={profileDeleteTarget=null},enabled=!profileBusy){Text("CANCEL")}})
 }
 if(creditTarget!=null){
  val sale=creditTarget!!
  val due=sale.optDouble("_nativeCreditDue")
  AlertDialog(onDismissRequest={if(!creditBusy)creditTarget=null},title={Text("Receive credit receipt payment")},text={
   Column{
    Text("Receipt "+sale.optString("id")+" · Outstanding "+sale.optString("currency","USD")+" "+String.format(java.util.Locale.US,"%.2f",due))
    OutlinedTextField(value=creditAmount,onValueChange={creditAmount=it},label={Text("Amount received")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
    if(creditMessage.isNotBlank())Text(creditMessage,color=if(creditMessage.startsWith("Payment recorded"))Color(0xFF8ED6A5) else Color(0xFFFF9B9B),fontSize=12.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.fillMaxWidth().padding(top=8.dp))
    if(creditBusy)Text("Submitting payment securely… please wait.",color=Color(0xFF80520E),fontSize=11.sp,modifier=Modifier.padding(top=6.dp))
    Text("PAYMENT METHOD",fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=8.dp))
    listOf("CASH","ECOCASH","BANK / SWIPE","DIRECT DEPOSIT").forEach{mode->FilterChip(selected=creditMode==mode,onClick={creditMode=mode},enabled=!creditBusy,label={Text(mode,fontSize=10.sp)})}
    Text("The server checks the debtor balance, updates the receipt and wallet, and creates a draft double-entry journal.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=8.dp))
   }
  },confirmButton={TextButton(enabled=!creditBusy,onClick={
   val amount=creditAmount.trim().replace(",","").toDoubleOrNull()
   if(!hasValidatedNetwork(context))creditMessage="No internet connection. Reconnect and try again."
   else if(amount==null||!amount.isFinite()||amount<=0||amount>due+0.001)creditMessage="Enter an amount up to the outstanding credit balance."
   else{
    creditBusy=true;creditMessage="Submitting payment…"
    val payload=JSONObject().put("amount",amount).put("mode",creditMode).put("requestId","native-credit-"+java.util.UUID.randomUUID().toString())
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/credit-receipts/"+java.net.URLEncoder.encode(sale.optString("id"),"UTF-8")+"/payment").header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
    scope.launch{try{
     val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
     message="Payment recorded. Remaining balance: "+sale.optString("currency","USD")+" "+String.format(java.util.Locale.US,"%.2f",result.optDouble("balanceDue"))+". Accounting journal saved as DRAFT."
     creditMessage="Payment recorded successfully. Remaining balance: "+sale.optString("currency","USD")+" "+String.format(java.util.Locale.US,"%.2f",result.optDouble("balanceDue"))+". Journal saved as DRAFT."
     creditTarget=null;refresh()
    }catch(e:Exception){creditMessage=e.message?:"Payment was not confirmed. Refresh the receipt before retrying."}
    finally{creditBusy=false}}
   }
  }){Text(if(creditBusy)"PROCESSING…" else "RECORD PAYMENT")}},dismissButton={TextButton(onClick={creditTarget=null},enabled=!creditBusy){Text("CANCEL")}})
 }
}


@Composable
private fun NativeAdminStockRequestsScreen(token:String,branch:String,onBack:()->Unit) {
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var rows by remember(branch){mutableStateOf<List<JSONObject>>(emptyList())}
 var loading by remember{mutableStateOf(false)}
 var offline by remember{mutableStateOf(false)}
 var savedAt by remember{mutableLongStateOf(0L)}
 var message by remember{mutableStateOf("")}
 var filter by remember{mutableStateOf("ALL")}
 var busyRequest by remember{mutableStateOf("")}
 var selectedIds by remember(branch){mutableStateOf<Set<String>>(emptySet())}
 var confirmDeleteSelected by remember{mutableStateOf(false)}
 var confirmClearCompleted by remember{mutableStateOf(false)}
 val cacheKey="admin-stock-requests:"+branch.trim().lowercase()
 fun restore():Boolean {
  return try {
   val raw=offlineCachePrefs(context).getString(cacheKey,null)?:return false
   val root=JSONObject(raw);val a=root.optJSONArray("requests")?:org.json.JSONArray()
   rows=(0 until a.length()).mapNotNull{a.optJSONObject(it)}
   savedAt=root.optLong("savedAt",0L);offline=true;true
  }catch(_:Exception){false}
 }
 fun refresh() {
  if(!hasValidatedNetwork(context)){if(!restore())message="No saved stock requests for this branch yet." else message="Showing saved requests. Statuses may have changed.";return}
  loading=true;message=""
  val url=BuildConfig.API_BASE_URL+"api/admin/stock-requests?branch="+java.net.URLEncoder.encode(branch,"UTF-8")
  val req=Request.Builder().url(url).header("Authorization","Bearer "+token).get().build()
  scope.launch {
   try {
    val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    val a=root.optJSONArray("requests")?:org.json.JSONArray()
    val next=(0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{obj->JSONObject(obj.toString())}}
    rows=next;val stamp=System.currentTimeMillis();savedAt=stamp;offline=false
    val array=org.json.JSONArray();next.forEach{array.put(it)}
    offlineCachePrefs(context).edit().putString(cacheKey,JSONObject().put("requests",array).put("savedAt",stamp).put("branch",branch).toString()).apply()
    message="Loaded "+next.size+" stock requests."
   }catch(e:Exception){if(restore())message="Refresh failed. Showing the last saved list." else message=e.message?:"Could not load stock requests."}
   finally{loading=false}
  }
 }
 fun updateRequest(id:String,payload:JSONObject) {
  if(offline||!hasValidatedNetwork(context)){message="Reconnect to update an official stock request.";return}
  scope.launch {
   busyRequest=id;message=""
   try {
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/stock-requests/"+java.net.URLEncoder.encode(id,"UTF-8")).header("Authorization","Bearer "+token).patch(payload.toString().toRequestBody(jsonType)).build()
    withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    message="Request "+id+" updated by the server."
    refresh()
   }catch(e:Exception){message=e.message?:"Could not update request."}
   finally{busyRequest=""}
  }
 }
 fun deleteSelected() {
  val targets=selectedIds.toList()
  if(targets.isEmpty()){message="Select rejected requests to delete.";return}
  if(offline||!hasValidatedNetwork(context)){message="Reconnect before deleting official stock requests.";return}
  scope.launch {
   busyRequest="DELETE"
   var deleted=0
   try {
    targets.forEach{id->
     val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/stock-requests/"+java.net.URLEncoder.encode(id,"UTF-8")).header("Authorization","Bearer "+token).delete().build()
     withContext(Dispatchers.IO){request(req){JSONObject(it)}}
     deleted++
    }
    selectedIds=emptySet()
    message=deleted.toString()+" rejected request(s) deleted."
    refresh()
   }catch(e:Exception){
    message=deleted.toString()+" request(s) deleted; remaining selections were kept. "+(e.message?:"Delete failed.")
    refresh()
   }finally{busyRequest=""}
  }
 }
 fun clearCompleted() {
  if(offline||!hasValidatedNetwork(context)){message="Reconnect before clearing completed requests.";return}
  scope.launch {
   busyRequest="CLEAR"
   try {
    val url=BuildConfig.API_BASE_URL+"api/admin/stock-requests/clear-approved?branch="+java.net.URLEncoder.encode(branch,"UTF-8")
    val req=Request.Builder().url(url).header("Authorization","Bearer "+token).delete().build()
    val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    selectedIds=emptySet()
    message=result.optInt("deleted",0).toString()+" approved request(s) cleared."
    refresh()
   }catch(e:Exception){message=e.message?:"Could not clear completed requests."}
   finally{busyRequest=""}
  }
 }
 LaunchedEffect(branch){refresh()}
 val visible=rows.filter{filter=="ALL"||it.optString("status","PENDING").uppercase()==filter}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  NativeBackButton("Administrator dashboard",onBack)
  Text("STOCK REQUESTS",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Branch: "+branch,color=TextSecondary,fontSize=12.sp)
  if(offline)Text("OFFLINE · SAVED DEVICE COPY · "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(savedAt))+" · NOT LIVE",color=Color(0xFF80520E),fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=8.dp))
  Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxWidth().padding(top=12.dp)) {
   listOf("ALL","PENDING","APPROVED","REJECTED","ORDERED","SUPPLIED").forEach{status->
    FilterChip(selected=filter==status,onClick={filter=status},label={Text(status,fontSize=10.sp)})
   }
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
   Text(visible.size.toString()+" requests",color=TextPrimary,fontWeight=FontWeight.SemiBold)
   TextButton(onClick={refresh()},enabled=!loading&&busyRequest.isBlank()){Text(if(loading)"LOADING…" else "REFRESH")}
  }
  val rejectedIds=rows.filter{it.optString("status","PENDING").equals("REJECTED",true)}.map{it.optString("id")}.filter{it.isNotBlank()}.toSet()
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   OutlinedButton(onClick={selectedIds=rejectedIds},enabled=!offline&&busyRequest.isBlank()&&rejectedIds.isNotEmpty(),modifier=Modifier.weight(1f)){Text("SELECT ALL REJECTED",fontSize=9.sp)}
   OutlinedButton(onClick={selectedIds=emptySet()},enabled=selectedIds.isNotEmpty()&&busyRequest.isBlank(),modifier=Modifier.weight(1f)){Text("CLEAR SELECTION",fontSize=9.sp)}
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   Button(onClick={confirmDeleteSelected=true},enabled=!offline&&busyRequest.isBlank()&&selectedIds.isNotEmpty(),modifier=Modifier.weight(1f)){Text(if(busyRequest=="DELETE")"DELETING…" else "DELETE SELECTED ("+selectedIds.size+")",fontSize=9.sp)}
   OutlinedButton(onClick={confirmClearCompleted=true},enabled=!offline&&busyRequest.isBlank(),modifier=Modifier.weight(1f)){Text(if(busyRequest=="CLEAR")"CLEARING…" else "CLEAR COMPLETED",fontSize=9.sp)}
  }
  Text("Only rejected requests can be deleted. Clear Completed removes approved requests for this branch; other statuses are retained.",color=TextSecondary,fontSize=10.sp)
  if(confirmDeleteSelected)AlertDialog(onDismissRequest={confirmDeleteSelected=false},title={Text("Delete selected rejected requests?")},text={Text("Permanently delete "+selectedIds.size+" rejected request(s) from this branch? Other request statuses will be kept.")},confirmButton={TextButton(onClick={confirmDeleteSelected=false;deleteSelected()}){Text("DELETE")}},dismissButton={TextButton(onClick={confirmDeleteSelected=false}){Text("CANCEL")}})
  if(confirmClearCompleted)AlertDialog(onDismissRequest={confirmClearCompleted=false},title={Text("Clear completed requests?")},text={Text("Remove all approved stock requests for "+branch+"? Pending, rejected, ordered and supplied requests will remain.")},confirmButton={TextButton(onClick={confirmClearCompleted=false;clearCompleted()}){Text("CLEAR")}},dismissButton={TextButton(onClick={confirmClearCompleted=false}){Text("CANCEL")}})
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=6.dp))
  visible.forEach{r->
   val status=r.optString("status","PENDING").uppercase()
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)){
    Column(Modifier.padding(14.dp)){
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
      Text(r.optString("item_name","Stock item"),color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
      if(status=="REJECTED")Checkbox(checked=selectedIds.contains(r.optString("id")),onCheckedChange={checked->val id=r.optString("id");selectedIds=if(checked)selectedIds+id else selectedIds-id},enabled=!offline&&busyRequest.isBlank())
      Text(status,color=when(status){"APPROVED","SUPPLIED"->Color(0xFF8ED6A5);"REJECTED"->Color(0xFFFF8A80);else->Color(0xFFFFC66D)},fontSize=10.sp,fontWeight=FontWeight.Bold)
     }
     Text("Request: "+r.optString("id")+" · "+r.optString("branch"),color=TextSecondary,fontSize=11.sp)
     Text("Requested by: "+r.optString("requested_by_name","Staff"),color=TextSecondary,fontSize=12.sp)
     Text("Quantity: "+r.optString("quantity")+" "+r.optString("unit","each")+" · Priority: "+r.optString("priority","NORMAL"),color=TextSecondary,fontSize=12.sp)
     if(r.optString("reason").isNotBlank())Text("Reason: "+r.optString("reason"),color=TextSecondary,fontSize=12.sp)
     if(r.optString("management_note").isNotBlank())Text("Management note: "+r.optString("management_note"),color=TextSecondary,fontSize=12.sp)
     Text("Created: "+r.optString("created_at"),color=TextSecondary,fontSize=10.sp)
     if(!offline){
      var qty by remember(r.optString("id"),r.optString("quantity")){mutableStateOf(r.optString("quantity"))}
      var note by remember(r.optString("id"),r.optString("management_note")){mutableStateOf(r.optString("management_note"))}
      OutlinedTextField(value=qty,onValueChange={qty=it},label={Text("Approved / updated quantity")},singleLine=true,modifier=Modifier.fillMaxWidth())
      OutlinedTextField(value=note,onValueChange={note=it},label={Text("Management note")},modifier=Modifier.fillMaxWidth())
      Button(onClick={
       val n=qty.toDoubleOrNull()
       if(n==null||!n.isFinite()||n<=0.0||n>1000000.0)message="Enter a quantity greater than zero."
       else updateRequest(r.optString("id"),JSONObject().put("quantity",n).put("managementNote",note))
      },enabled=busyRequest.isBlank(),modifier=Modifier.fillMaxWidth()){Text(if(busyRequest==r.optString("id"))"SAVING…" else "SAVE QUANTITY & NOTE")}
      Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
       listOf("APPROVED","REJECTED","ORDERED","SUPPLIED").forEach{next->
        OutlinedButton(onClick={updateRequest(r.optString("id"),JSONObject().put("status",next).put("managementNote",note))},enabled=busyRequest.isBlank(),modifier=Modifier.weight(1f)){Text(next,fontSize=9.sp)}
       }
      }
     }
    }
   }
  }
  if(visible.isEmpty()&&!loading)Text("No requests in this filter.",color=TextSecondary,modifier=Modifier.padding(12.dp))
  Text("Status changes and deletions are server-checked and recorded. Only rejected requests may be deleted; approved requests can be cleared as completed.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=10.dp))
 }
}


private fun createFinalAccountingReportPdf(context:android.content.Context,report:JSONObject):ByteArray {
 val width=595;val height=842;val margin=42f;val right=width-margin
 val doc=PdfDocument();val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 var pageNo=0;var y=0f;lateinit var page:PdfDocument.Page;lateinit var canvas:android.graphics.Canvas
 val ink=android.graphics.Color.rgb(9,13,22);val blue=android.graphics.Color.rgb(0,34,238)
 val muted=android.graphics.Color.rgb(95,105,125);val pale=android.graphics.Color.rgb(242,245,250)
 fun style(size:Float,bold:Boolean=false,color:Int=ink){paint.textSize=size;paint.typeface=android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,if(bold)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL);paint.color=color;paint.textAlign=Paint.Align.LEFT}
 fun header(){
  pageNo++;page=doc.startPage(PdfDocument.PageInfo.Builder(width,height,pageNo).create());canvas=page.canvas;y=46f
  try{val logo=context.getDrawable(R.drawable.wimbrooke_logo);if(logo!=null){logo.setBounds(42,14,78,38);logo.draw(canvas)}}catch(_:Exception){}
  style(11f,true);canvas.drawText("WIMBROOKE INVESTMENTS (PVT) LTD",88f,20f,paint)
  style(7.5f,false,muted);canvas.drawText("FINANCE & ACCOUNTING  |  OFFICIAL REPORT",88f,32f,paint)
  paint.color=blue;paint.strokeWidth=1.2f;canvas.drawLine(margin,48f,right,48f,paint)
  style(7f,true,muted);canvas.drawText("CONFIDENTIAL  •  ADMINISTRATOR-FINALISED",margin,60f,paint)
  paint.textAlign=Paint.Align.RIGHT;canvas.drawText("PAGE "+pageNo,right,60f,paint);paint.textAlign=Paint.Align.LEFT;y=88f
 }
 fun nextPage(){doc.finishPage(page);header()}
 fun ensure(space:Float=20f){if(y+space>height-48f)nextPage()}
 fun line(text:String,size:Float=8f,bold:Boolean=false,color:Int=ink,indent:Float=0f){
  ensure(size+8f);style(size,bold,color);val maxChars=if(size<7f)118 else if(size<9f)105 else 82
  var remaining=text
  if(remaining.isBlank()){y+=5f;return}
  while(remaining.isNotEmpty()){
   ensure(size+8f);val take=minOf(maxChars,remaining.length);var end=take
   if(take<remaining.length){val space=remaining.lastIndexOf(' ',take);if(space>take/2)end=space}
   canvas.drawText(remaining.substring(0,end),margin+indent,y,paint);remaining=remaining.substring(end).trimStart();y+=size+5f
  }
 }
 fun section(name:String){ensure(28f);paint.color=pale;canvas.drawRoundRect(margin,y-11f,right,y+3f,4f,4f,paint);line(name,8.5f,true);y+=3f}
 fun row(leftText:String,rightText:String,bold:Boolean=false){ensure(18f);style(7.5f,bold);canvas.drawText(leftText.take(78),margin+3f,y,paint);paint.textAlign=Paint.Align.RIGHT;canvas.drawText(rightText.take(35),right-3f,y,paint);paint.textAlign=Paint.Align.LEFT;y+=13f}
 fun money(v:Double,c:String)=c+" "+String.format(java.util.Locale.US,"%,.2f",v)
 header()
 line("FINANCIAL REPORT",18f,true);line("Scope: "+if(report.optString("branch")=="ALL")"All branches — consolidated" else report.optString("branch"),8.5f,false,muted)
 line("Reporting period: "+report.optString("from")+" to "+report.optString("to"),8.5f,false,muted)
 line("Report reference: "+report.optString("reportRef"),8.5f,false,muted)
 line("Finalised: "+report.optString("createdAt")+"  |  By: "+report.optString("createdByName"),7.5f,false,muted)
 ensure(24f);paint.color=android.graphics.Color.rgb(232,237,255);canvas.drawRoundRect(margin,y-10f,right,y+7f,5f,5f,paint);line("FINAL • LOCKED SNAPSHOT",8f,true,blue,8f);y+=5f
 val groups=report.optJSONArray("currencies")?:org.json.JSONArray()
 if(groups.length()==0){section("FINANCIAL SUMMARY");line("No posted financial balances were recorded.",8f)}
 for(i in 0 until groups.length()){
  val g=groups.optJSONObject(i)?:continue;val currency=g.optString("currency","USD")
  section("FINANCIAL SUMMARY — "+currency)
  row("Metric","Amount",true)
  listOf("Income" to "income","Operating expenses" to "expenses","Net profit / (loss)" to "netProfit","Cash & bank movement" to "cashMovement","Total assets" to "assets","Total liabilities" to "liabilities","Equity incl. current profit" to "equityIncludingCurrentProfit").forEachIndexed{idx,pair->row(pair.first,money(g.optDouble(pair.second),currency),idx==2)}
  section("BALANCE SHEET — AS AT "+report.optString("to")+" — "+currency)
  val lines=g.optJSONArray("lines")?:org.json.JSONArray()
  listOf("ASSET","LIABILITY","EQUITY").forEach{type->
   var total=0.0;for(j in 0 until lines.length()){val x=lines.optJSONObject(j)?:continue;if(x.optString("type")==type)total+=x.optDouble("balance")}
   row(type+" TOTAL",money(total,currency),true)
   for(j in 0 until lines.length()){val x=lines.optJSONObject(j)?:continue;if(x.optString("type")==type)row(x.optString("code")+" · "+x.optString("name"),money(x.optDouble("balance"),currency))}
  }
  val check=g.optDouble("assets")-g.optDouble("liabilities")-g.optDouble("equityIncludingCurrentProfit")
  row("Balance check (Assets − Liabilities − Equity)",money(check,currency),true)
  section("ACCOUNT BALANCES — "+currency)
  row("Code · Account · Type","Balance",true)
  for(j in 0 until lines.length()){val x=lines.optJSONObject(j)?:continue;row(x.optString("code")+" · "+x.optString("name")+" · "+x.optString("type"),money(x.optDouble("balance"),currency))}
 }
 val tb=report.optJSONArray("trialBalance")?:org.json.JSONArray()
 val currencies=linkedSetOf<String>();for(i in 0 until tb.length())currencies.add(tb.optJSONObject(i)?.optString("currency","USD")?:"USD")
 for(currency in currencies){section("TRIAL BALANCE — "+currency);row("Code · Account","Debit / Credit",true);for(i in 0 until tb.length()){val x=tb.optJSONObject(i)?:continue;if(x.optString("currency")==currency)row(x.optString("code")+" · "+x.optString("name"),money(x.optDouble("debit"),currency)+" / "+money(x.optDouble("credit"),currency))}}
 section("POSTED JOURNAL REGISTER")
 row("Date · Entry · Branch · Currency","Debit / Credit",true)
 val journals=report.optJSONArray("journals")?:org.json.JSONArray()
 for(i in 0 until journals.length()){val x=journals.optJSONObject(i)?:continue;row(x.optString("entry_date")+" · "+x.optString("entry_no")+" · "+x.optString("branch")+" · "+x.optString("currency"),String.format(java.util.Locale.US,"%.2f / %.2f",x.optDouble("debit"),x.optDouble("credit")))}
 line("This document represents the locked snapshot saved by Wimbrooke accounting. It does not recalculate or alter posted journals.",6.5f,false,muted)
 doc.finishPage(page);val out=ByteArrayOutputStream();doc.writeTo(out);doc.close();return out.toByteArray()
}

private fun createPaymentVoucherPdf(context:android.content.Context,voucher:JSONObject,order:JSONObject?):ByteArray {
 val width=595;val height=842;val left=45f;val right=550f
 val doc=PdfDocument();val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 var pageNo=0;var y=0f;lateinit var page:PdfDocument.Page;lateinit var canvas:android.graphics.Canvas
 val ink=android.graphics.Color.rgb(9,13,22);val blue=android.graphics.Color.rgb(0,34,238);val muted=android.graphics.Color.rgb(95,105,125);val pale=android.graphics.Color.rgb(242,245,250);val green=android.graphics.Color.rgb(5,125,85)
 fun style(size:Float,bold:Boolean=false,color:Int=ink,align:Paint.Align=Paint.Align.LEFT){paint.textSize=size;paint.typeface=android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,if(bold)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL);paint.color=color;paint.textAlign=align}
 fun newPage(){
  pageNo++;page=doc.startPage(PdfDocument.PageInfo.Builder(width,height,pageNo).create());canvas=page.canvas
  try{val logo=context.getDrawable(R.drawable.wimbrooke_logo);if(logo!=null){logo.setBounds(45,15,81,39);logo.draw(canvas)}}catch(_:Exception){}
  style(13f,true);canvas.drawText("WIMBROOKE INVESTMENTS",94f,23f,paint)
  style(8f,false,muted);canvas.drawText("PVT LTD",94f,35f,paint)
  style(15f,true,blue,Paint.Align.RIGHT);canvas.drawText("PAYMENT VOUCHER",right,25f,paint)
  paint.color=android.graphics.Color.rgb(220,225,233);paint.strokeWidth=1f;canvas.drawLine(left,52f,right,52f,paint);y=78f
 }
 fun ensure(space:Float=20f){if(y+space>height-50f){doc.finishPage(page);newPage()}}
 fun labelValue(label:String,value:String){
  ensure(35f);style(7.5f,true,muted);canvas.drawText(label.uppercase(),left,y,paint)
  style(10f,false);val words=value.ifBlank{"—"};canvas.drawText(words.take(75),left,y+14f,paint);y+=34f
 }
 fun section(name:String){ensure(24f);paint.color=pale;canvas.drawRoundRect(left,y-11f,right,y+5f,4f,4f,paint);style(8.5f,true);canvas.drawText(name,left+8f,y,paint);y+=18f}
 fun detail(label:String,value:String){ensure(19f);style(8f,true,muted);canvas.drawText(label.uppercase(),left,y,paint);style(9f,false);canvas.drawText(value.ifBlank{"—"}.take(90),left+160f,y,paint);y+=17f}
 newPage()
 style(7.5f,true,muted);canvas.drawText("VOUCHER REFERENCE",left,y,paint);y+=18f
 style(14f,true);canvas.drawText(voucher.optString("id","—"),left,y,paint)
 val status=voucher.optString("status","PENDING").uppercase().replace("_"," ")
 paint.color=if(status=="PAID")android.graphics.Color.rgb(230,248,240) else android.graphics.Color.rgb(255,245,225)
 canvas.drawRoundRect(420f,y-17f,right,y+2f,5f,5f,paint)
 style(8.5f,true,if(status=="PAID")green else android.graphics.Color.rgb(160,95,20),Paint.Align.CENTER);canvas.drawText(status,485f,y-4f,paint);y+=30f
 section("PAYMENT DETAILS")
 labelValue("Payee / Supplier",voucher.optString("payee",voucher.optString("supplier",order?.optString("supplier").orEmpty())))
 labelValue("Purchase Order",voucher.optString("poId"))
 labelValue("Amount",voucher.optString("currency","USD")+" "+String.format(java.util.Locale.US,"%,.2f",voucher.optDouble("amount")))
 labelValue("Payment Method",voucher.optString("mode"))
 labelValue("Branch",voucher.optString("branch",order?.optString("branch").orEmpty()))
 labelValue("Invoice / Reference",voucher.optString("invoiceRef",voucher.optString("invoice",order?.optString("invoiceRef").orEmpty())))
 section("AUTHORISATION & AUDIT DETAILS")
 detail("Requested by",voucher.optString("requested_by"))
 detail("Requested at",voucher.optString("requested_at",voucher.optString("created_at")))
 detail("Authorised by",voucher.optString("authorized_by"))
 detail("Authorised at",voucher.optString("authorized_at"))
 detail("Rejected by",voucher.optString("rejected_by"))
 detail("Rejected at",voucher.optString("rejected_at"))
 val note=voucher.optString("note",voucher.optString("notes",voucher.optString("description")))
 if(note.isNotBlank()){section("NOTES");labelValue("Request note",note)}
 ensure(30f);paint.color=android.graphics.Color.rgb(220,225,233);canvas.drawLine(left,y,right,y,paint);y+=18f
 style(7.5f,false,muted);canvas.drawText("Generated "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date()),left,y,paint)
 paint.textAlign=Paint.Align.RIGHT;canvas.drawText("Wimbrooke Investments Pvt Ltd",right,y,paint);paint.textAlign=Paint.Align.LEFT
 doc.finishPage(page);val out=ByteArrayOutputStream();doc.writeTo(out);doc.close();return out.toByteArray()
}

@Composable
private fun NativeAccountingFinanceReportsScreen(token:String,branches:List<String>,onBack:()->Unit) {
 val context=LocalContext.current;val scope=rememberCoroutineScope()
 val finalCacheScope=remember(token){java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString(""){(it.toInt() and 0xff).toString(16).padStart(2,'0')}}
 val today=remember{java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).format(java.util.Date())}
 var from by remember{mutableStateOf(today.take(4)+"-01-01")}
 var to by remember{mutableStateOf(today)}
 var branch by remember{mutableStateOf("ALL")}
 var report by remember{mutableStateOf(JSONObject())}
 var details by remember{mutableStateOf<List<JSONObject>>(emptyList())}
 var busy by remember{mutableStateOf(false)}
 var offline by remember{mutableStateOf(false)}
 var savedAt by remember{mutableLongStateOf(0L)}
 var message by remember{mutableStateOf("")}
 var finalReports by remember{mutableStateOf(listOf<JSONObject>())}
 var finaliseConfirm by remember{mutableStateOf(false)}
 var deleteFinalTarget by remember{mutableStateOf("")}
 var pendingFinalPdf by remember{mutableStateOf<ByteArray?>(null)}
 val finalPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->
  val bytes=pendingFinalPdf
  if(uri!=null&&bytes!=null){
   try{context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected PDF destination.");message="Final accounting PDF saved successfully."}
   catch(e:Exception){message=e.message?:"Could not save the final accounting PDF."}
  }else if(uri==null)message="PDF export cancelled. The locked report remains saved."
  pendingFinalPdf=null
 }
 fun exportFinalReport(id:String,reference:String){
  scope.launch{busy=true;try{
   val payloadKey="admin-final-accounting-payload:"+finalCacheScope+":"+id
   val payload=if(hasValidatedNetwork(context)){
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/final-reports?id="+java.net.URLEncoder.encode(id,"UTF-8")).header("Authorization","Bearer "+token).get().build()
    val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    (root.optJSONObject("payload")?:throw IOException("The server did not return the saved report snapshot.")).also{offlineCachePrefs(context).edit().putString(payloadKey,it.toString()).apply()}
   }else{
    val cached=offlineCachePrefs(context).getString(payloadKey,null)?:throw IOException("This report PDF has not been cached on this device. Connect to download it once.")
    JSONObject(cached)
   }
   val bytes=withContext(Dispatchers.Default){createFinalAccountingReportPdf(context,payload)}
   pendingFinalPdf=bytes
   val safe=reference.replace(Regex("[^A-Za-z0-9_-]"),"_").ifBlank{"Wimbrooke-Final-Report"}
   finalPdfLauncher.launch(safe+".pdf")
   message=if(hasValidatedNetwork(context))"Saved report retrieved. Choose where to save its PDF." else "OFFLINE: saved report PDF opened from the encrypted device cache."
  }catch(e:Exception){message=e.message?:"Could not download the saved final report."}finally{busy=false}}
 }
 val cacheKey="admin-accounting-finance-reports:"+branch.trim().lowercase()+":"+from+":"+to
 fun restore():Boolean {
  return try{
   val raw=offlineCachePrefs(context).getString(cacheKey,null)?:return false
   val root=JSONObject(raw);report=root.optJSONObject("report")?:JSONObject()
   val a=root.optJSONArray("details")?:org.json.JSONArray()
   details=(0 until a.length()).mapNotNull{a.optJSONObject(it)}
   savedAt=root.optLong("savedAt");offline=true;true
  }catch(_:Exception){false}
 }
 val finalIndexCacheKey="admin-final-accounting-index:"+finalCacheScope
 fun loadFinalReports(){
  if(!hasValidatedNetwork(context)){
   try{val cached=offlineCachePrefs(context).getString(finalIndexCacheKey,null);if(cached!=null){val rows=org.json.JSONArray(cached);finalReports=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.let{v->JSONObject(v.toString())}};message="OFFLINE: showing previously saved final report index."}else message="OFFLINE: no saved final report index is available on this device."}catch(_:Exception){message="OFFLINE: saved final report index could not be opened."}
   return
  }
  scope.launch{try{
   val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/final-reports").header("Authorization","Bearer "+token).get().build()
   val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
   val rows=root.optJSONArray("reports")?:org.json.JSONArray()
   finalReports=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.let{v->JSONObject(v.toString())}}
   offlineCachePrefs(context).edit().putString(finalIndexCacheKey,rows.toString()).apply()
  }catch(e:Exception){
   try{val cached=offlineCachePrefs(context).getString(finalIndexCacheKey,null);if(cached!=null){val rows=org.json.JSONArray(cached);finalReports=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.let{v->JSONObject(v.toString())}};message="Refresh failed. Showing saved final reports."}else message=e.message?:"Could not load saved final reports."}catch(_:Exception){message=e.message?:"Could not load saved final reports."}
  }}
 }
 fun load(){
  if(from.length!=10||to.length!=10||from>to){message="Enter a valid date range (YYYY-MM-DD).";return}
  if(!hasValidatedNetwork(context)){if(!restore())message="No saved financial report for this scope yet." else message="Showing saved report. It may be out of date.";return}
  busy=true;message=""
  val url=BuildConfig.API_BASE_URL+"api/admin/accounting/reports?branch="+java.net.URLEncoder.encode(branch,"UTF-8")+"&from="+from+"&to="+to
  val req=Request.Builder().url(url).header("Authorization","Bearer "+token).get().build()
  scope.launch{
   try{
    val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    report=root
    val a=root.optJSONArray("details")?:org.json.JSONArray()
    details=(0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{v->JSONObject(v.toString())}}
    val stamp=System.currentTimeMillis();savedAt=stamp;offline=false
    val arr=org.json.JSONArray();details.forEach{arr.put(it)}
    offlineCachePrefs(context).edit().putString(cacheKey,JSONObject().put("report",root).put("details",arr).put("savedAt",stamp).put("from",from).put("to",to).toString()).apply()
    message="Financial report refreshed from the server."
   }catch(e:Exception){if(restore())message="Refresh failed. Showing the last saved report." else message=e.message?:"Could not load financial report."}
   finally{busy=false}
  }
 }
 LaunchedEffect(branch){load();loadFinalReports()}
 val currencies=report.optJSONArray("currencies")?:org.json.JSONArray()
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Administrator dashboard",onBack)
  Text("ACCOUNTING & FINANCE",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Profit & loss, balance sheet and financial activity",color=TextSecondary,fontSize=12.sp)
  if(offline)Text("OFFLINE · SAVED REPORT · NOT LIVE",color=Color(0xFF80520E),fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=8.dp))
  Text("REPORTING BRANCH",color=TextSecondary,fontSize=10.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=14.dp))
  var branchExpanded by remember{mutableStateOf(false)}
  Box{
   OutlinedButton(onClick={branchExpanded=true},modifier=Modifier.fillMaxWidth()){Text(if(branch=="ALL")"All branches — consolidated" else branch)}
   DropdownMenu(expanded=branchExpanded,onDismissRequest={branchExpanded=false}){
    (listOf("ALL")+branches).distinct().forEach{b->DropdownMenuItem(text={Text(if(b=="ALL")"All branches — consolidated" else b)},onClick={branch=b;branchExpanded=false})}
   }
  }
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){
   OutlinedTextField(value=from,onValueChange={from=it},label={Text("From (YYYY-MM-DD)")},singleLine=true,modifier=Modifier.weight(1f))
   OutlinedTextField(value=to,onValueChange={to=it},label={Text("To (YYYY-MM-DD)")},singleLine=true,modifier=Modifier.weight(1f))
  }
  Button(onClick={load()},enabled=!busy,modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(busy)"LOADING…" else "APPLY DATE RANGE / REFRESH")}
  Button(onClick={finaliseConfirm=true},enabled=!busy&&!offline&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth().padding(top=6.dp)){Text("FINALISE & SAVE LOCKED REPORT")}
  OutlinedButton(onClick={loadFinalReports()},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth()){Text("REFRESH SAVED FINAL REPORTS")}
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  if(offline&&savedAt>0)Text("Saved: "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(savedAt)),color=Color(0xFF80520E),fontSize=11.sp)
  if(currencies.length()==0)Text("No financial summary is available for this saved report.",color=TextSecondary,modifier=Modifier.padding(top=12.dp))
  for(i in 0 until currencies.length()){
   val g=currencies.optJSONObject(i)?:continue;val currency=g.optString("currency","USD")
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)){
    Column(Modifier.padding(14.dp)){
     Text(currency+" FINANCIAL SUMMARY",color=TextPrimary,fontWeight=FontWeight.Bold)
     val labels=listOf("Income" to "income","Expenses" to "expenses","Net Profit / Loss" to "netProfit","Cash & Bank Movement" to "cashMovement","Assets" to "assets","Liabilities" to "liabilities","Equity incl. Current Profit" to "equityIncludingCurrentProfit")
     labels.forEach{(label,key)->Row(Modifier.fillMaxWidth().padding(top=7.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(label,color=TextSecondary,fontSize=12.sp);Text(currency+" "+String.format(java.util.Locale.US,"%,.2f",g.optDouble(key)),color=TextPrimary,fontSize=12.sp,fontWeight=FontWeight.SemiBold)}}
     val lines=g.optJSONArray("lines")?:org.json.JSONArray()
     if(lines.length()>0){Divider(color=Color(0xFF344054),modifier=Modifier.padding(vertical=8.dp));Text("ACCOUNT BALANCES",color=TextSecondary,fontSize=10.sp,fontWeight=FontWeight.Bold)}
     for(j in 0 until lines.length()){val line=lines.optJSONObject(j)?:continue;Row(Modifier.fillMaxWidth().padding(vertical=3.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(line.optString("code")+" · "+line.optString("name"),color=TextSecondary,fontSize=11.sp,modifier=Modifier.weight(1f));Text(String.format(java.util.Locale.US,"%,.2f",line.optDouble("balance")),color=TextPrimary,fontSize=11.sp)}}
    }
   }
  }
  Text("DETAILED FINANCIAL ACTIVITY · "+details.size,color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=18.dp))
  details.take(200).forEach{d->
   Surface(color=LightCard,shape=RoundedCornerShape(9.dp),modifier=Modifier.fillMaxWidth().padding(vertical=3.dp)){
    Column(Modifier.padding(10.dp)){
     Text(d.optString("date")+" · "+d.optString("entryNo"),color=TextPrimary,fontWeight=FontWeight.SemiBold,fontSize=12.sp)
     Text(d.optString("description"),color=TextSecondary,fontSize=11.sp)
     Text(d.optString("branch")+" · "+d.optString("currency")+" · "+d.optString("accountCode")+" "+d.optString("accountName"),color=TextSecondary,fontSize=10.sp)
     Text(d.optString("type")+" · "+d.optString("memo")+" · "+d.optString("amount"),color=TextSecondary,fontSize=10.sp)
    }
   }
  }
  if(details.size>200)Text("Showing first 200 detail rows.",color=TextSecondary,fontSize=10.sp)
  Text("SAVED FINAL FINANCIAL REPORTS · "+finalReports.size,color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=20.dp))
  Text("Finalising creates a locked server snapshot. Deleting a saved snapshot does not delete accounting journals.",color=TextSecondary,fontSize=11.sp)
  finalReports.forEach{saved->
   Surface(color=LightCard,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){
    Column(Modifier.padding(10.dp)){
     Text(saved.optString("report_ref"),color=TextPrimary,fontWeight=FontWeight.Bold)
     Text((if(saved.optString("branch")=="ALL")"All branches — consolidated" else saved.optString("branch"))+" · "+saved.optString("date_from")+" to "+saved.optString("date_to"),color=TextSecondary,fontSize=11.sp)
     Text("Finalised by "+saved.optString("created_by_name")+" · "+saved.optString("created_at"),color=TextSecondary,fontSize=10.sp)
     Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
      OutlinedButton(onClick={exportFinalReport(saved.optString("id"),saved.optString("report_ref"))},enabled=!busy&&hasValidatedNetwork(context)){Text(if(busy)"PLEASE WAIT…" else "DOWNLOAD PDF")}
      TextButton(onClick={deleteFinalTarget=saved.optString("id")},enabled=!busy&&hasValidatedNetwork(context)){Text("DELETE",color=Color(0xFFB42318))}
     }
    }
   }
  }
 }
 if(finaliseConfirm){
  AlertDialog(onDismissRequest={if(!busy)finaliseConfirm=false},title={Text("Finalise financial report?")},text={Text("Save a locked "+(if(branch=="ALL")"consolidated company report" else branch+" report")+" for "+from+" to "+to+". The snapshot is based on posted accounting journals.")},confirmButton={TextButton(enabled=!busy,onClick={
   if(from.length!=10||to.length!=10||from>to)message="Choose a valid reporting date range."
   else scope.launch{busy=true;try{
    val payload=JSONObject().put("branch",branch).put("from",from).put("to",to)
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/final-reports").header("Authorization","Bearer "+token).post(payload.toString().toRequestBody(jsonType)).build()
    val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    val savedReport=result.optJSONObject("report")?:throw IOException("The server saved no report payload.")
    val reportId=savedReport.optString("id")
    val reportRef=savedReport.optString("reportRef")
    offlineCachePrefs(context).edit().putString("admin-final-accounting-payload:"+finalCacheScope+":"+reportId,savedReport.toString()).apply()
    val bytes=withContext(Dispatchers.Default){createFinalAccountingReportPdf(context,savedReport)}
    pendingFinalPdf=bytes
    message="Final report saved: "+reportRef
    finaliseConfirm=false;loadFinalReports()
    finalPdfLauncher.launch(reportRef+".pdf")
   }catch(e:Exception){message=e.message?:"Could not finalise the financial report."}finally{busy=false}}
  }){Text("FINALISE REPORT")}},dismissButton={TextButton(onClick={finaliseConfirm=false},enabled=!busy){Text("CANCEL")}})
 }
 if(deleteFinalTarget.isNotBlank()){
  AlertDialog(onDismissRequest={if(!busy)deleteFinalTarget=""},title={Text("Delete saved report?")},text={Text("This deletes only the saved final statement snapshot. Underlying accounting entries remain unchanged.")},confirmButton={TextButton(enabled=!busy,onClick={
   val id=deleteFinalTarget
   scope.launch{busy=true;try{
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/accounting/final-reports?id="+java.net.URLEncoder.encode(id,"UTF-8")).header("Authorization","Bearer "+token).delete().build()
    val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    message=result.optInt("deletedCount").toString()+" saved financial report deleted.";deleteFinalTarget="";loadFinalReports()
   }catch(e:Exception){message=e.message?:"Could not delete the saved report."}finally{busy=false}}
  }){Text("DELETE SNAPSHOT")}},dismissButton={TextButton(onClick={deleteFinalTarget=""},enabled=!busy){Text("CANCEL")}})
 }
}

@Composable
private fun NativeCatalogueManagementScreen(token:String,branch:String,onBack:()->Unit){
 val context=LocalContext.current;val scope=rememberCoroutineScope()
 var state by remember{mutableStateOf(JSONObject())}
 var revision by remember{mutableStateOf("")}
 var items by remember{mutableStateOf(listOf<JSONObject>())}
 var sales by remember{mutableStateOf(listOf<JSONObject>())}
 var orders by remember{mutableStateOf(listOf<JSONObject>())}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var showForm by remember{mutableStateOf(false)}
 var editingId by remember{mutableStateOf("")}
 var name by remember{mutableStateOf("")}
 var description by remember{mutableStateOf("")}
 var type by remember{mutableStateOf("STOCK")}
 var uom by remember{mutableStateOf("each")}
 var price by remember{mutableStateOf("0")}
 var stock by remember{mutableStateOf("50")}
 var minStock by remember{mutableStateOf("5")}
 var maxStock by remember{mutableStateOf("0")}
 var reorderQty by remember{mutableStateOf("5")}
 var itemClass by remember{mutableStateOf("SALEABLE")}
 var deleteTarget by remember{mutableStateOf<JSONObject?>(null)}
 val cacheKey="admin-catalogue:"+branch.trim().lowercase()
 fun applyProjection(root:JSONObject,saveCache:Boolean=true){
  state=root.optJSONObject("state")?:JSONObject();revision=root.optString("updatedAt")
  fun rows(key:String):List<JSONObject>{val a=state.optJSONArray(key)?:org.json.JSONArray();return (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{v->JSONObject(v.toString())}}}
  items=rows("items");sales=rows("sales");orders=rows("orders")
  if(saveCache)offlineCachePrefs(context).edit().putString(cacheKey,root.toString()).putLong(cacheKey+":savedAt",System.currentTimeMillis()).apply()
 }
 fun restoreCache():Boolean=try{
  val raw=offlineCachePrefs(context).getString(cacheKey,null)?:return false
  applyProjection(JSONObject(raw),false);true
 }catch(_:Exception){false}
 fun refresh(){
  if(!hasValidatedNetwork(context)){if(restoreCache())message="OFFLINE MODE · Showing the last saved catalogue for "+branch+". Catalogue changes require the live server." else message="OFFLINE: no saved catalogue is available for this branch yet.";return}
  scope.launch{busy=true;try{
   val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
   applyProjection(withContext(Dispatchers.IO){request(req){JSONObject(it)}});message="Loaded "+items.size+" catalogue records for "+branch+"."
  }catch(e:Exception){message=e.message?:"Could not load catalogue records."}finally{busy=false}}
 }
 fun saveChange(success:String,change:(JSONObject)->Unit){
  if(!hasValidatedNetwork(context)){message="Reconnect before changing the catalogue.";return}
  scope.launch{busy=true;try{
   val get=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
   val latest=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
   val live=latest.optJSONObject("state")?:throw IOException("The current branch catalogue is unavailable.")
   val baseline=JSONObject(live.toString())
   change(live)
   val payload=JSONObject().put("state",live).put("expectedUpdatedAt",latest.optString("updatedAt")).put("baselineState",baseline)
   val put=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(payload.toString().toRequestBody(jsonType)).build()
   withContext(Dispatchers.IO){request(put){JSONObject(it)}}
   applyProjection(withContext(Dispatchers.IO){request(get){JSONObject(it)}})
   message=success;showForm=false;deleteTarget=null
  }catch(e:ApiHttpException){message=if(e.statusCode==409)"Catalogue changed on another device. Refresh before editing again." else e.message?:"The server rejected the catalogue change."}
  catch(e:Exception){message=e.message?:"Could not save catalogue changes."}
  finally{busy=false}}
 }
 fun openAdd(){
  editingId="";name="";description="";type="STOCK";uom="each";price="0";stock="50";minStock="5";maxStock="0";reorderQty="5";itemClass="SALEABLE";showForm=true
 }
 fun openEdit(item:JSONObject){
  editingId=item.optString("id");name=item.optString("name");description=item.optString("description");type=item.optString("type","STOCK");uom=item.optString("uom","each");price=item.optDouble("price").toString();stock=item.optDouble("stock").toString();minStock=item.optDouble("minStock",5.0).toString();maxStock=item.optDouble("maxStock").toString();reorderQty=item.optDouble("reorderQty",5.0).toString();itemClass=if(item.optBoolean("internalUse")||!item.optBoolean("saleable",true))"INTERNAL" else "SALEABLE";showForm=true
 }
 fun commitItem(){
  val clean=name.trim();val p=price.toDoubleOrNull();val q=stock.toDoubleOrNull();val mn=minStock.toDoubleOrNull();val mx=maxStock.toDoubleOrNull();val rq=reorderQty.toDoubleOrNull()
  if(clean.isBlank()||p==null||!p.isFinite()||p<0||q==null||!q.isFinite()||q<0||mn==null||!mn.isFinite()||mn<0||mx==null||!mx.isFinite()||mx<0||rq==null||!rq.isFinite()||rq<0||(mx>0&&mx<mn)){message="Enter valid catalogue details. Maximum stock must be zero or at least the minimum.";return}
  val id=editingId.ifBlank{"ITEM-"+java.util.UUID.randomUUID().toString().replace("-","").take(8).uppercase()}
  saveChange(if(editingId.isBlank())"Catalogue item added." else "Catalogue item updated."){live->
   val old=live.optJSONArray("items")?:org.json.JSONArray();val next=org.json.JSONArray();var found=false
   for(i in 0 until old.length()){val row=old.optJSONObject(i);if(row!=null){if(row.optString("id")==id){row.put("name",clean).put("description",description.trim()).put("type",type).put("uom",uom).put("price",p).put("stock",q).put("minStock",mn).put("maxStock",mx).put("reorderQty",rq).put("internalUse",itemClass=="INTERNAL").put("saleable",itemClass!="INTERNAL");if(!row.has("active"))row.put("active",true);found=true};next.put(row)}}
   if(!found)next.put(JSONObject().put("id",id).put("name",clean).put("description",description.trim()).put("type",type).put("uom",uom).put("price",p).put("stock",q).put("minStock",mn).put("maxStock",mx).put("reorderQty",rq).put("active",true).put("internalUse",itemClass=="INTERNAL").put("saleable",itemClass!="INTERNAL"))
   live.put("items",next)
  }
 }
 LaunchedEffect(Unit){refresh()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("POS & Catalogue",onBack)
  Text("CATALOGUE MANAGEMENT",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Administrator only · "+branch,color=TextSecondary,fontSize=12.sp)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth().padding(vertical=10.dp)){
   Button(onClick={openAdd()},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.weight(1f)){Text("+ STOCK / SERVICE")}
   OutlinedButton(onClick={refresh()},enabled=!busy){Text(if(busy)"…" else "REFRESH")}
  }
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(bottom=8.dp))
  items.forEach{item->
   val id=item.optString("id");val inactive=item.optBoolean("active",true).not();val internal=item.optBoolean("internalUse")||!item.optBoolean("saleable",true)
   val used=sales.any{sale->val lines=sale.optJSONArray("lines")?:sale.optJSONArray("items")?:org.json.JSONArray();(0 until lines.length()).any{idx->val line=lines.optJSONObject(idx);line!=null&&(line.optString("itemId")==id||line.optString("id")==id||line.optString("name").equals(item.optString("name"),true))}}||orders.any{it.optString("itemId")==id}
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)){
    Column(Modifier.padding(12.dp)){
     Text(item.optString("name"),color=TextPrimary,fontWeight=FontWeight.Bold)
     Text(item.optString("type")+" · "+item.optString("uom")+" · USD "+String.format(java.util.Locale.US,"%.2f",item.optDouble("price"))+" · "+if(internal)"Internal use" else "Saleable",color=TextSecondary,fontSize=11.sp)
     Text((if(inactive)"INACTIVE" else "ACTIVE")+" · Stock "+item.optDouble("stock")+" · Minimum "+item.optDouble("minStock",5.0)+" · Maximum "+item.optDouble("maxStock")+" · Reorder "+item.optDouble("reorderQty",5.0),color=if(inactive)Color(0xFFFF9B9B) else Color(0xFFB8C2D4),fontSize=11.sp)
     Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxWidth()){
      OutlinedButton(onClick={openEdit(item)},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.weight(1f)){Text("EDIT")}
      OutlinedButton(onClick={saveChange(if(inactive)"Item activated." else "Item deactivated."){live->
       val arr=live.optJSONArray("items")?:org.json.JSONArray()
       for(i in 0 until arr.length()){val row=arr.optJSONObject(i);if(row?.optString("id")==id)row.put("active",inactive)}
      }},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.weight(1f)){Text(if(inactive)"ACTIVATE" else "DEACTIVATE")}
      TextButton(onClick={deleteTarget=item},enabled=!busy&&hasValidatedNetwork(context)){Text("DELETE",color=Color(0xFFB42318))}
     }
     if(used||item.optDouble("stock")>0)Text("Historical sales / orders or current stock exist. Deletion removes only the catalogue profile; historical records and stock balances remain in their original records.",color=Color(0xFF80520E),fontSize=10.sp)
    }
   }
  }
 }
 if(showForm){
  AlertDialog(onDismissRequest={if(!busy)showForm=false},title={Text(if(editingId.isBlank())"Add Stock or Service" else "Edit Catalogue Item")},text={
   Column(Modifier.verticalScroll(rememberScrollState())){
    OutlinedTextField(value=name,onValueChange={name=it},label={Text("Item name")},enabled=!busy)
    OutlinedTextField(value=description,onValueChange={description=it},label={Text("Description")},enabled=!busy)
    Text("TYPE",fontSize=10.sp,fontWeight=FontWeight.Bold,color=TextSecondary)
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("STOCK","SERVICE").forEach{v->FilterChip(selected=type==v,onClick={type=v},enabled=!busy,label={Text(v)})}}
    Text("UNIT OF MEASURE",fontSize=10.sp,fontWeight=FontWeight.Bold,color=TextSecondary)
    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("each","kgs","pair","service").forEach{v->FilterChip(selected=uom==v,onClick={uom=v},enabled=!busy,label={Text(v,fontSize=10.sp)})}}
    Text("CLASSIFICATION",fontSize=10.sp,fontWeight=FontWeight.Bold,color=TextSecondary)
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("SALEABLE","INTERNAL").forEach{v->FilterChip(selected=itemClass==v,onClick={itemClass=v},enabled=!busy,label={Text(v)})}}
    OutlinedTextField(value=price,onValueChange={price=it},label={Text("Selling price (USD)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy)
    OutlinedTextField(value=stock,onValueChange={stock=it},label={Text("Opening / current quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy)
    OutlinedTextField(value=minStock,onValueChange={minStock=it},label={Text("Minimum stock")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy)
    OutlinedTextField(value=maxStock,onValueChange={maxStock=it},label={Text("Maximum stock (0 = no cap)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy)
    OutlinedTextField(value=reorderQty,onValueChange={reorderQty=it},label={Text("Reorder quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy)
   }
  },confirmButton={TextButton(enabled=!busy&&hasValidatedNetwork(context),onClick={commitItem()}){Text("SAVE ITEM")}},dismissButton={TextButton(onClick={showForm=false},enabled=!busy){Text("CANCEL")}})
 }
 deleteTarget?.let{item->
  val used=sales.any{sale->val lines=sale.optJSONArray("lines")?:sale.optJSONArray("items")?:org.json.JSONArray();(0 until lines.length()).any{idx->val line=lines.optJSONObject(idx);line!=null&&(line.optString("itemId")==item.optString("id")||line.optString("id")==item.optString("id")||line.optString("name").equals(item.optString("name"),true))}}||orders.any{it.optString("itemId")==item.optString("id")}
  AlertDialog(onDismissRequest={if(!busy)deleteTarget=null},title={Text("Delete catalogue item?")},text={Text("Permanently remove "+item.optString("name")+" from the catalogue?"+if(used||item.optDouble("stock")>0)" Current stock and historical sales or purchase orders remain in their original records. Only the catalogue profile is removed." else " This cannot be undone.")},confirmButton={TextButton(enabled=!busy&&hasValidatedNetwork(context),onClick={
   val id=item.optString("id")
   saveChange("Catalogue item deleted. Historical transactions and branch stock records retained."){live->
    val old=live.optJSONArray("items")?:org.json.JSONArray();val next=org.json.JSONArray()
    for(i in 0 until old.length()){val row=old.optJSONObject(i);if(row!=null&&row.optString("id")!=id)next.put(row)}
    live.put("items",next)
   }
   deleteTarget=null
  }){Text("DELETE")}},dismissButton={TextButton(onClick={deleteTarget=null},enabled=!busy){Text("CANCEL")}})
 }
}

@Composable
private fun NativeBranchManagementScreen(token:String,branches:List<String>,onBack:()->Unit,onBranchesChanged:()->Unit) {
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var name by remember{mutableStateOf("")}
 var currentBranches by remember{mutableStateOf(branches)}
 var state by remember{mutableStateOf(JSONObject())}
 var revision by remember{mutableStateOf("")}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var deleteTarget by remember{mutableStateOf("")}
 fun hasLinkedRecords(branchName:String):Boolean {
  fun matches(value:Any?):Boolean=when(value){
   is JSONObject -> {
    if(value.optString("branch").equals(branchName,true)||value.optString("branchName").equals(branchName,true)) true
    else {val keys=value.keys();var found=false;while(keys.hasNext()&&!found){found=matches(value.opt(keys.next()))};found}
   }
   is org.json.JSONArray -> (0 until value.length()).any{matches(value.opt(it))}
   else -> false
  }
  val keys=state.keys()
  while(keys.hasNext()){
   val key=keys.next()
   if(key !in listOf("receiptSettings","branchReceiptSettings") && matches(state.opt(key)))return true
  }
  return false
 }
 fun load(){
  if(!hasValidatedNetwork(context)){message="Branch management requires an online connection. No changes can be made from cached data.";return}
  scope.launch{
   busy=true
   try{
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).get().build()
    val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    state=root.optJSONObject("state")?:throw IOException("The company state was not returned.")
    revision=root.optString("updatedAt")
    val a=state.optJSONArray("branches")?:org.json.JSONArray()
    currentBranches=(0 until a.length()).map{a.optString(it)}.filter{it.isNotBlank()}
    message="Loaded the live branch register. Changes are saved with revision protection."
   }catch(e:Exception){message=e.message?:"Could not load branch records."}
   finally{busy=false}
  }
 }
 fun save(next:JSONObject,success:String){
  if(!hasValidatedNetwork(context)){message="Reconnect before changing branch records.";return}
  scope.launch{
   busy=true
   try{
    val payload=JSONObject().put("state",next).put("expectedUpdatedAt",revision).put("baselineState",state)
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(payload.toString().toRequestBody(jsonType)).build()
    val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    state=result.optJSONObject("state")?:next
    revision=result.optString("updatedAt",revision)
    val a=state.optJSONArray("branches")?:org.json.JSONArray()
    currentBranches=(0 until a.length()).map{a.optString(it)}.filter{it.isNotBlank()}
    message=success
    onBranchesChanged()
   }catch(e:ApiHttpException){message=if(e.statusCode==409)"Branch data changed on another device. Refresh and review before trying again." else e.message?:"The server rejected the branch change."}
   catch(e:Exception){message=e.message?:"Could not save branch changes. Refresh to check the server state."}
   finally{busy=false}
  }
 }
 LaunchedEffect(Unit){load()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Administrator dashboard",onBack)
  Text("BRANCH MANAGEMENT",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Administrator only · Existing branch history is protected.",color=TextSecondary,fontSize=12.sp)
  OutlinedTextField(value=name,onValueChange={name=it},label={Text("New branch name")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth().padding(top=12.dp))
  Button(onClick={
   val clean=name.trim().replace(Regex("\\s+")," ")
   if(clean.isBlank()||clean.length>60)message="Enter a branch name of 1–60 characters."
   else if(currentBranches.any{it.equals(clean,true)})message="That branch already exists."
   else{
    val next=JSONObject(state.toString())
    val list=next.optJSONArray("branches")?:org.json.JSONArray()
    list.put(clean);next.put("branches",list)
    val company=next.optJSONObject("company")?:JSONObject()
    val receipts=next.optJSONObject("receiptSettings")?:JSONObject()
    receipts.put(clean,JSONObject().put("name",company.optString("name")).put("address","").put("phone",company.optString("phone")).put("tin",company.optString("tin")).put("paperWidth","80").put("footer","Thank you for choosing Wimbrooke Investments. We appreciate your business!"))
    next.put("receiptSettings",receipts).put("activeBranch",clean)
    name=""
    save(next,"Branch "+clean+" added.")
   }
  },enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth()){Text(if(busy)"SAVING…" else "ADD BRANCH")}
  OutlinedButton(onClick={load()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("REFRESH BRANCH REGISTER")}
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  Text("EXISTING BRANCHES · "+currentBranches.size,color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=10.dp))
  currentBranches.forEach{b->
   val used=hasLinkedRecords(b)
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){
    Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
     Column(Modifier.weight(1f)){Text(b,color=TextPrimary,fontWeight=FontWeight.SemiBold);Text(if(used)"Has linked records — protected" else "No linked sales, orders, vouchers or assets",color=TextSecondary,fontSize=10.sp)}
     OutlinedButton(onClick={deleteTarget=b},enabled=!busy&&!used&&currentBranches.size>1&&hasValidatedNetwork(context)){Text("DELETE")}
    }
   }
  }
 }
 if(deleteTarget.isNotBlank()){
  AlertDialog(onDismissRequest={if(!busy)deleteTarget=""},title={Text("Delete unused branch?")},text={Text("Delete "+deleteTarget+"? This removes only the unused branch setup. At least one branch must remain.")},confirmButton={TextButton(enabled=!busy,onClick={
   val target=deleteTarget
   val used=hasLinkedRecords(target)
   if(used||currentBranches.size<=1){message="This branch is protected or is the last remaining branch.";deleteTarget=""}
   else{
    val next=JSONObject(state.toString());val old=next.optJSONArray("branches")?:org.json.JSONArray();val filtered=org.json.JSONArray()
    for(i in 0 until old.length())if(old.optString(i)!=target)filtered.put(old.optString(i))
    next.put("branches",filtered)
    next.optJSONObject("receiptSettings")?.remove(target)
    if(next.optString("activeBranch")==target)next.put("activeBranch",filtered.optString(0))
    deleteTarget=""
    save(next,"Unused branch "+target+" deleted.")
   }
  }){Text("DELETE BRANCH")}},dismissButton={TextButton(onClick={deleteTarget=""},enabled=!busy){Text("CANCEL")}})
 }
}

@Composable
private fun NativeFixedAssetsScreen(token:String,onBack:()->Unit) {
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var state by remember{mutableStateOf(JSONObject())}
 var revision by remember{mutableStateOf("")}
 var assets by remember{mutableStateOf(listOf<JSONObject>())}
 var name by remember{mutableStateOf("")}
 var cost by remember{mutableStateOf("")}
 var method by remember{mutableStateOf("STRAIGHT_LINE")}
 var editingAssetId by remember{mutableStateOf<String?>(null)}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var deleteTarget by remember{mutableStateOf("")}
 val cacheKey="fixed-assets-register"
 fun apply(root:JSONObject,saveCache:Boolean=true){
  state=root.optJSONObject("state")?:JSONObject()
  revision=root.optString("updatedAt")
  val a=state.optJSONArray("assets")?:org.json.JSONArray()
  assets=(0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{v->JSONObject(v.toString())}}
  if(saveCache)offlineCachePrefs(context).edit().putString(cacheKey,root.toString()).putLong(cacheKey+":savedAt",System.currentTimeMillis()).apply()
 }
 fun restoreCache():Boolean=try{
  val raw=offlineCachePrefs(context).getString(cacheKey,null)?:return false
  apply(JSONObject(raw),false);true
 }catch(_:Exception){false}
 fun refresh(){
  if(!hasValidatedNetwork(context)){if(restoreCache())message="OFFLINE MODE · Showing the last saved fixed-asset register. Changes require the live server." else message="OFFLINE: no saved fixed-asset register is available yet.";return}
  scope.launch{busy=true;try{
   val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).get().build()
   val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}};apply(root);message="Loaded "+assets.size+" fixed assets from the company register."
  }catch(e:Exception){message=e.message?:"Could not load the fixed asset register."}finally{busy=false}}
 }
 fun save(next:JSONObject,success:String){
  if(!hasValidatedNetwork(context)){message="Reconnect before changing the fixed asset register.";return}
  scope.launch{busy=true;try{
   val payload=JSONObject().put("state",next).put("expectedUpdatedAt",revision).put("baselineState",state)
   val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(payload.toString().toRequestBody(jsonType)).build()
   val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}};apply(root);message=success
  }catch(e:ApiHttpException){message=if(e.statusCode==409)"Company records changed on another device. Refresh before editing assets." else e.message?:"The server rejected the asset change."}
  catch(e:Exception){message=e.message?:"Could not save the asset. Refresh to check its status."}finally{busy=false}}
 }
 LaunchedEffect(Unit){refresh()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Administrator dashboard",onBack)
  Text("FIXED ASSETS & DEPRECIATION",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Company asset register · Straight-line and reducing-balance depreciation",color=TextSecondary,fontSize=12.sp)
  Text(if(editingAssetId==null)"ADD FIXED ASSET" else "EDIT FIXED ASSET",color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=14.dp))
  OutlinedTextField(value=name,onValueChange={name=it},label={Text("Asset name")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
  OutlinedTextField(value=cost,onValueChange={cost=it},label={Text("Cost (USD)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),enabled=!busy,modifier=Modifier.fillMaxWidth().padding(top=8.dp))
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.padding(top=8.dp)){
   listOf("STRAIGHT_LINE","REDUCING_BALANCE").forEach{v->FilterChip(selected=method==v,onClick={method=v},enabled=!busy,label={Text(if(v=="STRAIGHT_LINE")"Straight Line" else "Reducing Balance")})}
  }
  Button(onClick={
   val amount=cost.toDoubleOrNull()
   if(name.isBlank()||amount==null||!amount.isFinite()||amount<=0)message="Enter an asset name and a valid positive cost."
   else{
     val next=JSONObject(state.toString());val current=next.optJSONArray("assets")?:org.json.JSONArray();val updated=org.json.JSONArray()
     var found=false
     for(i in 0 until current.length()){
      val existing=current.optJSONObject(i)?:continue
      if(editingAssetId!=null&&existing.optString("id")==editingAssetId){updated.put(JSONObject(existing.toString()).put("name",name.trim()).put("cost",amount).put("method",method));found=true}
      else updated.put(existing)
     }
     if(editingAssetId==null)updated.put(JSONObject().put("id","AST-"+System.currentTimeMillis()).put("name",name.trim()).put("category","Fixed Asset").put("cost",amount).put("residual",kotlin.math.round(amount*0.1*100)/100.0).put("rate",20).put("method",method).put("acquiredYear",java.time.LocalDate.now().year))
     else if(!found){message="This asset is no longer in the register. Refresh before editing.";return@Button}
     next.put("assets",updated);name="";cost="";editingAssetId=null;method="STRAIGHT_LINE"
     save(next,if(found)"Fixed asset updated." else "Fixed asset added to the company register.")
    }
   },enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth().padding(top=10.dp)){Text(if(editingAssetId==null)"SAVE ASSET" else "SAVE CHANGES")}
   if(editingAssetId!=null)TextButton(onClick={editingAssetId=null;name="";cost="";method="STRAIGHT_LINE"},enabled=!busy){Text("CANCEL EDIT")}
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
   Text("REGISTER · "+assets.size,color=TextPrimary,fontWeight=FontWeight.Bold)
   TextButton(onClick={refresh()},enabled=!busy){Text("REFRESH")}
  }
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  assets.forEach{a->
   val assetCost=a.optDouble("cost");val residual=a.optDouble("residual");val rate=a.optDouble("rate",20.0)/100.0
   val years=(java.time.LocalDate.now().year-a.optInt("acquiredYear",java.time.LocalDate.now().year)).coerceAtLeast(0)
   val depreciation=if(a.optString("method")=="STRAIGHT_LINE")minOf(assetCost-residual,(assetCost-residual)*rate*years) else minOf(assetCost-residual,assetCost*(1.0-Math.pow(1.0-rate,years.toDouble())))
   val nbv=maxOf(residual,assetCost-depreciation)
   Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)){
    Column(Modifier.padding(12.dp)){
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(a.optString("name"),color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));Text("NBV $"+String.format(java.util.Locale.US,"%.2f",nbv),color=Accent,fontWeight=FontWeight.Bold)}
     Text(a.optString("method")+" · "+a.optDouble("rate",20.0)+"% · Cost $"+String.format(java.util.Locale.US,"%.2f",assetCost),color=TextSecondary,fontSize=11.sp)
     Text("Accumulated depreciation: $"+String.format(java.util.Locale.US,"%.2f",depreciation)+" · Residual: $"+String.format(java.util.Locale.US,"%.2f",residual),color=TextSecondary,fontSize=11.sp)
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
       TextButton(onClick={editingAssetId=a.optString("id");name=a.optString("name");cost=a.optDouble("cost").toString();method=a.optString("method","STRAIGHT_LINE");message="Editing "+a.optString("name")},enabled=!busy&&hasValidatedNetwork(context)){Text("EDIT ASSET")}
       TextButton(onClick={deleteTarget=a.optString("id")},enabled=!busy&&hasValidatedNetwork(context)){Text("DELETE ASSET",color=Color(0xFFB42318))}
      }
    }
   }
  }
  if(assets.isNotEmpty())OutlinedButton(onClick={deleteTarget="__ALL__"},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth()){Text("CLEAR ASSET REGISTER")}
 }
 if(deleteTarget.isNotBlank()){
  val all=deleteTarget=="__ALL__"
  AlertDialog(onDismissRequest={if(!busy)deleteTarget=""},title={Text(if(all)"Clear fixed asset register?" else "Delete fixed asset?")},text={Text(if(all)"Permanently clear all "+assets.size+" fixed asset records?" else "Permanently delete this fixed asset record?")},confirmButton={TextButton(enabled=!busy&&hasValidatedNetwork(context),onClick={
   val next=JSONObject(state.toString())
   if(all)next.put("assets",org.json.JSONArray()) else{
    val old=next.optJSONArray("assets")?:org.json.JSONArray();val filtered=org.json.JSONArray()
    for(i in 0 until old.length()){val row=old.optJSONObject(i);if(row?.optString("id")!=deleteTarget)row?.let{filtered.put(it)}}
    next.put("assets",filtered)
   }
   deleteTarget="";save(next,if(all)"Fixed asset register cleared." else "Fixed asset deleted.")
  }){Text(if(all)"CLEAR ALL" else "DELETE")}},dismissButton={TextButton(onClick={deleteTarget=""},enabled=!busy){Text("CANCEL")}})
 }
}

@Composable
private fun NativeExchangeRateScreen(snapshot:PosSnapshot,token:String,onBack:()->Unit,onRefresh:()->Unit) {
 val context=androidx.compose.ui.platform.LocalContext.current
 var value by remember(snapshot.exchangeRate){mutableStateOf(if(snapshot.exchangeRate>0.0) snapshot.exchangeRate.toString() else "")}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf(if(!hasValidatedNetwork(context)) "OFFLINE: rate changes require a live server connection." else "")}
 val scope=rememberCoroutineScope()
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp)) {
  NativeBackButton("Administrator dashboard",onBack)
  Text("CURRENCY & EXCHANGE RATE",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Active branch: "+snapshot.branch,color=TextSecondary,fontSize=13.sp)
  if(!hasValidatedNetwork(context)) {
   val savedAt=readPosSnapshotSavedAt(context,snapshot.branch)
   Text(if(savedAt>0L) "OFFLINE · SAVED RATE FROM "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(savedAt))+" · NOT LIVE" else "OFFLINE · RATE NOT VERIFIED",color=Color(0xFF80520E),fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=6.dp))
  }
  Spacer(Modifier.height(18.dp))
  Text("Current ZiG per USD rate",color=TextSecondary,fontSize=13.sp)
  Text(if(snapshot.exchangeRate>0.0) snapshot.exchangeRate.toString() else "Not available",color=TextPrimary,fontSize=25.sp,fontWeight=FontWeight.Bold)
  Spacer(Modifier.height(16.dp))
  OutlinedTextField(value=value,onValueChange={value=it;message=""},label={Text("New rate (ZiG for 1 USD)")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
  Text("Allowed range: 0.01 to 100,000,000. Changes are saved by the production server and apply to POS currency calculations.",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(top=8.dp))
  Button(onClick={
   val rate=value.trim().toDoubleOrNull()
   if(rate==null || !rate.isFinite() || rate !in 0.01..100000000.0){message="Enter a valid rate between 0.01 and 100,000,000."}
   else if(!hasValidatedNetwork(context)){message="You are offline. Reconnect before saving the exchange rate."}
   else scope.launch {
    busy=true;message=""
    try { updateProductionExchangeRate(token,rate);message="The production server accepted the exchange rate.";onRefresh() }
    catch(e:ApiHttpException){message=if(e.statusCode==409) "The rate changed elsewhere. Refresh the POS state and review the current rate before trying again." else e.message ?: "The server rejected the rate."}
    catch(e:Exception){message=e.message ?: "Could not save the exchange rate. Check the current server rate before retrying."}
    finally{busy=false}
   }
  },enabled=!busy,modifier=Modifier.fillMaxWidth().padding(top=18.dp)){Text(if(busy)"SAVING…" else "SAVE EXCHANGE RATE")}
  if(message.isNotBlank()) Text(message,color=TextSecondary,fontSize=13.sp,modifier=Modifier.padding(top=12.dp))
 }
}


@Composable
private fun NativeReceiptSettingsScreen(user:StaffUser,snapshot:PosSnapshot,token:String,onBack:()->Unit) {
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var autoPrint by remember(user.id){mutableStateOf(readAutoPrintEnabled(context,user.id))}
 var paperWidth by remember(snapshot.branch,snapshot.receiptSettings.paperWidth){mutableStateOf(if(snapshot.receiptSettings.paperWidth in listOf("58","80","110","A4"))snapshot.receiptSettings.paperWidth else "80")}
 var businessName by remember(snapshot.branch,snapshot.receiptSettings.name){mutableStateOf(snapshot.receiptSettings.name)}
 var businessAddress by remember(snapshot.branch,snapshot.receiptSettings.address){mutableStateOf(snapshot.receiptSettings.address)}
 var businessPhone by remember(snapshot.branch,snapshot.receiptSettings.phone){mutableStateOf(snapshot.receiptSettings.phone)}
 var businessCell by remember(snapshot.branch,snapshot.receiptSettings.cell){mutableStateOf(snapshot.receiptSettings.cell)}
 var businessTin by remember(snapshot.branch,snapshot.receiptSettings.tin){mutableStateOf(snapshot.receiptSettings.tin)}
 var receiptFooter by remember(snapshot.branch,snapshot.receiptSettings.footer){mutableStateOf(snapshot.receiptSettings.footer)}
 var busy by remember{mutableStateOf(false)}
 var calibration by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  NativeBackButton("Workspace",onBack)
  Text("RECEIPT & PRINTER SETTINGS",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("These settings apply to receipts for "+snapshot.branch+".",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  Row(Modifier.fillMaxWidth().padding(top=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
   Column(Modifier.weight(1f)) {
    Text("AUTO-PRINT RECEIPTS",color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=12.sp)
    Text("Automatically send each new receipt to the connected Bluetooth/USB printer.",color=TextSecondary,fontSize=11.sp)
   }
   Switch(checked=autoPrint,onCheckedChange={enabled->autoPrint=enabled;saveAutoPrintEnabled(context,user.id,enabled)})
  }
  if(user.role=="admin") {
   Text("RECEIPT BUSINESS INFORMATION",color=TextPrimary,fontSize=13.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=18.dp,bottom=8.dp))
   Text("This information is printed at the top or bottom of receipts for "+snapshot.branch+".",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(bottom=8.dp))
   OutlinedTextField(value=businessName,onValueChange={businessName=it},label={Text("Business / receipt name")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
   OutlinedTextField(value=businessAddress,onValueChange={businessAddress=it},label={Text("Business address")},modifier=Modifier.fillMaxWidth(),enabled=!busy)
   OutlinedTextField(value=businessPhone,onValueChange={businessPhone=it},label={Text("Telephone")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
   OutlinedTextField(value=businessCell,onValueChange={businessCell=it},label={Text("Mobile number")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
   OutlinedTextField(value=businessTin,onValueChange={businessTin=it},label={Text("TIN / tax number")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
   OutlinedTextField(value=receiptFooter,onValueChange={receiptFooter=it},label={Text("Receipt footer / thank-you message")},modifier=Modifier.fillMaxWidth(),enabled=!busy)
   Button(onClick={
    if(!hasValidatedNetwork(context))message="Connect to the internet before saving official receipt information."
    else scope.launch {
     busy=true
     try {
      val get=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(snapshot.branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
      val root=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
      val live=root.optJSONObject("state")?:throw IOException("The branch state is unavailable.")
      val baseline=JSONObject(live.toString())
      val settings=live.optJSONObject("receiptSettings")?:JSONObject()
      val branchSettings=settings.optJSONObject(snapshot.branch)?:JSONObject()
      branchSettings.put("name",businessName.trim()).put("address",businessAddress.trim()).put("phone",businessPhone.trim()).put("cell",businessCell.trim()).put("tin",businessTin.trim()).put("footer",receiptFooter.trim())
      settings.put(snapshot.branch,branchSettings);live.put("receiptSettings",settings)
      val body=JSONObject().put("state",live).put("expectedUpdatedAt",root.optString("updatedAt")).put("baselineState",baseline)
      val put=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(body.toString().toRequestBody(jsonType)).build()
      withContext(Dispatchers.IO){request(put){JSONObject(it)}}
      val updated=snapshot.copy(receiptSettings=snapshot.receiptSettings.copy(name=businessName.trim(),address=businessAddress.trim(),phone=businessPhone.trim(),cell=businessCell.trim(),tin=businessTin.trim(),footer=receiptFooter.trim()))
      cachePosSnapshot(context,updated)
      message="Receipt business information saved for "+snapshot.branch+"."
     } catch(e:Exception){message=e.message?:"Could not save receipt information."}
     finally{busy=false}
    }
   },enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth().padding(top=10.dp)){Text(if(busy)"SAVING…" else "SAVE RECEIPT INFORMATION")}
   Text("RECEIPT PAPER WIDTH · "+(if(paperWidth=="A4")"A4" else paperWidth+"mm"),color=TextPrimary,fontSize=12.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=16.dp))
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
    listOf("58","80","110","A4").forEach { width ->
     FilterChip(selected=paperWidth==width,onClick={
      if(!hasValidatedNetwork(context))message="Reconnect before changing official receipt paper settings."
      else scope.launch {
       busy=true
       try {
        val get=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(snapshot.branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
        val root=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
        val live=root.optJSONObject("state")?:throw IOException("The branch state is unavailable.")
        val baseline=JSONObject(live.toString())
        val settings=live.optJSONObject("receiptSettings")?:JSONObject()
        val branchSettings=settings.optJSONObject(snapshot.branch)?:JSONObject()
        branchSettings.put("paperWidth",width);settings.put(snapshot.branch,branchSettings);live.put("receiptSettings",settings)
        val body=JSONObject().put("state",live).put("expectedUpdatedAt",root.optString("updatedAt")).put("baselineState",baseline)
        val put=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(body.toString().toRequestBody(jsonType)).build()
        withContext(Dispatchers.IO){request(put){JSONObject(it)}}
        // Keep the local/offline printer configuration in sync with the server setting.
        cachePosSnapshot(context,snapshot.copy(receiptSettings=snapshot.receiptSettings.copy(paperWidth=width)))
        paperWidth=width;message="Receipt paper width saved for "+snapshot.branch+"."
       } catch(e:Exception) { message=e.message?:"Could not save receipt paper width." }
       finally { busy=false }
      }
     },enabled=!busy&&hasValidatedNetwork(context),label={Text(if(width=="A4")"A4" else width+"mm",fontSize=10.sp)})
    }
   }
   OutlinedButton(onClick={calibration=true},enabled=!busy&&NativePrinterSession.connectedName()!=null,modifier=Modifier.fillMaxWidth().padding(top=12.dp)){Text("PRINT CALIBRATION RECEIPT")}
   Text("Prints a sample receipt using the selected paper width. It does not create a sale or change any balance.",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=6.dp))
  }
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=10.dp))
 }
 if(calibration) AlertDialog(onDismissRequest={calibration=false},title={Text("Printer calibration test")},text={Text("Print one sample receipt using "+(if(paperWidth=="A4")"A4" else paperWidth+"mm")+" paper? No sale or financial record will be created.")},confirmButton={TextButton(onClick={
  calibration=false
  val test=NativeReceipt("TEST-PRINT-001",java.time.Instant.now().toString(),"Printer Calibration Test",snapshot.branch,"USD",10.0,"TEST PRINT",user.fullName,listOf(NativeReceiptLine("WP Thermal Alignment Check","1","each",10.0,10.0)),listOf(NativeReceiptPayment("CASH",10.0)),subtotal=10.0)
  scope.launch{busy=true;try{printCashierReceiptToConnectedPrinter(context,test);message="Calibration receipt data sent to the connected printer."}catch(e:Exception){message=e.message?:"Could not print the calibration receipt."}finally{busy=false}}
 }){Text("PRINT TEST")}},dismissButton={TextButton(onClick={calibration=false}){Text("CANCEL")}})
}


@Composable
private fun NativeBackButton(label:String,onClick:()->Unit) {
 FilledTonalButton(
  onClick=onClick,
  modifier=Modifier.heightIn(min=40.dp),
  contentPadding=PaddingValues(horizontal=14.dp,vertical=8.dp),
  colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0xFFE5EEFF),contentColor=Accent),
  shape=RoundedCornerShape(12.dp)
 ) {
  Text("←  "+label,fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
 }
}

private fun workspaceGlyph(module:String):String = when(module) {
 "POS & Catalogue","POS & Sales" -> "▦"
 "Catalogue Management" -> "▤"
 "Ledgers & Accounts","Accountant Dashboard" -> "▥"
 "Fixed Assets & Depreciation" -> "◫"
 "Branch Management","Branch Transfers" -> "⌖"
 "Currency & Exchange Rate" -> "$"
 "Quotations & Invoices","Document Settings" -> "▧"
 "Accounting & Finance","Reports","Reports & Analytics" -> "∑"
 "Payment Verification" -> "✓"
 "Cashier Sales Report" -> "▤"
 "Orders & Vouchers" -> "▣"
 "Payroll" -> "▤"
 "Staff & Activity" -> "♙"
 "Stock Requests","Low Stock" -> "▦"
 "Saved Offline Sales" -> "↻"
 "Customer Database" -> "♧"
 "Supplier Database","Supplier Payment Request" -> "◇"
 "Bluetooth Devices" -> "ᛒ"
 "Receipt & Printer Settings" -> "▤"
 "Notifications" -> "♢"
 else -> "•"
}

@Composable
private fun NativeWorkspaceScreen(user:StaffUser,activeModule:String?,onOpen:(String)->Unit,onBack:()->Unit,onSignOut:()->Unit) {
 val role=when(user.role){"admin"->"Administrator";"manager"->"Manager";"accountant"->"Accountant";"worker"->"Cashier";else->"Staff"}
 val modules=when(user.role) {
  "admin"->listOf("POS & Catalogue","Catalogue Management","Ledgers & Accounts","Fixed Assets & Depreciation","Branch Management","Currency & Exchange Rate","Quotations & Invoices","Accounting & Finance","Payment Verification","Cashier Sales Report","Document Settings","Orders & Vouchers","Payroll","Staff & Activity","Stock Requests","Branch Transfers","Reports & Analytics","Customer Database","Supplier Database","Bluetooth Devices","Receipt & Printer Settings","Notifications")
  "manager"->listOf("POS & Sales","Quotations & Invoices","Payment Verification","Orders & Vouchers","Branch Transfers","Stock Requests","Reports","Notifications")
  "accountant"->listOf("Accountant Dashboard","Branch Transfers","Reports & Analytics","Notifications")
  "worker"->listOf("POS & Catalogue","Quotations & Invoices","My Sales & History","Saved Offline Sales","Stock Requests","Supplier Payment Request","Low Stock","Bluetooth Devices","Receipt & Printer Settings","Branch Transfers","Notifications")
  else->emptyList()
 }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding()) {
  if(activeModule==null) {
  Surface(color=LightCard,shape=RoundedCornerShape(18.dp),border=BorderStroke(1.dp,Color(0xFFE2E8F0)),modifier=Modifier.fillMaxWidth().padding(horizontal=PageGutter, vertical=16.dp)) {
   Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=13.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
     Column(Modifier.weight(1f)) {
      Text("Wimbrooke Investments",color=TextPrimary,fontSize=18.sp,fontWeight=FontWeight.ExtraBold,maxLines=1,overflow=TextOverflow.Ellipsis)
      Text(role,color=TextSecondary,fontSize=12.sp,fontWeight=FontWeight.SemiBold)
     }
     Row(horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically) {
      FilledTonalButton(onClick={onOpen("Notifications")},contentPadding=PaddingValues(horizontal=11.dp,vertical=7.dp),colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0xFFEEF4FD),contentColor=Accent),shape=RoundedCornerShape(12.dp)) {
       Text("♢  Alerts",fontSize=11.sp,fontWeight=FontWeight.Bold)
      }
      OutlinedButton(onClick=onSignOut,contentPadding=PaddingValues(horizontal=11.dp,vertical=7.dp),shape=RoundedCornerShape(12.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=TextPrimary)) {
       Text("Sign out",fontSize=11.sp,fontWeight=FontWeight.SemiBold)
      }
     }
    }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
     Box(Modifier.size(36.dp).background(Color(0xFFEEF4FD),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) {
      Text("♙",color=Accent,fontSize=18.sp,fontWeight=FontWeight.Bold)
     }
     Column(Modifier.weight(1f)) {
      Text(user.fullName.ifBlank{user.username},color=TextPrimary,fontSize=13.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
      if(user.branch.isNotBlank()) Text(if(user.role=="admin") "Active branch · "+user.branch else "Assigned branch · "+user.branch,color=TextSecondary,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
     }
     if(user.role=="admin" && user.branch.isNotBlank()) {
      Surface(color=Color(0xFFECFDF5),shape=RoundedCornerShape(50),border=BorderStroke(1.dp,Color(0xFFD1FAE5))) {
       Text("Selected",color=Color(0xFF116341),fontSize=10.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(horizontal=9.dp,vertical=5.dp))
      }
     }
    }
   }
  }
  }
  Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=PageGutter, vertical=16.dp)) {
  Spacer(Modifier.height(2.dp))
  if(activeModule==null) {
   Text(when(user.role){"admin"->"ADMINISTRATOR DASHBOARD";"manager"->"MANAGER DASHBOARD";"accountant"->"ACCOUNTANT WORKSPACE";else->"WORKSPACE"},color=Accent,fontSize=10.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=1.1.sp)
   Text(when(user.role){"admin"->"Company operations";"manager"->"Branch operations";"accountant"->"Financial overview";else->"Your workspace"},color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.ExtraBold,modifier=Modifier.padding(top=3.dp))
   Text(when(user.role){"admin"->"Manage company operations and administration."; "manager"->"Manage activity for your assigned branch."; "accountant"->"Access your authorised accounting tools.";else->"Choose a section to continue."},color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(top=3.dp,bottom=13.dp))
   if(user.role=="admin" && user.branch.isNotBlank()) {
    Surface(color=LightCard,shape=RoundedCornerShape(15.dp),border=BorderStroke(1.dp,Color(0xFFE2E8F0)),modifier=Modifier.fillMaxWidth().padding(bottom=10.dp)) {
     Row(Modifier.fillMaxWidth().padding(13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
      Box(Modifier.size(38.dp).background(Color(0xFFECFDF5),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) { Text("⌖",color=Color(0xFF157A50),fontSize=19.sp,fontWeight=FontWeight.Bold) }
      Column(Modifier.weight(1f)) {
       Text("ACTIVE BRANCH",color=TextSecondary,fontSize=9.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=1.sp)
       Text(user.branch,color=TextPrimary,fontSize=14.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
      }
      Text("From sign-in",color=TextSecondary,fontSize=10.sp,fontWeight=FontWeight.Medium)
     }
    }
   }
   val cardRows=modules.chunked(2)
   cardRows.forEach { rowModules ->
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
     rowModules.forEach { module ->
      Surface(onClick={onOpen(module)},modifier=Modifier.weight(1f).padding(bottom=10.dp),color=LightCard,shape=RoundedCornerShape(17.dp),border=BorderStroke(1.dp,Color(0xFFE2E8F0)),shadowElevation=1.dp) {
       Column(Modifier.fillMaxWidth().heightIn(min=122.dp).padding(13.dp),verticalArrangement=Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.SpaceBetween) {
         Box(Modifier.size(38.dp).background(Color(0xFFEEF4FD),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
          Text(workspaceGlyph(module),color=Accent,fontWeight=FontWeight.Bold,fontSize=19.sp)
         }
        }
        Column(Modifier.padding(top=13.dp)) {
         Text(module,color=TextPrimary,fontWeight=FontWeight.Bold,fontSize=12.sp,lineHeight=16.sp,minLines=2,maxLines=2,overflow=TextOverflow.Ellipsis)
         Text(when(module) {
          "POS & Catalogue","POS & Sales"->"Sales and checkout"
          "Catalogue Management"->"Products, stock and pricing"
          "Ledgers & Accounts"->"Journals and balances"
          "Fixed Assets & Depreciation"->"Asset register and depreciation"
          "Branch Management"->"Branch administration"
          "Currency & Exchange Rate"->"USD and ZiG rates"
          "Quotations & Invoices"->"Quotes and customer billing"
          "Accounting & Finance","Accountant Dashboard"->"Financial records and reports"
          "Payment Verification"->"Review payment submissions"
          "Cashier Sales Report"->"Individual cashier sales and PDF exports"
          "Document Settings","Receipt & Printer Settings"->"Receipts and document setup"
          "Orders & Vouchers"->"Purchases and vouchers"
          "Payroll"->"Staff payroll records"
          "Staff & Activity"->"Users and activity history"
          "Stock Requests"->"Branch stock requests"
          "Branch Transfers"->"Transfer requests and history"
          "Reports & Analytics","Reports"->"Business performance reports"
          "Customer Database"->"Customer records"
          "Supplier Database"->"Supplier records"
          "Bluetooth Devices"->"Printer connections"
          "Notifications"->"System alerts and updates"
          "My Sales & History"->"Your sales and receipts"
          "Saved Offline Sales"->"Offline sales waiting for confirmation"
          "Supplier Payment Request"->"Supplier payment submissions"
          "Low Stock"->"Stock alerts"
          else->"Open section"
         },color=TextSecondary,fontSize=10.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(top=3.dp))
        }
       }
      }
     }
     if(rowModules.size==1) Spacer(Modifier.weight(1f))
    }
   }
  } else {
   NativeBackButton("Workspace",onBack)
   Text(activeModule.uppercase(),color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
   Spacer(Modifier.height(12.dp))
   Surface(color=LightCard,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
     Text("Section not yet mapped",color=TextPrimary,fontWeight=FontWeight.SemiBold)
     Spacer(Modifier.height(6.dp))
     Text("This menu item does not have a verified native screen yet. Return to the workspace; no production records were changed.",color=TextSecondary,fontSize=13.sp)
    }
   }
  }
  }
 }
}

@Composable
private fun StatusScreen(message:String) {
 Box(Modifier.fillMaxSize().background(LightPage)) {
  Image(
   painterResource(zw.co.wimbrooke.nativeapp.R.drawable.wimbrooke_logo),
   contentDescription="Wimbrooke Investments logo",
   modifier=Modifier.size(width=190.dp,height=127.dp).align(Alignment.Center),
   contentScale=ContentScale.Fit
  )
  Row(
   modifier=Modifier.align(Alignment.BottomCenter).padding(bottom=36.dp),
   verticalAlignment=Alignment.CenterVertically,
   horizontalArrangement=Arrangement.Center
  ) {
   CircularProgressIndicator(color=Accent,modifier=Modifier.size(18.dp),strokeWidth=2.dp)
   Spacer(Modifier.width(10.dp))
   Text(message,color=TextSecondary)
  }
 }
}

private fun payrollCacheKey(branch:String)="payroll-state:"+branch.trim().lowercase()
private fun payrollPendingKey(branch:String)="payroll-pending:"+branch.trim().lowercase()
private fun savePayrollCache(context:android.content.Context,branch:String,employees:List<JSONObject>){
 val a=org.json.JSONArray();employees.forEach{a.put(JSONObject(it.toString()))}
 offlineCachePrefs(context).edit().putString(payrollCacheKey(branch),a.toString()).apply()
}
private fun readPayrollCache(context:android.content.Context,branch:String):List<JSONObject> = try{
 val a=org.json.JSONArray(offlineCachePrefs(context).getString(payrollCacheKey(branch),"[]")?:"[]")
 (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{e->JSONObject(e.toString())}}
}catch(_:Exception){emptyList()}
private fun readPayrollPending(context:android.content.Context,branch:String):org.json.JSONArray = try{
 org.json.JSONArray(offlineCachePrefs(context).getString(payrollPendingKey(branch),"[]")?:"[]")
}catch(_:Exception){org.json.JSONArray()}
private fun savePayrollPending(context:android.content.Context,branch:String,pending:org.json.JSONArray){
 offlineCachePrefs(context).edit().putString(payrollPendingKey(branch),pending.toString()).apply()
}
private val payrollEditableFields=listOf("empNo","position","phone","email","basicSalary","ot15Hours","ot20Hours","bonus","cashIn","paye","nssa","medicalAid","funeralPolicy","leaveAccrued","leaveTaken","payPeriod","period")
private fun payrollDraftKey(draft:JSONObject)=draft.optString("ownerId")+":"+draft.optString("employeeId")+":"+draft.optLong("createdAt",0L)
private fun mergePayrollPendingAfterSync(context:android.content.Context,branch:String,original:org.json.JSONArray,retained:org.json.JSONArray){
 val originalByKey=mutableMapOf<String,String>()
 for(i in 0 until original.length())original.optJSONObject(i)?.let{originalByKey[payrollDraftKey(it)]=it.toString()}
 val merged=linkedMapOf<String,JSONObject>()
 for(i in 0 until retained.length())retained.optJSONObject(i)?.let{merged[payrollDraftKey(it)]=JSONObject(it.toString())}
 val latest=readPayrollPending(context,branch)
 for(i in 0 until latest.length()){
  val current=latest.optJSONObject(i)?:continue
  val key=payrollDraftKey(current)
  if(!originalByKey.containsKey(key) || originalByKey[key]!=current.toString())merged[key]=JSONObject(current.toString())
 }
 val result=org.json.JSONArray()
 merged.values.forEach{result.put(it)}
 savePayrollPending(context,branch,result)
}


private fun enqueuePayrollDraftSync(context:android.content.Context,branch:String,userId:String){
 val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
 val work=OneTimeWorkRequestBuilder<OfflinePayrollDraftSyncWorker>().setInputData(androidx.work.workDataOf("branch" to branch,"userId" to userId)).setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
 WorkManager.getInstance(context).enqueueUniqueWork("wimbrooke-payroll-drafts-"+userId+"-"+branch.trim().lowercase(),ExistingWorkPolicy.REPLACE,work)
}
class OfflinePayrollDraftSyncWorker(appContext:android.content.Context,params:WorkerParameters):CoroutineWorker(appContext,params){
 override suspend fun doWork():Result{
  val key=try{MasterKey.Builder(applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()}catch(_:Exception){return Result.retry()}
  val token=try{EncryptedSharedPreferences.create(applicationContext,"wimbrooke_session",key,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM).getString("token",null)}catch(_:Exception){null}?:return Result.retry()
  val expectedUserId=inputData.getString("userId")?.takeIf{it.isNotBlank()}?:return Result.failure()
  val branch=inputData.getString("branch")?.takeIf{it.isNotBlank()}?:return Result.failure()
  val authenticated=try{getCurrentUser(token)}catch(e:Exception){return if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429)) Result.failure() else Result.retry()}
  if(authenticated.role!="admin" || authenticated.id!=expectedUserId)return Result.retry()
  val staff=readCachedStaffUser(applicationContext)?:return Result.retry()
  if(staff.role!="admin" || staff.id!=expectedUserId)return Result.retry()
  val queue=readPayrollPending(applicationContext,branch)
  if(queue.length()==0)return Result.success()
  val retained=org.json.JSONArray()
  for(i in 0 until queue.length()){
   val draft=queue.optJSONObject(i)?:continue
   if(draft.optString("ownerId")!=expectedUserId){if(!draft.has("ownerId"))draft.put("status","REVIEW").put("lastError","Saved before account-bound sync was introduced. Kept for administrator review; not submitted automatically.");retained.put(draft);continue}
   if(draft.optString("status")=="CONFLICT"){retained.put(draft);continue}
   try{
    val id=draft.optString("employeeId")
    val baseline=draft.optJSONObject("baseline")?:throw IOException("Missing payroll baseline")
    val proposed=draft.optJSONObject("proposed")?:throw IOException("Missing proposed payroll data")
    val get=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
    val latest=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
    val state=latest.optJSONObject("state")?:throw IOException("Branch state unavailable")
    if(!state.optString("activeBranch",branch).equals(branch,true))throw IOException("Branch mismatch")
    val employees=state.optJSONArray("employees")?:org.json.JSONArray()
    val index=(0 until employees.length()).firstOrNull{employees.optJSONObject(it)?.optString("id")==id}?:throw IOException("Employee no longer exists on server")
    val current=employees.getJSONObject(index)
    val changed=payrollEditableFields.any{field->current.optString(field,"")!=baseline.optString(field,"")}
    if(changed){draft.put("status","CONFLICT").put("conflictReason","Server payroll changed after this offline edit was created.");retained.put(draft);continue}
    payrollEditableFields.forEach{field->if(proposed.has(field))current.put(field,proposed.get(field))else current.remove(field)}
    val body=JSONObject().put("state",state).put("expectedUpdatedAt",latest.optString("updatedAt")).toString().toRequestBody(jsonType)
    val put=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(body).build()
    withContext(Dispatchers.IO){request(put){JSONObject(it)}}
   }catch(e:ApiHttpException){
    if(e.statusCode==409){draft.put("status","CONFLICT").put("conflictReason","Server revision changed. Refresh and review this payroll edit.");retained.put(draft)}
    else if(e.statusCode in 400..499 && e.statusCode !in listOf(408,429)){draft.put("status","REVIEW").put("lastError",e.message?: "Server rejected the edit.");retained.put(draft)}
    else {retained.put(draft);for(j in i+1 until queue.length())queue.optJSONObject(j)?.let{retained.put(it)};mergePayrollPendingAfterSync(applicationContext,branch,queue,retained);return Result.retry()}
   }catch(e:Exception){retained.put(draft);for(j in i+1 until queue.length())queue.optJSONObject(j)?.let{retained.put(it)};savePayrollPending(applicationContext,branch,retained);return Result.retry()}
  }
  mergePayrollPendingAfterSync(applicationContext,branch,queue,retained)
  return Result.success()
 }
}

@Composable
private fun PayrollEditField(label:String,value:String,onChange:(String)->Unit){
 OutlinedTextField(value=value,onValueChange=onChange,label={Text(label)},singleLine=true,modifier=Modifier.fillMaxWidth())
}

private fun writeNativePayrollPayslip(output:java.io.OutputStream,employee:JSONObject,branch:String,period:String) {
 val basic=employee.optDouble("basicSalary")
 val ot15=employee.optDouble("ot15Hours")*6.5
 val ot20=employee.optDouble("ot20Hours")*9.0
 val bonus=employee.optDouble("bonus")
 val allowance=employee.optDouble("cashIn")
 val paye=employee.optDouble("paye")
 val nssa=employee.optDouble("nssa")
 val medical=employee.optDouble("medicalAid")
 val funeral=employee.optDouble("funeralPolicy")
 val gross=basic+ot15+ot20+bonus+allowance
 val deductions=paye+nssa+medical+funeral
 val net=gross-deductions
 val doc=PdfDocument()
 val page=doc.startPage(PdfDocument.PageInfo.Builder(595,842,1).create())
 val canvas=page.canvas
 val title=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.rgb(20,35,60);textSize=24f;typeface=android.graphics.Typeface.DEFAULT_BOLD}
 val heading=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.rgb(20,35,60);textSize=13f;typeface=android.graphics.Typeface.DEFAULT_BOLD}
 val body=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.DKGRAY;textSize=12f}
 val line=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.LTGRAY;strokeWidth=1f}
 val money=java.util.Locale.US
 fun amount(v:Double)=String.format(money,"%.2f",v)
 canvas.drawText("WIMBROOKE",40f,55f,title)
 canvas.drawText("EMPLOYEE PAYSLIP",40f,88f,heading)
 canvas.drawText("Branch: "+branch,40f,122f,body)
 canvas.drawText("Pay period: "+period,40f,143f,body)
 canvas.drawText("Employee: "+employee.optString("fullName",employee.optString("name","Employee")),40f,177f,body)
 canvas.drawText("Employee no.: "+employee.optString("empNo","—"),40f,198f,body)
 canvas.drawText("Position: "+employee.optString("position","—"),40f,219f,body)
 canvas.drawLine(40f,240f,555f,240f,line)
 canvas.drawText("EARNINGS",40f,270f,heading)
 var y=296f
 fun row(label:String,value:Double){canvas.drawText(label,48f,y,body);canvas.drawText(amount(value),455f,y,body);y+=25f}
 row("Basic salary",basic)
 row("Overtime 1.5x (existing system rate)",ot15)
 row("Overtime 2x (existing system rate)",ot20)
 row("Bonus",bonus)
 row("Allowance / cash-in",allowance)
 canvas.drawLine(40f,y,555f,y,line);y+=28f
 canvas.drawText("Gross earnings",48f,y,heading);canvas.drawText(amount(gross),455f,y,heading);y+=38f
 canvas.drawText("DEDUCTIONS",40f,y,heading);y+=26f
 row("PAYE",paye);row("NSSA",nssa);row("Medical aid",medical);row("Funeral policy",funeral)
 canvas.drawLine(40f,y,555f,y,line);y+=30f
 canvas.drawText("TOTAL DEDUCTIONS",48f,y,heading);canvas.drawText(amount(deductions),455f,y,heading);y+=42f
 canvas.drawText("NET PAY",48f,y,title);canvas.drawText(amount(net),430f,y,title);y+=55f
 canvas.drawLine(40f,y,555f,y,line);y+=28f
 canvas.drawText("Leave accrued: "+amount(employee.optDouble("leaveAccrued"))+" days",40f,y,body);y+=21f
 canvas.drawText("Leave taken: "+amount(employee.optDouble("leaveTaken"))+" days",40f,y,body);y+=21f
 canvas.drawText("Leave remaining: "+amount(employee.optDouble("leaveAccrued")-employee.optDouble("leaveTaken"))+" days",40f,y,body);y+=35f
 canvas.drawText("Generated from the payroll record. This document is not proof of payment.",40f,y,body)
 doc.finishPage(page)
 try{doc.writeTo(output)}finally{doc.close()}
}

@Composable
private fun NativePayrollScreen(token:String,userId:String,branches:List<String>,onBack:()->Unit) {
 val context=androidx.compose.ui.platform.LocalContext.current
 var branch by remember{mutableStateOf(branches.firstOrNull().orEmpty())}
 var employees by remember{mutableStateOf(readPayrollCache(context,branch))}
 var pendingCount by remember{mutableIntStateOf(readPayrollPending(context,branch).length())}
 var selectedId by remember{mutableStateOf<String?>(null)}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 var period by remember{mutableStateOf(java.time.LocalDate.now().toString().take(7))}
 var basic by remember{mutableStateOf("")};var ot15 by remember{mutableStateOf("")};var ot20 by remember{mutableStateOf("")}
 var bonus by remember{mutableStateOf("")};var allowance by remember{mutableStateOf("")}
 var paye by remember{mutableStateOf("")};var nssa by remember{mutableStateOf("")};var medical by remember{mutableStateOf("")};var funeral by remember{mutableStateOf("")}
 var leaveAccrued by remember{mutableStateOf("")};var leaveTaken by remember{mutableStateOf("")}
 var empNo by remember{mutableStateOf("")};var position by remember{mutableStateOf("")};var phone by remember{mutableStateOf("")};var email by remember{mutableStateOf("")}
 val scope=rememberCoroutineScope()
 var payslipEmployee by remember{mutableStateOf<JSONObject?>(null)}
 val payslipLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->
  val employee=payslipEmployee
  payslipEmployee=null
  if(uri!=null && employee!=null){
   try{
    context.contentResolver.openOutputStream(uri)?.use{writeNativePayrollPayslip(it,employee,branch,period)}
     ?:throw IOException("Could not open the selected file location.")
    message="Payslip PDF saved."
   }catch(e:Exception){message=e.message?:"Could not save payslip PDF."}
  }
 }
 fun loadEditor(e:JSONObject){
  selectedId=e.optString("id");basic=e.optString("basicSalary","0");ot15=e.optString("ot15Hours","0");ot20=e.optString("ot20Hours","0")
  bonus=e.optString("bonus","0");allowance=e.optString("cashIn","0");paye=e.optString("paye","0");nssa=e.optString("nssa","0")
  medical=e.optString("medicalAid","0");funeral=e.optString("funeralPolicy","0");leaveAccrued=e.optString("leaveAccrued","0");leaveTaken=e.optString("leaveTaken","0")
  empNo=e.optString("empNo");position=e.optString("position");phone=e.optString("phone");email=e.optString("email")
  period=e.optString("payPeriod").ifBlank{period}
 }
 fun refresh(){
  if(!hasValidatedNetwork(context)){employees=readPayrollCache(context,branch);pendingCount=readPayrollPending(context,branch).length();message="OFFLINE MODE · Showing last saved payroll records. Pending changes remain on this device.";return}
  if(branch.isBlank())return
  scope.launch{busy=true;message=""
   try{
    val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
    val data=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    val state=data.optJSONObject("state")?:throw IOException("Branch payroll data is unavailable.")
    if(!state.optString("activeBranch",branch).equals(branch,true))throw IOException("Branch mismatch. Refresh and select again.")
    val a=state.optJSONArray("employees")?:org.json.JSONArray()
    employees=(0 until a.length()).mapNotNull{a.optJSONObject(it)}
    savePayrollCache(context,branch,employees)
    pendingCount=readPayrollPending(context,branch).length()
    message="Loaded "+employees.size+" employees · "+branch
   }catch(e:Exception){message=e.message?:"Could not load payroll."}
   finally{busy=false}
  }
 }

 fun syncPending(){
  if(!hasValidatedNetwork(context)){message="Connect to the internet before syncing payroll drafts.";return}
  scope.launch{busy=true;message="Checking pending payroll edits against the latest server records…"
   try{
    var queue=readPayrollPending(context,branch)
    var synced=0
    var conflicts=0
    var retained=org.json.JSONArray()
    for(i in 0 until queue.length()){
     val draft=queue.optJSONObject(i)?:continue
     if(draft.optString("ownerId")!=userId){if(!draft.has("ownerId"))draft.put("status","REVIEW").put("lastError","Saved before account-bound sync was introduced. Kept for administrator review; not submitted automatically.");retained.put(draft);continue}
     val id=draft.optString("employeeId")
     val baseline=draft.optJSONObject("baseline")?:JSONObject()
     val proposed=draft.optJSONObject("proposed")?:JSONObject()
     try{
      val get=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
      val latest=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
      val state=latest.optJSONObject("state")?:throw IOException("Branch state unavailable")
      if(!state.optString("activeBranch",branch).equals(branch,true))throw IOException("Branch mismatch")
      val arr=state.optJSONArray("employees")?:org.json.JSONArray()
      val idx=(0 until arr.length()).firstOrNull{arr.optJSONObject(it)?.optString("id")==id}?:throw IOException("Employee missing on server")
      val current=arr.getJSONObject(idx)
      val changed=payrollEditableFields.any{key->current.optString(key,"")!=baseline.optString(key,"")}
      if(changed){draft.put("status","CONFLICT");draft.put("conflictReason","Server employee fields changed since this offline draft was created.");retained.put(draft);conflicts++;continue}
      payrollEditableFields.forEach{key->if(proposed.has(key))current.put(key,proposed.get(key)) else current.remove(key)}
      val body=JSONObject().put("state",state).put("expectedUpdatedAt",latest.optString("updatedAt")).toString().toRequestBody(jsonType)
      val put=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(body).build()
      withContext(Dispatchers.IO){request(put){JSONObject(it)}}
      synced++
     }catch(e:Exception){draft.put("status","PENDING_SYNC");draft.put("lastError",e.message?: "Sync failed");retained.put(draft)}
    }
    mergePayrollPendingAfterSync(context,branch,queue,retained);pendingCount=readPayrollPending(context,branch).length()
    refresh()
    message="Synced "+synced+" payroll edit(s). Conflicts or failed edits retained: "+(retained.length())+". Review them before retrying."
   }finally{busy=false}
  }
 }

 fun save(){
  val id=selectedId?:return
  
  if(!hasValidatedNetwork(context)){
   val original=employees.firstOrNull{it.optString("id")==id}
   if(original==null){message="No saved employee baseline exists. Connect and refresh first.";return}
   val values=listOf(basic,ot15,ot20,bonus,allowance,paye,nssa,medical,funeral,leaveAccrued,leaveTaken)
   val nums=values.map{it.toDoubleOrNull()}
   if(nums.any{it==null||!it.isFinite()||it<0.0}||nums[0]!!<=0.0||empNo.isBlank()||!period.matches(Regex("\\d{4}-\\d{2}"))){message="Check employee number, YYYY-MM pay period and all non-negative amounts.";return}
   if(nums[10]!!>nums[9]!!){message="Leave taken cannot exceed leave accrued.";return}
   val proposed=JSONObject(original.toString()).put("empNo",empNo.trim()).put("position",position.trim()).put("phone",phone.trim()).put("email",email.trim())
    .put("basicSalary",nums[0]!!).put("ot15Hours",nums[1]!!).put("ot20Hours",nums[2]!!).put("bonus",nums[3]!!).put("cashIn",nums[4]!!)
    .put("paye",nums[5]!!).put("nssa",nums[6]!!).put("medicalAid",nums[7]!!).put("funeralPolicy",nums[8]!!)
    .put("leaveAccrued",nums[9]!!).put("leaveTaken",nums[10]!!).put("payPeriod",period)
   val month=java.time.YearMonth.parse(period)
   proposed.put("period",month.month.getDisplayName(java.time.format.TextStyle.FULL,java.util.Locale.ENGLISH)+" "+month.year)
   val queue=readPayrollPending(context,branch)
   val existing=(0 until queue.length()).firstOrNull{queue.optJSONObject(it)?.let{draft->draft.optString("employeeId")==id && draft.optString("ownerId")==userId}==true}
   val draft=JSONObject().put("employeeId",id).put("ownerId",userId).put("baseline",original).put("proposed",proposed).put("status","PENDING_SYNC").put("createdAt",System.currentTimeMillis())
   if(existing!=null)queue.put(existing,draft) else queue.put(draft)
   savePayrollPending(context,branch,queue);pendingCount=queue.length();enqueuePayrollDraftSync(context,branch,userId);selectedId=null
   message="Saved securely on this device · PENDING SYNC. Not yet saved to the server."
   return
  }

  val values=listOf(basic,ot15,ot20,bonus,allowance,paye,nssa,medical,funeral,leaveAccrued,leaveTaken)
  val nums=values.map{it.toDoubleOrNull()}
  if(nums.any{it==null||!it.isFinite()||it<0.0}||nums[0]!!<=0.0||empNo.isBlank()||period.length!=7){message="Check employee number, pay period and all non-negative amounts.";return}
  if(nums[10]!!>nums[9]!!){message="Leave taken cannot exceed leave accrued.";return}
  scope.launch{busy=true;message=""
   try{
    val get=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state?branch="+java.net.URLEncoder.encode(branch,"UTF-8")).header("Authorization","Bearer "+token).get().build()
    val latest=withContext(Dispatchers.IO){request(get){JSONObject(it)}}
    val state=latest.optJSONObject("state")?:throw IOException("Latest branch state is unavailable.")
    if(!state.optString("activeBranch",branch).equals(branch,true))throw IOException("Branch changed. Refresh before saving.")
    val arr=state.optJSONArray("employees")?:org.json.JSONArray()
    val idx=(0 until arr.length()).firstOrNull{arr.optJSONObject(it)?.optString("id")==id}?:throw IOException("Employee no longer exists. Refresh the list.")
    val emp=arr.getJSONObject(idx)
    emp.put("empNo",empNo.trim()).put("position",position.trim()).put("phone",phone.trim()).put("email",email.trim())
     .put("basicSalary",nums[0]!!).put("ot15Hours",nums[1]!!).put("ot20Hours",nums[2]!!).put("bonus",nums[3]!!).put("cashIn",nums[4]!!)
     .put("paye",nums[5]!!).put("nssa",nums[6]!!).put("medicalAid",nums[7]!!).put("funeralPolicy",nums[8]!!)
     .put("leaveAccrued",nums[9]!!).put("leaveTaken",nums[10]!!).put("payPeriod",period)
    val month=java.time.YearMonth.parse(period)
    emp.put("period",month.month.getDisplayName(java.time.format.TextStyle.FULL,java.util.Locale.ENGLISH)+" "+month.year)
    val body=JSONObject().put("state",state).put("expectedUpdatedAt",latest.optString("updatedAt")).toString().toRequestBody(jsonType)
    val put=Request.Builder().url(BuildConfig.API_BASE_URL+"api/pos/state").header("Authorization","Bearer "+token).put(body).build()
    withContext(Dispatchers.IO){request(put){JSONObject(it)}}
    selectedId=null;message="Payroll saved on the server. Audit history recorded."
    refresh()
   }catch(e:Exception){message=e.message?:"Payroll save failed. Refresh before trying again."}
   finally{busy=false}
  }
 }
 LaunchedEffect(branch){selectedId=null;refresh()}
 val visible=employees.filter{e->
  val stored=e.optString("payPeriod")
  if(stored.matches(Regex("\\d{4}-\\d{2}"))) stored==period
  else try { java.time.YearMonth.parse(period).let{ym->e.optString("period").equals(ym.month.getDisplayName(java.time.format.TextStyle.FULL,java.util.Locale.ENGLISH)+" "+ym.year,true)} } catch(_:Exception){false}
 }
 val totalNet=visible.sumOf{e->e.optDouble("basicSalary")+e.optDouble("ot15Hours")*6.5+e.optDouble("ot20Hours")*9+e.optDouble("bonus")+e.optDouble("cashIn")-e.optDouble("paye")-e.optDouble("nssa")-e.optDouble("medicalAid")-e.optDouble("funeralPolicy")}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
  NativeBackButton("Administrator dashboard",onBack)
  Text("PAYROLL",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Administrator-only · Edit and save official branch payroll",color=TextSecondary,fontSize=12.sp)
  Text("BRANCH",color=TextSecondary,fontSize=11.sp,modifier=Modifier.padding(top=12.dp))
  Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){branches.forEach{name->OutlinedButton(onClick={branch=name},enabled=!busy){Text(name)}}}
  OutlinedTextField(value=period,onValueChange={period=it},label={Text("Pay period (YYYY-MM)")},singleLine=true,modifier=Modifier.fillMaxWidth())
  OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(busy)"PLEASE WAIT…" else "REFRESH PAYROLL")}
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  Text(if(hasValidatedNetwork(context))"ONLINE MODE" else "OFFLINE MODE · LOCAL SAVED DATA",color=if(hasValidatedNetwork(context))Color(0xFF8BE0B2) else Color(0xFFFFC978),fontWeight=FontWeight.Bold)
  Text("Pending sync: "+pendingCount+" · Changes are not official until server confirmation.",color=Color(0xFF80520E),fontSize=12.sp)
  if(pendingCount>0) OutlinedButton(onClick={syncPending()},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth()){Text("CHECK & SYNC PENDING PAYROLL")}
  Text("MONTHLY OVERVIEW",color=TextPrimary,fontWeight=FontWeight.Bold)
  Text("Employees: "+visible.size+" · Calculated net payroll: "+String.format(java.util.Locale.US,"%.2f",totalNet),color=TextSecondary,fontSize=12.sp)

  val pendingRows=readPayrollPending(context,branch)
  if(pendingRows.length()>0){
   Text("OFFLINE EDITS · REVIEW",color=Color(0xFF80520E),fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=16.dp))
   Text("These records are still on this device. A conflict means the server record changed after the offline edit was made. Nothing here is treated as official payroll.",color=TextSecondary,fontSize=11.sp)
   for(pendingIndex in 0 until pendingRows.length()){
    val draft=pendingRows.optJSONObject(pendingIndex)?:continue
    val proposed=draft.optJSONObject("proposed")?:JSONObject()
    val baseline=draft.optJSONObject("baseline")?:JSONObject()
    val displayName=proposed.optString("fullName",proposed.optString("name",draft.optString("employeeId")))
    val stateLabel=draft.optString("status","PENDING_SYNC")
    Column(Modifier.fillMaxWidth().padding(vertical=7.dp)){
     Text(displayName+" · "+stateLabel.replace("_"," "),color=if(stateLabel=="CONFLICT"||stateLabel=="REVIEW")Color(0xFFFFC978) else Color.White,fontWeight=FontWeight.SemiBold)
     Text("Employee no. "+proposed.optString("empNo")+" · Period "+proposed.optString("payPeriod"),color=TextSecondary,fontSize=11.sp)
     Text("Basic: "+proposed.optString("basicSalary")+" · PAYE: "+proposed.optString("paye")+" · NSSA: "+proposed.optString("nssa"),color=TextSecondary,fontSize=11.sp)
     if(stateLabel=="CONFLICT"||stateLabel=="REVIEW")Text(draft.optString("conflictReason",draft.optString("lastError","Needs administrator review.")),color=Color(0xFF80520E),fontSize=11.sp)
     Text("Saved locally; not server-confirmed.",color=TextSecondary,fontSize=10.sp)
    }
    Divider(color=Color(0xFFD7E0EC))
   }
  }
  Text("EMPLOYEES",color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=14.dp))
  visible.forEach{e->
   val net=e.optDouble("basicSalary")+e.optDouble("ot15Hours")*6.5+e.optDouble("ot20Hours")*9+e.optDouble("bonus")+e.optDouble("cashIn")-e.optDouble("paye")-e.optDouble("nssa")-e.optDouble("medicalAid")-e.optDouble("funeralPolicy")
   Column(Modifier.fillMaxWidth().padding(vertical=8.dp)){
    Text(e.optString("fullName",e.optString("name","Employee")),color=TextPrimary,fontWeight=FontWeight.SemiBold)
    Text(e.optString("empNo")+" · "+e.optString("position")+" · "+e.optString("period"),color=TextSecondary,fontSize=11.sp)
    Text("Net "+String.format(java.util.Locale.US,"%.2f",net)+" · Leave remaining "+(e.optDouble("leaveAccrued")-e.optDouble("leaveTaken"))+" days",color=TextSecondary,fontSize=12.sp)
    OutlinedButton(onClick={loadEditor(e)},enabled=!busy){Text(if(selectedId==e.optString("id"))"EDITING" else "EDIT PAYROLL")}
    OutlinedButton(onClick={payslipEmployee=JSONObject(e.toString());payslipLauncher.launch("Payslip_"+e.optString("empNo","employee")+"_"+period+".pdf")},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("SAVE PAYSLIP PDF")}
   }
   Divider(color=Color(0xFFD7E0EC))
  }
  val editing=employees.firstOrNull{it.optString("id")==selectedId}
  if(editing!=null){
   Text("EDIT EMPLOYEE & PAYROLL",color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=16.dp))
   PayrollEditField("Employee number",empNo){empNo=it};PayrollEditField("Position",position){position=it};PayrollEditField("Phone",phone){phone=it};PayrollEditField("Email",email){email=it}
   PayrollEditField("Basic salary",basic){basic=it};PayrollEditField("Overtime 1.5x hours",ot15){ot15=it};PayrollEditField("Overtime 2x hours",ot20){ot20=it}
   PayrollEditField("Bonus",bonus){bonus=it};PayrollEditField("Allowance / cash-in",allowance){allowance=it}
   PayrollEditField("PAYE",paye){paye=it};PayrollEditField("NSSA",nssa){nssa=it};PayrollEditField("Medical aid",medical){medical=it};PayrollEditField("Funeral policy",funeral){funeral=it}
   PayrollEditField("Leave accrued (days)",leaveAccrued){leaveAccrued=it};PayrollEditField("Leave taken (days)",leaveTaken){leaveTaken=it}
   Button(onClick={save()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(hasValidatedNetwork(context))"SAVE PAYROLL CHANGES" else "SAVE OFFLINE DRAFT")}
   TextButton(onClick={selectedId=null}){Text("CANCEL")}
  }
  Text("Saving requires internet. The server checks the latest branch revision to prevent overwriting another device's changes. Calculated pay is not payment confirmation.",color=Color(0xFF80520E),fontSize=11.sp,modifier=Modifier.padding(top=14.dp))
 }
}




@Composable
private fun NativePaymentVerificationScreen(user:StaffUser,token:String,onBack:()->Unit) {
 val scope=rememberCoroutineScope()
 val context=LocalContext.current
 var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
 var references by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
 var loading by remember { mutableStateOf(false) }
 var busyKey by remember { mutableStateOf("") }
 var message by remember { mutableStateOf("") }
 var queued by remember(user.id){mutableStateOf(readPaymentVerificationQueue(context,user.id))}
 var confirming by remember { mutableStateOf<Pair<String,Int>?>(null) }
 fun key(id:String,index:Int)=id+":"+index
 fun refresh() {
  queued=readPaymentVerificationQueue(context,user.id)
  if(!hasValidatedNetwork(context)){
   val cacheKey="pending-payment-verification-index:"+user.id+":"+if(user.role=="manager")user.branch else "ALL"
   try{val raw=offlineCachePrefs(context).getString(cacheKey,null);if(raw!=null){val a=org.json.JSONArray(raw);rows=(0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{v->JSONObject(v.toString())}};message="OFFLINE: showing the last saved pending payment list. Queued references are not yet verified."}else message="OFFLINE: no saved pending payment list is available. Connect once to load payment proofs."}catch(_:Exception){message="OFFLINE: saved pending payments could not be opened."}
   loading=false;return
  }
  loading=true;message=""
  val branch=if(user.role=="manager") user.branch else "ALL"
  val url=BuildConfig.API_BASE_URL+"api/admin/pending-payment-verifications?branch="+java.net.URLEncoder.encode(branch,"UTF-8")
  val req=Request.Builder().url(url).header("Authorization","Bearer "+token).get().build()
  scope.launch {
   try {
    val data=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    val a=data.optJSONArray("sales")?:org.json.JSONArray()
    rows=(0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{obj->JSONObject(obj.toString())}}
    val cacheKey="pending-payment-verification-index:"+user.id+":"+if(user.role=="manager")user.branch else "ALL"
    offlineCachePrefs(context).edit().putString(cacheKey,a.toString()).apply()
    queued=readPaymentVerificationQueue(context,user.id)
    if(queued.isNotEmpty())schedulePaymentVerificationSync(context,user)
    message=if(rows.isEmpty()) "There are no payments awaiting verification." else "Loaded "+rows.size+" receipt(s) awaiting verification."
   } catch(e:Exception) { message=e.message ?: "Could not load pending payment verifications." }
   finally { loading=false }
  }
 }
 fun verify(id:String,index:Int) {
  val ref=references[key(id,index)].orEmpty().ifBlank{queued.firstOrNull{it.optString("saleId")==id&&it.optInt("paymentIndex",-1)==index}?.optString("reference").orEmpty()}.trim()
  if(ref.length<3){message="Enter a transaction reference of at least 3 characters.";return}
  if(!hasValidatedNetwork(context)){
   enqueuePaymentVerification(context,user,id,index,ref);queued=readPaymentVerificationQueue(context,user.id);references=references+(key(id,index) to ref);schedulePaymentVerificationSync(context,user);confirming=null
   message="SAVED OFFLINE: this payment reference is queued. It is NOT verified and no balance has changed. Wimbrooke will submit it securely when internet returns."
   return
  }
  busyKey=key(id,index);message=""
  val body=JSONObject().put("paymentIndex",index).put("reference",ref).toString().toRequestBody(jsonType)
  val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/pending-payment-verifications/"+java.net.URLEncoder.encode(id,"UTF-8")+"/verify").header("Authorization","Bearer "+token).post(body).build()
  scope.launch {
   try {
    withContext(Dispatchers.IO){request(req){JSONObject(it)}}
    val remaining=readPaymentVerificationQueue(context,user.id).filterNot{it.optString("saleId")==id&&it.optInt("paymentIndex",-1)==index}
    writePaymentVerificationQueue(context,user.id,remaining);queued=remaining
    message="Payment verified successfully. The server updated the branch balance and accounting record."
    confirming=null
    refresh()
   } catch(e:Exception) { message=e.message ?: "Payment verification failed." }
   finally { busyKey="" }
  }
 }
 LaunchedEffect(user.id,user.branch){
  refresh()
  if(readPaymentVerificationQueue(context,user.id).isNotEmpty())schedulePaymentVerificationSync(context,user)
 }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
  NativeBackButton("Back",onBack)
  Text("PAYMENT VERIFICATION",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.Bold)
  Text(if(user.role=="manager") "Assigned branch: "+user.branch else "All branches · Administrator review",color=TextSecondary,fontSize=12.sp)
  Text("Check the payment proof and enter its transaction reference before confirming. Only the selected payment leg is verified.",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(top=8.dp,bottom=12.dp))
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Text(rows.size.toString()+" pending receipt(s)",color=TextPrimary,fontWeight=FontWeight.SemiBold)
   TextButton(onClick={refresh()},enabled=!loading){Text(if(loading)"LOADING…" else "REFRESH")}
  }
  if(message.isNotBlank()) Text(message,color=if(message.contains("successfully"))Color(0xFF8ED6A5) else Color(0xFFFFC66D),fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  rows.forEach { sale ->
   val id=sale.optString("id")
   Surface(color=LightCard,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(vertical=6.dp)) {
    Column(Modifier.padding(14.dp)) {
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
      Text(id,color=TextPrimary,fontWeight=FontWeight.Bold)
      Text("PENDING",color=Color(0xFF80520E),fontSize=10.sp,fontWeight=FontWeight.Bold)
     }
     Text(sale.optString("branch")+" · "+sale.optString("customer","Walk-in Customer"),color=TextSecondary,fontSize=12.sp)
     Text("Cashier: "+sale.optString("cashierName")+" · "+sale.optString("date"),color=TextSecondary,fontSize=11.sp)
     val payments=sale.optJSONArray("payments")?:org.json.JSONArray()
     (0 until payments.length()).forEach { n ->
      val leg=payments.optJSONObject(n)?:return@forEach
      val index=leg.optInt("paymentIndex",n)
      val mode=leg.optString("mode")
      val amount=leg.optDouble("amount",0.0)
      Column(Modifier.fillMaxWidth().padding(top=10.dp)) {
       Text(mode+" · "+sale.optString("currency")+" "+String.format(java.util.Locale.US,"%.2f",amount),color=TextPrimary,fontWeight=FontWeight.SemiBold,fontSize=13.sp)
       val queuedItem=queued.firstOrNull{it.optString("saleId")==id&&it.optInt("paymentIndex",-1)==index}
       if(queuedItem!=null)Text("QUEUED OFFLINE · NOT VERIFIED",color=Color(0xFF80520E),fontSize=10.sp,fontWeight=FontWeight.Bold)
       OutlinedTextField(value=references[key(id,index)].orEmpty().ifBlank{queuedItem?.optString("reference").orEmpty()},onValueChange={v->references=references+(key(id,index) to v)},label={Text("Transaction reference")},singleLine=true,modifier=Modifier.fillMaxWidth())
       Button(onClick={confirming=id to index},enabled=busyKey.isBlank()&&(references[key(id,index)].orEmpty().ifBlank{queuedItem?.optString("reference").orEmpty()}).trim().length>=3,modifier=Modifier.fillMaxWidth().padding(top=6.dp)) {
        Text(if(busyKey==key(id,index))"VERIFYING…" else if(queuedItem!=null)"UPDATE / SUBMIT QUEUED REFERENCE" else "VERIFY THIS PAYMENT")
       }
      }
     }
    }
   }
  }
  if(rows.isEmpty()&&!loading) Text("No pending electronic payments.",color=TextSecondary,modifier=Modifier.padding(12.dp))
 }
 val pending=confirming
 if(pending!=null) {
  val sale=rows.firstOrNull{it.optString("id")==pending.first}
  val legs=sale?.optJSONArray("payments")
  val legIndex=if(legs==null) -1 else (0 until legs.length()).firstOrNull{legs.optJSONObject(it)?.optInt("paymentIndex",it)==pending.second}?:-1
  val leg=if(legIndex>=0) legs?.optJSONObject(legIndex) else null
  AlertDialog(onDismissRequest={if(busyKey.isBlank())confirming=null},title={Text(if(hasValidatedNetwork(context))"Confirm payment verification?" else "Queue payment verification offline?")},text={Text(if(hasValidatedNetwork(context))"Verify only "+(leg?.optString("mode")?:"selected payment")+" for receipt "+pending.first+"? The production server will update the matching virtual balance and accounting entry." else "Save the transaction reference securely on this device and submit it when internet returns? This does not verify the payment now and will not change any balance until the server confirms it.")},confirmButton={TextButton(onClick={verify(pending.first,pending.second)},enabled=busyKey.isBlank()){Text(if(hasValidatedNetwork(context))"CONFIRM VERIFICATION" else "SAVE OFFLINE")}},dismissButton={TextButton(onClick={confirming=null},enabled=busyKey.isBlank()){Text("CANCEL")}})
 }
}




@Composable
private fun NativeDocumentSettingsScreen(token:String,branches:List<String>,onBack:()->Unit) {
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var branch by remember{mutableStateOf(branches.firstOrNull().orEmpty())}
 var settings by remember{mutableStateOf<Map<String,String>>(emptyMap())}
 var bank by remember{mutableStateOf<Map<String,String>>(emptyMap())}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("")}
 val fields=listOf("phone" to "Branch telephone","tin" to "TIN","address" to "Branch address","accountName" to "Bank account name","bankName" to "Bank name","usdBankName" to "USD bank name","zigBankName" to "ZiG bank name","usdAccount" to "USD account number","zwgAccount" to "ZiG account number","branchCode" to "Branch code")
 fun load(){
  if(branch.isBlank()){message="No active branch is available.";return}
  val cacheKey="admin-document-settings:"+branch.trim().lowercase()
  if(!hasValidatedNetwork(context)){
   try{
    val saved=offlineCachePrefs(context).getString(cacheKey,null)?:throw IOException("No saved document settings are available for this branch.")
    val cached=JSONObject(saved)
    val cachedSettings=cached.optJSONObject("settings")?:JSONObject()
    val cachedBank=cached.optJSONObject("banking")?:JSONObject()
    settings=fields.take(3).associate{it.first to cachedSettings.optString(it.first)}
    bank=fields.drop(3).associate{it.first to cachedBank.optString(it.first)}
    message="OFFLINE MODE · Showing the last saved official document and banking details for "+branch+". Changes require the live server."
   }catch(e:Exception){message=e.message?:"No saved document settings are available offline."}
   return
  }
  busy=true
  val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/document-settings").header("Authorization","Bearer "+token).get().build()
  scope.launch{try{
   val root=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
   val a=root.optJSONArray("settings")?:org.json.JSONArray()
   val row=(0 until a.length()).mapNotNull{a.optJSONObject(it)}.firstOrNull{it.optString("branch")==branch}?:JSONObject()
   val b=root.optJSONArray("banking")?:org.json.JSONArray()
   val br=(0 until b.length()).mapNotNull{b.optJSONObject(it)}.firstOrNull{it.optString("branch")==branch}?:JSONObject()
   settings=fields.take(3).associate{it.first to row.optString(it.first)}
   bank=mapOf("accountName" to br.optString("account_name"),"bankName" to br.optString("bank_name"),"usdBankName" to br.optString("usd_bank_name"),"zigBankName" to br.optString("zig_bank_name"),"usdAccount" to br.optString("usd_account"),"zwgAccount" to br.optString("zwg_account"),"branchCode" to br.optString("branch_code"))
   val cachedSettings=JSONObject();settings.forEach{(k,v)->cachedSettings.put(k,v)}
   val cachedBank=JSONObject();bank.forEach{(k,v)->cachedBank.put(k,v)}
   offlineCachePrefs(context).edit().putString(cacheKey,JSONObject().put("settings",cachedSettings).put("banking",cachedBank).put("savedAt",System.currentTimeMillis()).toString()).apply()
   message="Loaded official document and banking details for "+branch+"."
  }catch(e:Exception){message=e.message?:"Could not load document settings."}finally{busy=false}}
 }
 fun save(){
  if(!hasValidatedNetwork(context)){message="Reconnect before changing official document or banking details.";return}
  if(branch.isBlank()){message="Choose a branch.";return}
  val payload=JSONObject().put("branch",branch)
  fields.forEach{(key,_)->payload.put(key,(settings[key]?:bank[key]).orEmpty().trim())}
  busy=true;message=""
  val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/admin/document-settings").header("Authorization","Bearer "+token).put(payload.toString().toRequestBody(jsonType)).build()
  scope.launch{try{
   withContext(Dispatchers.IO){request(req){JSONObject(it)}}
   message="Branch document and banking settings saved on the Wimbrooke server."
   load()
  }catch(e:Exception){message=e.message?:"Could not save document settings."}finally{busy=false}}
 }
 LaunchedEffect(branch){load()}
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Administrator dashboard",onBack)
  Text("BRANCH DOCUMENT SETTINGS",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Administrator only · These details appear on official business documents.",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  Text("SELECT BRANCH",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold)
  branches.forEach{b->FilterChip(selected=branch==b,onClick={branch=b},label={Text(b)},modifier=Modifier.padding(end=5.dp))}
  fields.forEach{(key,label)->
   val value=if(key in fields.take(3).map{it.first}) settings[key].orEmpty() else bank[key].orEmpty()
   OutlinedTextField(value=value,onValueChange={v->if(key in fields.take(3).map{it.first})settings=settings+(key to v) else bank=bank+(key to v)},label={Text(label)},enabled=!busy&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth().padding(top=8.dp),minLines=if(key=="address")2 else 1)
  }
  if(message.isNotBlank())Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
  Button(onClick={save()},enabled=!busy&&branch.isNotBlank()&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth()){Text(if(busy)"PLEASE WAIT…" else "SAVE BRANCH SETTINGS")}
  OutlinedButton(onClick={load()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("RELOAD FROM SERVER")}
 }
}




@Composable
private fun NativeSupplierPaymentRequestScreen(user:StaffUser,token:String,onBack:()->Unit) {
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var payee by remember{mutableStateOf("")}
 var reference by remember{mutableStateOf("")}
 var note by remember{mutableStateOf("")}
 var amount by remember{mutableStateOf("")}
 var currency by remember{mutableStateOf("USD")}
 var mode by remember{mutableStateOf("CASH")}
 var busy by remember{mutableStateOf(false)}
 var message by remember{mutableStateOf("Requests go to management for authorisation. They do not make a payment or reduce a balance.") }
 val draftKey="supplier-payment-request-drafts:"+user.id+":"+user.branch.trim().lowercase()
 fun readDrafts():List<JSONObject> = try {
  val a=org.json.JSONArray(offlineCachePrefs(context).getString(draftKey,"[]")?:"[]")
  (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{v->JSONObject(v.toString())}}
 }catch(_:Exception){emptyList()}
 fun saveDrafts(rows:List<JSONObject>){
  val a=org.json.JSONArray();rows.forEach{a.put(JSONObject(it.toString()))}
  offlineCachePrefs(context).edit().putString(draftKey,a.toString()).apply()
 }
 var drafts by remember(user.id,user.branch){mutableStateOf(readDrafts())}
 fun clearForm(){payee="";reference="";note="";amount=""}
 fun sendRequest(payload:JSONObject,localId:String?){
  if(!hasValidatedNetwork(context)){message="OFFLINE: save this request on the device first. It has not been sent.";return}
  busy=true;message="Submitting request securely…"
  scope.launch{try{
   val apiPayload=JSONObject().put("payee",payload.optString("payee")).put("reference",payload.optString("reference")).put("note",payload.optString("note")).put("amount",payload.optDouble("amount")).put("currency",payload.optString("currency")).put("mode",payload.optString("mode"))
   val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/worker/payment-requests").header("Authorization","Bearer "+token).post(apiPayload.toString().toRequestBody(jsonType)).build()
   val result=withContext(Dispatchers.IO){request(req){JSONObject(it)}}
   val voucher=result.optJSONObject("voucher")
   if(localId!=null){drafts=drafts.filterNot{it.optString("localId")==localId};saveDrafts(drafts)}
   message="Request "+voucher?.optString("id").orEmpty()+" submitted to management for authorisation. No payment has been made."
   if(localId==null)clearForm()
  }catch(e:Exception){
   if(localId==null){
    val uncertain=JSONObject(payload.toString()).put("localId",java.util.UUID.randomUUID().toString()).put("branch",user.branch).put("createdAt",java.time.OffsetDateTime.now().toString()).put("status","CHECK_REQUIRED")
    drafts=drafts+uncertain;saveDrafts(drafts);clearForm()
   }else{
    drafts=drafts.map{if(it.optString("localId")==localId)JSONObject(it.toString()).put("status","CHECK_REQUIRED") else it};saveDrafts(drafts)
   }
   message=(e.message?:"The submission outcome is uncertain.")+" The draft was retained. Check the official payment-authorisation queue before trying again; do not submit it twice."
  }finally{busy=false}}
 }
 fun submit(){
  val value=amount.toDoubleOrNull()
  if(payee.trim().isBlank()||value==null||!value.isFinite()||value<=0){message="Enter a supplier name and a valid positive amount.";return}
  val payload=JSONObject().put("payee",payee.trim()).put("reference",reference.trim()).put("note",note.trim()).put("amount",value).put("currency",currency).put("mode",mode)
  if(!hasValidatedNetwork(context)){
   val saved=JSONObject(payload.toString()).put("localId",java.util.UUID.randomUUID().toString()).put("branch",user.branch).put("createdAt",java.time.OffsetDateTime.now().toString()).put("status","PENDING_LOCAL")
   drafts=drafts+saved;saveDrafts(drafts);clearForm()
   message="Saved securely on this device. NOT SUBMITTED — no voucher or payment has been created."
  }else sendRequest(payload,null)
 }
 fun submitSaved(draft:JSONObject){
  if(draft.optString("status")=="CHECK_REQUIRED"){message="Check the official payment-authorisation queue first. This request may already have reached the server.";return}
  sendRequest(draft,draft.optString("localId"))
 }
 Column(Modifier.fillMaxSize().background(LightPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)){
  NativeBackButton("Cashier workspace",onBack)
  Text("SUPPLIER PAYMENT REQUEST",color=TextPrimary,fontSize=20.sp,fontWeight=FontWeight.Bold)
  Text("Assigned branch: "+user.branch,color=TextSecondary,fontSize=12.sp)
  Text("Submit a request for management approval. Cashiers cannot authorise or pay their own requests.",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=10.dp))
  OutlinedTextField(value=payee,onValueChange={payee=it},label={Text("Supplier / payee")},modifier=Modifier.fillMaxWidth(),enabled=!busy)
  OutlinedTextField(value=reference,onValueChange={reference=it},label={Text("Purchase order / reference (optional)")},modifier=Modifier.fillMaxWidth().padding(top=8.dp),enabled=!busy)
  OutlinedTextField(value=amount,onValueChange={amount=it},label={Text("Amount")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth().padding(top=8.dp),enabled=!busy)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.padding(top=8.dp)){listOf("USD","ZWG").forEach{FilterChip(selected=currency==it,onClick={currency=it},enabled=!busy,label={Text(it)})}}
  Text("PAYMENT METHOD",color=TextSecondary,fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp))
  Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("CASH","BANK / SWIPE","ECOCASH").forEach{FilterChip(selected=mode==it,onClick={mode=it},enabled=!busy,label={Text(it,fontSize=10.sp)})}}
  OutlinedTextField(value=note,onValueChange={note=it},label={Text("Reason / note (optional)")},modifier=Modifier.fillMaxWidth().padding(top=8.dp),minLines=2,enabled=!busy)
  Text(message,color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(vertical=10.dp))
  Button(onClick={submit()},enabled=!busy&&payee.isNotBlank()&&amount.toDoubleOrNull()?.let{it.isFinite()&&it>0}==true,modifier=Modifier.fillMaxWidth()){Text(if(busy)"PLEASE WAIT…" else if(!hasValidatedNetwork(context))"SAVE REQUEST OFFLINE" else "SUBMIT FOR AUTHORISATION")}
  if(drafts.isNotEmpty()){
   Text("SAVED REQUEST DRAFTS · "+drafts.size,color=TextPrimary,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=18.dp))
   Text("Local drafts are not official vouchers. Requests marked CHECK REQUIRED must be checked in the official queue before any retry.",color=Color(0xFF80520E),fontSize=11.sp,modifier=Modifier.padding(vertical=6.dp))
   drafts.forEach{draft->
    Surface(color=LightCard,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){
     Column(Modifier.padding(12.dp)){
      Text(draft.optString("payee"),color=TextPrimary,fontWeight=FontWeight.Bold)
      Text(draft.optString("currency")+" "+String.format(java.util.Locale.US,"%.2f",draft.optDouble("amount"))+" · "+draft.optString("mode"),color=TextSecondary,fontSize=12.sp)
      Text(draft.optString("branch")+" · "+draft.optString("createdAt")+" · "+draft.optString("status"),color=Color(0xFF80520E),fontSize=10.sp)
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
       Button(onClick={submitSaved(draft)},enabled=!busy&&hasValidatedNetwork(context)&&draft.optString("status")!="CHECK_REQUIRED",modifier=Modifier.weight(1f)){Text("SUBMIT SAVED REQUEST")}
       TextButton(onClick={drafts=drafts.filterNot{it.optString("localId")==draft.optString("localId")};saveDrafts(drafts);message="Local draft removed. No server record was changed."},enabled=!busy){Text("DELETE")}
      }
     }
    }
   }
  }
 }
}
