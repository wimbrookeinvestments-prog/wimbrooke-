package zw.co.wimbrooke.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

private val Ink = Color(0xFF090D16)
private val Card = Color(0xFF101827)
private val Accent = Color(0xFF0022EE)
private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
private val jsonType = "application/json; charset=utf-8".toMediaType()

data class StaffUser(val id:String,val username:String,val email:String,val fullName:String,val role:String,val title:String,val branch:String)
data class CatalogueItem(val id:String,val name:String,val type:String,val uom:String,val price:Double,val stock:Double)
data class PosSnapshot(val branch:String,val branches:List<String>,val items:List<CatalogueItem>,val exchangeRate:Double)

class MainActivity : ComponentActivity() {
 private val prefs by lazy {
  val key = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
  EncryptedSharedPreferences.create(this,"wimbrooke_session",key,
   EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
   EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
 }
 override fun onCreate(savedInstanceState:Bundle?) {
  super.onCreate(savedInstanceState)
  setContent {
   MaterialTheme(colorScheme=darkColorScheme(primary=Accent,background=Ink,surface=Card,onSurface=Color.White)) {
    WimbrookeApp({prefs.getString("token",null)},{prefs.edit().putString("token",it).apply()},{prefs.edit().remove("token").apply()})
   }
  }
 }
}

@Composable
private fun WimbrookeApp(loadToken:()->String?,saveToken:(String)->Unit,clearToken:()->Unit) {
 val scope= rememberCoroutineScope()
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

 suspend fun prepareWorkspace(accessToken:String,staff:StaffUser) {
  if(staff.role=="admin") {
   val available=withContext(Dispatchers.IO){getPosState(accessToken,null)}
   branches=available.branches
   selectedBranch=null
   branchError=null
  } else {
   selectedBranch=staff.branch.takeIf{it.isNotBlank()}
   if(selectedBranch!=null) posSnapshot=withContext(Dispatchers.IO){getPosState(accessToken,selectedBranch)}
  }
 }
 LaunchedEffect(Unit) {
  val saved=withContext(Dispatchers.IO){loadToken()}
  if(saved!=null) try {
   val restored=withContext(Dispatchers.IO){getCurrentUser(saved)}
   token=saved; user=restored
   prepareWorkspace(saved,restored)
  } catch(e:Exception) {
   withContext(Dispatchers.IO){clearToken()}
   token=null; user=null
   message=e.message ?: "Session expired. Please sign in again."
  }
  loading=false
 }
 when {
  loading -> StatusScreen("Restoring secure session…")
  user!=null && token!=null && user!!.role=="admin" && selectedBranch==null ->
   BranchSelectionScreen(branches,branchError,busy,{branch ->
    scope.launch {
     busy=true
     try {
      posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,branch)}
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
  user!=null && token!=null && posSnapshot!=null && (user!!.role=="admin" || activeModule=="POS & Catalogue" || activeModule=="POS & Sales") -> NativePosScreen(user!!,posSnapshot!!,token!!,{ scope.launch { try { posSnapshot=withContext(Dispatchers.IO){getPosState(token!!,selectedBranch ?: user!!.branch)} } catch(_:Exception) {} } },{
   scope.launch {
    busy=true
    try { withContext(Dispatchers.IO){logout(token!!)} } catch(_:Exception) {}
    withContext(Dispatchers.IO){clearToken()}
    token=null; user=null; branches=emptyList(); selectedBranch=null
    identifier=""; password=""; message="You have signed out."; busy=false
   }
  })
  user!=null && token!=null && posSnapshot!=null && activeModule=="My Sales & History" && user!!.role=="worker" -> NativeCashierSalesHistoryScreen(token!!,{activeModule=null},{activeModule="POS & Catalogue"})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Notifications" -> NativeNotificationsScreen(token!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null && activeModule=="Stock Requests" && user!!.role=="worker" -> NativeCashierStockRequestsScreen(token!!,{activeModule=null})
  user!=null && token!=null && posSnapshot!=null -> NativeWorkspaceScreen(user!!,activeModule,{activeModule=it},{activeModule=null},{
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
  val items=(0 until array.length()).mapNotNull { idx ->
   val item=array.optJSONObject(idx) ?: return@mapNotNull null
   if(!item.optBoolean("active",true) || !item.optBoolean("saleable",true) || item.optBoolean("internalUse",false)) return@mapNotNull null
   CatalogueItem(item.optString("id"),item.optString("name"),item.optString("type","ITEM"),item.optString("uom","each"),item.optDouble("price",0.0),item.optDouble("stock",0.0))
  }
  PosSnapshot(state.optString("activeBranch",branch.orEmpty()),branchNames,items,state.optDouble("exchangeRateZiGPerUSD",state.optJSONObject("currencySettings")?.optDouble("exchangeRateZiGPerUSD",50.0) ?: 50.0))
 }
}

private fun parseUser(o:JSONObject)=StaffUser(
 o.optString("id"),o.optString("username"),o.optString("email"),
 o.optString("fullName",o.optString("full_name")),o.optString("role").lowercase(),
 o.optString("title"),o.optString("branch")
)
private fun <T> request(req:Request,parse:(String)->T):T {
 http.newCall(req).execute().use { res ->
  val body=res.body?.string().orEmpty()
  if(!res.isSuccessful) {
   val error=try{JSONObject(body).optString("error")}catch(_:Exception){""}
   throw IOException(if(error.isNotBlank())error else "Server request failed ("+res.code+").")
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
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/auth/logout").header("Authorization","Bearer "+token).post("{}".toRequestBody(jsonType)).build()
 request(req){Unit}
}


@Composable
private fun NativePosScreen(user:StaffUser,snapshot:PosSnapshot,token:String,onSaleAccepted:()->Unit,onSignOut:()->Unit) {
 val scope= rememberCoroutineScope()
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
 var requestId by remember { mutableStateOf(java.util.UUID.randomUUID().toString()) }
 var acceptedReceipt by remember { mutableStateOf<NativeReceipt?>(null) }
 val visible=snapshot.items.filter { it.name.contains(query,true)||it.uom.contains(query,true) }
 val rate=snapshot.exchangeRate.takeIf{it>0.0} ?: 50.0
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
   TextButton(onClick=onSignOut){Text("SIGN OUT")}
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
  if(checkout) {
   TextButton(onClick={if(!submitting)checkout=false}){Text("‹ BACK TO CATALOGUE")}
   Text("PAYMENT CONFIRMATION",color=Color.White,fontSize=19.sp,fontWeight=FontWeight.Bold)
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
    if(cart.isEmpty()) statusMessage="Add at least one item."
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
       acceptedReceipt=submitNativeCashierSale(token,cart,currency,rate,customerName,customerPhone,customerAddress,legs,requestId)
       statusMessage="Sale accepted by production. Receipt "+(acceptedReceipt?.id ?: "")+" is confirmed."
       cart=emptyList();requestId=java.util.UUID.randomUUID().toString();checkout=false;onSaleAccepted()
      } catch(e:Exception) { statusMessage=e.message ?: "Sale was not confirmed. Retry safely when connected." }
      finally { submitting=false }
     }
    }
   },enabled=!submitting,modifier=Modifier.fillMaxWidth().height(50.dp)) {
    Text(if(submitting)"PLEASE WAIT…" else "VERIFY PAYMENT & COMPLETE SALE",fontWeight=FontWeight.Bold)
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
    Button(onClick={checkout=true;statusMessage=null;requestId=java.util.UUID.randomUUID().toString()},enabled=cart.isNotEmpty(),modifier=Modifier.weight(1f)){Text("CHECKOUT")}
   }
  } else {
   Text("Checkout for this role is not connected yet.",color=Color(0xFF8491A8),fontSize=11.sp)
  }
  }
  acceptedReceipt?.let { r ->
   Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(top=10.dp)) {
    Column(Modifier.padding(12.dp)) {
     Text("PROFESSIONAL RECEIPT PREVIEW",color=Color(0xFFB8C8FF),fontWeight=FontWeight.Bold)
     Text("Wimbrooke Investments",color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold)
     Text("RECEIPT #: "+r.id,color=Color(0xFFCBD5E1),fontSize=11.sp)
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
     Text("Receipt printing and PDF export are not connected yet.",color=Color(0xFF9EABC2),fontSize=10.sp,modifier=Modifier.padding(top=6.dp))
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
   Box(Modifier.background(Color.White,RoundedCornerShape(50)).padding(horizontal=18.dp,vertical=10.dp)){Text("WP",color=Card,fontSize=30.sp,fontWeight=FontWeight.Black)}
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

@Composable
private fun WorkspaceScreen(user:StaffUser,onSignOut:()->Unit) {
 val role=when(user.role){"admin"->"Administrator";"manager"->"Manager";"accountant"->"Accountant";"worker"->"Cashier";else->"Staff"}
 val modules=when(user.role) {
  "admin"->listOf("POS & Catalogue","Ledgers & Accounts","Currency & Exchange Rate","Quotations & Invoices","Accounting & Finance","Orders & Vouchers","Payroll","Staff & Activity","Stock Requests","Branch Transfers","Reports & Analytics","Customer Database","Supplier Database","Bluetooth Devices")
  "manager"->listOf("POS & Sales","Branch Transfers","Stock Requests","Reports")
  "accountant"->listOf("Accountant Dashboard","Branch Transfers","Reports & Analytics")
  "worker"->listOf("POS & Catalogue","Quotations & Invoices","My Sales & History","Stock Requests","Low Stock","Bluetooth Devices","Branch Transfers","Notifications")
  else->emptyList()
 }
 Column(Modifier.fillMaxSize().background(Ink).padding(20.dp)) {
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Column(Modifier.weight(1f)){Text("Wimbrooke Investments",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold);Text(role,color=Color(0xFF9EABC2),fontSize=13.sp)}
   TextButton(onClick=onSignOut){Text("SIGN OUT")}
  }
  Spacer(Modifier.height(18.dp))
  Text(user.fullName.ifBlank{user.username},color=Color.White,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
  if(user.branch.isNotBlank()) Text("Assigned branch: "+user.branch,color=Color(0xFF9EABC2),fontSize=12.sp)
  Spacer(Modifier.height(20.dp))
  Text("WORKSPACE",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
  Spacer(Modifier.height(10.dp))
  modules.forEach { Surface(Modifier.fillMaxWidth().padding(vertical=4.dp),color=Card,shape=RoundedCornerShape(12.dp)){Text(it,Modifier.padding(16.dp),color=Color.White,fontWeight=FontWeight.Medium)} }
  Spacer(Modifier.height(12.dp))
  Text("Native production authentication is connected. These module entries are navigation placeholders; the production data screens and workflows are not complete yet.",color=Color(0xFF8491A8),fontSize=12.sp)
 }
}
private data class CashierSaleRow(val id:String,val date:String,val customer:String,val total:Double,val currency:String,val status:String,val paymentSummary:String,val lineSummary:String)
private data class NativeReceiptLine(val name:String,val quantity:String,val unit:String,val unitPrice:Double,val total:Double)
private data class NativeReceiptPayment(val mode:String,val amount:Double)
private data class NativeReceipt(val id:String,val date:String,val customer:String,val branch:String,val currency:String,val total:Double,val status:String,val cashier:String,val lines:List<NativeReceiptLine>,val payments:List<NativeReceiptPayment>,val customerPhone:String="",val customerAddress:String="",val subtotal:Double=0.0,val exchangeRate:Double=1.0)


private suspend fun submitNativeCashierSale(token:String,cart:List<Pair<CatalogueItem,Double>>,currency:String,exchangeRate:Double,customerName:String,customerPhone:String,customerAddress:String,payments:List<Pair<String,Double>>,requestId:String):NativeReceipt = withContext(Dispatchers.IO) {
 if(cart.isEmpty()) throw IOException("Add sale items before checkout.")
 if(payments.isEmpty() || payments.size>2) throw IOException("Select one or two payment methods.")
 val lines=org.json.JSONArray()
 cart.forEach { (item,qty) -> lines.put(JSONObject().put("id",item.id).put("qty",qty)) }
 val legs=org.json.JSONArray()
 payments.forEach { (mode,amount) -> legs.put(JSONObject().put("mode",mode).put("amount",Math.round(amount*100.0)/100.0)) }
 val payload=JSONObject().put("lines",lines).put("payments",legs).put("customerName",customerName.trim()).put("customerPhone",customerPhone.trim()).put("customerAddress",customerAddress.trim()).put("currency",currency).put("docType","CASH RECEIPT").put("clientRequestId",requestId)
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/cashier/sales").header("Authorization","Bearer "+token).header("Idempotency-Key",requestId).post(payload.toString().toRequestBody(jsonType)).build()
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
  NativeReceipt(sale.optString("id"),sale.optString("date"),sale.optString("customer",customerName.ifBlank{"Walk-in Customer"}),sale.optString("branch"),sale.optString("currency",currency),sale.optDouble("total"),sale.optString("status","PAID"),sale.optString("cashierName",sale.optString("cashierUsername")),receiptLines,receiptPayments,sale.optString("customerPhone",customerPhone),sale.optString("customerAddress",customerAddress),sale.optDouble("subtotal",receiptLines.sumOf{it.total}),sale.optDouble("exchangeRate",exchangeRate))
 }
}

private suspend fun loadCashierSales(token:String):List<CashierSaleRow> = withContext(Dispatchers.IO) {
 val req=Request.Builder().url(BuildConfig.API_BASE_URL+"api/cashier/sales").header("Authorization","Bearer "+token).get().build()
 request(req) { raw ->
  val array=JSONObject(raw).optJSONArray("sales") ?: org.json.JSONArray()
  (0 until array.length()).mapNotNull { i ->
   val o=array.optJSONObject(i) ?: return@mapNotNull null
   val payments=o.optJSONArray("payments") ?: org.json.JSONArray()
   val paymentText=(0 until payments.length()).mapNotNull { p -> payments.optJSONObject(p)?.let { it.optString("mode")+" "+it.optDouble("amount").toString() } }.joinToString(" · ")
   val lines=o.optJSONArray("lines") ?: org.json.JSONArray()
   val lineText=(0 until lines.length()).mapNotNull { p -> lines.optJSONObject(p)?.let { it.optString("name",it.optString("itemName"))+" × "+it.optString("qty",it.optString("quantity")) } }.joinToString(", ")
   CashierSaleRow(o.optString("id"),o.optString("date"),o.optString("customer","Walk-in customer"),o.optDouble("total"),o.optString("currency","USD"),o.optString("status","PAID"),paymentText,lineText)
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

@Composable
private fun NativeCashierSalesHistoryScreen(token:String,onBack:()->Unit,onNewSale:()->Unit) {
 val scope= rememberCoroutineScope()
 var sales by remember { mutableStateOf<List<CashierSaleRow>>(emptyList()) }
 var receipt by remember { mutableStateOf<NativeReceipt?>(null) }
 var busy by remember { mutableStateOf(false) }
 var message by remember { mutableStateOf("Only your own cashier transactions are shown here.") }
 fun refresh() { scope.launch { busy=true; try { sales=loadCashierSales(token); message="Sales history updated." } catch(e:Exception) { message=e.message ?: "Could not load sales history." } finally { busy=false } } }
 LaunchedEffect(token) { refresh() }
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp)) {
  TextButton(onClick=onBack){Text("‹ BACK TO WORKSPACE")}
  Text("MY SALES & HISTORY",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold)
  Text(message,color=Color(0xFF9EABC2),fontSize=12.sp)
  Spacer(Modifier.height(12.dp))
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
   Button(onClick=onNewSale,modifier=Modifier.weight(1f)){Text("NEW SALE")}
   OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.weight(1f)){Text("REFRESH")}
  }
  Spacer(Modifier.height(14.dp))
  receipt?.let { r ->
   Surface(color=Color(0xFF0A1647),shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
      Text("RECEIPT PREVIEW",color=Color(0xFFB8C8FF),fontSize=12.sp,fontWeight=FontWeight.Bold)
      TextButton(onClick={receipt=null}){Text("CLOSE")}
     }
     Text("Wimbrooke Investments",color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold)
     Text("Receipt: "+r.id,color=Color(0xFFCBD5E1),fontSize=12.sp)
     if(r.date.isNotBlank()) Text(r.date,color=Color(0xFFCBD5E1),fontSize=11.sp)
     Text("Customer: "+r.customer,color=Color.White,fontSize=12.sp)
     if(r.customerPhone.isNotBlank()) Text("Phone: "+r.customerPhone,color=Color(0xFFCBD5E1),fontSize=10.sp)
     if(r.customerAddress.isNotBlank()) Text("Address: "+r.customerAddress,color=Color(0xFFCBD5E1),fontSize=10.sp)
     if(r.branch.isNotBlank()) Text("Branch: "+r.branch,color=Color(0xFFCBD5E1),fontSize=11.sp)
     if(r.cashier.isNotBlank()) Text("Cashier: "+r.cashier,color=Color(0xFFCBD5E1),fontSize=10.sp)
     Divider(color=Color(0xFF475569),modifier=Modifier.padding(vertical=8.dp))
     r.lines.forEach { line ->
      Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
       Column(Modifier.weight(1f)) {
        Text(line.name,color=Color.White,fontSize=12.sp)
        Text(line.quantity+" "+line.unit+" × "+String.format(java.util.Locale.US,"%.2f",line.unitPrice),color=Color(0xFFCBD5E1),fontSize=10.sp)
       }
       Text(String.format(java.util.Locale.US,"%.2f",line.total),color=Color.White,fontSize=12.sp)
      }
     }
     Divider(color=Color(0xFF475569),modifier=Modifier.padding(vertical=8.dp))
     Text("Subtotal: "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.subtotal),color=Color(0xFFCBD5E1),fontSize=11.sp)
     r.payments.forEach { payment -> Text(payment.mode+" · "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",payment.amount),color=Color(0xFFCBD5E1),fontSize=11.sp) }
     Text("TOTAL  "+r.currency+" "+String.format(java.util.Locale.US,"%.2f",r.total),color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=10.dp))
     Text("Status: "+r.status,color=Color(0xFFB8C8FF),fontSize=11.sp)
     Text("Server receipt retrieved. Printing and PDF export are still being connected.",color=Color(0xFFCBD5E1),fontSize=10.sp,modifier=Modifier.padding(top=8.dp))
    }
   }
   Spacer(Modifier.height(12.dp))
  }
  Surface(color=Color(0xFF0A1647),shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()) {
   Column(Modifier.padding(16.dp)) {
    Text("RECORDED TRANSACTIONS",color=Color(0xFFB8C8FF),fontSize=11.sp,fontWeight=FontWeight.Bold)
    Text(sales.size.toString(),color=Color.White,fontSize=28.sp,fontWeight=FontWeight.Bold)
    Text("Your visible sales",color=Color(0xFFCBD5E1),fontSize=12.sp)
   }
  }
  Spacer(Modifier.height(12.dp))
  if(sales.isEmpty()) Text("No sales transactions found.",color=Color(0xFF9EABC2),modifier=Modifier.padding(12.dp))
  sales.forEach { sale ->
   Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) {
    Column(Modifier.padding(14.dp)) {
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
      Text(sale.id,color=Color.White,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
      Text(sale.status,color=Color(0xFF9CB5FF),fontSize=10.sp,fontWeight=FontWeight.Bold)
     }
     Text(sale.customer,color=Color(0xFFB8C2D4),fontSize=13.sp)
     if(sale.date.isNotBlank()) Text(sale.date,color=Color(0xFF8491A8),fontSize=10.sp)
     if(sale.lineSummary.isNotBlank()) Text(sale.lineSummary,color=Color(0xFFB8C2D4),fontSize=12.sp)
     Text(sale.currency+" "+String.format(java.util.Locale.US,"%.2f",sale.total),color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold)
     if(sale.paymentSummary.isNotBlank()) Text(sale.paymentSummary,color=Color(0xFF9EABC2),fontSize=11.sp)
     OutlinedButton(onClick={
      scope.launch {
       busy=true
       try { receipt=reprintCashierReceipt(token,sale.id); message="Receipt retrieved from production and recorded in the audit history." }
       catch(e:Exception) { message=e.message ?: "Receipt could not be retrieved. Reconnect and try again." }
       finally { busy=false }
      }
     },enabled=!busy,modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(busy)"PLEASE WAIT…" else "REPRINT RECEIPT")}
    }
   }
  }
 }
}

