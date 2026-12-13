package cn.tracemap

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import org.json.JSONObject
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

internal fun enabled(context:Context,name:String)=context.getFileStreamPath(name).isFile &&
 context.getSharedPreferences("trace",0).getBoolean("use.$name",true)

class Pack(val app:TraceAppState,val name:String,val title:String,val hash:String){
 val file=app.getFileStreamPath(name)
 var installed by mutableStateOf(file.isFile)
 var active by mutableStateOf(enabled(app,name))
 var message by mutableStateOf("")
 fun toggle(d:Dashboard,on:Boolean){
  active=on&&installed
  app.getSharedPreferences("trace",0).edit().putBoolean("use.$name",active).apply()
  app.clearGeo()
  if(this===d.packs.city){
   if(!active&&d.source==0)d.geo=false
   if(active)d.source=citySource(d.source,d.explicitSource)
   d.store()
  }
 }
 fun remove(d:Dashboard){
  if(file.exists()&&!file.delete()){message="删除失败，请重试";return}
  installed=false;toggle(d,false);message=""
 }
}

class OfflinePacks(val app:TraceAppState){
 val asn=Pack(app,"asn.idx","离线 ASN 与运营商","")
 private val prefs=app.getSharedPreferences("catalog",0)
 private val key=app.assets.open("updates.der").use{it.readBytes()}
 private val bundled=DataCatalog.verify(app.assets.open("updates.json").use{it.readBytes()},key)
 internal var catalog by mutableStateOf(runCatching{
  DataCatalog.verify(prefs.getString("signed","")!!.toByteArray(),key).takeIf{it.month>=bundled.month}
 }.getOrNull()?:bundled)
 var endpoint by mutableStateOf(prefs.getString("url","").orEmpty())
 var checking by mutableStateOf(false)
 var notice by mutableStateOf("")
 val city=Pack(app,"cities.geo","离线城市库","7a5750691a77bcd377f5a4002fc63374d15b21937e3bca5fc9a7f4328bd00a04")
 val net=Pack(app,"networks.bin","GeoIP 网段库","74b94ed8a3ba382245b11f6ae8ff3516bae4ef50388be8027a2b16dab643183b")
 var cancelling by mutableStateOf(false)
 var busy by mutableStateOf<Pack?>(null)
 private val ui=Handler(Looper.getMainLooper())
 @Volatile private var stopped=false
 @Volatile private var connection:HttpURLConnection?=null
 private val tmp=File(app.filesDir,"pack-work")
 init{if(tmp.isDirectory)tmp.deleteRecursively()}
 fun cancel(){
  cancelling=true;stopped=true;busy?.message="正在取消…"
  val c=connection
  if(c!=null)Thread{runCatching{c.disconnect()}}.start()
 }
 private fun checkActive(){if(stopped)throw InterruptedIOException()}
 private fun progress(p:Pack,s:String){checkActive();ui.post{if(busy===p&&!stopped)p.message=s}}
 private fun fetch(url:String,dest:File,limit:Long,pack:Pack){
  checkActive()
  val c=URL(url).openConnection() as HttpURLConnection
  connection=c
  try{
   c.useCaches=false;c.connectTimeout=15000;c.readTimeout=30000;c.instanceFollowRedirects=false
   c.setRequestProperty("Accept-Encoding","identity")
   if(c.responseCode!=200)throw IOException("HTTP ${c.responseCode}")
   c.inputStream.use{source->dest.outputStream().buffered().use{out->
    val bytes=ByteArray(65536);var total=0L;var last=0L
    while(true){
     checkActive()
     val n=source.read(bytes);if(n<0)break
     total+=n;require(total<=limit)
     out.write(bytes,0,n)
     if(total-last>=500000){progress(pack,"已下载 ${total/1000000} / ${(limit+999999)/1000000} MB");last=total}
    }
   }}
  }finally{connection=null;c.disconnect()}
 }
 private fun digest(f:File):String{
  val md=MessageDigest.getInstance("SHA-256")
  f.inputStream().use{input->
   val buf=ByteArray(65536)
   while(true){checkActive();val n=input.read(buf);if(n==-1)break;md.update(buf,0,n)}
  }
  return md.digest().joinToString(""){"%02x".format(it)}
 }
 fun updateCatalog(){
  if(checking||busy!=null)return
  checking=true;notice="正在核验签名…"
  val url=endpoint.trim()
  Thread{
   val result=runCatching{
    var current=URL(url)
    var hops=0
    var bytes=ByteArray(0)
    while(true){
     require(current.protocol=="https"&&current.userInfo==null&&current.host.isNotEmpty())
     val c=current.openConnection() as HttpURLConnection
     try{
      c.connectTimeout=8000;c.readTimeout=10000;c.instanceFollowRedirects=false;c.useCaches=false
      val code=c.responseCode
      if(code in listOf(301,302,303,307,308)){
       if(hops++>=3)throw IOException("重定向过多")
       val loc=c.getHeaderField("Location")?:throw IOException("HTTP $code")
       current=URL(current,loc)
       continue
      }
      if(code!=200)throw IOException("HTTP $code")
      bytes=c.inputStream.use{input->
       val buf=ByteArrayOutputStream();val chunk=ByteArray(2048)
       while(true){val n=input.read(chunk);if(n<0)break;require(buf.size()+n<=16384);buf.write(chunk,0,n)}
       buf.toByteArray()
      }
      break
     }finally{c.disconnect()}
    }
    val next=DataCatalog.verify(bytes,key)
    require(next.month>=catalog.month)
    next to bytes.toString(Charsets.UTF_8)
   }
   ui.post{
    checking=false
    result.onSuccess{(next,raw)->
     prefs.edit().putString("signed",raw).putString("url",url).apply()
     catalog=next;notice="签名有效 · ${next.month}，请更新所需数据包"
    }.onFailure{e->
     notice=when{
      e is IOException&&e.message=="重定向过多"->"清单重定向次数过多，保留原版本"
      e is IOException&&e.message?.startsWith("HTTP ")==true->"清单请求失败（${e.message}），保留原版本"
      e is IllegalArgumentException||e is java.security.GeneralSecurityException||e is org.json.JSONException->"签名无效、格式错误或版本过旧，保留原版本"
      else->"无法连接清单地址，请检查网络"
     }
    }
   }
  }.start()
 }
 fun hasSavedUrl()=!prefs.getString("url","").isNullOrBlank()
 fun clearEndpoint(){endpoint="";prefs.edit().remove("url").apply();notice="已清除自定义地址，使用内置清单"}
 fun installedVersion(p:Pack)=prefs.getString(p.name,if(p===city)"旧版" else "").orEmpty()
 private fun downloadDb(p:Pack,out:File,uri:Uri?){
  val item=if(p===asn)catalog.asn else catalog.city
  val gz=File(tmp,"city.gz")
  if(uri==null)fetch(item.url,gz,item.size,p) else {
   requireNotNull(app.contentResolver.openInputStream(uri)).use{input->gz.outputStream().use{dest->
    val chunk=ByteArray(65536);var size=0L
    while(true){checkActive();val n=input.read(chunk);if(n<0)break;size+=n;require(size<=item.size);dest.write(chunk,0,n)}
   }}
  }
  progress(p,"校验数据…")
  require(gz.length()==item.size&&digest(gz)==item.digest)
  if(p===asn){
   AsnIndex.build(gz,out){n->progress(p,if(n<10000)"正在建立索引 · ${maxOf(1,n/1000)} 千段" else "正在建立索引 · ${n/10000} 万段")}
   return
  }
  CityIndex.build(gz,out,File(tmp,"pool")){n->progress(city,"正在建立索引 · ${(n/36000).coerceIn(0,100)}%")}
 }
 private fun downloadNet(out:File){
  for(key in listOf("all_cn","all_cn_apnic")){
   try{
    progress(net,if(key=="all_cn")"下载大陆网段…" else "正在切换备用表…")
    val text=File(tmp,key)
    fetch("https://ispip.clang.cn/$key.txt",text,2000000L,net)
    DataOutputStream(out.outputStream().buffered()).use{data->
    val ranges=text.readLines().mapNotNull{raw->
     val line=raw.trim()
     if(line.isBlank()||line.startsWith("#")||':' in line)return@mapNotNull null
     val parts=line.substringBefore('/').split('.');require(parts.size==4)
     val address=parts.fold(0L){acc,x->acc*256+x.toInt().also{require(it in 0..255)}}
     val bits=line.substringAfter('/',"32").toInt();require(bits in 1..32)
     val size=1L shl (32-bits);require(address%size==0L)
     address..(address+size-1)
    }.sortedBy{it.first}
    require(ranges.size>5)
    val merged=mutableListOf<LongRange>()
    for(range in ranges){
     val last=merged.lastOrNull()
     if(last!=null&&range.first<=last.last+1)merged[merged.lastIndex]=last.first..maxOf(last.last,range.last)
     else merged.add(range)
    }
    require(merged.size in 1000..30000&&merged.sumOf{it.last-it.first+1} in 150000000L..600000000L)
    data.writeInt(merged.size)
    for(range in merged){data.writeInt(range.first.toInt());data.writeInt(range.last.toInt())}
    val old=loadRanges(net.file)
    for(i in 1..2){
     val table=old.getOrNull(i)?:LongArray(0)
     data.writeInt(table.size/2)
     table.forEach{data.writeInt(it.toInt())}
    }
    }
    return
   }catch(e:Exception){checkActive();if(key=="all_cn_apnic")throw e}
  }
 }
 private fun unpack(p:Pack,uri:Uri,out:File){
  ZipInputStream(requireNotNull(app.contentResolver.openInputStream(uri)).buffered()).use{zip->
   require(zip.nextEntry?.name==p.name)
   val buf=ByteArray(65536)
   out.outputStream().use{dest->
    var count=0
    while(true){
     checkActive()
     val n=zip.read(buf);if(n<0)break
     count+=n;require(count<=40000000)
     dest.write(buf,0,n)
    }
   }
  }
  val sum=digest(out);require(sum==p.hash || p===net&&sum=="3a97937e4ec8ef3f38a84c8030a5b7cd749e7d2eac1d3f7ce895be3e176b6243")
 }
 fun install(d:Dashboard,p:Pack,uri:Uri?=null){
  if(busy!=null||checking||d.running)return
  stopped=false;busy=p;p.message=if(uri==null)"正在连接…" else "正在验证离线包…"
  Thread{
   val out=File(tmp,p.name)
   val result=runCatching{
    require(tmp.mkdirs()||tmp.isDirectory)
    if(p===asn||p===city&&uri==null)downloadDb(p,out,uri) else if(uri!=null)unpack(p,uri,out) else downloadNet(out)
    checkActive()
   }
   ui.post{
    val ok=result.isSuccess&&!stopped&&out.renameTo(p.file)
    tmp.deleteRecursively()
    busy=null;cancelling=false
    if(ok){
     if(p!==net)prefs.edit().putString(p.name,if(p===city&&uri!=null)bundled.month else catalog.month).apply()
     p.installed=true;p.toggle(d,true);p.message=""
    }else p.message=when{
     stopped->"已取消"
     result.exceptionOrNull()?.message?.startsWith("HTTP ")==true->"服务器返回 ${result.exceptionOrNull()?.message}，请稍后重试"
     uri!=null->"无法验证文件，请选择对应的配套离线包"
     result.exceptionOrNull() is IllegalArgumentException->"数据版本或校验不符，请导入离线包"
     else->"下载失败，请检查网络、存储空间或导入离线包"
    }
   }
  }.start()
 }
}

