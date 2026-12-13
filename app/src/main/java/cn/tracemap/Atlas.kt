package cn.tracemap

import android.content.Context
import android.graphics.*
import java.io.*
import kotlin.math.*

data class XY(val x:Double,val y:Double){
 operator fun minus(p:XY)=XY(x-p.x,y-p.y)
 operator fun plus(p:XY)=XY(x+p.x,y+p.y)
 operator fun times(k:Double)=XY(x*k,y*k)
 fun near(p:XY)=copy(x=x+round(p.x-x))
}
fun Hop.xy()=XY((lon!!+180)/360,(1-asinh(tan(Math.toRadians(lat!!.coerceIn(-85.0,85.0))))/PI)/2)
data class Camera(val center:XY,val zoom:Double){
 val scale get()=256.0*2.0.pow(zoom)
 // Project both saved raster centres and geographic markers through the live viewport.
 fun project(world:XY,viewport:XY)=viewport+(world.near(center)-center)*scale
 fun move(anchor:XY,shift:XY,ratio:Double,max:Double):Camera{
  val z=(zoom+log2(ratio)).coerceIn(0.0,max)
  val c=center+anchor*(1/scale)-(anchor+shift)*(1/(256*2.0.pow(z)))
  return Camera(c.copy(y=c.y.coerceIn(.01,.99)),z)
 }
}
fun fit(hops:List<Hop>,w:Double,h:Double):Camera{
 if(hops.isEmpty())return Camera(XY(.8,.42),1.5)
 val p=hops.map{it.xy()}.sortedBy{it.x}
 val start=p.indices.maxByOrNull{i->p[i].x-p[(i+p.size-1)%p.size].x+if(i==0)1 else 0}!!
 val xs=p.map{if(it.x<p[start].x)it.x+1 else it.x}
 val a=xs.min();val b=xs.max();val t=p.minOf{it.y};val u=p.maxOf{it.y}
 val scale=min(max(64.0,w-154)/(b-a+.000001),max(50.0,h-164)/(u-t+.000001))
 return Camera(XY((a+b)/2,(t+u)/2),log2(scale/256).coerceIn(0.0,7.0))
}
private class Label(val rank:Int,val x:Int,val y:Int,val title:String)
private class Line(val l:Int,val t:Int,val r:Int,val b:Int,val path:IntArray)
class Atlas(context:Context){
 private val names:List<List<Label>>
 private val layers:List<List<Line>>
 val cities=HashMap<String,String>()
 init{
  DataInputStream(BufferedInputStream(context.assets.open("atlas.bin"),65536)).use{f->
   fun string()=String(ByteArray(f.readUnsignedShort()).also{f.readFully(it)},Charsets.UTF_8)
   names=List(2){k->List(f.readInt()){
    val tag=Label(f.readInt(),f.readInt(),f.readInt(),string())
    if(k==1)cities.putIfAbsent(string()+" "+string(),tag.title)
    tag
   }}
   layers=List(4){List(f.readInt()){Line(f.readInt(),f.readInt(),f.readInt(),f.readInt(),IntArray(f.readInt()){f.readInt()})}}
  }
 }
 fun draw(c:Canvas,cam:Camera,w:Double,h:Double,dark:Boolean,occupied:List<RectF>){
  val scale=cam.scale;val unit=scale/1000000
  val ox=w/2-cam.center.x*scale;val oy=h/2-cam.center.y*scale
  val paint=Paint(Paint.ANTI_ALIAS_FLAG)
  fun color(a:String,b:String)=Color.parseColor(if(dark)b else a)
  c.drawColor(color("#c9e7fc","#10243c"))
  val taken=occupied.toMutableList()
  for(k in floor(-ox/scale).toInt()..floor((w-ox)/scale).toInt()){
   val left=ox+k*scale
   fun x(v:Int)=(left+unit*v).toFloat()
   fun y(v:Int)=(oy+unit*v).toFloat()
   val strokes=listOf(color("#b3c5d7","#506885"),color("#b5bfd1","#526780"),color("#82bfed","#386f99"),color("#dbe0ec","#435573"))
   layers.forEachIndexed{i,lines->
    if(cam.zoom<listOf(0,4,4,6)[i])return@forEachIndexed
    val path=Path()
    for(l in lines){
     if(x(l.l)>w||x(l.r)<0||y(l.t)>h||y(l.b)<0)continue
     val a=l.path;path.moveTo(x(a[0]),y(a[1]))
     for(j in 2 until a.size step 2)path.lineTo(x(a[j]),y(a[j+1]))
     if(i==0)path.close()
    }
    if(i==0){paint.style=Paint.Style.FILL;paint.color=color("#f7f8fb","#27384e");c.drawPath(path,paint)}
    paint.style=Paint.Style.STROKE;paint.color=strokes[i];paint.strokeWidth=if(i==3)1.6f else .9f
    paint.pathEffect=if(i==1)DashPathEffect(floatArrayOf(4f,3f),0f) else null
    c.drawPath(path,paint)
   }
   names.forEachIndexed{i,labels->
    val limit=if(i==0){if(cam.zoom<6)cam.zoom.toInt()+1 else -1}else min(10,(cam.zoom*1.5).toInt()-2)
    paint.textSize=if(i==0)14f else 12f;paint.textAlign=Paint.Align.CENTER
    for(l in labels){
     if(l.rank>limit)break
     val xx=x(l.x);val yy=y(l.y)
     if(xx<0||yy<12||xx>w||yy>h-12||l.title.isBlank())continue
     val half=paint.measureText(l.title)/2+5
     val box=RectF(xx-half,yy-12,xx+half,yy+12)
     if(box.left<0||box.right>w||taken.any{RectF.intersects(box,it)})continue
     taken.add(box)
     paint.style=Paint.Style.STROKE;paint.color=color("#ffffff","#18263c");paint.strokeWidth=3f
     c.drawText(l.title,xx,yy+4,paint)
     paint.style=Paint.Style.FILL;paint.color=color("#546981","#c0d4f0");c.drawText(l.title,xx,yy+4,paint)
    }
   }
  }
 }
}