private data class NativeNotificationRow(val id:String,val title:String,val message:String,val createdAt:String,val isRead:Boolean)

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

@Composable
private fun NativeNotificationsScreen(token:String,onBack:()->Unit) {
 val scope= rememberCoroutineScope()
 var rows by remember { mutableStateOf<List<NativeNotificationRow>>(emptyList()) }
 var busy by remember { mutableStateOf(false) }
 var message by remember { mutableStateOf("Notifications are private to your signed-in account.") }
 fun refresh() { scope.launch { busy=true; try { rows=loadNativeNotifications(token); message="Notifications updated." } catch(e:Exception) { message=e.message ?: "Could not load notifications." } finally { busy=false } } }
 LaunchedEffect(token) { refresh() }
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp)) {
  TextButton(onClick=onBack){Text("‹ BACK TO WORKSPACE")}
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Text("NOTIFICATIONS",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold)
   TextButton(onClick={refresh()},enabled=!busy){Text("REFRESH")}
  }
  Text(message,color=Color(0xFF9EABC2),fontSize=12.sp)
  val unread=rows.count{!it.isRead}
  if(unread>0) {
   Spacer(Modifier.height(8.dp))
   OutlinedButton(onClick={scope.launch { busy=true; try { markNativeNotificationRead(token,all=true); rows=loadNativeNotifications(token);message="All visible notifications marked as read." } catch(e:Exception) { message=e.message ?: "Could not update read status." } finally { busy=false } }},enabled=!busy){Text("MARK ALL READ ($unread)")}
  }
  Spacer(Modifier.height(12.dp))
  if(rows.isEmpty()) Text("No notifications.",color=Color(0xFF9EABC2),modifier=Modifier.padding(12.dp))
  rows.forEach { item ->
   Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) {
    Column(Modifier.padding(14.dp)) {
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
      Text(item.title.ifBlank{"Notification"},color=Color.White,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
      if(!item.isRead) Text("NEW",color=Color(0xFF9CB5FF),fontSize=10.sp,fontWeight=FontWeight.Bold)
     }
     if(item.message.isNotBlank()) Text(item.message,color=Color(0xFFB8C2D4),fontSize=13.sp)
     if(item.createdAt.isNotBlank()) Text(item.createdAt,color=Color(0xFF8491A8),fontSize=10.sp)
     if(!item.isRead && item.id.isNotBlank()) TextButton(onClick={scope.launch { busy=true; try { markNativeNotificationRead(token,id=item.id); rows=loadNativeNotifications(token) } catch(e:Exception) { message=e.message ?: "Could not mark notification read." } finally { busy=false } }},enabled=!busy){Text("MARK AS READ")}
    }
   }
  }
 }
}

