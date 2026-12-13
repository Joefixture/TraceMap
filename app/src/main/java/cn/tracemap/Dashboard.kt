package cn.tracemap

import android.os.*
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import org.json.*
import java.util.Locale
import kotlin.math.*

data class Hop(val n:Int,val ip:String,val time:String,val status:String,val city:String="",val lat:Double?=null,val lon:Double?=null,val note:String="",val quality:String="",val alternate:Estimate?=null,val asn:String="",val ptr:String=""){
 val uncertain get()=quality.contains("冲突")||quality.contains("Anycast")
 val name get()=city.substringBefore(" · ")
 val reached get()=listOf("已到达","已建立连接","目标返回").any(status::contains)
 val delay get()=time.filter{it.isDigit()||it=='.'}.toDoubleOrNull()?.takeIf{it in 0.0..4000.0}
 fun json()=JSONObject().put("asn",asn).put("ptr",ptr).put("n",n).put("ip",ip).put("status",status).put("time",time).put("city",city).put("note",note).put("quality",quality).put("alt",alternate?.let{JSONArray(listOf(it.city,it.lat,it.lon))}).put("pos",if(lat==null)null else JSONArray(listOf(lat,lon)))
}
private fun JSONArray.estimate()=Estimate(optString(0),optDouble(1),optDouble(2)).takeIf{it.valid()}
private fun Hop.terminal(target:String)=reached||ip.isNotEmpty()&&ip==target
private val Hop.silent get()=ip.isBlank()&&!status.contains("不可达")&&!status.contains("拒绝")
internal fun List<Hop>.visibleRoute(target:String,finished:Boolean=true):List<Hop>{
 val end=indexOfFirst{it.terminal(target)}
 val route=when{
  end>=0->take(end+1)
  !finished->this
  else->dropLastWhile{it.silent}
 }
 // Keep raw TTLs for location callbacks. Group only consecutive, identical, addressless refusals.
 return buildList {
  var i=0
  while(i<route.size){
   val first=route[i++]
   val start=i
   if(first.ip.isBlank()&&first.status.contains("拒绝")){
    while(i<route.size&&route[i].ip.isBlank()&&route[i].status==first.status)i++
   }
   add(if(i==start)first else first.copy(status=first.status+" · 第 ${first.n}–${route[i-1].n} 跳"))
  }
 }
}
internal fun publishedRoute(previous:List<Hop>,pending:List<Hop>,round:Int,complete:Boolean,target:String)=
 if(round>0&&!complete)previous else pending.visibleRoute(target,complete)

