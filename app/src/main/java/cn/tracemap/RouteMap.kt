package cn.tracemap

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

// A bitmap is only meaningful together with the camera and pixel metrics that produced it.
private class MapFrame(val bitmap:ImageBitmap,val camera:Camera,val origin:XY,val pixelsPerDp:Double)
private class Mark(val h:Hop,val p:XY)
private class Cluster(val p:XY){
 val marks=mutableListOf<Mark>()
 val rows get()=marks.sortedBy{it.h.n}.groupBy{it.h.name}
 var box=RectF()
 var folded=false
}
private fun layout(marks:List<Mark>,w:Double,h:Double):List<Cluster>{
 val list=mutableListOf<Cluster>()
 for(m in marks.sortedBy{it.p.y}){
  if(m.p.x !in 0.0..w||m.p.y !in 0.0..h)continue
  val g=list.firstOrNull{hypot(it.p.x-m.p.x,it.p.y-m.p.y)<32}?:Cluster(m.p).also{list.add(it)}
  g.marks.add(m)
 }
 val taken=mutableListOf(RectF((w-68).toFloat(),(h-122).toFloat(),w.toFloat(),h.toFloat()),RectF(0f,(h-74).toFloat(),124f,h.toFloat()))
 for(g in list){
  val x=g.p.x.toFloat();val y=g.p.y.toFloat()
  fun place(width:Float,height:Float):RectF?{
   if(width+10>w||height+10>h)return null
   for(dy in listOf(-height-11,11f,-height/2,-height-44,44f)){
    for(dx in listOf(-width/2,-width+18,-18f,16f,-width-16)){
     val left=(x+dx).coerceIn(5f,w.toFloat()-width-5);val top=(y+dy).coerceIn(5f,h.toFloat()-height-5)
     val box=RectF(left,top,left+width,top+height)
     if(taken.none{RectF.intersects(it,box)}&&marks.none{box.contains(it.p.x.toFloat(),it.p.y.toFloat())})return box
    }
   }
   return null
  }
  val width=g.rows.maxOf{(min(7,it.key.length)*14+24+36*min(it.value.size,4)).toFloat()}
  val normal=place(width,39f*g.rows.size)
  g.folded=normal==null
  g.box=normal?:place(102f,42f)?:continue
  taken.add(RectF(g.box).apply{inset(-5f,-5f)})
 }
 return list
}
// Subdivide before dashing. A transoceanic curve can span millions of pixels at z18.
private fun Path.visibleCurve(a:XY,b:XY,c:XY,w:Double,h:Double,scale:Float){
 val l=minOf(a.x,b.x,c.x);val r=maxOf(a.x,b.x,c.x)
 val t=minOf(a.y,b.y,c.y);val bottom=maxOf(a.y,b.y,c.y)
 if(r< -4||l>w+4||bottom< -4||t>h+4)return
 if(r-l>2*w+128 || bottom-t>2*h+128){
  val ab=(a+b)*.5;val bc=(b+c)*.5;val mid=(ab+bc)*.5
  visibleCurve(a,ab,mid,w,h,scale);visibleCurve(mid,bc,c,w,h,scale)
 }else{
  moveTo((a.x*scale).toFloat(),(a.y*scale).toFloat())
  quadraticTo((b.x*scale).toFloat(),(b.y*scale).toFloat(),(c.x*scale).toFloat(),(c.y*scale).toFloat())
 }
}
fun warningInk(h:Hop)=if(h.quality.contains("Anycast"))Color(0xff7140b5) else Color(0xffb44b00)
@Composable fun MapScreen(d:Dashboard,systemNight:Boolean,mapPalette:MutableState<Boolean?>){
 val capture=rememberGraphicsLayer()
 var differences by remember{mutableStateOf(false)}
 val prior=d.baseline.filter{it.lat!=null}
 var palette by mapPalette
 val night=palette?:systemNight
 val height=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
 val short=height<500
 LaunchedEffect(Unit){d.loadAtlas()}
 val remoteByHop=d.remoteByHop
 val points=d.hops.filter{it.lat!=null}.map{h->
  val other=h.alternate
  if(remoteByHop[h.n to h.ip]!=true||other==null)h else h.copy(city=localized(other.city,d.atlas)+h.city.removePrefix(h.name),lat=other.lat,lon=other.lon)
 }
 var camera by d.mapView
 var street by d.streets
 var retry by remember{mutableIntStateOf(0)}
 var picker by remember(d.session){mutableStateOf<List<Int>>(emptyList())}

 val selected=points.find{it.n==d.selected}
 val remote=selected?.let{remoteByHop[it.n to it.ip]}==true
 fun focus(h:Hop){
  d.selected=h.n
  if(h.lat!=null)camera=Camera(h.xy(),max(camera?.zoom?:0.0,if(street)13.0 else 8.0))
 }
 LaunchedEffect(d.selected,selected?.ip,remote){if(selected!=null&&camera==null)focus(selected)}
 fun choose(group:List<Mark>){
  when(group.size){
   0->d.selected=0
   1->focus(group.single().h)
   else->picker=group.map{it.h.n}.sorted()
  }
 }
 if(picker.isNotEmpty())AlertDialog(onDismissRequest={picker=emptyList()},title={Text("选择跳点")},
  text={LazyColumn{items(points.filter{it.n in picker}.sortedBy{it.n}){hop->
   TextButton({picker=emptyList();focus(hop)},Modifier.fillMaxWidth()){Text("#${hop.n}  ${hop.name}  ${hop.ip}",Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Start)}
  }}},confirmButton={TextButton({picker=emptyList()}){Text("取消")}})
 @Composable fun Details(){
  if(selected!=null)Column(Modifier.fillMaxWidth().then(if(short)Modifier.fillMaxHeight() else Modifier.heightIn(max=(height*.34f).dp)).verticalScroll(rememberScrollState()).padding(horizontal=14.dp)){
   Row(verticalAlignment=Alignment.CenterVertically){
    Text("第 ${selected.n} 跳 · ${selected.name}",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
    TextButton({val view=camera?:Camera(selected.xy(),6.0);camera=Camera(selected.xy(),min(view.zoom+1,if(street)18.0 else 9.0))}){Text("放大")}
    TextButton({d.selected=0}){Text("收起")}
   }
   Row(verticalAlignment=Alignment.CenterVertically){
    Text("${selected.ip}   ${selected.time}   ${selected.status}",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
    if(selected.ip.isNotBlank())TextButton({d.copyText(selected.ip)}){Text("复制 IP")}
   }
   if(selected.asn.isNotBlank())Text(selected.asn,style=MaterialTheme.typography.labelLarge)
   if(selected.ptr.isNotBlank())Text("PTR · "+selected.ptr,style=MaterialTheme.typography.bodySmall)
   Text(selected.city,style=MaterialTheme.typography.bodySmall)
   if(selected.quality.isNotEmpty())Text(selected.quality+" · 城市级估算，非设备地址",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
   if(selected.alternate!=null){
    val original=d.hops.first{it.n==selected.n}
    val alt=selected.alternate
    Choices(listOf("DB-IP · "+original.name,"ipwho.is · "+localized(alt.city,d.atlas)),if(remote)1 else 0){
     val useRemote=it==1
     if(useRemote!=remote){
      val point=if(useRemote)original.copy(lat=alt.lat,lon=alt.lon) else original
      remoteByHop[selected.n to selected.ip]=useRemote
      camera=Camera(point.xy(),camera?.zoom?:if(street)13.0 else 8.0)
     }
    }
   }
   if(selected.note.isNotEmpty())Text(selected.note,style=MaterialTheme.typography.bodySmall)
   d.stats[selected.n]?.let{Text(it.line()+"   "+it.range(),style=MaterialTheme.typography.labelSmall)}

  }
 }
 Row(Modifier.fillMaxSize()){
 Column(Modifier.weight(1f).fillMaxHeight()){
  Row(Modifier.fillMaxWidth().height(if(short)38.dp else 50.dp).padding(start=14.dp),verticalAlignment=Alignment.CenterVertically){
   Text("路线地图",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
   Text((if(d.showingPrevious)"展示第 ${d.round} 轮 · " else "")+"${points.size} / ${d.hops.size} 跳有坐标",style=MaterialTheme.typography.labelMedium)

   CardMenu(d,capture)
   TextButton({palette=!night}){Text(if(night)"浅色" else "深色")}
  }
  if(d.comparing){
   val old=d.baseline.associateBy{it.n}
   val new=d.hops.associateBy{it.n}
   val changed=(old.keys+new.keys).sorted().filter{old[it]?.ip!=new[it]?.ip}
   Row(Modifier.fillMaxWidth().padding(start=12.dp),verticalAlignment=Alignment.CenterVertically){
    Text(if(prior.isEmpty())"第一条无坐标" else "紫虚线为第一条 · 编号为第二条",Modifier.weight(1f),style=MaterialTheme.typography.labelSmall)
    TextButton({differences=true}){Text("${changed.size} 跳差异")}
    TextButton({d.comparing=false;d.baseline=emptyList();camera=null}){Text("结束")}
   }
   if(differences)AlertDialog({differences=false},title={Text("第一条 → 第二条")},text={
    if(changed.isEmpty())Text("两次的逐跳地址相同") else LazyColumn{items(changed){n->
     Text("#$n   "+(old[n]?.ip?.ifEmpty{"未回应"}?:"无此跳")+" → "+(new[n]?.ip?.ifEmpty{"未回应"}?:"无此跳"),Modifier.padding(vertical=6.dp))
    }}
   },confirmButton={TextButton({differences=false}){Text("关闭")}})
  }
  if(d.hops.isNotEmpty()){
   val strip=rememberLazyListState()
   LaunchedEffect(d.selected,d.session){val i=d.hops.indexOfFirst{it.n==d.selected};if(i>=0)strip.animateScrollToItem(max(0,i-1))}
   LazyRow(Modifier.fillMaxWidth().height(if(short)46.dp else 58.dp),state=strip,contentPadding=PaddingValues(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
    items(d.hops,key={it.n}){raw->
     val h=points.find{it.n==raw.n}?:raw
     val chosen=h.n==d.selected
     if(h.n>1)Text("→",Modifier.padding(horizontal=3.dp),color=MaterialTheme.colorScheme.outline)
     Surface(onClick={focus(h)},shape=RoundedCornerShape(15.dp),
      color=if(chosen)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
      border=if(chosen)BorderStroke(1.dp,MaterialTheme.colorScheme.primary) else null){
      Row(Modifier.height(if(short)38.dp else 48.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
       Text("#"+h.n,style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold)
       Spacer(Modifier.width(5.dp))
       Text(if(h.ip.isEmpty())"未回应" else if(h.lat!=null)h.name else h.ip,style=MaterialTheme.typography.labelMedium,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=110.dp))
      }
     }
    }
   }
  }
  val area=Modifier.weight(1f)
  BoxWithConstraints(area.fillMaxWidth().clipToBounds()){
   val w=maxWidth.value.toDouble();val h=maxHeight.value.toDouble()
   val density=LocalDensity.current.density
   val cam=camera?:fit(points+prior,w,h)
   val center=XY(w/2,h/2)
   val marks=remember(points,cam,center){points.map{Mark(it,cam.project(it.xy(),center))}}
   val groups=remember(marks,w,h){layout(marks,w,h)}
   val atlas=d.atlas
   var offline by remember(night,atlas){mutableStateOf<MapFrame?>(null)}
   val online=if(street)streetLayer(cam,w,h,night,retry) else null
   val pixels=min(density.toDouble(),sqrt(1800000.0/((w+160)*(h+160))))
   // Cache a border for panning. Coalesce rapid gestures, reprojecting the previous frame meanwhile.
   val current by rememberUpdatedState(cam)
   LaunchedEffect(w,h,density,night,atlas,points,street){
    if(street)return@LaunchedEffect
    if(w<1||h<1||atlas==null)return@LaunchedEffect
    snapshotFlow{current}.collectLatest{view->
    // Reproject during gestures. Only rasterize the settled viewport.
    if(offline!=null)delay(105)
    val pins=points.map{Mark(it,view.project(it.xy(),center))}
    val boxes=layout(pins,w,h)
    val margin=min(80.0,min(w,h)*.2)
    val width=w+2*margin;val height=h+2*margin
    val blocked=boxes.map{RectF(it.box)}+pins.map{
     val x=it.p.x.toFloat();val y=it.p.y.toFloat();RectF(x-10,y-10,x+10,y+10)
    }
    blocked.forEach{it.offset(margin.toFloat(),margin.toFloat())}
    offline=withContext(Dispatchers.Default){
     val bmp=Bitmap.createBitmap(ceil(width*pixels).toInt(),ceil(height*pixels).toInt(),Bitmap.Config.ARGB_8888)
     val c=android.graphics.Canvas(bmp);c.scale(pixels.toFloat(),pixels.toFloat())
     atlas.draw(c,view,width,height,night,blocked)
     MapFrame(bmp.asImageBitmap(),view,XY(width/2,height/2),pixels)
    }
    }
   }
   val phase=if(d.motion&&marks.size>1&&cam.zoom<=11.0)rememberInfiniteTransition().animateFloat(0f,1f,infiniteRepeatable(tween(3200,easing=LinearEasing))) else null
   val liveMarks by rememberUpdatedState(marks)
   Box(Modifier.fillMaxSize().drawWithContent{
    capture.record{this@drawWithContent.drawContent()}
    drawLayer(capture)
   }.pointerInput(w,h,street,density){
    detectTapGestures(onTap={tap->
     choose(liveMarks.filter{hypot(it.p.x-tap.x/density,it.p.y-tap.y/density)<=19})
    },onDoubleTap={tap->
     camera=(camera?:current).move(XY(tap.x/density-w/2,tap.y/density-h/2),XY(0.0,0.0),2.0,if(street)18.0 else 9.0)
    })
   }.pointerInput(w,h,street){
    detectTransformGestures{anchor,pan,zoom,_->
     camera=(camera?:current).move(XY(anchor.x/density-w/2,anchor.y/density-h/2),XY((pan.x/density).toDouble(),(pan.y/density).toDouble()),zoom.toDouble(),if(street)18.0 else 9.0)
    }
   }){
    Canvas(Modifier.fillMaxSize()){
    // The old raster moves in the same draw pass as the route, even while tiles are loading.
    drawRect(if(night)Color(0xff10243c) else Color(0xffc9e7fc))
    fun paintFrame(frame:MapFrame){
     val ratio=cam.scale/frame.camera.scale
     if(ratio !in 0.125..8.0)return
     val topLeft=cam.project(frame.camera.center,center)-frame.origin*ratio
     val factor=(ratio*density/frame.pixelsPerDp).toFloat()
     withTransform({
      translate((topLeft.x*density).toFloat(),(topLeft.y*density).toFloat())
      scale(factor,factor,Offset.Zero)
     }){drawImage(frame.bitmap)}
    }
    offline?.let{paintFrame(it)}
    online?.paint?.invoke(this)
    fun XY.pixel()=Offset(x.toFloat()*density,y.toFloat()*density)
    val line=if(night)Color(0xff80caff) else Color(0xff215ee8)
    val old=prior.map{cam.project(it.xy(),center)}
    val violet=if(night)Color(0xffe7aeff) else Color(0xff792eaf)
    for((a,b) in old.zipWithNext()){
     val dx=b.x-a.x;val delta=dx-round(dx/cam.scale)*cam.scale
     for(k in -1..1){
      val start=a+XY(k*cam.scale,0.0);val end=XY(start.x+delta,b.y)
      val ctrl=(start+end)*.5+XY(0.0,min(58.0,abs(delta)*.25))
      val path=Path().apply{visibleCurve(start,ctrl,end,w,h,density)}
      if(!path.isEmpty)drawPath(path,violet.copy(alpha=.72f),style=Stroke(3*density,pathEffect=PathEffect.dashPathEffect(floatArrayOf(5*density,5*density))))
     }
    }
    for(p in old)for(k in -1..1){
     val pt=p+XY(k*cam.scale,0.0)
     if(pt.x in -12.0..(w+12.0)&&pt.y in -12.0..(h+12.0))drawCircle(violet,9*density,pt.pixel(),style=Stroke(2*density))
    }
    for((a,b) in marks.zipWithNext()){
     val change=increment(a.h,b.h)
     val segment=when{
      !d.colorDelay->line
      change==null->Color(0xff8696a9)
      change>=80->Color(0xffe23b42)
      change>=20->Color(0xffdf8700)
      else->Color(0xff008661)
     }
     val dx=b.p.x-a.p.x;val delta=dx-round(dx/cam.scale)*cam.scale
     for(k in -1..1){
      val start=a.p+XY(k*cam.scale,0.0);val end=XY(start.x+delta,b.p.y)
      if(min(start.x,end.x)>w||max(start.x,end.x)<0)continue
      val ctrl=(start+end)*.5-XY(0.0,min(70.0,abs(delta)*.32))
      val path=Path().apply{visibleCurve(start,ctrl,end,w,h,density)}
      if(path.isEmpty)continue
      val dash=if(b.h.n==a.h.n+1&&!a.h.uncertain&&!b.h.uncertain)null else PathEffect.dashPathEffect(floatArrayOf(7*density,5*density))
      drawPath(path,if(night)Color(0xff15223a) else Color.White,style=Stroke(5*density,pathEffect=dash))
      drawPath(path,segment,style=Stroke(2.6f*density,pathEffect=dash))
      val len=hypot(end.x-start.x,end.y-start.y)
      if(len>52){
       val mid=start*.25+ctrl*.5+end*.25
       val direction=(end-start)*(1.0/len)
       val side=XY(-direction.y,direction.x)
       val tip=(mid+direction*6.0).pixel()
       for(sign in listOf(-1.0,1.0)){
        val wing=(mid-direction*4.0+side*(sign*5)).pixel()
        drawLine(segment,wing,tip,3.2f*density,cap=StrokeCap.Round)
       }
      }
      if(phase!=null){
       val t=phase.value.toDouble()
       val pt=(start*((1-t)*(1-t))+ctrl*(2*t*(1-t))+end*(t*t)).pixel()
       drawCircle(segment,4.5f*density,pt);drawCircle(Color.White,2.6f*density,pt)
      }
     }
    }
    for(g in groups)for(m in g.marks){
     val ink=when{m.h.uncertain->warningInk(m.h);m.h.n==d.selected->Color(0xff7740c5);m.h.reached->Color(0xffbb3248);m.h==points.first()->Color(0xff047154);else->line}
     val anchor=m.p.pixel()
     if(!g.box.isEmpty)drawLine(ink,anchor,Offset(g.box.centerX()*density,g.box.centerY()*density),1.5f*density)
     if(m.h.n==d.selected){
      drawCircle(ink.copy(alpha=.16f),20*density,anchor)
      drawCircle(ink,12*density,anchor,style=Stroke(1.5f*density))
     }
     drawCircle(Color.White,7*density,anchor);drawCircle(ink,5*density,anchor)
     drawCircle(Color.White,1.6f*density,anchor)
    }
   }
   for(g in groups){
    val r=g.box;if(r.isEmpty)continue
    Surface(Modifier.offset(r.left.dp,r.top.dp).size(r.width().dp,r.height().dp),shape=RoundedCornerShape(15.dp),shadowElevation=2.dp,border=BorderStroke(1.dp,if(g.marks.any{it.h.n==d.selected})MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha=.7f)),color=MaterialTheme.colorScheme.surfaceContainerLowest){
     if(g.folded)TextButton({choose(g.marks)}){
      val first=g.marks.minOf{it.h.n}
      Text(if(g.marks.size==1)"#$first" else "#$first ＋${g.marks.size-1}")
     }
     else Column{
      for((name,items) in g.rows)Row(Modifier.height(39.dp).fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
       Box(Modifier.weight(1f).fillMaxHeight().clickable{choose(items)},contentAlignment=Alignment.Center){
        Text(name,maxLines=1,style=MaterialTheme.typography.labelLarge,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
       }
       val active=items.indexOfFirst{it.h.n==d.selected}
       val visible=if(items.size>4&&active>=3)items.take(2)+items[active]+items[2] else items.take(4)
       for((index,mark) in visible.withIndex()){
        val hop=mark.h
        val more=index==3&&items.size>4
        val color=when{more->MaterialTheme.colorScheme.primary;hop.uncertain->warningInk(hop);hop.n==d.selected->Color(0xff7740c5);hop.reached->Color(0xffbb3248);hop==points.first()->Color(0xff047154);else->Color(0xff265ac7)}
        Box(Modifier.size(36.dp).then(if(!more&&hop.n==d.selected)Modifier.border(1.5.dp,color,RoundedCornerShape(13.dp)) else Modifier).clickable{if(more)choose(items) else focus(hop)},contentAlignment=Alignment.Center){
         Box(Modifier.size(28.dp).background(color,RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center){
          Text(if(more)"+${items.size-3}" else hop.n.toString(),color=if(more)MaterialTheme.colorScheme.onPrimary else Color.White,style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold)
         }
        }
       }
      }
     }
    }
   }
   }
   if(online!=null&&online.status.isNotBlank())Surface(Modifier.align(Alignment.TopCenter),shape=RoundedCornerShape(12.dp)){
    Row(verticalAlignment=Alignment.CenterVertically){
     Text(online.status,Modifier.padding(6.dp),style=MaterialTheme.typography.labelSmall)
     if(online.failed)TextButton({retry++}){Text("重试")}
    }
   }
   if(points.isEmpty()&&prior.isEmpty())Surface(Modifier.align(Alignment.Center).padding(16.dp),shape=RoundedCornerShape(24.dp)){Text(if(d.hops.any{it.quality.isNotEmpty()})"暂无可用城市坐标" else if(d.running&&d.geo)"等待公网跳点…" else if(d.geo)"在首页开始追踪后，路线会出现在这里" else "请在首页开启公网 IP 位置查询",Modifier.padding(16.dp))}
   FilledTonalButton({camera=null;d.selected=0},Modifier.align(Alignment.BottomStart).padding(10.dp)){Text("查看全程")}
   Column(Modifier.align(Alignment.BottomEnd).padding(8.dp)){
    for(dir in listOf(1,-1))FilledTonalIconButton({camera=cam.copy(zoom=(cam.zoom+dir).coerceIn(0.0,if(street)18.0 else 9.0))}){Text(if(dir==1)"＋" else "−",style=MaterialTheme.typography.titleLarge)}
   }
  }
  if(selected==null&&d.selected>0)d.hops.find{it.n==d.selected}?.let{h->
   Row(Modifier.fillMaxWidth().padding(start=14.dp),verticalAlignment=Alignment.CenterVertically){
    Text("第 ${h.n} 跳 · "+h.ip.ifEmpty{h.status.ifEmpty{"未回应"}}+" · 暂无坐标",Modifier.weight(1f))
    TextButton({d.selected=0}){Text("收起")}
   }
  }
  if(d.colorDelay)Text("增量 ms   绿 <20   琥珀 20–79   红 ≥80   灰 无数据",Modifier.padding(horizontal=12.dp),style=MaterialTheme.typography.labelSmall)
  if(!short&&points.any{it.uncertain}){
   Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
    if(points.any{it.quality.contains("冲突")})Text("● 位置冲突",color=if(systemNight)Color(0xffffb77a) else Color(0xffa34000),style=MaterialTheme.typography.labelMedium)
    if(points.any{it.quality.contains("Anycast")})Text("● Anycast",color=if(systemNight)Color(0xffcfafff) else Color(0xff7140b5),style=MaterialTheme.typography.labelMedium)
    Text("仅供参考",style=MaterialTheme.typography.labelMedium)
   }
  }
  if(!short)Details()
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   TextButton({street=!street;if(!street)camera=camera?.let{it.copy(zoom=min(it.zoom,9.0))}}){Text(if(street)"离线图" else "街道图")}
   Text((d.dest+if(points.any{it.uncertain})" · 虚线含推测位置" else " · 虚线表示中间缺少定位")+"\n"+if(street)"© OpenStreetMap 贡献者 · IP 位置为估算值" else "Natural Earth · IP 位置为估算值",Modifier.weight(1f),style=MaterialTheme.typography.labelSmall)

  }
 }
 if(short&&selected!=null)Box(Modifier.width(280.dp).fillMaxHeight()){Details()}
 }
}
