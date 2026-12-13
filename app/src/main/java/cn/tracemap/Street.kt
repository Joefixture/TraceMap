package cn.tracemap

import android.graphics.BitmapFactory
import android.net.http.HttpResponseCache
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.net.*
import kotlin.math.*

private data class Tile(val z:Int,val x:Int,val y:Int)
private data class Cell(val key:Tile,val x:Int,val y:Int)
private val memory= LruCache<Tile,ImageBitmap>(64)
private val transfers=Semaphore(3)
private val tint=ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
 -.8f,0f,0f,0f,220f,0f,-.8f,0f,0f,230f,0f,0f,-.8f,0f,250f,0f,0f,0f,1f,0f)))

private suspend fun request(k:Tile,dir:File):ImageBitmap=transfers.withPermit{
 withContext(Dispatchers.IO){
  memory.get(k)?.let{return@withContext it}
  synchronized(memory){
   if(HttpResponseCache.getInstalled()==null)runCatching{HttpResponseCache.install(File(dir,"osm"),32L*1024*1024)}
  }
  val conn=URL("https://tile.openstreetmap.org/${k.z}/${k.x}/${k.y}.png").openConnection() as HttpURLConnection
  try{
   conn.setRequestProperty("User-Agent","TraceMap-Android/3.2 (cn.tracemap)")
   conn.connectTimeout=5000;conn.readTimeout=6000
   if(conn.responseCode!=200)throw java.io.IOException("HTTP "+conn.responseCode)
   val bmp=conn.inputStream.use{BitmapFactory.decodeStream(it)}?:throw java.io.IOException("Invalid tile")
   require(bmp.width==256&&bmp.height==256)
   bmp.asImageBitmap().also{memory.put(k,it)}
  }finally{conn.disconnect()}
 }
}

private data class Patch(val cell:Cell,val image:ImageBitmap?,val levels:Int,val failed:Boolean)
internal class StreetLayer(val status:String,val failed:Boolean,val paint:DrawScope.()->Unit)

@Composable internal fun streetLayer(cam:Camera,w:Double,h:Double,night:Boolean,retry:Int):StreetLayer{
 val dir=LocalContext.current.cacheDir
 val z=cam.zoom.roundToInt().coerceIn(0,18)
 val n=1 shl z
 val edge=cam.scale/n
 val ox=w/2-cam.center.x*cam.scale
 val oy=h/2-cam.center.y*cam.scale
 val cells=buildList{
  for(y in max(0,floor(-oy/edge).toInt())..min(n-1,ceil((h-oy)/edge).toInt()-1))
   for(x in floor(-ox/edge).toInt() until ceil((w-ox)/edge).toInt())
    add(Cell(Tile(z,Math.floorMod(x,n),y),x,y))
 }.sortedBy{hypot(ox+(it.x+.5)*edge-w/2,oy+(it.y+.5)*edge-h/2)}
 // Stable keys keep shared requests alive across pans and fractional zoom changes.
 val ready=cells.map{it.key}.distinct().associateWith{k->
  key(k,retry){
   var image by remember{mutableStateOf(memory.get(k))}
   var failed by remember{mutableStateOf(false)}
   if(image==null)LaunchedEffect(Unit){
    delay(140)
    try{image=request(k,dir)}
    catch(e:CancellationException){throw e}
    catch(e:Exception){currentCoroutineContext().ensureActive();failed=true}
   }
   image to failed
  }
 }
 val patches=cells.map{cell->
  val k=cell.key
  val (bmp,failed)=ready.getValue(k)
  var img=bmp
  var levels=0
  // Use only previously displayed parents. Do not download off-screen tiles.
  while(img==null && levels<min(z,5)){
   levels++
   img=memory.get(Tile(z-levels,k.x shr levels,k.y shr levels))
  }
  Patch(cell,img,levels,failed)
 }
 val loaded=ready.values.count{it.first!=null}
 val failed=ready.values.count{it.second}
 val status=when{
  failed>0->"街道图 $z 级 · $failed 块未加载"
  loaded<ready.size->"街道图 $z 级 · 加载 $loaded/${ready.size}"
  else->"街道图 $z 级"
 }
 return StreetLayer(status,failed>0){
  for(p in patches){
   val img=p.image?:continue
   val x=p.cell.x;val y=p.cell.y
   val l=((ox+x*edge)*density).roundToInt()
   val t=((oy+y*edge)*density).roundToInt()
   val r=((ox+(x+1)*edge)*density).roundToInt()
   val b=((oy+(y+1)*edge)*density).roundToInt()
   val mask=(1 shl p.levels)-1
   val size=256 shr p.levels
   drawImage(img,srcOffset=IntOffset((x and mask)*size,(y and mask)*size),srcSize=IntSize(size,size),
    dstOffset=IntOffset(l,t),dstSize=IntSize(r-l,b-t),colorFilter=if(night)tint else null)
  }
 }
}
