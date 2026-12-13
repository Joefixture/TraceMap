package cn.tracemap

import android.app.*
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.*
import org.json.JSONObject

private const val CHANNEL="trace_progress"
private const val ID=270
private const val STOP="cn.tracemap.STOP"
internal fun isMi()=listOf(Build.MANUFACTURER,Build.BRAND).any{it.lowercase() in setOf("xiaomi","redmi","poco")}

class TraceService:Service(){
 private val d get()=(application as TraceAppState).dashboard
 private val manager by lazy{getSystemService(NotificationManager::class.java)}
 private var last=0L
 override fun onBind(intent:Intent?)=null
 override fun onCreate(){
  super.onCreate()
  manager.createNotificationChannel(NotificationChannel(CHANNEL,"追踪进度",NotificationManager.IMPORTANCE_LOW).apply{setShowBadge(false)})
 }
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  if(intent?.action==STOP){
   if(d.running&&intent.getLongExtra("session",-1)==d.session)d.toggle()
   if(!d.running)stopSelf()
   return START_NOT_STICKY
  }
  try{
   if(!d.running){stopSelfResult(startId);return START_NOT_STICKY}
   startForeground(ID,progress())
   d.service=this
   if(!manager.areNotificationsEnabled()||manager.getNotificationChannel(CHANNEL)?.importance==0)
    d.serviceWarning="通知已关闭，可在设置中开启进度提醒"
  }catch(e:RuntimeException){
   d.serviceWarning="无法开启后台服务，请保持应用在前台"
   stopSelf()
  }
  return START_NOT_STICKY
 }
 override fun onDestroy(){
  ui.removeCallbacks(tail)
  if(d.service===this)d.service=null
  stopForeground(STOP_FOREGROUND_REMOVE)
  super.onDestroy()
 }
 private val ui=Handler(Looper.getMainLooper())
 private val tail=Runnable{refresh(true)}
 fun refresh(force:Boolean=false){
  ui.removeCallbacks(tail)
  if(!d.running||d.service!==this)return
  val now=SystemClock.elapsedRealtime()
  if(!force&&now-last<900){ui.postDelayed(tail,900-(now-last));return}
  last=now
  runCatching{manager.notify(ID,progress())}
 }
 private fun progress():Notification{
  val title=(if(d.mtr)"MTR" else "路径追踪")+" · "+d.dest.ifBlank{d.host.trim()}.take(64)
  val label=d.state+(d.series.lastOrNull()?.let{" · 上轮 "+it.fmt()+" ms"}?:"")
  val chip=Regex("第 (\\d+) 跳").find(d.state)?.let{"第"+it.groupValues[1]+"跳"}?:"追踪中"
  val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
  val open=PendingIntent.getActivity(this,0,Intent(this,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),flags)
  val stop=PendingIntent.getService(this,1,Intent(this,TraceService::class.java).setAction(STOP).putExtra("session",d.session),flags)
  val action=Notification.Action.Builder(Icon.createWithResource(this,android.R.drawable.ic_menu_close_clear_cancel),"停止",stop).build()
  val b=Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.trace_status)
   .setContentTitle(title).setContentText(label).setCategory(Notification.CATEGORY_PROGRESS)
   .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open).addAction(action)
   .setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(false)
  if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
  if(d.focusMode){
   if(Build.VERSION.SDK_INT>=36&&runCatching{manager.canPostPromotedNotifications()}.getOrDefault(false)){
    b.addExtras(Bundle().apply{putBoolean("android.requestPromotedOngoing",true)})
    b.setShortCriticalText(chip)
   }
   if(isMi())b.addExtras(miExtras(title,label,chip,action))
  }
  return b.build()
 }
 private fun miExtras(title:String,label:String,chip:String,action:Notification.Action):Bundle{
  val key="miui.focus.pic_imageText"
  val picture=JSONObject().put("type",1).put("pic",key)
  val text=JSONObject().put("frontTitle","径图").put("title",chip).put("content",label)
  val left=JSONObject().put("type",1).put("picInfo",picture).put("textInfo",text)
  val island=JSONObject().put("islandProperty",1)
   .put("bigIslandArea",JSONObject().put("imageTextInfoLeft",left).put("picInfo",picture))
   .put("smallIslandArea",JSONObject().put("picInfo",picture))
  val param=JSONObject().put("protocol",1).put("business","network_diagnostics")
   .put("ticker",chip).put("tickerPic",key).put("enableFloat",false).put("islandFirstFloat",false)
   .put("updatable",true).put("filterWhenNoPermission",false).put("param_island",island)
   .put("baseInfo",JSONObject().put("type",2).put("title",title).put("content",label))
   .put("hintInfo",JSONObject().put("type",1).put("title","停止").put("actionInfo",JSONObject().put("action","miui.focus.action_stop")))
  return Bundle().apply{
   putBundle("miui.focus.pics",Bundle().apply{putParcelable(key,Icon.createWithResource(this@TraceService,R.drawable.route_icon))})
   putBundle("miui.focus.actions",Bundle().apply{putParcelable("miui.focus.action_stop",action)})
   putString("miui.focus.param",JSONObject().put("param_v2",param).toString())
  }
 }
}
