package cn.tracemap

import android.content.Context
import java.io.DataInputStream
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.*

data class Estimate(val city:String,val lat:Double,val lon:Double){
 val country get()=city.takeLast(2)
 fun valid()=country.matches(Regex("[A-Z]{2}")) && city.length>3 && lat in -90.0..90.0 && lon in -180.0..180.0 && (lat!=0.0||lon!=0.0)
 fun km(other:Estimate):Int{
  val phi=Math.toRadians(lat);val psi=Math.toRadians(other.lat)
  val a=sin((phi-psi)/2).pow(2)+cos(phi)*cos(psi)*sin(Math.toRadians(lon-other.lon)/2).pow(2)
  return (12742*asin(sqrt(a.coerceIn(0.0,1.0)))).roundToInt()
 }
}
data class Location(val point:Estimate?,val label:String,val note:String,val quality:String,val alternate:Estimate?)
private val anycast=setOf("1.1.1.1","1.0.0.1","1.1.1.2","1.0.0.2","1.1.1.3","1.0.0.3","8.8.8.8","8.8.4.4","9.9.9.9","149.112.112.112","208.67.222.222","208.67.220.220")
fun resolveLocation(ip:String,local:Estimate?,remote:Estimate?,network:String,mode:Int,asn:String):Location{
 val a=local?.takeIf{it.valid()&&mode!=2}
 val b=remote?.takeIf{it.valid()&&mode!=0}
 val sources=listOfNotNull(a?.let{"DB-IP · ${it.city}"},b?.let{"ipwho.is · ${it.city}"},network.takeIf{it.isNotBlank()}?.let{"GeoIP · $it"}).joinToString("\n")
 val distance=if(a!=null&&b!=null)a.km(b) else null
 val single=a?:b
 val mainland=network.contains("中国大陆")
 val conflict=(distance!=null&&(a!!.country!=b!!.country||distance>50)) ||
  (mainland&&single!=null&&single.country!="CN")
 val info=when{
  ip in anycast -> "Anycast 多地部署" to "仅示意数据库位置，实际接入城市未知"
  conflict -> "位置有冲突" to "候选位置有分歧，未确认实际城市"
  single==null -> "城市未知" to "没有可用的城市坐标"
  distance!=null -> "两库坐标接近" to "地图采用 ipwho.is 城市估算"
  else -> "单库估算" to if(mode==1)"另一来源未提供可用城市" else "仅代表城市范围"
 }
 val uncertain=conflict||ip in anycast
 val point=if(uncertain)a?:b else b?:a
 val note=listOfNotNull(sources.takeIf{it.isNotBlank()},distance?.let{"两库相距约 $it km"},info.second).joinToString("\n")
 return Location(point,listOfNotNull(point?.city?:network.ifBlank{"未确定城市"},asn.takeIf{it.isNotBlank()}).joinToString(" · "),note,info.first,if(uncertain&&a!=null)b else null)
}
internal fun loadRanges(file:java.io.File):List<LongArray> = runCatching{
 require(file.length() in 12L..720012L)
 DataInputStream(file.inputStream().buffered()).use{f->
  val tables=List(3){
   val count=f.readInt()
   require(count in 0..30000)
   val data=LongArray(count*2){f.readInt().toLong() and 0xffffffffL}
   for(i in data.indices step 2)require(data[i]<=data[i+1]&&(i==0||data[i]>data[i-1]))
   data
  }
  require(f.read()==-1)
  tables
 }
}.getOrDefault(emptyList())
class Geo(context:Context){
 private val ranges=if(!enabled(context,"networks.bin")) emptyList() else loadRanges(context.getFileStreamPath("networks.bin"))
 private val city:ByteBuffer?=runCatching{
  check(enabled(context,"cities.geo"))
  context.openFileInput("cities.geo").channel.use{channel->
   require(channel.size() in 16..250000000L)
   channel.map(FileChannel.MapMode.READ_ONLY,0,channel.size()).also{require(it.getInt(0)==0x47454f31&&it.getInt(4) in 16..it.limit()&&it.getInt(4)%8==0)}
  }
 }.getOrNull()
 private fun number(ip:String)=ip.split('.').fold(0L){n,s->n*256+s.toInt()}
 private fun matches(a:LongArray,v:Long):Boolean{
  var l=0;var r=a.size/2
  while(l<r){val m=(l+r)/2;if(a[2*m]<=v)l=m+1 else r=m}
  return l>0&&a[2*l-1]>=v
 }
 fun network(ip:String):String{
  if(ranges.isEmpty())return ""
  val v=number(ip)
  return listOf("中国大陆","Cloudflare","Google").filterIndexed{i,_->matches(ranges[i],v)}.joinToString(" · ")
 }
 fun lookup(ip:String):Estimate?{
  val f=city?.duplicate()?:return null
  val v=number(ip);val idx=f.getInt(4)
  var l=1;var r=idx/8
  while(l<r){val m=(l+r)/2;if((f.getInt(m*8).toLong() and 0xffffffffL)<=v)l=m+1 else r=m}
  if(l==1)return null
  val off=f.getInt((l-1)*8+4);if(off<0||off>f.limit()-idx-10)return null
  f.position(idx+off)
  val lat=f.float.toDouble();val lon=f.float.toDouble()
  val len=f.short.toInt() and 65535;if(len>f.remaining()||len>4096)return null
  val bytes=ByteArray(len)
  f.get(bytes)
  return Estimate(String(bytes,Charsets.UTF_8),lat,lon)
 }
}