internal fun citySource(source:Int,explicit:Boolean)=if(source==2&&!explicit)1 else source
fun Double.fmt()=String.format(Locale.US,"%.1f",this)
data class Sample(val sent:Int=0,val received:Int=0,val ip:String="",val changed:Int=0,val count:Int=0,val min:Double=0.0,val max:Double=0.0,val sum:Double=0.0){
 fun add(h:Hop):Sample{
  val t=h.delay
  return copy(sent=sent+1,received=received+if(h.ip.isEmpty())0 else 1,ip=h.ip.ifEmpty{ip},
   changed=changed+if(ip.isNotEmpty()&&h.ip.isNotEmpty()&&h.ip!=ip)1 else 0,
   count=count+if(t==null)0 else 1,min=if(t==null)min else if(count==0)t else min(min,t),max=max(max,t?:0.0),sum=sum+(t?:0.0))
 }
 fun line()="$received/$sent 回应  ·  未回应 ${((sent-received)*100.0/sent).roundToInt()}%"+if(changed>0)"  ·  IP 变化 $changed 次" else ""
 fun range()=if(count==0)"" else "最低 ${min.fmt()}   平均 ${(sum/count).fmt()}   最高 ${max.fmt()} ms"
 fun json()=JSONObject().put("sent",sent).put("received",received).put("ip",ip).put("changed",changed).put("count",count).put("min",min).put("max",max).put("sum",sum)
}
class Dashboard(val app:TraceAppState){
 val prefs=app.getSharedPreferences("trace",0)
 val handler=Handler(Looper.getMainLooper())
 var page by mutableIntStateOf(0)
 var host by mutableStateOf("1.1.1.1")
 val packs=OfflinePacks(app)
 var mapView=mutableStateOf<Camera?>(null)
 val streets=mutableStateOf(false)
 val remoteByHop=mutableStateMapOf<Pair<Int,String>,Boolean>()
 private fun resetMap(){baseline=emptyList();comparing=false;mapView.value=null;streets.value=false;remoteByHop.clear()}
 var geo by mutableStateOf(prefs.getBoolean("geoEnabled",true) && !(prefs.getInt("source",2)==0&&!packs.city.active))
 var source by mutableIntStateOf(prefs.getInt("source",if(packs.city.active)1 else 2).coerceIn(0,2))
 // Older installs with a city pack may already have chosen online explicitly.
 var explicitSource=prefs.getBoolean("sourceChosen",packs.city.installed&&prefs.contains("source"))
 fun chooseSource(mode:Int){
  explicitSource=true
  source=mode
  store()
 }
 var six by mutableStateOf(false)
 var rdns by mutableStateOf(prefs.getBoolean("ptr",false))
 var colorDelay by mutableStateOf(prefs.getBoolean("colorDelay",false))
 var baseline by mutableStateOf<List<Hop>>(emptyList())
 var comparing by mutableStateOf(false)
 var query by mutableStateOf("")
 var inputError by mutableStateOf("")
 var notificationVersion by mutableIntStateOf(0)
 fun resumeNotifications(){notificationVersion++;service?.refresh(true)}
 fun validate():Boolean{
  inputError=""
  val normalized=ProbeReply.host(host)
  if(normalized==null){inputError="请输入有效的域名、网址或 IP 地址";return false}
  if(':' in normalized)six=true
  else if(normalized.all{it.isDigit()||it=='.'})six=false
  host=normalized
  return true
 }
 var mtr by mutableStateOf(false)
 var limit by mutableIntStateOf(3)
 var interval by mutableIntStateOf(prefs.getInt("interval",3))
 var appearance by mutableIntStateOf(prefs.getInt("appearance",0))
 var motion by mutableStateOf(prefs.getBoolean("motion",true))
 var save by mutableStateOf(prefs.getBoolean("save",true))
 var dynamic by mutableStateOf(prefs.getBoolean("dynamic",true))
 var running by mutableStateOf(false)
 var mapped by mutableStateOf(false)
 var dest by mutableStateOf("")
 var state by mutableStateOf("")
 var round by mutableIntStateOf(0)
 var hops by mutableStateOf(listOf<Hop>())
 var stats by mutableStateOf(mapOf<Int,Sample>())
 var series by mutableStateOf(listOf<Double?>())
 var records by mutableStateOf(load(prefs.getString("history","[]")!!))
 var selected by mutableIntStateOf(0)
 var session by mutableLongStateOf(0)
 private var next=listOf<Hop>()
 private var complete by mutableStateOf(false)
 val showingPrevious get()=running&&round>0&&!complete
 private fun List<JSONObject>.retained()=filter{it.optBoolean("pinned")}+filterNot{it.optBoolean("pinned")}.sortedByDescending{it.optLong("session")}.take(20)
 fun pin(row:JSONObject){
  records=records.map{if(it===row)JSONObject(row.toString()).put("pinned",!row.optBoolean("pinned")) else it}.retained()
  prefs.edit().putString("history",JSONArray(records).toString()).apply()
 }
 fun compare(first:JSONObject,second:JSONObject){
  if(running)return
  open(first)
  val old=hops
  open(second)
  baseline=old;comparing=true;page=1
 }
 private fun load(s:String)=runCatching{val a=JSONArray(s); (0 until a.length()).mapNotNull{a.optJSONObject(it)}.filter{it.optString("dest").isNotBlank()&&it.optJSONArray("hops")!=null}.retained()}.getOrDefault(emptyList())
 var atlas by mutableStateOf<Atlas?>(null)
 var service:TraceService?=null
 var serviceWarning by mutableStateOf("")
 var focusMode by mutableStateOf(prefs.getBoolean("promote",true))
 var licenses by mutableStateOf(false)
 private var loading=false
 fun loadAtlas(){
  if(loading||atlas!=null)return
  loading=true
  Thread{val a=runCatching{Atlas(app)}.getOrNull();handler.post{
   atlas=a;loading=false
   if(a!=null){
    fun translate(h:Hop)=if(h.lat!=null)h.copy(city=localized(h.city,a)) else h
    next=next.map(::translate);hops=hops.map(::translate)
    if(complete&&records.any{it.optLong("session")==session})record()
   }
  }}.start()
 }
 fun attach(activity:Main){
  activity.enableEdgeToEdge()
  migrate(activity)
  activity.setContent{TraceApp(this)}
 }
 fun store(){
  prefs.edit().putBoolean("ptr",rdns).putBoolean("colorDelay",colorDelay).putBoolean("sourceChosen",explicitSource).putBoolean("geoEnabled",geo).putInt("source",source).putInt("interval",interval).putBoolean("save",save).putInt("appearance",appearance)
   .putBoolean("dynamic",dynamic).putBoolean("motion",motion).apply()
 }
 private val repeatRound=Runnable{if(running)launch()}
 private fun close(){handler.removeCallbacks(repeatRound)}
 private fun stopService(){app.stopService(android.content.Intent(app,TraceService::class.java))}
 fun startBackground(){
  serviceWarning=""
  runCatching{app.startService(android.content.Intent(app,TraceService::class.java))}.onFailure{serviceWarning="后台服务启动失败，请保持应用在前台"}
 }
 fun deleteRecord(r:JSONObject){
  records=records.filterNot{it===r}
  if(r.optLong("session")==session)complete=false
  prefs.edit().putString("history",JSONArray(records).toString()).apply()
 }
 fun clearHistory(){complete=false;records=emptyList();prefs.edit().remove("history").apply()}
 private fun record(){
  if(!save||!complete)return
  val data=JSONObject().put("session",session).put("dest",dest).put("host",query).put("round",round).put("status",state)
   .put("hops",JSONArray(hops.map{it.json()})).put("series",JSONArray(series.map{it?:JSONObject.NULL}))
  val a=JSONArray()
  stats.forEach{(n,s)->a.put(n,s.json())}
  data.put("stats",a)
  if(records.any{it.optLong("session")==session&&it.optBoolean("pinned")})data.put("pinned",true)
  records=(listOf(data)+records.filter{it.optLong("session")!=session}).retained()
  prefs.edit().putString("history",JSONArray(records).toString()).apply()
 }
 fun open(data:JSONObject){
  if(running)return
  app.stopTrace();complete=false
  dest=data.optString("dest");query=data.optString("host").ifBlank{dest};host=query;six=dest.contains(":");inputError="";round=data.optInt("round");mtr=round>0
  resetMap();session=data.optLong("session");selected=0;mapped=false
  val a=data.optJSONArray("hops")?:return
  hops=(0 until min(30,a.length())).mapNotNull{i->val o=a.optJSONObject(i)?:return@mapNotNull null
   val p=o.optJSONArray("pos")?.takeIf{abs(it.optDouble(0))<=90&&abs(it.optDouble(1))<=180}
   Hop(o.optInt("n",i+1).takeIf{it in 1..30}?:return@mapNotNull null,o.optString("ip"),o.optString("time"),o.optString("status"),o.optString("city"),p?.optDouble(0),p?.optDouble(1),o.optString("note"),o.optString("quality",if(p!=null)"旧版估算" else ""),o.optJSONArray("alt")?.estimate(),o.optString("asn"),o.optString("ptr"))}
  hops=hops.distinctBy{it.n}.sortedBy{it.n}.visibleRoute(dest)
  val b=data.optJSONArray("stats")?:JSONArray()
  stats=(1 until min(31,b.length())).mapNotNull{n->b.optJSONObject(n)?.let{o->n to Sample(o.optInt("sent").coerceAtLeast(1),o.optInt("received"),o.optString("ip"),o.optInt("changed"),o.optInt("count"),o.optDouble("min",0.0),o.optDouble("max",0.0),o.optDouble("sum",0.0))}}.toMap()
  val c=data.optJSONArray("series")?:JSONArray();series=List(c.length()){if(c.isNull(it))null else c.optDouble(it).takeIf{ms->ms in 0.0..4000.0}}
  state="历史快照 · "+data.optString("status");page=0
 }
 private fun reset(){
  close();app.stopTrace();running=false;complete=false;resetMap();session=System.currentTimeMillis()
  mapped=false;selected=0;round=0;hops=emptyList();stats=emptyMap();series=emptyList();dest=""
 }
 fun demo(){
  reset();query="";state="示例数据";dest="203.0.113.9"
  hops=listOf(Hop(1,"192.168.1.1","","示例"),Hop(2,"192.0.2.1","","示例","上海",31.23,121.47),Hop(3,"","","未回应"),Hop(4,"198.51.100.2","","示例","东京",35.68,139.69),Hop(5,dest,"","已到达","新加坡",1.35,103.82))
  page=1
 }
 fun toggle(){
  if(running){close();app.stopTrace();running=false;stopService();state=if(round>0)"已停止 · 统计仅含完整轮次" else "已停止 · 部分结果";return}
  if(!validate()||packs.busy!=null)return
  reset();query=host;running=true;startBackground();launch()
 }
 private fun launch(){
  if(geo)loadAtlas()
  next=emptyList();complete=false;state="正在准备追踪"
  val mode=when{!geo->-1;packs.city.active->source;source==0->-1;else->2}
  app.startTrace(dest.ifBlank{query},mode,mtr,six,rdns&&source!=0)
 }
 fun receive(a:JSONArray){
  val n=a.optInt(1);val value=a.optString(1)
  when(a.getString(0)){
   "target"->dest=value
   "progress"->state=(if(mtr)"第 ${round+1} 轮 · " else "")+"第 $n 跳 · "+a.optString(2,"ICMP")
   "hop"->if(next.none{it.terminal(dest)})next=next+Hop(n,a.getString(2),a.getString(3),a.getString(4))
   "asn","ptr"->{
    val text=a.optString(2)
    next=next.map{if(it.n!=n)it else if(a.optString(0)=="asn")it.copy(asn=text) else it.copy(ptr=text)}
   }
   "place","missing"->{
    val h=next.getOrNull(n-1)?:return
    val raw=a.optString(4);val lat=a.optDouble(3);val lon=a.optDouble(2)
    val valid=abs(lat)<=90&&abs(lon)<=180
    val p=h.copy(city=if(valid)localized(raw,atlas) else raw,lat=if(valid)lat else null,lon=if(valid)lon else null,note=a.optString(5),quality=a.optString(6),alternate=a.optJSONArray(7)?.estimate())
    next=next.map{if(it.n==n)p else it}
   }
   "end"->{
    val omitted=next.asReversed().takeWhile{it.silent}.size
    state=value+if(omitted>0)" · 末尾 ${omitted} 跳未回应" else ""
    complete=value in listOf("已到达目标","网络报告目标不可达","已达到 30 跳上限")
    if(complete&&mtr){
     round++
     stats=stats+next.associate{it.n to (stats[it.n]?:Sample()).add(it)}
     series=(series+next.lastOrNull()?.takeIf{it.reached}?.delay).takeLast(60)
    }
    if(complete&&mtr&&(limit==0||round<limit)){
     state="第 ${round} 轮 · "+state+" · ${interval} 秒后继续"
     handler.postDelayed(repeatRound,interval*1000L)
    }
    else {running=false;stopService()}
   }
  }
  if(a.getString(0)!="progress"&&a.getString(0)!="target"){
   hops=publishedRoute(hops,next,round,complete,dest)
   if(complete)record()
  }
  if(running&&a.getString(0) in listOf("progress","end"))service?.refresh(a.getString(0)=="end")

 }
}
private val names=mapOf("Kwai Chung HK" to "葵涌","Sydney AU" to "悉尼","Mountain View US" to "山景城","Neihu District TW" to "内湖区","Washington US" to "华盛顿","Washington D.C. US" to "华盛顿","San Jose US" to "圣何塞","Hong Kong HK" to "香港","Taipei TW" to "台北","Macao MO" to "澳门","Singapore SG" to "新加坡","Hsinchu TW" to "新竹","Dongguan CN" to "东莞","Guangzhou CN" to "广州","Beijing CN" to "北京","Shanghai CN" to "上海","Shenzhen CN" to "深圳","Brisbane AU" to "布里斯班","London GB" to "伦敦","Paris FR" to "巴黎","Tokyo JP" to "东京","Nanjing CN" to "南京","Hangzhou CN" to "杭州","Marseille FR" to "马赛")
fun localized(raw:String,atlas:Atlas?):String{
 val key=raw.substringBefore(" · ")
 return (names[key]?:atlas?.cities?.get(key)?:if(atlas==null)key else key.replace(Regex(" [A-Z]{2}$"),""))+raw.removePrefix(key)
}
