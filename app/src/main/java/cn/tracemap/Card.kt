package cn.tracemap

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File

private fun card(map:Bitmap,lines:List<String>,target:File){
 val src=if(map.config==Bitmap.Config.HARDWARE)map.copy(Bitmap.Config.ARGB_8888,false) else map
 val w=src.width
 val unit=(minOf(w,src.height)/400f).coerceIn(1f,3.5f)
 val result=Bitmap.createBitmap(w,src.height+((24+lines.size*24)*unit).toInt(),Bitmap.Config.ARGB_8888)
 try{
  val canvas=android.graphics.Canvas(result)
  canvas.drawColor(0xff11253c.toInt())
  canvas.drawBitmap(src,0f,0f,null)
  val ink=Paint(Paint.ANTI_ALIAS_FLAG)
  for((i,s) in lines.withIndex()){
   ink.color=if(i==0)0xffffffff.toInt() else 0xffc4dcfa.toInt()
   ink.isFakeBoldText=i==0
   ink.textSize=(if(i==0)18 else 13)*unit
   ink.textSize*=minOf(1f,(w-32*unit)/maxOf(1f,ink.measureText(s)))
   canvas.drawText(s,16*unit,src.height+(29+24*i)*unit,ink)
  }
  target.parentFile!!.mkdirs()
  target.outputStream().use{check(result.compress(Bitmap.CompressFormat.PNG,100,it))}
 }finally{
  result.recycle()
  if(src!==map)src.recycle()
 }
}
@Composable internal fun CardMenu(d:Dashboard,layer:GraphicsLayer){
 val app=d.app
 val scope=rememberCoroutineScope()
 var menu by remember{mutableStateOf(false)}
 var busy by remember{mutableStateOf(false)}
 var fileName by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("")}
 val dir=File(app.cacheDir,"exports")
 fun message(s:String)=Toast.makeText(app,s,Toast.LENGTH_SHORT).show()
 val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){uri->
  if(uri!=null)scope.launch{
   val from=File(dir,fileName)
   val ok=withContext(Dispatchers.IO){runCatching{
    from.inputStream().use{input->requireNotNull(app.contentResolver.openOutputStream(uri)).use{input.copyTo(it)}}
   }.isSuccess}
   message(if(ok)"路线图已保存" else "保存失败")
  }
 }
 fun export(share:Boolean){
  menu=false;busy=true
  val rows=d.hops
  val lines=buildList{
   add("径图   /   "+listOf(d.query,d.dest).filter{it.isNotBlank()}.distinct().joinToString(" · "))
   add("${rows.lastOrNull()?.n?:0} 跳   ·   ${rows.count{it.ip.isNotEmpty()}} 跳回应   ·   目标 "+(rows.lastOrNull()?.takeIf{it.reached}?.time?.ifBlank{"延迟未知"}?:"未到达"))
   add(diagnosis(rows,d.series))
   if(d.comparing)add("紫色虚线为第一条快照，编号为第二条快照")
   if(d.colorDelay)add("增量 ms    绿 <20    琥珀 20–79    红 ≥80    灰 无数据")
   val mapCredit=if(d.streets.value)"© OpenStreetMap 贡献者" else "Natural Earth"
   val geoCredits=buildList{
    if(d.packs.city.active||d.packs.asn.active||rows.any{it.note.contains("DB-IP")})add("DB-IP.com")
    if((d.geo&&d.source!=0)||rows.any{it.note.contains("ipwho.is")})add("ipwho.is")
   }
   add((listOf(mapCredit)+geoCredits+"IP 位置仅供参考").joinToString(" · "))
  }
  scope.launch{
   try{
    val bitmap=layer.toImageBitmap().asAndroidBitmap()
    fileName="route-${System.currentTimeMillis()}.png"
    val dest=File(dir,fileName)
    withContext(Dispatchers.IO){
     dir.listFiles()?.filter{it.lastModified()<System.currentTimeMillis()-86400000}?.forEach{it.delete()}
     card(bitmap,lines,dest)
    }
    if(share){
     val uri=FileProvider.getUriForFile(app,"cn.tracemap.exports",dest)
     val send=Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
     send.clipData=ClipData.newRawUri("route",uri)
     app.startActivity(Intent.createChooser(send,"分享路线图").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }else save.launch(fileName)
   }catch(e:Exception){if(e is CancellationException)throw e;message("导出失败，请检查可用空间")}
   finally{busy=false}
  }
 }
 Box{
  TextButton({menu=true},enabled=!busy){Text(if(busy)"生成中" else "工具")}
  DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
   DropdownMenuItem(text={Text(if(d.colorDelay)"关闭延迟着色" else "开启延迟着色")},onClick={d.colorDelay=!d.colorDelay;d.store();menu=false})
   DropdownMenuItem(text={Text("保存路线图 PNG")},enabled=d.hops.any{it.lat!=null},onClick={export(false)})
   DropdownMenuItem(text={Text("分享路线图 PNG")},enabled=d.hops.any{it.lat!=null},onClick={export(true)})
  }
 }
}
