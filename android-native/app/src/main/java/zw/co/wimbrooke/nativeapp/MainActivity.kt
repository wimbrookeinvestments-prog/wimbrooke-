package zw.co.wimbrooke.nativeapp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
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
private val Accent = Color(0xFF0022EE)
private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
private val jsonType = "application/json; charset=utf-8".toMediaType()

data class StaffUser(val id:String,val username:String,val email:String,val fullName:String,val role:String,val title:String,val branch:String)
data class CatalogueItem(val id:String,val name:String,val type:String,val uom:String,val price:Double,val stock:Double,val minStock:Double=5.0)
data class NativeReceiptSettings(val name:String="",val address:String="",val phone:String="",val cell:String="",val tin:String="",val paperWidth:String="80",val footer:String="")
data class PosSnapshot(val branch:String,val branches:List<String>,val items:List<CatalogueItem>,val exchangeRate:Double,val transferItems:List<CatalogueItem> = emptyList(),val receiptSettings:NativeReceiptSettings=NativeReceiptSettings(),val usdWallets:Map<String,Double> = emptyMap(),val zigWallets:Map<String,Double> = emptyMap())

class MainActivity : ComponentActivity() {
 @Volatile private var startupReady = false
 private val prefs by lazy {
  val key = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
  EncryptedSharedPreferences.create(this,"wimbrooke_session",key,
   EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
   EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
 }
 override fun onCreate(savedInstanceState:Bundle?) {
  val splashScreen=installSplashScreen()
  super.onCreate(savedInstanceState)
  splashScreen.setKeepOnScreenCondition { !startupReady }
  splashScreen.setOnExitAnimationListener { splashProvider ->
   splashProvider.view.animate().alpha(0f).scaleX(1.025f).scaleY(1.025f)
    .setDuration(350L).withEndAction { splashProvider.remove() }.start()
  }
  setContent {
   MaterialTheme(colorScheme=darkColorScheme(primary=Accent,background=Ink,surface=Card,onSurface=Color.White)) {
    WimbrookeApp({prefs.getString("token",null)},{prefs.edit().putString("token",it).apply()},{prefs.edit().remove("token").apply()},{startupReady=true})
   }
  }
 }
}

@Composable
private fun WimbrookeApp(loadToken:()->String?,saveToken:(String)->Unit,clearToken:()->Unit,onStartupReady:()->Unit) {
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

  val pushPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
   val activeToken=token
   if(granted && activeToken!=null) scope.launch {
    runCatching { registerCurrentWimbrookeFcmToken(activeToken) }
   }
  }
  LaunchedEffect(user?.id,token) {
   if(user!=null && token!=null) {
    if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(appContext,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
     pushPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
     val activeToken=token!!
     scope.launch { runCatching { registerCurrentWimbrookeFcmToken(activeToken) } }
    }
   }
  }

