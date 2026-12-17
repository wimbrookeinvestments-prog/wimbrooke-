package com.wimbrooke.app;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import androidx.security.crypto.*;
import org.json.*;
import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

public class MainActivity extends Activity {
 static final String URL="https://wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev/";
 static final int BT_REQ=91;
 WebView web; android.content.SharedPreferences store; BluetoothSocket socket; BluetoothDevice printer;
 final UUID spp=UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(Color.rgb(9,13,22));getWindow().setNavigationBarColor(Color.BLACK);
  try{MasterKey k=new MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build();store=EncryptedSharedPreferences.create(this,"wp_secure",k,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);}catch(Exception e){store=getSharedPreferences("wp_secure",0);}
  FrameLayout root=new FrameLayout(this);root.setBackgroundColor(Color.rgb(9,13,22));setContentView(root);
  LinearLayout splash=new LinearLayout(this);splash.setGravity(Gravity.CENTER);splash.setOrientation(LinearLayout.VERTICAL);ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.wimbrooke_logo);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);splash.addView(logo,new LinearLayout.LayoutParams((int)(getResources().getDisplayMetrics().widthPixels*.82),(int)(getResources().getDisplayMetrics().widthPixels*.58)));ProgressBar p=new ProgressBar(this);LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(54,54);pp.topMargin=28;splash.addView(p,pp);root.addView(splash,new FrameLayout.LayoutParams(-1,-1));
  web=new WebView(this);WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setDatabaseEnabled(true);s.setLoadsImagesAutomatically(true);s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);s.setSupportZoom(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setCacheMode(WebSettings.LOAD_DEFAULT);CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,true);web.addJavascriptInterface(new Bridge(),"WimbrookeOffline");web.setWebChromeClient(new WebChromeClient());web.setWebViewClient(new WebViewClient(){public void onPageFinished(WebView v,String u){root.removeView(splash);}public boolean shouldOverrideUrlLoading(WebView v,String u){Uri x=Uri.parse(u);String h=x.getHost();if(h!=null&&(h.equals("wimbrooke-enterprise-api.wimbrooke-investments-pvt-ltd.workers.dev")||false))return false;try{startActivity(new Intent(Intent.ACTION_VIEW,x));}catch(Exception ignored){}return true;}});root.addView(web,new FrameLayout.LayoutParams(-1,-1));web.loadUrl(URL);
 }
 boolean online(){try{ConnectivityManager c=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);Network n=c.getActiveNetwork();NetworkCapabilities q=n==null?null:c.getNetworkCapabilities(n);return q!=null&&q.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&q.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);}catch(Exception e){return false;}}
 JSONObject result(boolean ok,String error){JSONObject j=new JSONObject();try{j.put("ok",ok);if(error!=null)j.put("error",error);}catch(Exception ignored){}return j;}
 String derive(String p,byte[] salt)throws Exception{PBEKeySpec s=new PBEKeySpec(p.toCharArray(),salt,210000,256);byte[] b=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(s).getEncoded();s.clearPassword();return Base64.encodeToString(b,Base64.NO_WRAP);}
 boolean btPerm(){return Build.VERSION.SDK_INT<31||(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==0&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==0);}
 public class Bridge {
  @JavascriptInterface public boolean isOnline(){return online();}
  @JavascriptInterface public boolean saveSession(String user,String token){try{store.edit().putString("user",user).putString("token",token).apply();return true;}catch(Exception e){return false;}}
  @JavascriptInterface public String readSession(){try{String u=store.getString("user",null),t=store.getString("token",null);if(u==null||t==null)return "null";JSONObject j=new JSONObject();j.put("user",new JSONObject(u));j.put("token",t);return j.toString();}catch(Exception e){return "null";}}
  @JavascriptInterface public void clearSession(){store.edit().remove("user").remove("token").remove("login").remove("salt").remove("hash").apply();}
  @JavascriptInterface public boolean saveOfflineCredential(String id,String pass){try{byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);store.edit().putString("login",id.trim().toLowerCase(Locale.ROOT)).putString("salt",Base64.encodeToString(salt,2)).putString("hash",derive(pass,salt)).apply();return true;}catch(Exception e){return false;}}
  @JavascriptInterface public boolean verifyOfflineCredential(String id,String pass){try{String s=store.getString("salt",null),h=store.getString("hash",null);return s!=null&&h!=null&&id.trim().toLowerCase(Locale.ROOT).equals(store.getString("login",""))&&h.equals(derive(pass,Base64.decode(s,2)));}catch(Exception e){return false;}}
  @JavascriptInterface public String queueScopedChange(String branch,String op,String type,String record,String payload,String rev){try{JSONArray a=new JSONArray(store.getString("outbox","[]"));JSONObject row=new JSONObject();row.put("id",UUID.randomUUID().toString());row.put("branch",branch);row.put("operation",op);row.put("entityType",type);row.put("recordId",record);row.put("payload",new JSONObject(payload));row.put("revision",rev);row.put("createdAt",System.currentTimeMillis());for(int i=a.length()-1;i>=0;i--){JSONObject x=a.optJSONObject(i);if(x!=null&&branch.equals(x.optString("branch"))&&type.equals(x.optString("entityType"))&&record.equals(x.optString("recordId")))a.remove(i);}a.put(row);store.edit().putString("outbox",a.toString()).apply();return row.getString("id");}catch(Exception e){return "";}}
  @JavascriptInterface public String pendingScopedOutbox(String branch,int limit){try{JSONArray a=new JSONArray(store.getString("outbox","[]")),o=new JSONArray();for(int i=0;i<a.length()&&o.length()<Math.max(1,limit);i++){JSONObject x=a.optJSONObject(i);if(x!=null&&branch.equals(x.optString("branch")))o.put(x);}return o.toString();}catch(Exception e){return "[]";}}
  @JavascriptInterface public boolean acknowledgeScopedMutation(String branch,String id,String rev){try{JSONArray a=new JSONArray(store.getString("outbox","[]")),o=new JSONArray();boolean removed=false;for(int i=0;i<a.length();i++){JSONObject x=a.optJSONObject(i);if(x==null)continue;/* The web client passes the server updatedAt revision here, not the local outbox revision. Each queued replacement receives a fresh UUID, so branch+ID is the safe stale-ack guard. */boolean same=branch.equals(x.optString("branch"))&&id.equals(x.optString("id"));if(same&&!removed){removed=true;continue;}o.put(x);}if(removed)store.edit().putString("outbox",o.toString()).apply();return removed;}catch(Exception e){return false;}}
  @JavascriptInterface public String getScopedApiResponse(String branch,String path){return store.getString("cache:"+branch+":"+path,null);}
  @JavascriptInterface public boolean cacheScopedApiResponse(String branch,String path,String data){try{store.edit().putString("cache:"+branch+":"+path,data).apply();return true;}catch(Exception e){return false;}}
  @JavascriptInterface public String downloadPdf(String data,String name){try{byte[] b=Base64.decode(data,Base64.DEFAULT);String n=name.replaceAll("[^A-Za-z0-9._-]","_");if(!n.toLowerCase(Locale.ROOT).endsWith(".pdf"))n+=".pdf";ContentValues v=new ContentValues();v.put(MediaStore.Downloads.DISPLAY_NAME,n);v.put(MediaStore.Downloads.MIME_TYPE,"application/pdf");if(Build.VERSION.SDK_INT>=29)v.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Wimbrooke");Uri u=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);if(u==null)throw new IOException("Cannot create PDF");OutputStream o=getContentResolver().openOutputStream(u);o.write(b);o.close();JSONObject j=result(true,null);j.put("uri",u.toString());return j.toString();}catch(Exception e){return result(false,e.getMessage()).toString();}}
  @JavascriptInterface public boolean openPdf(String uri){try{final Uri file=Uri.parse(uri);runOnUiThread(()->{try{Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(file,"application/pdf");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(i);}catch(Exception ignored){}});return true;}catch(Exception e){return false;}}
  @JavascriptInterface public boolean scheduleNotificationCheck(){return true;}
  @JavascriptInterface public boolean isSupported(){return BluetoothAdapter.getDefaultAdapter()!=null;}
  @JavascriptInterface public boolean hasPermissions(){return btPerm();}
  @JavascriptInterface public String requestPermissions(){runOnUiThread(()->{if(Build.VERSION.SDK_INT>=31)MainActivity.this.requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT},BT_REQ);});return result(true,null).toString();}
  @JavascriptInterface public String startDiscovery(){try{BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter();if(a==null)return result(false,"Bluetooth unavailable").toString();if(!btPerm())return result(false,"Bluetooth permissions required").toString();if(!a.isEnabled())return result(false,"Turn on Bluetooth").toString();if(a.isDiscovering())a.cancelDiscovery();a.startDiscovery();return result(true,null).toString();}catch(Exception e){return result(false,e.getMessage()).toString();}}
  @JavascriptInterface public String getDevices(){try{JSONArray a=new JSONArray();BluetoothAdapter b=BluetoothAdapter.getDefaultAdapter();if(b!=null&&btPerm())for(BluetoothDevice d:b.getBondedDevices()){JSONObject j=new JSONObject();j.put("name",d.getName());j.put("address",d.getAddress());a.put(j);}JSONObject j=new JSONObject();j.put("devices",a);j.put("ok",true);return j.toString();}catch(Exception e){return "{\"devices\":[]}";}}
  @JavascriptInterface public String connect(String address){try{BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter();if(a==null||!btPerm())return result(false,"Bluetooth permission required").toString();BluetoothDevice d=a.getRemoteDevice(address);BluetoothSocket s=d.createRfcommSocketToServiceRecord(spp);s.connect();socket=s;printer=d;return result(true,null).toString();}catch(Exception e){return result(false,e.getMessage()).toString();}}
  @JavascriptInterface public String disconnect(){try{if(socket!=null)socket.close();}catch(Exception ignored){}socket=null;printer=null;return result(true,null).toString();}
  @JavascriptInterface public String getStatus(){JSONObject j=result(true,null);try{j.put("connected",socket!=null&&socket.isConnected());j.put("name",printer==null?"":printer.getName());}catch(Exception ignored){}return j.toString();}
  @JavascriptInterface public String printReceiptHtml(String html,String paper,String width){try{if(socket==null||!socket.isConnected())return result(false,"Connect a Bluetooth printer first").toString();String t=html.replaceAll("(?i)<(br|/p|/div|/tr|/h[1-6])[^>]*>","\n").replaceAll("(?i)<[^>]+>","").replace("&nbsp;"," ").replace("&amp;","&").replace("&lt;","<").replace("&gt;",">").trim();OutputStream o=socket.getOutputStream();o.write(new byte[]{27,64});o.write(t.getBytes("UTF-8"));o.write(new byte[]{10,10,10,29,86,0});o.flush();return result(true,null).toString();}catch(Exception e){return result(false,e.getMessage()).toString();}}
 }
 @Override public void onBackPressed(){if(web!=null&&web.canGoBack())web.goBack();else new AlertDialog.Builder(this).setMessage("Exit Wimbrooke?").setNegativeButton("Stay",null).setPositiveButton("Exit",(d,w)->finish()).show();}
}
