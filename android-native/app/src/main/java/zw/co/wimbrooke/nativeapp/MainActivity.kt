package zw.co.wimbrooke.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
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

 LaunchedEffect(Unit) {
  val saved=withContext(Dispatchers.IO){loadToken()}
  if(saved!=null) try {
   val restored=withContext(Dispatchers.IO){getCurrentUser(saved)}
   token=saved; user=restored
  } catch(e:Exception) {
   withContext(Dispatchers.IO){clearToken()}
   message=e.message ?: "Session expired. Please sign in again."
  }
  loading=false
 }
 when {
  loading -> StatusScreen("Restoring secure session…")
  user!=null && token!=null -> WorkspaceScreen(user!!,{
   scope.launch {
    busy=true
    try { withContext(Dispatchers.IO){logout(token!!)} } catch(_:Exception) {}
    withContext(Dispatchers.IO){clearToken()}
    token=null; user=null; identifier=""; password=""; message="You have signed out."; busy=false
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
    } catch(e:Exception) { message=e.message ?: "Unable to sign in. Check your connection." }
    finally { busy=false }
   }
  }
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
  "worker"->listOf("POS & Catalogue","Quotations & Invoices","My Sales & History","Stock Requests","Low Stock","Bluetooth Devices","Branch Transfers")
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
@Composable
private fun StatusScreen(message:String) {
 Box(Modifier.fillMaxSize().background(Ink),contentAlignment=Alignment.Center) {
  Column(horizontalAlignment=Alignment.CenterHorizontally){Text("Wimbrooke Investments",color=Color.White,fontWeight=FontWeight.Bold,fontSize=20.sp);Spacer(Modifier.height(16.dp));CircularProgressIndicator(color=Accent);Spacer(Modifier.height(12.dp));Text(message,color=Color(0xFF9EABC2))}
 }
}