 suspend fun prepareWorkspace(accessToken:String,staff:StaffUser) {
  cacheStaffUser(appContext,staff)
  enqueueOfflineCashierSync(appContext,staff)
  if(staff.role=="admin") {
   if(hasValidatedNetwork(appContext)) {
    try {
     val available=withContext(Dispatchers.IO){getPosState(accessToken,null)}
     branches=available.branches
     cachePosSnapshot(appContext,available)
    } catch(e:Exception) { branches=readCachedBranches(appContext);branchError="OFFLINE: using saved branch data." }
   } else { branches=readCachedBranches(appContext);branchError="OFFLINE MODE — choose a previously saved branch." }
   selectedBranch=null
  } else {
   val assignedBranch=staff.branch.trim()
   if(assignedBranch.isBlank()) throw IOException("Your staff account has no assigned branch. Ask an administrator to assign your branch before signing in.")
   selectedBranch=assignedBranch
   posSnapshot=if(hasValidatedNetwork(appContext)) {
    try { withContext(Dispatchers.IO){getPosState(accessToken,assignedBranch)}.also{cachePosSnapshot(appContext,it)} }
    catch(e:Exception) { readCachedPosSnapshot(appContext,assignedBranch) ?: throw IOException("No saved offline branch data is available yet. Connect once to download this branch's data.") }
   } else readCachedPosSnapshot(appContext,assignedBranch) ?: throw IOException("No saved offline branch data is available yet. Connect once to download this branch's data.")
  }
 }
 LaunchedEffect(Unit) {
  val startupStartedAt=SystemClock.elapsedRealtime()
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
  val remainingSplashMs=(4000L-(SystemClock.elapsedRealtime()-startupStartedAt)).coerceAtLeast(0L)
  if(remainingSplashMs>0L) delay(remainingSplashMs)
  loading=false
  onStartupReady()
 }
 when {
  loading -> Box(Modifier.fillMaxSize().background(Ink)) {}
  user!=null && token!=null && user!!.role=="admin" && selectedBranch==null ->
   BranchSelectionScreen(branches,branchError,busy,{branch ->
    scope.launch {
     busy=true
     try {
      posSnapshot=if(hasValidatedNetwork(appContext)) {
       try { withContext(Dispatchers.IO){getPosState(token!!,branch)}.also{cachePosSnapshot(appContext,it)} }
       catch(e:Exception) { readCachedPosSnapshot(appContext,branch) ?: throw IOException("This branch has no saved offline data yet.") }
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
  user!=null && token!=null && posSnapshot!=null && ((user!!.role=="admin" && (activeModule==null || activeModule=="POS & Catalogue")) || (user!!.role=="worker" && activeModule=="POS & Catalogue") || (user!!.role=="manager" && activeModule=="POS & Sales")) -> NativePosScreen(user!!,posSnapshot!!,token!!,{ scope.launch { try { posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,selectedBranch ?: user!!.branch)}.also{cachePosSnapshot(appContext,it)} } catch(_:Exception) {} } },{activeModule=if(user!!.role=="admin") "Administrator Dashboard" else null},{activeModule="Notifications"},{ 
   scope.launch {
    busy=true
    try { withContext(Dispatchers.IO){logout(token!!)} } catch(_:Exception) {}
    withContext(Dispatchers.IO){clearToken()}
    token=null; user=null; branches=emptyList(); selectedBranch=null
    identifier=""; password=""; message="You have signed out."; busy=false
   }
  })
  user!=null && token!=null && posSnapshot!=null && activeModule=="Supplier Payment Request" && user!!.role=="worker" -> NativeSupplierPaymentRequestScreen(user!!,token!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="My Sales & History" && user!!.role=="worker" -> NativeCashierSalesHistoryScreen(user!!,token!!,{activeModule=null},{activeModule="POS & Catalogue"})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Quotations & Invoices" && user!!.role in listOf("worker","manager") -> NativeDocumentsScreen(user!!,token!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Quotations & Invoices" && user!!.role=="admin" -> NativeDocumentsScreen(user!!.copy(branch=posSnapshot!!.branch),token!!,{activeModule="Administrator Dashboard"})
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
   user!=null && token!=null && posSnapshot!=null && activeModule=="Fixed Assets & Depreciation" && user!!.role=="admin" -> NativeFixedAssetsScreen(token!!,{activeModule="Ledgers & Accounts"})
   user!=null && token!=null && posSnapshot!=null && activeModule=="Currency & Exchange Rate" && user!!.role=="admin" -> NativeExchangeRateScreen(posSnapshot!!,token!!,{activeModule="Administrator Dashboard"},{ scope.launch { try { posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,selectedBranch ?: user!!.branch)}.also{cachePosSnapshot(appContext,it)} } catch(_:Exception) {} } })
   user!=null && token!=null && posSnapshot!=null && activeModule=="Bluetooth Devices" && user!!.role in listOf("admin","worker") -> NativePrinterScreen({activeModule=if(user!!.role=="admin") "Administrator Dashboard" else null})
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
  fun walletMap(x:JSONObject?):Map<String,Double>{val out=mutableMapOf<String,Double>();x?.keys()?.forEach{key->out[key]=x.optDouble(key)};return out}
  val usdWallets=walletMap(walletRoot.optJSONObject("USD")?:walletRoot)
  val zigWallets=walletMap(walletRoot.optJSONObject("ZiG")?:walletRoot.optJSONObject("ZWG")?:state.optJSONObject("walletsByCurrency")?.optJSONObject("ZiG")?:state.optJSONObject("branchWalletsByCurrency")?.optJSONObject(activeBranch))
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
 o.optString("fullName",o.optString("full_name")),o.optString("role").trim().lowercase().let { if(it=="administrator") "admin" else it },
 o.optString("title"),o.optString("branch")
)
private class ApiHttpException(val statusCode:Int,message:String):IOException(message)
private fun <T> request(req:Request,parse:(String)->T):T {
 http.newCall(req).execute().use { res ->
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
 val receiptSettings=readCachedReceiptSettings(context,receipt.branch)
 val companyName=receiptSettings.name.ifBlank{"WIMBROOKE INVESTMENTS (PVT) LTD"}
 val paperMm=receiptPaperWidthMm(receiptSettings)
 val width=if(paperMm==210)595 else (paperMm*72f/25.4f).toInt().toInt()
 val height=if(paperMm==210)842 else (220f*72f/25.4f).toInt()
 val margin=if(paperMm==210)42f else maxOf(6f,width*0.045f)
 val contentWidth=width-2*margin
 val qtyX=margin+contentWidth*0.57f
 val unitX=margin+contentWidth*0.75f
 val totalX=width-margin
 val nameLimit=when(paperMm){58->14;80->24;110->36;else->42}
 val bodySize=when(paperMm){58->6.2f;80->7.4f;110->8.2f;else->9f}
 val doc=PdfDocument();val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 val left=margin;val right=width-margin
 val provisional=receipt.status.startsWith("PROVISIONAL")
 val paymentVerificationPending=receipt.status.contains("PENDING PAYMENT VERIFICATION",true)||receipt.status.contains("PAYMENT VERIFICATION PENDING",true)
 val receiptTitle=when{provisional->"PROVISIONAL RECEIPT";paymentVerificationPending->"PAYMENT VERIFY PENDING";else->"CASH RECEIPT"}
 val receiptStatusLabel=when{provisional&&paymentVerificationPending->"PROVISIONAL · VERIFY PAYMENT";provisional->"PROVISIONAL · NOT VERIFIED";paymentVerificationPending->"PAYMENT VERIFY PENDING";else->receipt.status}
 val warningStatus=provisional||paymentVerificationPending
 val pendingVerificationAmount=if(paymentVerificationPending)receipt.payments.filter{it.mode.uppercase() !in listOf("CASH","CREDIT")}.sumOf{it.amount} else 0.0
 var pageNumber=0
 lateinit var page:PdfDocument.Page
 lateinit var c:android.graphics.Canvas
 var y=0f
 fun style(size:Float,bold:Boolean=false,color:Int=android.graphics.Color.rgb(25,30,40),align:Paint.Align=Paint.Align.LEFT) {
  paint.textSize=size;paint.typeface=android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,if(bold)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL);paint.color=color;paint.textAlign=align
 }
 fun beginPage(continued:Boolean) {
  pageNumber++
  page=doc.startPage(PdfDocument.PageInfo.Builder(width,height,pageNumber).create());c=page.canvas;y=if(paperMm==210)48f else 16f
  if(!continued) {
   try { val logo=context.getDrawable(R.drawable.wimbrooke_logo);if(logo!=null){val w=if(paperMm==210)96 else (contentWidth*0.58f).toInt().coerceAtLeast(42);val h=(w*160f/240f).toInt();val x=(width-w)/2;logo.setBounds(x,y.toInt(),x+w,y.toInt()+h);logo.draw(c);y+=h+5f} } catch(_:Exception) {}
   style(if(paperMm==210)17f else bodySize+3f,true,android.graphics.Color.rgb(9,13,22));c.drawText(companyName.take(if(paperMm==58)22 else 42),left,y,paint);y+=if(paperMm==210)24f else bodySize+7f
   fun companyLine(value:String){if(value.isNotBlank()){style(bodySize,false,android.graphics.Color.DKGRAY);c.drawText(value.take(nameLimit+18),left,y,paint);y+=bodySize+4f}}
   companyLine(receiptSettings.address)
   companyLine(listOf(receiptSettings.phone,receiptSettings.cell).filter{it.isNotBlank()}.distinct().joinToString(" / "))
   companyLine(if(receiptSettings.tin.isNotBlank())"TIN: "+receiptSettings.tin else "")
   style(bodySize+1f,true,android.graphics.Color.rgb(0,34,120));c.drawText(receiptTitle,left,y,paint);y+=bodySize+8f
   fun headerLine(label:String,value:String){style(bodySize,true);c.drawText(label,left,y,paint);style(bodySize);c.drawText(value.take(nameLimit+12),left+if(paperMm==58)38f else 54f,y,paint);y+=bodySize+5f}
   headerLine("RECEIPT:",receipt.id);headerLine("DATE:",receipt.date);headerLine("BRANCH:",receipt.branch);headerLine("CASHIER:",receipt.cashier)
   headerLine("CLIENT:",receipt.customer)
   if(receipt.customerPhone.isNotBlank())headerLine("PHONE:",receipt.customerPhone)
   if(receipt.customerAddress.isNotBlank())headerLine("ADDRESS:",receipt.customerAddress)
  } else {
   style(bodySize+1f,true,android.graphics.Color.rgb(0,34,120));c.drawText(receiptTitle+" — CONTINUED",left,y,paint);y+=bodySize+8f
   style(bodySize);c.drawText("RECEIPT #: "+receipt.id,left,y,paint);y+=bodySize+7f
  }
  paint.color=android.graphics.Color.rgb(0,34,120);paint.strokeWidth=1f;c.drawLine(left,y,right,y,paint);y+=bodySize+5f
  style(bodySize,true);c.drawText("ITEM",left,y,paint);c.drawText("QTY",qtyX,y,paint);c.drawText("PRICE",unitX,y,paint);style(bodySize,true,align=Paint.Align.RIGHT);c.drawText("TOTAL",totalX,y,paint);y+=bodySize+5f
 }
 fun finishPage() { doc.finishPage(page) }
 beginPage(false)
 receipt.lines.forEach { item ->
  if(y>height-80f){finishPage();beginPage(true)}
  style(bodySize);c.drawText(item.name.take(nameLimit),left,y,paint);c.drawText(item.quantity.take(6),qtyX,y,paint);c.drawText(String.format(java.util.Locale.US,"%.2f",item.unitPrice),unitX,y,paint);style(bodySize,align=Paint.Align.RIGHT);c.drawText(String.format(java.util.Locale.US,"%.2f",item.total),totalX,y,paint);y+=bodySize+6f
 }
 val totalsHeight=bodySize*14f+receipt.payments.size*(bodySize+5f)+(if(receipt.creditPrincipal>0.005)bodySize*3f else 0f)+(if(paymentVerificationPending&&pendingVerificationAmount>0.005)bodySize*2f else 0f)+(if(provisional)bodySize*3f else 0f)
 if(y+totalsHeight>height-24f){finishPage();beginPage(true)}
 y+=3f;paint.color=android.graphics.Color.rgb(0,34,120);c.drawLine(left,y,right,y,paint);y+=bodySize+6f
 style(bodySize,true);c.drawText("SUBTOTAL: "+receipt.currency+" "+String.format(java.util.Locale.US,"%.2f",receipt.subtotal),left,y,paint);y+=bodySize+6f
 receipt.payments.forEach{style(bodySize);c.drawText(it.mode+": "+receipt.currency+" "+String.format(java.util.Locale.US,"%.2f",it.amount),left,y,paint);y+=bodySize+6f}
 y+=3f;style(bodySize+2f,true);c.drawText("TOTAL: "+receipt.currency+" "+String.format(java.util.Locale.US,"%.2f",receipt.total),left,y,paint);y+=bodySize+8f
 style(bodySize,true);c.drawText("AMOUNT PAID: "+receipt.currency+" "+String.format(java.util.Locale.US,"%.2f",receipt.amountPaid),left,y,paint);y+=bodySize+6f
 if(paymentVerificationPending&&pendingVerificationAmount>0.005){style(bodySize,true,android.graphics.Color.rgb(170,75,20));c.drawText("VERIFY PENDING: "+receipt.currency+" "+String.format(java.util.Locale.US,"%.2f",pendingVerificationAmount),left,y,paint);y+=bodySize+6f}
 if(receipt.creditPrincipal>0.005){
  val creditStatus=if(receipt.balanceDue<=0.005)"PAID" else if(receipt.creditPaid>0.005)"PARTIALLY PAID" else "UNPAID"
  style(bodySize,true);c.drawText("CREDIT STATUS: "+creditStatus,left,y,paint);y+=bodySize+6f
  style(bodySize,true,if(receipt.balanceDue>0.005)android.graphics.Color.rgb(170,75,20) else android.graphics.Color.rgb(25,30,40))
  c.drawText("BALANCE DUE: "+receipt.currency+" "+String.format(java.util.Locale.US,"%.2f",receipt.balanceDue),left,y,paint);y+=bodySize+7f
 }
 style(bodySize,true,if(warningStatus)android.graphics.Color.rgb(170,75,20) else android.graphics.Color.rgb(25,30,40));c.drawText("STATUS: "+receiptStatusLabel.take(nameLimit+15),left,y,paint);y+=bodySize+6f
 if(receipt.status.startsWith("PROVISIONAL")){style(bodySize,true,android.graphics.Color.rgb(170,75,20));c.drawText("NOT SERVER VERIFIED",left,y,paint);y+=bodySize+6f}
 style(bodySize,false,android.graphics.Color.GRAY);c.drawText(receiptSettings.footer.ifBlank{"Thank you for your business."}.take(nameLimit+20),left,y+4f,paint)
 finishPage();val out=java.io.ByteArrayOutputStream();doc.writeTo(out);doc.close();return out.toByteArray()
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
        val raster=ByteArray(widthBytes*height)
        for(y in 0 until height) for(x in 0 until width) {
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
         (height and 0xFF).toByte(),((height shr 8) and 0xFF).toByte()))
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

@Composable
private fun NativePosScreen(user:StaffUser,snapshot:PosSnapshot,token:String,onSaleAccepted:()->Unit,onWorkspace:()->Unit,onNotifications:()->Unit,onSignOut:()->Unit) {
 val scope= rememberCoroutineScope()
 val context=LocalContext.current
 var pendingSaleJson by remember { mutableStateOf(readPendingCashierSale(context,user)) }
 var offlineQueue by remember { mutableStateOf(readOfflineCashierQueue(context,user)) }
 var rejectedOfflineSales by remember { mutableStateOf(readOfflineCashierRejections(context,user)) }
 var onlineAvailable by remember { mutableStateOf(hasValidatedNetwork(context)) }
 var query by remember { mutableStateOf("") }
 var cart by remember { mutableStateOf(listOf<Pair<CatalogueItem,Double>>()) }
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
 val visible=snapshot.items.filter { it.name.contains(query,true)||it.uom.contains(query,true) }
 val rate=snapshot.exchangeRate
 val total=cart.sumOf { kotlin.math.round(it.first.price*it.second*100.0)/100.0 }
 val factor=if(currency=="ZiG") rate else 1.0
 val receiptTotal=cart.sumOf { kotlin.math.round((kotlin.math.round(it.first.price*it.second*100.0)/100.0)*factor*100.0)/100.0 }
 val split=splitAmount.toDoubleOrNull()?.takeIf{it>=0.0} ?: 0.0
 val primaryAmount=(receiptTotal-split).coerceAtLeast(0.0)
 val paymentModes=listOf("CASH","ECOCASH","BANK / SWIPE","DIRECT DEPOSIT","CREDIT")
 val splitModes=paymentModes.filter{it!="CREDIT"}
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(16.dp)) {
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Column(Modifier.weight(1f)) {
    Text("Wimbrooke Investments",color=Color.White,fontSize=19.sp,fontWeight=FontWeight.Bold)
    Text((if(user.role=="admin") "Administrator" else user.role)+" · "+snapshot.branch,color=Color(0xFF9EABC2),fontSize=12.sp)
   }
   if(user.role=="admin") TextButton(onClick=onWorkspace){Text("MENU")}
   TextButton(onClick=onNotifications){Text("🔔")}
   TextButton(onClick=onSignOut){Text("SIGN OUT")}
  }
  Surface(color=if(onlineAvailable)Color(0xFF123B2B) else Color(0xFF3A2A12),shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().padding(top=8.dp)) {
   Text(if(onlineAvailable) "ONLINE MODE · SERVER CONNECTED" else "OFFLINE MODE · LOCAL DEVICE RECORDS",color=Color.White,fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(10.dp))
  }
  Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)){
   Column(Modifier.padding(12.dp)){
    Text("VIRTUAL PAYMENT BALANCES"+if(onlineAvailable)" · LIVE" else " · LAST SAVED",color=Color.White,fontSize=11.sp,fontWeight=FontWeight.Bold)
    val walletModes=listOf("CASH","ECOCASH","BANK / SWIPE","DIRECT DEPOSIT")
    Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
     Column(Modifier.weight(1f)){
      Text("USD",color=Color(0xFFB8C8FF),fontWeight=FontWeight.Bold,fontSize=12.sp)
      walletModes.forEach{mode->Row(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(mode,color=Color(0xFF9EABC2),fontSize=9.sp);Text(String.format(java.util.Locale.US,"%,.2f",snapshot.usdWallets[mode]?:0.0),color=Color.White,fontSize=10.sp,fontWeight=FontWeight.SemiBold)}}
     }
     Column(Modifier.weight(1f)){
      Text("ZiG",color=Color(0xFFB8C8FF),fontWeight=FontWeight.Bold,fontSize=12.sp)
      walletModes.forEach{mode->Row(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(mode,color=Color(0xFF9EABC2),fontSize=9.sp);Text(String.format(java.util.Locale.US,"%,.2f",snapshot.zigWallets[mode]?:0.0),color=Color.White,fontSize=10.sp,fontWeight=FontWeight.SemiBold)}}
     }
    }
   }
  }
  Row(Modifier.fillMaxWidth().padding(top=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
   Column(Modifier.weight(1f)) {
    Text("AUTO-PRINT RECEIPTS",color=Color.White,fontWeight=FontWeight.Bold,fontSize=12.sp)
    Text("Automatically send each new receipt to the connected Bluetooth/USB printer.",color=Color(0xFF9EABC2),fontSize=10.sp)
   }
   Switch(checked=autoPrintEnabled,onCheckedChange={enabled->autoPrintEnabled=enabled;saveAutoPrintEnabled(context,user.id,enabled)})
  }
  if(user.role=="admin"){
   Text("RECEIPT PAPER WIDTH · "+(if(paperWidth=="A4")"A4" else paperWidth+"mm"),color=Color.White,fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=10.dp))
   Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxWidth()){
    listOf("58","80","110","A4").forEach{width->
     FilterChip(selected=paperWidth==width,onClick={
      if(!hasValidatedNetwork(context))statusMessage="Reconnect before changing official receipt paper settings."
      else scope.launch{
       paperWidthBusy=true
       try{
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
        paperWidth=width;statusMessage="Receipt paper width saved for "+snapshot.branch+"."
        onSaleAccepted()
       }catch(e:ApiHttpException){statusMessage=if(e.statusCode==409)"Branch settings changed on another device. Refresh and try again." else e.message?:"Could not save receipt paper width."}
       catch(e:Exception){statusMessage=e.message?:"Could not save receipt paper width."}
       finally{paperWidthBusy=false}
      }
     },enabled=!paperWidthBusy&&hasValidatedNetwork(context),label={Text(if(width=="A4")"A4" else width+"mm",fontSize=10.sp)})
    }
   }
   OutlinedButton(onClick={showCalibrationConfirm=true},enabled=!calibrationBusy&&NativePrinterSession.connectedName()!=null,modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(calibrationBusy)"PRINTING TEST…" else "PRINT CALIBRATION RECEIPT")}
   Text("Prints a sample receipt using the selected paper width. It does not create a sale or change any balance.",color=Color(0xFF9EABC2),fontSize=10.sp)
  }
  if(offlineQueue.isNotEmpty()) {
   Surface(color=Color(0xFF3A2A12),shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=6.dp)) {
    Column(Modifier.padding(12.dp)) {
     Text("OFFLINE SALES AWAITING SYNC: "+offlineQueue.size,color=Color(0xFFFFD180),fontWeight=FontWeight.Bold)
     Text("These are provisional local records. They are not yet official server receipts.",color=Color.White,fontSize=12.sp)
    }
   }
  }
  if(rejectedOfflineSales.isNotEmpty()) {
   Surface(color=Color(0xFF3B1D22),shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=6.dp)) {
    Column(Modifier.padding(12.dp)) {
     Text("OFFLINE SALES NEED REVIEW",color=Color(0xFFFFB4AB),fontWeight=FontWeight.Bold)
     Text("The server rejected these saved sales. They remain on this device and will not be sent again automatically.",color=Color.White,fontSize=12.sp)
     rejectedOfflineSales.forEach { (id,reason) ->
      Divider(color=Color(0xFF70434A),modifier=Modifier.padding(vertical=6.dp))
      Text(id,color=Color.White,fontWeight=FontWeight.SemiBold,fontSize=12.sp)
      Text(reason,color=Color(0xFFFFDAD6),fontSize=11.sp)
     }
    }
   }
  }
  if(pendingSaleJson!=null) {
   Surface(color=Color(0xFF3A2A12),shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=8.dp)) {
    Column(Modifier.padding(12.dp)) {
     Text("PENDING SALE — NOT YET CONFIRMED",color=Color(0xFFFFD180),fontWeight=FontWeight.Bold)
     Text("A saved sale request is waiting for a connection or confirmation. It has not been marked paid.",color=Color.White,fontSize=12.sp)
     Button(onClick={scope.launch{if(!hasValidatedNetwork(context)){statusMessage="Connect to the internet before checking this pending sale."}else{submitting=true;try{val saved=JSONObject(pendingSaleJson!!);val savedId=saved.optString("clientRequestId");acceptedReceipt=submitNativeCashierSale(token,pendingSaleJson!!,savedId);clearPendingCashierSale(context,user);pendingSaleJson=null;statusMessage="Sale confirmed by production. Receipt "+(acceptedReceipt?.id ?: "")+".";onSaleAccepted()}catch(e:Exception){statusMessage=e.message ?: "The sale is still awaiting confirmation. Reuse this saved request; do not create a new sale."}finally{submitting=false}}}},enabled=!submitting&&hasValidatedNetwork(context),modifier=Modifier.fillMaxWidth()){Text("CHECK / RESUME PENDING SALE")}
    }
   }
  }
  Spacer(Modifier.height(18.dp))
  Surface(color=Color(0xFF0A1647),shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()) {
   Column(Modifier.padding(16.dp)) {
    Text("POS & CATALOGUE",color=Color(0xFFB8C8FF),fontSize=11.sp,fontWeight=FontWeight.Bold)
    Text("Production catalogue",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold)
    Text(snapshot.items.size.toString()+" active saleable items",color=Color(0xFFCBD5E1),fontSize=12.sp)
   }
  }
  Spacer(Modifier.height(14.dp))
  OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Search item or unit")})
  Spacer(Modifier.height(12.dp))
  Text("CATALOGUE",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
  if(visible.isEmpty()) Text("No active saleable items found in this branch.",color=Color(0xFFB8C2D4),modifier=Modifier.padding(16.dp))
  visible.forEach { item ->
   Surface(color=Card,shape=RoundedCornerShape(13.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp),onClick={
    cart=if(cart.any{it.first.id==item.id}) cart.map{if(it.first.id==item.id) it.first to (it.second+1.0) else it} else cart+(item to 1.0)
   }) {
    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
     Column(Modifier.weight(1f)) {
      Text(item.name,color=Color.White,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
      Text(item.type+" · "+item.uom+(if(item.type=="STOCK") " · Available "+item.stock else " · Service"),color=Color(0xFF9EABC2),fontSize=11.sp)
     }
     Column(horizontalAlignment=Alignment.End) {
      Text(String.format(java.util.Locale.US,"%.2f",item.price),color=Color.White,fontWeight=FontWeight.Bold)
      Text("ADD +",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
     }
    }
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
 if(checkout) {
   TextButton(onClick={if(!submitting)checkout=false}){Text("‹ BACK TO CATALOGUE")}
   Text("PAYMENT DETAILS",color=Color.White,fontSize=19.sp,fontWeight=FontWeight.Bold)
   Text("Total: "+currency+" "+String.format(java.util.Locale.US,"%.2f",receiptTotal),color=Color(0xFFB8C8FF),fontWeight=FontWeight.Bold)
   Text("1 USD = "+String.format(java.util.Locale.US,"%.2f",rate)+" ZiG · administrator rate",color=Color(0xFF9EABC2),fontSize=11.sp)
   Spacer(Modifier.height(10.dp))
   OutlinedTextField(customerName,{customerName=it.take(120)},Modifier.fillMaxWidth(),singleLine=true,label={Text("Customer name")})
   Spacer(Modifier.height(8.dp))
   OutlinedTextField(customerPhone,{customerPhone=it.take(40)},Modifier.fillMaxWidth(),singleLine=true,label={Text("Customer phone (optional)")})
   Spacer(Modifier.height(8.dp))
   OutlinedTextField(customerAddress,{customerAddress=it.take(500)},Modifier.fillMaxWidth(),label={Text("Customer address (optional)")},minLines=2)
   Spacer(Modifier.height(10.dp))
   Text("RECEIPT CURRENCY",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    listOf("USD","ZiG").forEach { c -> FilterChip(selected=currency==c,onClick={currency=c;splitAmount="0.00"},label={Text(c)}) }
   }
   Spacer(Modifier.height(10.dp))
   Text("PRIMARY PAYMENT MODE",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
   paymentModes.forEach { mode -> Row(verticalAlignment=Alignment.CenterVertically) {
    RadioButton(selected=primaryMode==mode,onClick={primaryMode=mode})
    Text(mode,color=Color.White,fontSize=13.sp)
   } }
   Spacer(Modifier.height(8.dp))
   Text("SPLIT MODE (OPTIONAL)",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
   Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
    FilterChip(selected=splitMode=="NONE",onClick={splitMode="NONE";splitAmount="0.00"},label={Text("None")})
    splitModes.forEach { mode -> FilterChip(selected=splitMode==mode,onClick={splitMode=mode},label={Text(mode,fontSize=10.sp)}) }
   }
   if(splitMode!="NONE") {
    OutlinedTextField(splitAmount,{splitAmount=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Split amount")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
   }
   Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=8.dp)) {
    Column(Modifier.padding(12.dp)) {
     Text("Primary amount: "+currency+" "+String.format(java.util.Locale.US,"%.2f",primaryAmount),color=Color.White,fontWeight=FontWeight.Bold)
     if(splitMode!="NONE") Text("Split amount: "+currency+" "+String.format(java.util.Locale.US,"%.2f",split),color=Color(0xFFB8C2D4))
     Text("Total: "+currency+" "+String.format(java.util.Locale.US,"%.2f",receiptTotal),color=Color(0xFF9CB5FF),fontWeight=FontWeight.Bold)
    }
   }
   statusMessage?.let { Text(it,color=Color(0xFFFFB4AB),fontSize=12.sp) }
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
        statusMessage="Sale saved locally as provisional. It is not an official server receipt."
        cart=emptyList();requestId=java.util.UUID.randomUUID().toString();checkout=false
       } else {
        val exactPayload=pendingSaleJson ?: buildCashierSalePayload(cart,currency,customerName,customerPhone,customerAddress,legs,requestId).also { savePendingCashierSale(context,user,it);pendingSaleJson=it }
        acceptedReceipt=submitNativeCashierSale(token,exactPayload,requestId)
        clearPendingCashierSale(context,user);pendingSaleJson=null
        statusMessage="Sale accepted by production. Receipt "+(acceptedReceipt?.id ?: "")+" is confirmed."
        cart=emptyList();requestId=java.util.UUID.randomUUID().toString();checkout=false;onSaleAccepted()
       }
      } catch(e:Exception) { statusMessage=e.message ?: "Sale was not confirmed. Retry safely when connected." }
      finally { submitting=false }
     }
    }
   },enabled=!submitting && (currency!="ZiG" || rate>0.0),modifier=Modifier.fillMaxWidth().height(50.dp)) {
    Text(if(submitting)"PLEASE WAIT…" else "COMPLETE SALE",fontWeight=FontWeight.Bold)
   }
  } else {
  Divider(color=Color(0xFF334155))
  Text("CURRENT CART",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=14.dp))
  if(cart.isEmpty()) Text("No items added yet.",color=Color(0xFF9EABC2),modifier=Modifier.padding(12.dp))
  cart.forEachIndexed { index,line ->
   Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
     Text(line.first.name,color=Color.White,fontSize=13.sp,fontWeight=FontWeight.Medium)
     Text(String.format(java.util.Locale.US,"%.2f × %.2f",line.second,line.first.price),color=Color(0xFF9EABC2),fontSize=11.sp)
    }
    TextButton(onClick={cart=cart.toMutableList().also{it.removeAt(index)}}){Text("REMOVE")}
   }
  }
  Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
   Text("Cart subtotal",color=Color.White,fontWeight=FontWeight.Bold)
   Text(String.format(java.util.Locale.US,"%.2f",total),color=Color.White,fontWeight=FontWeight.Bold)
  }
  if(user.role=="worker") {
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    OutlinedButton(onClick={cart=emptyList()},enabled=cart.isNotEmpty(),modifier=Modifier.weight(1f)){Text("CLEAR CART")}
    Button(onClick={checkout=true;statusMessage=null;requestId=java.util.UUID.randomUUID().toString()},enabled=cart.isNotEmpty()&&pendingSaleJson==null,modifier=Modifier.weight(1f)){Text(if(pendingSaleJson==null)"CHECKOUT" else "PENDING SALE")}
   }
  } else {
   Text("Checkout for this role is not connected yet.",color=Color(0xFF8491A8),fontSize=11.sp)
  }
  }
  acceptedReceipt?.let { r ->
   val previewReceiptSettings=remember(r.branch){readCachedReceiptSettings(context,r.branch)}
   Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)) {
    Column(Modifier.padding(12.dp)) {
     Text("PROFESSIONAL RECEIPT PREVIEW",color=Color(0xFFB8C8FF),fontWeight=FontWeight.Bold)
     Image(painterResource(zw.co.wimbrooke.nativeapp.R.drawable.wimbrooke_logo),contentDescription="Wimbrooke receipt logo",modifier=Modifier.fillMaxWidth().height(76.dp),contentScale=ContentScale.Fit)
     Text(previewReceiptSettings.name.ifBlank{"WIMBROOKE INVESTMENTS (PVT) LTD"},color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold)
     if(previewReceiptSettings.address.isNotBlank())Text(previewReceiptSettings.address,color=Color(0xFFCBD5E1),fontSize=10.sp)
     val receiptContacts=listOf(previewReceiptSettings.phone,previewReceiptSettings.cell).filter{it.isNotBlank()}.distinct().joinToString(" / ")
     if(receiptContacts.isNotBlank())Text(receiptContacts,color=Color(0xFFCBD5E1),fontSize=10.sp)
     if(previewReceiptSettings.tin.isNotBlank())Text("TIN: "+previewReceiptSettings.tin,color=Color(0xFFCBD5E1),fontSize=10.sp)
     Text("PAPER: "+(if(previewReceiptSettings.paperWidth=="A4")"A4" else previewReceiptSettings.paperWidth+"mm"),color=Color(0xFF9EABC2),fontSize=9.sp)
     OutlinedTextField(value=receiptNumberEdit,onValueChange={value->val cleaned=value.take(64);receiptNumberEdit=cleaned;saveReceiptNumberOverride(context,user.id,r.id,cleaned)},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Receipt number (cashier editable)")})
     Text("This changes the printed receipt number only. The original server transaction ID and sale record remain unchanged.",color=Color(0xFFFFD180),fontSize=9.sp)
     if(r.date.isNotBlank()) Text("DATE: "+r.date,color=Color(0xFFCBD5E1),fontSize=10.sp)
     if(r.branch.isNotBlank()) Text("BRANCH: "+r.branch,color=Color(0xFFCBD5E1),fontSize=10.sp)
     if(r.cashier.isNotBlank()) Text("CASHIER: "+r.cashier,color=Color(0xFFCBD5E1),fontSize=10.sp)
     Text("CLIENT: "+r.customer,color=Color.White,fontSize=11.sp)
     if(r.customerPhone.isNotBlank()) Text("PHONE: "+r.customerPhone,color=Color(0xFFCBD5E1),fontSize=10.sp)
     if(r.customerAddress.isNotBlank()) Text("ADDRESS: "+r.customerAddress,color=Color(0xFFCBD5E1),fontSize=10.sp)
     Divider(color=Color(0xFF475569),modifier=Modifier.padding(vertical=7.dp))
     r.lines.forEach { line ->
      Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
       Column(Modifier.weight(1f)) {
        Text(line.name,color=Color.White,fontSize=11.sp)
        Text(line.quantity+" "+line.unit+" × "+String.format(java.util.Locale.US,"%.2f",line.unitPrice),color=Color(0xFFCBD5E1),fontSize=10.sp)
       }
       Text(String.format(java.util.Locale.US,"%.2f",line.total),color=Color.White,fontSize=11.sp)
      }
     }
     Divider(color=Color(0xFF475569),modifier=Modifier.padding(vertical=7.dp))
     Text("SUBTOTAL  "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.subtotal),color=Color(0xFFCBD5E1),fontSize=11.sp)
     r.payments.forEach { payment -> Text(payment.mode+" · "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",payment.amount),color=Color(0xFFCBD5E1),fontSize=10.sp) }
     Text("TOTAL  "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.total),color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=8.dp))
     Text("Status: "+r.status,color=Color(0xFFB8C8FF),fontSize=10.sp)
     Text(previewReceiptSettings.footer.ifBlank{"Thank you for your business."},color=Color(0xFF9EABC2),fontSize=10.sp,modifier=Modifier.padding(top=6.dp))
     Text("Receipt printing and PDF export",color=Color(0xFF9EABC2),fontSize=10.sp,modifier=Modifier.padding(top=4.dp))
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
      val outputReceipt=r.copy(id=receiptNumberEdit.trim().ifBlank{r.id})
      OutlinedButton(onClick={try{pendingReceiptPdf=createCashierReceiptPdf(context,outputReceipt);receiptPdfLauncher.launch("Wimbrooke-Receipt-"+outputReceipt.id+".pdf")}catch(e:Exception){statusMessage=e.message?:"Receipt PDF could not be prepared."}},modifier=Modifier.weight(1f)){Text("SAVE RECEIPT PDF")}
      Button(onClick={scope.launch{try{printCashierReceiptToConnectedPrinter(context,outputReceipt);statusMessage="Receipt data sent to connected thermal printer."}catch(e:Exception){statusMessage=e.message?:"Thermal printer could not receive the receipt."}}},modifier=Modifier.weight(1f)){Text("THERMAL PRINT")}
       OutlinedButton(onClick={try{printCashierReceipt(context,outputReceipt);statusMessage="Receipt sent to Android print service."}catch(e:Exception){statusMessage=e.message?:"Could not open Android printing."}},modifier=Modifier.weight(1f)){Text("ANDROID PRINT")}
     }
     statusMessage?.let{Text(it,color=Color(0xFFB8C8FF),fontSize=10.sp)}
    }
   }
  }
 }
}
@Composable
private fun BranchSelectionScreen(branches:List<String>,error:String?,busy:Boolean,onSelect:(String)->Unit,onSignOut:()->Unit) {
 Column(Modifier.fillMaxSize().background(Ink).padding(22.dp),verticalArrangement=Arrangement.Center) {
  Text("Wimbrooke Investments",color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold)
  Spacer(Modifier.height(8.dp))
  Text("Administrator · Select Branch",color=Color(0xFF9EABC2),fontSize=14.sp)
  Spacer(Modifier.height(22.dp))
  branches.forEach { branch ->
   Button(onClick={onSelect(branch)},enabled=!busy,modifier=Modifier.fillMaxWidth().padding(vertical=5.dp),shape=RoundedCornerShape(12.dp)) {
    Text(branch,modifier=Modifier.padding(8.dp))
   }
  }
  if(branches.isEmpty()) Text("No active branches were returned by production.",color=Color(0xFFFFB4AB))
  if(error!=null) Text(error,color=Color(0xFFFFB4AB),modifier=Modifier.padding(top=12.dp))
  if(busy) CircularProgressIndicator(color=Accent,modifier=Modifier.padding(top=14.dp))
  Spacer(Modifier.height(16.dp))
  TextButton(onClick=onSignOut){Text("SIGN OUT")}
 }
}

