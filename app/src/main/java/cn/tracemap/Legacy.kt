package cn.tracemap

import android.webkit.*
import org.json.*

/** One-time, offline read of the 2.0 origin. Never attaches the WebView to the UI. */
fun Dashboard.migrate(activity:Main){
 if(prefs.getBoolean("migrated",false))return
 if(!java.io.File(activity.dataDir,"app_webview").isDirectory){prefs.edit().putBoolean("migrated",true).apply();return}
 val old=runCatching{WebView(activity)}.getOrNull()?:return
 var disposed=false
 val owner=activity.lifecycle
 val cleanup=object:androidx.lifecycle.DefaultLifecycleObserver{
  override fun onDestroy(owner:androidx.lifecycle.LifecycleOwner){
   if(!disposed){disposed=true;old.destroy()}
   owner.lifecycle.removeObserver(this)
  }
 }
 owner.addObserver(cleanup)
 old.settings.apply{javaScriptEnabled=true;domStorageEnabled=true;allowFileAccess=false;allowContentAccess=false;blockNetworkLoads=true}
 old.webViewClient=object:WebViewClient(){
  override fun onPageFinished(view:WebView,url:String){
   view.evaluateJavascript("({records:JSON.parse(localStorage.routes||'[]'),theme:localStorage.theme,interval:localStorage.interval,save:localStorage.save,motion:localStorage.motion})"){raw->
    runCatching{
     val data=JSONObject(raw)
     val list=data.getJSONArray("records")
     val valid=List(list.length()){list.getJSONObject(it)}.filter{it.has("dest")&&it.has("hops")&&it.has("stats")&&it.has("series")}
     if(!prefs.contains("history")&&valid.isNotEmpty()){
      records=valid.take(20)
      prefs.edit().putString("history",JSONArray(records).toString()).apply()
     }
     if(!prefs.contains("appearance")){
      appearance=when(data.optString("theme")){"dark"->2;"light"->1;else->0}
      interval=data.optInt("interval",3).takeIf{it in listOf(3,10,30)}?:3
      save=data.optString("save")!="false";motion=data.optString("motion")!="false";store()
     }
     prefs.edit().putBoolean("migrated",true).apply()
    }
    cleanup.onDestroy(activity)
   }
  }
 }
 old.loadDataWithBaseURL("https://appassets.androidplatform.net/index.html","<html></html>","text/html","UTF-8",null)
}