@Composable fun PackSettings(d:Dashboard){
 val packs=d.packs
 var deleting by remember{mutableStateOf<Pack?>(null)}
 Group{
  Text("离线定位",style=MaterialTheme.typography.titleMedium)
  Text("按需下载，关闭后保留文件。城市库支持仅离线和交叉核验，网段库补充网络归属。",style=MaterialTheme.typography.bodySmall)
  for(p in listOf(packs.asn,packs.net,packs.city))key(p.name){
   val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)packs.install(d,p,uri)}
   val free=!d.running&&packs.busy==null&&!packs.checking
   HorizontalDivider()
   Row(verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f)){
     Text(p.title,style=MaterialTheme.typography.titleSmall)
     Text(if(p===packs.net)"ISPIP · 大陆 IPv4 · 约 70 KB" else "DB-IP · "+(if(p.installed)packs.installedVersion(p) else packs.catalog.month)+" · "+(if(p===packs.asn)"IPv4 / IPv6" else "IPv4"),style=MaterialTheme.typography.bodySmall)
    }
    if(p.installed)Switch(p.active,{p.toggle(d,it)},enabled=free)
   }
   if(p.message.isNotBlank())Text(p.message,style=MaterialTheme.typography.bodySmall)
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
    when{
     packs.busy===p->{LinearProgressIndicator(Modifier.weight(1f));TextButton({packs.cancel()},enabled=!packs.cancelling){Text("取消")}}
     p.installed->{
      val bytes=p.file.length()
      val outdated=p!==packs.net&&packs.installedVersion(p)!=packs.catalog.month
      Text((if(p.active)"已启用" else "已停用")+" · "+if(bytes<1000000)"${bytes/1024} KB" else "${bytes/1000000} MB",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
      TextButton({packs.install(d,p)},enabled=free){Text(when{p===packs.net->"更新网段";outdated->"更新至 ${packs.catalog.month}";else->"重装"})}
      TextButton({deleting=p},enabled=free){Text("删除",color=MaterialTheme.colorScheme.error)}
     }
     else->{
      FilledTonalButton({packs.install(d,p)},enabled=free){Text(if(p===packs.net)"下载网段库" else if(p===packs.asn)"下载 ASN" else "下载城市库")}
      TextButton({pick.launch(arrayOf("*/*"))},enabled=free){Text(if(p===packs.net)"导入网段包" else if(p===packs.asn)"导入 CSV.gz" else "导入城市包")}
     }
    }
   }
  }
  var expanded by remember{mutableStateOf(false)}
  TextButton({expanded=!expanded}){Text("数据更新清单 · "+packs.catalog.month)}
  if(expanded){
   OutlinedTextField(packs.endpoint,{packs.endpoint=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("签名清单 HTTPS 地址")},enabled=!packs.checking)
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
    TextButton({packs.updateCatalog()},enabled=!packs.checking&&packs.busy==null&&packs.endpoint.isNotBlank()){Text("检查更新")}
    if(packs.endpoint.isNotBlank()||packs.hasSavedUrl())TextButton({packs.clearEndpoint()},enabled=!packs.checking&&packs.busy==null){Text("清除地址")}
   }
   Text(packs.notice.ifBlank{"仅接受径图签名清单。留空使用内置清单。"},style=MaterialTheme.typography.bodySmall)
  }
  Text("城市库安装时请预留 180 MB。仅离线时停用或删除城市库会同时关闭公网查询，避免自动上传 IP。",style=MaterialTheme.typography.bodySmall)
 }
 deleting?.let{p->AlertDialog(onDismissRequest={deleting=null},title={Text("删除${p.title}？")},text={Text("删除本机数据文件，已保存的追踪记录会保留。")},confirmButton={TextButton({p.remove(d);deleting=null}){Text("确认删除")}},dismissButton={TextButton({deleting=null}){Text("取消")}})}
}