@Composable
private fun SignInScreen(identifier:String,onIdentifier:(String)->Unit,password:String,onPassword:(String)->Unit,message:String,busy:Boolean,onSignIn:()->Unit) {
 Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF14265A),Ink,Color(0xFF05070C)))).padding(24.dp),contentAlignment=Alignment.Center) {
  Column(Modifier.fillMaxWidth().background(Card,RoundedCornerShape(22.dp)).padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
   Box(Modifier.size(88.dp).background(Color.White,RoundedCornerShape(50)).padding(5.dp),contentAlignment=Alignment.Center) {
    Image(painterResource(zw.co.wimbrooke.nativeapp.R.drawable.wimbrooke_logo),contentDescription="Wimbrooke Investments logo",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
   }
   Spacer(Modifier.height(20.dp))
   Text("Wimbrooke Investments",color=Color.White,fontSize=23.sp,fontWeight=FontWeight.Bold)
   Spacer(Modifier.height(5.dp))
   Text("PRIVATE LIMITED · POS & ERP",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.SemiBold)
   Spacer(Modifier.height(24.dp))
   Text(message,color=Color(0xFFB8C2D4),fontSize=13.sp)
   Spacer(Modifier.height(20.dp))
   OutlinedTextField(identifier,onIdentifier,Modifier.fillMaxWidth(),singleLine=true,label={Text("Username or email")})
   Spacer(Modifier.height(12.dp))
   OutlinedTextField(password,onPassword,Modifier.fillMaxWidth(),singleLine=true,label={Text("Password")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
   Spacer(Modifier.height(20.dp))
   Button(onClick=onSignIn,enabled=!busy,modifier=Modifier.fillMaxWidth().height(52.dp),shape=RoundedCornerShape(12.dp)) {
    if(busy) CircularProgressIndicator(Modifier.size(20.dp),color=Color.White,strokeWidth=2.dp) else Text("SIGN IN",fontWeight=FontWeight.Bold,letterSpacing=1.sp)
   }
   Spacer(Modifier.height(22.dp))
   Text("Secure staff access",color=Color(0xFF8491A8),fontSize=11.sp)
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
  val queued=readOfflineCashierQueue(applicationContext,staff)
  if(queued.isEmpty()) return Result.success()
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
    if(e is ApiHttpException && e.statusCode in 400..499 && e.statusCode !in listOf(408,429)) { saveOfflineCashierRejection(applicationContext,staff,requestId,e.message ?: "Server rejected this sale (HTTP "+e.statusCode+"). Sale remains saved and will not be retried automatically.");return Result.failure() }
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
private fun NativeCashierSalesHistoryScreen(user:StaffUser,token:String,onBack:()->Unit,onNewSale:()->Unit) {
 val scope= rememberCoroutineScope();val context= LocalContext.current
 var sales by remember { mutableStateOf<List<CashierSaleRow>>(emptyList()) }
 var receipt by remember { mutableStateOf<NativeReceipt?>(null) }
 var historyReceiptNumber by remember { mutableStateOf("") }
 var pendingHistoryReceiptPdf by remember { mutableStateOf<ByteArray?>(null) }
 var message by remember { mutableStateOf("Only your own cashier transactions are shown here.") }
 val historyReceiptPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri:Uri? ->
  val bytes=pendingHistoryReceiptPdf;pendingHistoryReceiptPdf=null
  if(uri!=null&&bytes!=null) scope.launch { try { withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected file location.")};message="Receipt PDF saved." } catch(e:Exception){message=e.message?:"Receipt PDF could not be saved."} }
 }
 var busy by remember { mutableStateOf(false) }
 var view by remember { mutableStateOf("home") };var pendingPdf by remember { mutableStateOf<ByteArray?>(null) };var selectedDayMillis by remember { mutableStateOf<Long?>(null) }
 val pdfLauncher= rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri:Uri? ->
  val bytes=pendingPdf;pendingPdf=null
  if(uri!=null&&bytes!=null) scope.launch { busy=true;try { withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(bytes)}?:throw IOException("Could not open the selected file location.")};message="PDF saved successfully." } catch(e:Exception){message=e.message?: "PDF could not be saved."} finally{busy=false} }
 }
 fun refresh() { scope.launch { busy=true;try{val official=loadCashierSales(token);saveCashierSalesCache(context,user,official);sales=combineCashierSales(official,offlineCashierRows(context,user));message="Sales history updated. Provisional offline sales are listed separately."}catch(e:Exception){sales=combineCashierSales(readCashierSalesCache(context,user),offlineCashierRows(context,user));message=(e.message?: "Could not load server sales.")+" Showing cached confirmed sales and saved provisional offline sales."}finally{busy=false} } }
 fun export(period:String,dayMillis:Long?=null) { scope.launch { busy=true;try { val official=try{loadCashierSales(token).also{saveCashierSalesCache(context,user,it)}}catch(_:Exception){readCashierSalesCache(context,user)};val fresh=combineCashierSales(official,offlineCashierRows(context,user));sales=fresh;val who=user.fullName.ifBlank{user.username};val bytes=withContext(Dispatchers.IO){createCashierTransactionsPdf(fresh,period,who,user.branch,dayMillis)};pendingPdf=bytes;val stamp=java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).format(java.util.Date(dayMillis?:System.currentTimeMillis()));pdfLauncher.launch("Wimbrooke-Cashier-"+period+"-"+stamp+".pdf");message=(if(period=="selected")"Selected-day" else period.replaceFirstChar{it.uppercase()})+" report ready. Choose where to save it." } catch(e:Exception){message=e.message?:"PDF export failed."}finally{busy=false} } }
 LaunchedEffect(token) { refresh() }
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp)) {
  TextButton(onClick={if(view=="home")onBack() else {view="home";receipt=null}}){Text(if(view=="home")"‹ BACK TO WORKSPACE" else "‹ BACK TO MY SALES")}
  Text(if(view=="home")"MY SALES" else if(view=="transactions")"SALES TRANSACTIONS" else "CASHIER TRANSACTION PDFs",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold)
  Text(message,color=Color(0xFF9EABC2),fontSize=12.sp)
  if(view=="home") {
   Button(onClick=onNewSale,modifier=Modifier.fillMaxWidth().padding(top=12.dp)){Text("＋ NEW SALE")}
   Surface(color=Card,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)) { Column(Modifier.padding(16.dp)) { Text("SALES TRANSACTIONS",color=Color.White,fontWeight=FontWeight.Bold);Text("View your recorded sales",color=Color(0xFF9EABC2),fontSize=12.sp);Text(sales.size.toString(),color=Color(0xFFB8C8FF),fontSize=26.sp);Button(onClick={view="transactions"},modifier=Modifier.fillMaxWidth()){Text("OPEN SALES TRANSACTIONS")} } }
   Surface(color=Card,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)) { Column(Modifier.padding(16.dp)) { Text("CASHIER TRANSACTION PDFs",color=Color.White,fontWeight=FontWeight.Bold);Text("Export all your transactions by reporting period",color=Color(0xFF9EABC2),fontSize=12.sp);Button(onClick={view="pdfs"},modifier=Modifier.fillMaxWidth()){Text("OPEN PDF REPORTS")} } }
   OutlinedButton(onClick={onNewSale},modifier=Modifier.fillMaxWidth().padding(top=10.dp)){Text("NEW SALE")}
   OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("REFRESH")}
  } else if(view=="pdfs") {
   Text(sales.size.toString()+" recorded transaction(s) available.",color=Color(0xFFCBD5E1),modifier=Modifier.padding(vertical=12.dp))
   val chosenDay=selectedDayMillis?.let{java.text.SimpleDateFormat("EEEE, dd MMM yyyy",java.util.Locale.getDefault()).format(java.util.Date(it))}
   OutlinedButton(onClick={
    val today=java.util.Calendar.getInstance()
    android.app.DatePickerDialog(context,{_,year,month,day->
     val picked=java.util.Calendar.getInstance().apply{set(java.util.Calendar.DAY_OF_MONTH,1);set(java.util.Calendar.YEAR,year);set(java.util.Calendar.MONTH,month);set(java.util.Calendar.DAY_OF_MONTH,day);set(java.util.Calendar.HOUR_OF_DAY,0);set(java.util.Calendar.MINUTE,0);set(java.util.Calendar.SECOND,0);set(java.util.Calendar.MILLISECOND,0)}
     selectedDayMillis=picked.timeInMillis
    },today.get(java.util.Calendar.YEAR),today.get(java.util.Calendar.MONTH),today.get(java.util.Calendar.DAY_OF_MONTH)).apply{datePicker.maxDate=System.currentTimeMillis()}.show()
   },enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(chosenDay==null)"SELECT A DATE" else "DATE: "+chosenDay)}
   Button(onClick={selectedDayMillis?.let{export("selected",it)}},enabled=!busy&&selectedDayMillis!=null,modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Text("SAVE SELECTED-DAY PDF")}
   listOf("daily" to "DAILY PDF","weekly" to "WEEKLY PDF","monthly" to "MONTHLY PDF","yearly" to "YEARLY PDF").forEach { (period,label) -> Button(onClick={export(period)},enabled=!busy,modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Text(label)} }
   Text("Each report contains only your transactions in that period. Your original sales remain unchanged.",color=Color(0xFF9EABC2),fontSize=11.sp,modifier=Modifier.padding(top=8.dp))
  } else {
   OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("REFRESH TRANSACTIONS")}
   Text("VISIBLE TRANSACTIONS: "+sales.size,color=Color(0xFFB8C8FF),fontWeight=FontWeight.Bold,modifier=Modifier.padding(vertical=10.dp))
   if(sales.isEmpty()) Text("No sales transactions found.",color=Color(0xFF9EABC2),modifier=Modifier.padding(12.dp))
   sales.forEach { sale -> Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) { Column(Modifier.padding(14.dp)) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text(sale.id,color=Color.White,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));Text(sale.status,color=Color(0xFF9CB5FF),fontSize=10.sp) }
    Text(sale.customer,color=Color(0xFFB8C2D4),fontSize=13.sp);if(sale.date.isNotBlank())Text(sale.date,color=Color(0xFF8491A8),fontSize=10.sp)
    if(sale.lineSummary.isNotBlank())Text(sale.lineSummary,color=Color(0xFFB8C2D4),fontSize=12.sp)
    Text(sale.currency+" "+String.format(java.util.Locale.US,"%.2f",sale.total),color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold)
    if(sale.paymentSummary.isNotBlank())Text(sale.paymentSummary,color=Color(0xFF9EABC2),fontSize=11.sp)
    OutlinedButton(onClick={scope.launch{busy=true;try{val loaded=if(sale.status.startsWith("PROVISIONAL")){val rate=readCachedPosSnapshot(context,user.branch)?.exchangeRate?:1.0;val payload=readOfflineCashierQueue(context,user).firstOrNull{runCatching{offlineReceiptFromPayload(it,user,user.branch,rate).id==sale.id}.getOrDefault(false)}?:throw IOException("The provisional sale is no longer in the local queue.");offlineReceiptFromPayload(payload,user,user.branch,rate)}else reprintCashierReceipt(token,sale.id);receipt=loaded;historyReceiptNumber=readReceiptNumberOverride(context,user.id,loaded.id).ifBlank{loaded.id};message=if(sale.status.startsWith("PROVISIONAL"))"Local provisional receipt. Not server verified." else "Receipt retrieved from production."}catch(e:Exception){message=e.message?:"Receipt could not be retrieved."}finally{busy=false}}},enabled=!busy&&(sale.status.startsWith("PROVISIONAL")||hasValidatedNetwork(context)),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(busy)"PLEASE WAIT…" else if(sale.status.startsWith("PROVISIONAL"))"VIEW LOCAL RECEIPT" else "REPRINT RECEIPT · ONLINE ONLY")}
   } } }
   receipt?.let { r -> Surface(color=Color(0xFF0A1647),shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(top=12.dp)){Column(Modifier.padding(16.dp)){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("RECEIPT PREVIEW",color=Color(0xFFB8C8FF),fontWeight=FontWeight.Bold);TextButton(onClick={receipt=null}){Text("CLOSE")}}
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
     Image(painterResource(zw.co.wimbrooke.nativeapp.R.drawable.wimbrooke_logo),contentDescription="Wimbrooke Investments logo",modifier=Modifier.width(112.dp).height(75.dp),contentScale=ContentScale.Fit)
     Text("Wimbrooke Investments",color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold)
     OutlinedTextField(value=historyReceiptNumber,onValueChange={value->val cleaned=value.take(64);historyReceiptNumber=cleaned;saveReceiptNumberOverride(context,user.id,r.id,cleaned)},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Receipt number (cashier editable)")})
     Text("Printed number only; original sale record and server transaction ID are unchanged.",color=Color(0xFFFFD180),fontSize=9.sp)
    }
    if(r.date.isNotBlank())Text(r.date,color=Color(0xFFCBD5E1),fontSize=11.sp);Text("Customer: "+r.customer,color=Color.White,fontSize=12.sp)
    if(r.customerPhone.isNotBlank())Text("Phone: "+r.customerPhone,color=Color(0xFFCBD5E1),fontSize=10.sp);if(r.customerAddress.isNotBlank())Text("Address: "+r.customerAddress,color=Color(0xFFCBD5E1),fontSize=10.sp)
    if(r.branch.isNotBlank())Text("Branch: "+r.branch,color=Color(0xFFCBD5E1),fontSize=11.sp);if(r.cashier.isNotBlank())Text("Cashier: "+r.cashier,color=Color(0xFFCBD5E1),fontSize=10.sp)
    Divider(color=Color(0xFF475569),modifier=Modifier.padding(vertical=8.dp));r.lines.forEach{line->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(line.name,color=Color.White,fontSize=12.sp);Text(line.quantity+" "+line.unit+" × "+String.format(java.util.Locale.US,"%.2f",line.unitPrice),color=Color(0xFFCBD5E1),fontSize=10.sp)};Text(String.format(java.util.Locale.US,"%.2f",line.total),color=Color.White,fontSize=12.sp)}}
    Divider(color=Color(0xFF475569),modifier=Modifier.padding(vertical=8.dp));Text("Subtotal: "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.subtotal),color=Color(0xFFCBD5E1),fontSize=11.sp);r.payments.forEach{payment->Text(payment.mode+" · "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",payment.amount),color=Color(0xFFCBD5E1),fontSize=11.sp)}
    Text("TOTAL  "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.total),color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold)
    Text("STATUS: "+r.status,color=Color(0xFFB8C8FF),fontSize=10.sp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
     val outputReceipt=r.copy(id=historyReceiptNumber.trim().ifBlank{r.id})
     OutlinedButton(onClick={try{pendingHistoryReceiptPdf=createCashierReceiptPdf(context,outputReceipt);historyReceiptPdfLauncher.launch("Wimbrooke-Receipt-"+outputReceipt.id+".pdf")}catch(e:Exception){message=e.message?:"Receipt PDF could not be prepared."}},modifier=Modifier.weight(1f)){Text("SAVE RECEIPT PDF")}
     Button(onClick={scope.launch{try{printCashierReceiptToConnectedPrinter(context,outputReceipt);message="Receipt data sent to connected thermal printer."}catch(e:Exception){message=e.message?:"Thermal printer could not receive the receipt."}}},modifier=Modifier.weight(1f)){Text("THERMAL PRINT")}
      OutlinedButton(onClick={try{printCashierReceipt(context,outputReceipt);message="Receipt sent to Android print service."}catch(e:Exception){message=e.message?:"Could not open Android printing."}},modifier=Modifier.weight(1f)){Text("ANDROID PRINT")}
    }
   }} }
  }
 }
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
private fun visibleNotifications(context:android.content.Context,user:StaffUser,rows:List<NativeNotificationRow>):List<NativeNotificationRow> {
 val cleared=readClearedNotificationIds(context,user)
 return rows.filter{it.id.isBlank()||it.id !in cleared}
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
 return capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
  capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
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
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp)) {
  TextButton(onClick=onBack){Text("‹ BACK TO WORKSPACE")}
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Text("BRANCH TRANSFERS",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold)
   TextButton(onClick={refresh()},enabled=!busy){Text("REFRESH")}
  }
  Text(user.branch.ifBlank{"All permitted branches"},color=Color(0xFF9EABC2),fontSize=12.sp)
  Text(message,color=Color(0xFFB8C2D4),fontSize=12.sp,modifier=Modifier.padding(vertical=8.dp))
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
   Surface(color=Card,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(vertical=8.dp)) {
    Column(Modifier.padding(14.dp)) {
     Text("NEW TRANSFER",color=Color.White,fontWeight=FontWeight.Bold)
     Text("Send goods to another branch for receiving confirmation.",color=Color(0xFF9EABC2),fontSize=11.sp,modifier=Modifier.padding(top=3.dp,bottom=10.dp))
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
       Text(row.first.name+" · "+row.first.type+" · "+row.second+" "+row.first.uom,color=Color.White,fontSize=11.sp,modifier=Modifier.weight(1f))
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
     Text("Offline drafts do not reserve stock or create official transfers. Only the server can confirm and reserve stock.",color=Color(0xFF9EABC2),fontSize=10.sp,modifier=Modifier.padding(top=7.dp))
    }
   }
  }
  if(offlineDrafts.isNotEmpty()) {
   Text("SAVED TRANSFER DRAFTS — NOT SENT",color=Color(0xFFFFD180),fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp))
   Text("These drafts are stored only on this device. They have no official transfer number and have not moved stock.",color=Color(0xFFFFD180),fontSize=11.sp)
   offlineDrafts.forEach { saved ->
    Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)) {
     Column(Modifier.padding(12.dp)) {
      Text(saved.fromBranch+"  →  "+saved.toBranch,color=Color.White,fontWeight=FontWeight.Bold)
      Text(saved.createdAt+" · "+saved.status.replace('_',' '),color=if(saved.status=="CHECK_REQUIRED")Color(0xFFFFD180) else Color(0xFF9EABC2),fontSize=10.sp)
      if(saved.status=="CHECK_REQUIRED")Text("Check the official transfer history before retrying. Do not submit this draft again until you confirm the official list.",color=Color(0xFFFFD180),fontSize=10.sp)
      saved.lines.forEach { line -> Text(line.name+" · "+line.quantity+" "+line.unit,color=Color(0xFFCBD5E1),fontSize=12.sp) }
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
  if(transfers.isEmpty()&&!busy) Text("No transfers found.",color=Color(0xFF9EABC2),modifier=Modifier.padding(16.dp))
  transfers.forEach { transfer ->
   val status=transfer.status.uppercase()
   val canProcess=hasValidatedNetwork(context)&&status=="IN_TRANSIT"&&(user.role=="admin"||(user.role=="accountant"&&user.branch==transfer.toBranch))
   Surface(color=Card,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(vertical=6.dp)) {
    Column(Modifier.padding(14.dp)) {
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
      Text("TRANSFER "+transfer.id,color=Color.White,fontWeight=FontWeight.Bold,fontSize=13.sp,modifier=Modifier.weight(1f))
      Text(status.replace('_',' '),color=if(status=="IN_TRANSIT")Color(0xFFFFD166) else Color(0xFF9EABC2),fontSize=10.sp,fontWeight=FontWeight.Bold)
     }
     Text(transfer.fromBranch+"  →  "+transfer.toBranch,color=Color(0xFFB8C8FF),fontSize=13.sp,modifier=Modifier.padding(top=5.dp))
     transfer.lines.forEach { line ->
      Row(Modifier.fillMaxWidth().padding(top=6.dp),horizontalArrangement=Arrangement.SpaceBetween) {
       Text(line.name+" · "+line.type,color=Color(0xFFCBD5E1),fontSize=12.sp,modifier=Modifier.weight(1f))
       Text(line.quantity+" "+line.unit,color=Color.White,fontSize=12.sp)
      }
     }
     Text("Sent by "+transfer.createdBy+" · "+transfer.createdAt,color=Color(0xFF8491A8),fontSize=10.sp,modifier=Modifier.padding(top=8.dp))
     if(transfer.receivedBy.isNotBlank()) Text("Received by "+transfer.receivedBy,color=Color(0xFF86EFAC),fontSize=10.sp)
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
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp)){
  TextButton(onClick=onBack){Text("‹ BACK TO WORKSPACE")}
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("NOTIFICATIONS",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold);TextButton(onClick={refresh()},enabled=!busy){Text("REFRESH")}}
  Text(message,color=Color(0xFF9EABC2),fontSize=12.sp)
  if(rows.isNotEmpty()) { Spacer(Modifier.height(6.dp)); OutlinedButton(onClick={showClearConfirmation=true},enabled=!busy){Text("CLEAR NOTIFICATIONS ON THIS DEVICE")} }
  val unread=rows.count{!it.isRead}
  if(unread>0){Spacer(Modifier.height(8.dp));OutlinedButton(onClick={scope.launch{if(!hasValidatedNetwork(context)){message="Connect to the internet to mark notifications as read.";return@launch};busy=true;try{markNativeNotificationRead(token,all=true);rows=visibleNotifications(context,user,loadNativeNotifications(token));saveNotificationCache(context,user,rows);message="All visible notifications marked as read on the server."}catch(e:Exception){message=e.message?:"Could not update read status."}finally{busy=false}}},enabled=!busy&&hasValidatedNetwork(context)){Text("MARK ALL READ ($unread)")}}
  Spacer(Modifier.height(12.dp))
  if(rows.isEmpty())Text("No notifications in the saved account history.",color=Color(0xFF9EABC2),modifier=Modifier.padding(12.dp))
  rows.forEach{item->Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Column(Modifier.padding(14.dp)){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text(item.title.ifBlank{"Notification"},color=Color.White,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f));if(!item.isRead)Text("NEW",color=Color(0xFF9CB5FF),fontSize=10.sp,fontWeight=FontWeight.Bold)}
   if(item.message.isNotBlank())Text(item.message,color=Color(0xFFB8C2D4),fontSize=13.sp)
   if(item.createdAt.isNotBlank())Text(item.createdAt,color=Color(0xFF8491A8),fontSize=10.sp)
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
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp)) {
  TextButton(onClick=onBack){Text("‹ BACK TO WORKSPACE")}
  Text("LOW STOCK",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold)
  Text("Branch: "+snapshot.branch,color=Color(0xFF9EABC2),fontSize=12.sp)
  Text("Items at or below their minimum stock level (default minimum: 5).",color=Color(0xFFB8C2D4),fontSize=12.sp,modifier=Modifier.padding(top=5.dp,bottom=14.dp))
   Text(if(isOffline)"OFFLINE — using the last saved branch catalogue. Stock may have changed since it was saved." else "Using the branch catalogue loaded from the server.",color=if(isOffline)Color(0xFFFFD180)else Color(0xFF9EABC2),fontSize=11.sp,modifier=Modifier.padding(bottom=12.dp))
  if(lowItems.isEmpty()) {
   Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth()) {
    Text("No low-stock items found in the loaded catalogue.",color=Color(0xFFB8C2D4),modifier=Modifier.padding(16.dp))
   }
  }
  lowItems.forEach { item ->
   Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) {
    Column(Modifier.padding(14.dp)) {
     Text(item.name,color=Color.White,fontWeight=FontWeight.SemiBold)
     Text("Available: "+item.stock+" "+item.uom+"  ·  Minimum: "+item.minStock+" "+item.uom,color=Color(0xFFB8C2D4),fontSize=12.sp)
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
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp)){