private data class StockRequestRow(val id:String,val itemName:String,val quantity:Double,val unit:String,val priority:String,val status:String)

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
private fun NativeCashierStockRequestsScreen(token:String,onBack:()->Unit) {
 val scope= rememberCoroutineScope()
 var rows by remember { mutableStateOf<List<StockRequestRow>>(emptyList()) }
 var itemName by remember { mutableStateOf("") }
 var quantity by remember { mutableStateOf("1") }
 var unit by remember { mutableStateOf("each") }
 var priority by remember { mutableStateOf("NORMAL") }
 var reason by remember { mutableStateOf("") }
 var busy by remember { mutableStateOf(false) }
 var message by remember { mutableStateOf("Your requests are linked to your assigned branch.") }
 fun refresh() { scope.launch { busy=true; try { rows=loadCashierStockRequests(token); message="Requests updated." } catch(e:Exception) { message=e.message ?: "Could not load requests." } finally { busy=false } } }
 LaunchedEffect(token) { refresh() }
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(18.dp)) {
  TextButton(onClick=onBack){Text("‹ BACK TO WORKSPACE")}
  Text("STOCK REQUESTS",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold)
  Text(message,color=Color(0xFF9EABC2),fontSize=12.sp)
  Spacer(Modifier.height(14.dp))
  OutlinedTextField(itemName,{itemName=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Item name")})
  Spacer(Modifier.height(8.dp))
  OutlinedTextField(quantity,{quantity=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
  Spacer(Modifier.height(8.dp))
  OutlinedTextField(unit,{unit=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Unit (e.g. each, box, kg)")})
  Spacer(Modifier.height(8.dp))
  Text("Priority",color=Color(0xFFB8C2D4),fontSize=12.sp)
  Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) { listOf("NORMAL","HIGH","URGENT").forEach { p -> FilterChip(selected=priority==p,onClick={priority=p},label={Text(p)}) } }
  OutlinedTextField(reason,{reason=it},Modifier.fillMaxWidth(),label={Text("Reason (optional)")},minLines=2)
  Spacer(Modifier.height(10.dp))
  Button(onClick={
   val qty=quantity.toDoubleOrNull()
   if(itemName.trim().length<2 || qty==null || !qty.isFinite() || qty<=0.0 || qty>1000000.0) message="Enter an item name and a valid quantity."
   else scope.launch { busy=true; try { createCashierStockRequest(token,itemName,qty,unit,priority,reason); itemName="";quantity="1";reason="";rows=loadCashierStockRequests(token);message="Stock request submitted. Awaiting management action." } catch(e:Exception) { message=e.message ?: "Request could not be submitted." } finally { busy=false } }
  },enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(busy)"PLEASE WAIT…" else "SUBMIT STOCK REQUEST")}
  Spacer(Modifier.height(18.dp))
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) { Text("MY REQUESTS",color=Color.White,fontWeight=FontWeight.Bold); TextButton(onClick={refresh()},enabled=!busy){Text("REFRESH")} }
  if(rows.isEmpty()) Text("No stock requests found.",color=Color(0xFF9EABC2),modifier=Modifier.padding(12.dp))
  rows.forEach { requestRow ->
   Surface(color=Card,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)) {
    Column(Modifier.padding(13.dp)) {
     Text(requestRow.itemName,color=Color.White,fontWeight=FontWeight.SemiBold)
     Text(requestRow.quantity.toString()+" "+requestRow.unit+" · "+requestRow.priority,color=Color(0xFFB8C2D4),fontSize=12.sp)
     Text(requestRow.status.replace('_',' '),color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
    }
   }
  }
 }
}

@Composable
private fun NativeWorkspaceScreen(user:StaffUser,activeModule:String?,onOpen:(String)->Unit,onBack:()->Unit,onSignOut:()->Unit) {
 val role=when(user.role){"admin"->"Administrator";"manager"->"Manager";"accountant"->"Accountant";"worker"->"Cashier";else->"Staff"}
 val modules=when(user.role) {
  "manager"->listOf("POS & Sales","Branch Transfers","Stock Requests","Reports","Notifications")
  "accountant"->listOf("Accountant Dashboard","Branch Transfers","Reports & Analytics","Notifications")
  "worker"->listOf("POS & Catalogue","Quotations & Invoices","My Sales & History","Stock Requests","Low Stock","Bluetooth Devices","Branch Transfers")
  else->emptyList()
 }
 Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(20.dp)) {
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   Column(Modifier.weight(1f)){Text("Wimbrooke Investments",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold);Text(role,color=Color(0xFF9EABC2),fontSize=13.sp)}
   TextButton(onClick=onSignOut){Text("SIGN OUT")}
  }
  Spacer(Modifier.height(18.dp))
  Text(user.fullName.ifBlank{user.username},color=Color.White,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
  if(user.branch.isNotBlank()) Text("Assigned branch: "+user.branch,color=Color(0xFF9EABC2),fontSize=12.sp)
  Spacer(Modifier.height(20.dp))
  if(activeModule==null) {
   Text("WORKSPACE",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
   modules.forEach { module ->
    Surface(Modifier.fillMaxWidth().padding(vertical=5.dp),color=Card,shape=RoundedCornerShape(12.dp),onClick={onOpen(module)}) {
     Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
      Text(module,color=Color.White,fontWeight=FontWeight.Medium)
      Text("OPEN  ›",color=Color(0xFF9EABC2),fontSize=11.sp,fontWeight=FontWeight.Bold)
     }
    }
   }
  } else {
   TextButton(onClick=onBack){Text("‹ BACK TO WORKSPACE")}
   Text(activeModule.uppercase(),color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold)
   Spacer(Modifier.height(12.dp))
   Surface(color=Card,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
     Text("Connected workspace",color=Color.White,fontWeight=FontWeight.SemiBold)
     Spacer(Modifier.height(6.dp))
     Text("This section is being connected to its verified production API workflow. No live records have been changed.",color=Color(0xFFB8C2D4),fontSize=13.sp)
    }
   }
  }
 }
}

@Composable
private fun StatusScreen(message:String) {
 Box(Modifier.fillMaxSize().background(Ink),contentAlignment=Alignment.Center) {
  Column(horizontalAlignment=Alignment.CenterHorizontally){Text("Wimbrooke Investments",color=Color.White,fontWeight=FontWeight.Bold,fontSize=20.sp);Spacer(Modifier.height(16.dp));CircularProgressIndicator(color=Accent);Spacer(Modifier.height(12.dp));Text(message,color=Color(0xFF9EABC2))}
 }
}
