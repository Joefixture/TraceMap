@file:OptIn(ExperimentalMaterial3ExpressiveApi::class,ExperimentalMaterial3Api::class)
package cn.tracemap

import android.os.Build
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import java.text.SimpleDateFormat
import java.util.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

private val labels=listOf("首页","地图","历史","设置")
private val glyphs=listOf(Icons.Default.Home,Icons.Default.LocationOn,Icons.Default.DateRange,Icons.Default.Settings)
private val cs @Composable get()=MaterialTheme.colorScheme
private val type @Composable get()=MaterialTheme.typography
@Composable fun TraceApp(d:Dashboard){
 val night=d.appearance==2||d.appearance==0&&isSystemInDarkTheme()
 val context=LocalContext.current
 val scheme=if(Build.VERSION.SDK_INT>=31&&d.dynamic){
  if(night)dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
 }else if(night)darkColorScheme(primary=Color(0xffacc7ff),primaryContainer=Color(0xff204888),surface=Color(0xff10141d),surfaceContainer=Color(0xff1b202d),surfaceContainerLow=Color(0xff161d2b),surfaceContainerHigh=Color(0xff252d3b))
 else lightColorScheme(primary=Color(0xff2555bb),onPrimary=Color.White,primaryContainer=Color(0xffdbe6ff),onPrimaryContainer=Color(0xff102e69),surface=Color(0xfff4f6ff),surfaceContainer=Color(0xffe9eefb),surfaceContainerLow=Color(0xffedf2ff),surfaceContainerHigh=Color(0xffe1e8f8),surfaceContainerLowest=Color.White,secondaryContainer=Color(0xffd6e5ff),onSecondaryContainer=Color(0xff173e87))
 SideEffect{
  val ctrl=WindowCompat.getInsetsController((context as Main).window,context.window.decorView)
  ctrl.isAppearanceLightStatusBars=!night;ctrl.isAppearanceLightNavigationBars=!night
 }
 MaterialExpressiveTheme(colorScheme=scheme){
  BackHandler(d.page!=0){if(d.licenses)d.licenses=false else if(d.page==1&&d.selected!=0)d.selected=0 else d.page=0}
  val tabs=rememberSaveableStateHolder()
  val mapPalette=androidx.compose.runtime.saveable.rememberSaveable(night,d.appearance){mutableStateOf<Boolean?>(null)}
  Scaffold(containerColor=cs.surface,bottomBar={
   NavigationBar(containerColor=cs.surfaceContainer){
    labels.forEachIndexed{i,label->NavigationBarItem(d.page==i,{d.licenses=false;d.page=i},{Icon(glyphs[i],null)},label={Text(label)})}
   }
  }){padding->
   Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()){

    Box(Modifier.weight(1f).fillMaxHeight()){
     tabs.SaveableStateProvider(d.page){
      when(d.page){
       0->Home(d)
       1->MapScreen(d,night,mapPalette)
       2->History(d)
       3->if(d.licenses)Credits(d) else Settings(d)
      }
     }
    }

   }
  }
 }
}
@Composable fun Heading(s:String,action:@Composable ()->Unit={}){
 Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
  Text(s,Modifier.weight(1f),style=type.headlineSmall,fontWeight=FontWeight.Bold);action()
 }
}
@Composable fun Group(color:Color=cs.surfaceContainerLowest,content:@Composable ColumnScope.()->Unit){
 Surface(shape=RoundedCornerShape(26.dp),color=color,modifier=Modifier.fillMaxWidth()){
  Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
 }
}
@Composable fun Choices(names:List<String>,index:Int,enabled:Boolean=true,choose:(Int)->Unit){
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
  names.forEachIndexed{i,s->
   val selected=i==index
   val radius by androidx.compose.animation.core.animateDpAsState(if(selected)26.dp else 14.dp)
   Button({choose(i)},Modifier.weight(1f).height(48.dp),enabled=enabled,shape=RoundedCornerShape(radius),
    contentPadding=PaddingValues(0.dp),colors=ButtonDefaults.buttonColors(containerColor=if(selected)cs.primaryContainer else cs.surfaceContainer,contentColor=if(selected)cs.onPrimaryContainer else cs.onSurface)){
    if(selected){Icon(Icons.Default.Check,null,Modifier.size(17.dp));Spacer(Modifier.width(4.dp))}
    Text(s,style=type.labelLarge)
   }
  }
 }
}
@Composable fun Home(d:Dashboard){
 val focus=LocalFocusManager.current
 val request=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){if(!d.running)d.toggle()}
 val list=rememberLazyListState()

 var formats by remember{mutableStateOf(false)}
 if(formats)AlertDialog({formats=false},title={Text("分享诊断结果")},text={Column{
  Text("包含 IP、反向域名与网络归属，分享前请核对。")
  TextButton({formats=false;d.share(false)}){Text("精简文本")}
  TextButton({formats=false;d.share(true)}){Text("对齐表格 · MTR")}
  TextButton({formats=false;d.copyText(d.reportText(true))}){Text("复制表格")}
 }},confirmButton={TextButton({formats=false}){Text("取消")}})
 val showMap=d.hops.any{it.lat!=null||it.quality.isNotEmpty()} || (d.geo&&d.running)
 fun submit(){
  if(!d.running&&(d.packs.busy!=null||!d.validate()))return
  focus.clearFocus()
    if(!d.running&&Build.VERSION.SDK_INT>=33&&d.app.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0&&!d.prefs.getBoolean("asked",false)){
     d.prefs.edit().putBoolean("asked",true).apply();request.launch("android.permission.POST_NOTIFICATIONS")
    }else d.toggle()
 }
 fun reveal(){d.page=1}
 val expandedSilent=remember(d.session){mutableStateMapOf<Int,Boolean>()}
 LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(16.dp,4.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  item{Heading("径图"){TextButton({d.demo()},enabled=!d.running){Text("查看示例")}}}
  item{Group{
   Choices(listOf("单次追踪","MTR 持续追踪"),if(d.mtr)1 else 0,!d.running){d.mtr=it==1}
   OutlinedTextField(d.host,{
    d.host=it;d.inputError=""
    val trimmed=it.trim()
    if(ProbeReply.ipv6(trimmed)!=null || trimmed.contains('[')&&trimmed.contains(':'))d.six=true
    else if(trimmed.matches(Regex("\\d+(?:\\.\\d+){3}")))d.six=false
   },Modifier.fillMaxWidth(),enabled=!d.running,label={Text("域名或 IP 地址")},singleLine=true,isError=d.inputError.isNotEmpty(),keyboardOptions=KeyboardOptions(imeAction=ImeAction.Go),keyboardActions=KeyboardActions(onGo={submit()}),shape=RoundedCornerShape(18.dp),
    trailingIcon={if(!d.running&&d.host.isNotEmpty())IconButton({d.host=""}){Icon(Icons.Default.Clear,"清空地址")}})
   LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
    val quick=(d.records.filter{it.optBoolean("pinned")}.map{it.optString("host").ifBlank{it.optString("dest")}}+
     listOf("1.1.1.1","8.8.8.8","223.5.5.5","2606:4700:4700::1111")+d.records.map{it.optString("host").ifBlank{it.optString("dest")}}).distinct().take(12)
    items(quick,key={it}){target->AssistChip({
     d.host=target;d.inputError=""
     if(ProbeReply.ipv6(target)!=null)d.six=true
     else if(target.all{c->c.isDigit()||c=='.'})d.six=false
    },{Text(target)},enabled=!d.running)}
   }
   Choices(listOf("IPv4","IPv6"),if(d.six)1 else 0,!d.running){d.six=it==1}
   if(d.six)Text("IPv6 使用 ICMPv6。输入 IP 时按地址自动选栈。",style=type.bodySmall)
   if(d.inputError.isNotBlank())Text(d.inputError,color=cs.error,style=type.bodySmall)
   AnimatedVisibility(d.mtr){Choices(listOf("3 轮","10 轮","持续至停止"),listOf(3,10,0).indexOf(d.limit),!d.running){d.limit=listOf(3,10,0)[it]}}
   val locked=d.source==0&&!d.packs.city.active
   Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(enabled=!d.running&&!locked){d.geo=!d.geo;d.store()},verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f)){Text("查询公网 IP 位置",style=type.titleSmall);Text(if(!d.geo)"已关闭，不向定位服务发送跳点 IP" else if(d.source==0)"仅查本机数据库，不上传跳点 IP" else "将公网跳点 IP 发给 ipwho.is 估算位置",style=type.bodySmall,color=cs.onSurfaceVariant)}
    Switch(d.geo,{d.geo=it;d.store()},enabled=!d.running&&!locked)
   }
   if(!d.packs.city.active)Row(verticalAlignment=Alignment.CenterVertically){
    TextButton({d.page=3}){Text(if(locked)"仅离线 · 请启用城市库" else "设置离线定位")}
    if(locked)TextButton({d.geo=true;d.chooseSource(2)},enabled=!d.running){Text("切换为在线")}
   }
   if(d.geo&&d.packs.city.active)Choices(listOf("仅离线","交叉核验","在线城市"),d.source,!d.running){d.chooseSource(it)}
   Button({submit()},Modifier.fillMaxWidth().height(56.dp),enabled=d.running||(d.host.isNotBlank()&&d.packs.busy==null),
    colors=ButtonDefaults.buttonColors(containerColor=if(d.running)cs.error else cs.primary)){
    Icon(if(d.running)Icons.Default.Close else Icons.Default.PlayArrow,null);Spacer(Modifier.width(8.dp))
    Text(if(d.running)"停止追踪" else if(d.mtr)"开始 MTR" else "开始追踪",style=type.titleMedium)
   }
   if(d.serviceWarning.isNotEmpty())Text(d.serviceWarning,color=cs.error)
   if(d.running)LinearProgressIndicator(Modifier.fillMaxWidth())
  }}
  if(d.state.isNotEmpty())item{
   Row(verticalAlignment=Alignment.CenterVertically){
   Text(d.state+if(d.showingPrevious)"  ·  展示第 ${d.round} 轮" else if(d.hops.isNotEmpty())"  ·  ${d.hops.lastOrNull()?.n?:d.hops.size} 跳  ·  ${d.hops.count{it.ip.isNotEmpty()}} 跳回应" else "",Modifier.weight(1f).padding(8.dp,4.dp),color=cs.primary,style=type.labelLarge)
   if(showMap)TextButton({reveal()}){Text("查看地图")}
   }
  }

  if(d.hops.isNotEmpty()&&(!d.running||d.round>0))item{
   Surface(shape=RoundedCornerShape(18.dp),color=cs.secondaryContainer){
    Column(Modifier.fillMaxWidth().padding(14.dp)){
     Text(diagnosis(d.hops,d.series),style=type.titleSmall)
     Text("相邻回应的往返时间差仅供参考，无法单独确认拥塞。",style=type.bodySmall)
    }
   }
  }
  if(d.round>0)item{Trend(d)}
  if(d.hops.isNotEmpty()){
   item{Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f)){Text("逐跳记录",style=type.titleLarge);Text(d.dest,style=type.bodyMedium,color=cs.onSurfaceVariant)}
    TextButton({formats=true}){Text("分享")}
    FilterChip(d.mapped,{d.mapped=!d.mapped},{Text(if(d.mapped)"仅已定位 ✓" else "仅已定位")})
   }}
   if(d.round>0)item{Text("按跳号统计。限速可能造成未回应，≈ 含系统开销。",style=type.bodySmall,color=cs.onSurfaceVariant)}
   val visible=d.hops.filter{!d.mapped||it.lat!=null}
   if(visible.isEmpty())item{Text("这一轮暂无已定位跳点")}
   val grouped=buildList<List<Hop>>{
    var run=mutableListOf<Hop>()
    for(h in visible){
     val silent=h.ip.isEmpty()&&!h.status.contains("不可达")&&!h.status.contains("拒绝")
     if(silent){run.add(h)}
     else{if(run.isNotEmpty()){add(run);run=mutableListOf()};add(listOf(h))}
    }
    if(run.isNotEmpty())add(run)
   }
   for(group in grouped){
    if(group.size==1){
     val h=group.single()
     item(key="h-${h.n}"){HopCard(d,h){reveal()}}
    }else{
     val first=group.first().n;val last=group.last().n
     val open=expandedSilent[first]==true
     if(!open){
      item(key="g-$first"){
       Surface(onClick={expandedSilent[first]=true},Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),color=cs.surfaceContainerLow){
        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
         Surface(shape=CircleShape,color=cs.surfaceContainerHigh){Box(Modifier.widthIn(min=38.dp).height(38.dp).padding(horizontal=6.dp),contentAlignment=Alignment.Center){Text("$first–$last",maxLines=1,style=type.labelSmall,fontWeight=FontWeight.Bold)}}
         Column(Modifier.weight(1f).padding(horizontal=10.dp)){
          Text("${group.size} 跳未回应（第 $first–$last 跳）",style=type.titleMedium)
          Text("中间节点未返回超时 · 点击展开",style=type.bodySmall,color=cs.onSurfaceVariant)
         }
        }
       }
      }
     }else{
      item(key="c-$first"){
       TextButton({expandedSilent[first]=false}){Text("收起第 $first–$last 跳（${group.size} 跳未回应）")}
      }
      items(group,key={ "h-${it.n}" }){h->HopCard(d,h){reveal()}}
     }
    }
   }
  }else if(!d.running)item{Group(cs.surfaceContainerLow){
   Text(if(d.mtr)"持续测量" else "逐跳诊断",style=type.titleMedium)
   Text(if(d.mtr)"每轮用 ICMP 追踪同一个目标，记录延迟、抖动和跳点变化。可通过通知查看进度和停止测量。" else "IPv4 先用 ICMP，超时后尝试 TCP 443 和 UDP。IPv6 使用 ICMPv6。开启位置查询后可在地图上查看路线。",style=type.bodyMedium)
  }}
  if(!d.running&&d.hops.isEmpty()&&d.records.isNotEmpty()){
   item{Text("最近测量",Modifier.padding(8.dp),style=type.titleMedium)}
   items(d.records.distinctBy{it.optString("host").ifBlank{it.optString("dest")}.lowercase(Locale.ROOT)}.take(3)){record->
    Surface(onClick={d.open(record)},shape=RoundedCornerShape(18.dp),color=cs.surfaceContainerLowest){
     Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){
      Text(record.optString("host").ifBlank{record.optString("dest")},Modifier.weight(1f),style=type.titleMedium)
      Text(if(record.optInt("round")>0)"MTR · ${record.optInt("round")} 轮" else "单次追踪",style=type.labelLarge,color=cs.primary)
      Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null)
     }
    }
   }
  }
 }
}
@Composable fun Trend(d:Dashboard){
 val data=d.series;val valid=data.filterNotNull()
 val jitter=valid.zipWithNext{a,b->kotlin.math.abs(a-b)}.average()
 Group(cs.primaryContainer){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("目标延迟",style=type.titleMedium);Text("已完成 ${d.round} 轮",style=type.labelLarge)}
  Row{listOf("平均" to valid.average(),"最低" to valid.minOrNull(),"最高" to valid.maxOrNull(),"抖动" to jitter).forEach{(label,value)->
   Column(Modifier.weight(1f)){Text("$label ms",style=type.labelSmall);Text(value?.takeIf{it.isFinite()}?.fmt()?:"—",style=type.titleMedium,fontWeight=FontWeight.Bold)}
  }}
  val color=cs.primary;val error=cs.error;val guide=cs.onPrimaryContainer.copy(alpha=.17f)
  Canvas(Modifier.fillMaxWidth().height(48.dp).padding(5.dp)){
   val low=(valid.minOrNull()?:0.0)-2;val high=(valid.maxOrNull()?:1.0)+2
   for(i in 0..2)drawLine(guide,Offset(0f,size.height*i/2),Offset(size.width,size.height*i/2))
   val radius=minOf(4.dp.toPx(),size.width/(3*maxOf(1,data.size)))
   var prev:Offset?=null
   data.forEachIndexed{i,v->
    val p=Offset(size.width*i/maxOf(1,data.lastIndex),if(v==null)size.height else (size.height*(high-v)/(high-low)).toFloat())
    if(v!=null)prev?.let{drawLine(color,it,p,3.dp.toPx())}
    if(v==null){
     val r=radius*1.5f
     drawLine(error,p-Offset(r,r),p+Offset(r,r),1.5.dp.toPx())
     drawLine(error,p-Offset(-r,r),p+Offset(-r,r),1.5.dp.toPx())
    }else drawCircle(color,radius,p)
    prev=if(v==null)null else p
   }
  }
  Text("最近 ${data.size} 轮  ·  有效 ${valid.size} 次  ·  跳点 IP 变化 ${d.stats.values.sumOf{it.changed}} 次",style=type.labelMedium)
 }
}
private fun Dashboard.reportText(table:Boolean)=buildString{
 appendLine("径图 · "+listOf(query,dest).filter{it.isNotBlank()}.distinct().joinToString("   "))
 appendLine(if(showingPrevious)"第 $round 轮完整结果" else state)
 if(table)append(mtrTable(hops,stats)) else for(h in hops){
  appendLine(listOf(h.n.toString(),h.ip.ifBlank{"*"},h.time,h.status,h.city,h.quality,h.asn,h.ptr).filter{it.isNotBlank()}.joinToString("  "))
  stats[h.n]?.let{appendLine("    "+it.line()+"  "+it.range())}
 }
}
private fun Dashboard.share(table:Boolean){
 val report=reportText(table)
 val send=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,report)
 runCatching{app.startActivity(Intent.createChooser(send,"分享追踪报告").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
  .onFailure{android.widget.Toast.makeText(app,"无法打开分享面板，请长按跳点复制",android.widget.Toast.LENGTH_SHORT).show()}
}
internal fun Dashboard.copyText(text:String){
 runCatching{app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("径图",text))}
  .onFailure{android.widget.Toast.makeText(app,"无法复制到剪贴板",android.widget.Toast.LENGTH_SHORT).show()}
  .onSuccess{if(Build.VERSION.SDK_INT<33)android.widget.Toast.makeText(app,"已复制",android.widget.Toast.LENGTH_SHORT).show()}
}
@OptIn(ExperimentalFoundationApi::class)
@Composable fun HopCard(d:Dashboard,h:Hop,reveal:()->Unit){
 var menu by remember{mutableStateOf(false)}
 fun copy(text:String){
  d.copyText(text)
  menu=false
 }
 if(menu)AlertDialog({menu=false},title={Text("第 ${h.n} 跳")},text={Text(h.ip.ifBlank{"未回应"})},confirmButton={TextButton({copy(listOf(h.ip,h.status,h.time,h.city,h.asn,h.ptr,h.note,d.stats[h.n]?.line().orEmpty()).filter{it.isNotBlank()}.joinToString("\n"))}){Text("复制详情")}},dismissButton={if(h.ip.isNotBlank())TextButton({copy(h.ip)}){Text("复制 IP")}})
 Surface(Modifier.fillMaxWidth().combinedClickable(onLongClick={menu=true},onClick={if(h.lat!=null){d.mapView.value=null;d.selected=h.n;reveal()}else menu=true}),shape=RoundedCornerShape(20.dp),color=if(h.reached)cs.primaryContainer else cs.surfaceContainerLowest){
  Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
   Surface(shape=CircleShape,color=if(h.uncertain)warningInk(h) else if(h.reached)cs.primary else cs.surfaceContainerHigh){Box(Modifier.size(38.dp),contentAlignment=Alignment.Center){Text(h.n.toString(),fontWeight=FontWeight.Bold,color=if(h.uncertain)Color.White else LocalContentColor.current)}}
   Column(Modifier.weight(1f).padding(horizontal=10.dp)){
    Text(h.ip.ifEmpty{"未回应"},style=type.titleMedium)
    if(h.status!="未回应"||h.city.isNotEmpty())Text(listOf(h.status,h.city).filter{it.isNotEmpty()}.joinToString(" · "),style=type.bodySmall)
    if(h.asn.isNotBlank())Text(h.asn,style=type.labelLarge,color=cs.primary)
    if(h.ptr.isNotBlank())Text("PTR · "+h.ptr,style=type.bodySmall)
    if(h.quality.isNotEmpty()){
     val warning=h.quality.contains("冲突")||h.quality.contains("Anycast")
     Text(h.quality,style=type.labelLarge,color=if(warning)cs.error else cs.primary)
     if(h.note.isNotEmpty())Text(h.note,style=type.bodySmall,color=cs.onSurfaceVariant)
    }
    d.stats[h.n]?.let{Text(it.line(),style=type.labelMedium,color=cs.primary);if(it.count>0)Text(it.range(),style=type.labelSmall)}
   }
   Column(horizontalAlignment=Alignment.End){Text(h.time,style=type.labelMedium);if(h.lat!=null)Icon(Icons.Default.LocationOn,"定位",tint=cs.primary)}
  }
 }
}
@Composable fun History(d:Dashboard){
 var base by remember{mutableStateOf<org.json.JSONObject?>(null)}
 fun same(a:org.json.JSONObject,b:org.json.JSONObject)=a.optString("dest")==b.optString("dest")||
  a.optString("host").isNotBlank()&&a.optString("host").equals(b.optString("host"),true)
 val formatter=remember{SimpleDateFormat("MM/dd HH:mm",Locale.CHINA)}
 val keys=remember(d.records){
  val counts=mutableMapOf<Long,Int>()
  d.records.map{r->
   val id=r.optLong("session")
   val occurrence=counts.getOrDefault(id,0)
   counts[id]=occurrence+1
   "$id-$occurrence"
  }
 }
 var pending by remember{mutableStateOf<org.json.JSONObject?>(null)}
 var confirm by remember{mutableStateOf(false)}
 LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  item{Heading("历史记录"){TextButton({confirm=true},enabled=d.records.isNotEmpty()&&!d.running){Text("清空")}}}
  item{Text(if(d.running)"请先停止测量再打开快照" else if(base!=null)"选同一目标的另一条记录，第一条显示为虚线" else "保留最近 20 次测量，置顶记录另存",style=type.bodyMedium)}
  itemsIndexed(d.records,key={index,_->keys[index]}){_,r->
   val first=base
   val canCompare=if(first==null)d.records.any{it!==r&&same(it,r)} else same(first,r)
   Surface(onClick={
    when{
     first!=null&&first!==r&&same(first,r)->{d.compare(first,r);base=null}
     first===r->base=null
     else->{base=null;d.open(r)}
    }
   },enabled=!d.running,shape=RoundedCornerShape(22.dp),color=cs.surfaceContainerLowest){
    Column(Modifier.fillMaxWidth().padding(16.dp)){
     val ip=r.optString("dest")
     val host=r.optString("host").ifBlank{ip}
     Text(host,style=type.titleLarge)
     if(host!=ip)Text(ip,style=type.bodySmall)
     Spacer(Modifier.height(4.dp))
     Text(formatter.format(Date(r.optLong("session")))+"   ·   "+(if(r.optInt("round")==0)"单次" else "MTR ${r.optInt("round")} 轮")+"   ·   "+r.optString("status"),style=type.bodyMedium)
     Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
      TextButton({d.pin(r);base=null},enabled=!d.running){Text(if(r.optBoolean("pinned"))"取消置顶" else "置顶")}
      TextButton({when{first==null->base=r;first===r->base=null;else->{d.compare(first,r);base=null}}},
       enabled=!d.running&&canCompare){Text(if(first===r)"取消对比" else if(first==null)"选作对比" else "对比路线")}
      TextButton({base=null;pending=r},enabled=!d.running){Text("删除")}
     }
    }
   }
  }
 }
 pending?.let{item->AlertDialog({pending=null},title={Text("删除这次测量？")},confirmButton={TextButton({d.deleteRecord(item);pending=null}){Text("确认删除")}},dismissButton={TextButton({pending=null}){Text("取消")}})}
 if(confirm)AlertDialog({confirm=false},title={Text("清空本机记录？")},text={Text(if(d.records.any{it.optBoolean("pinned")})"包含已置顶的收藏记录，清空后将一并删除。" else "删除本机保存的所有测量快照。")},confirmButton={TextButton({d.clearHistory();base=null;confirm=false}){Text("清空")}},dismissButton={TextButton({confirm=false}){Text("取消")}})
}
@Composable fun Settings(d:Dashboard){
 Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  Heading("设置")
  PreferencesCard(d)
  Group{
   Text("反向域名 · PTR",style=type.titleMedium)
   Row(verticalAlignment=Alignment.CenterVertically){
    Text(if(d.source==0)"仅离线模式已暂停 PTR" else "向系统 DNS 查询公网跳点，可能公开跳点 IP。仅供辅助判断。",Modifier.weight(1f),style=type.bodySmall)
    Switch(d.rdns&&d.source!=0,{d.rdns=it;d.store()},enabled=!d.running&&d.source!=0)
   }
  }
  PackSettings(d)
  Group{
   Text("外观",style=type.titleMedium)
   Choices(listOf("跟随系统","浅色","深色"),d.appearance){d.appearance=it;d.store()}
   if(Build.VERSION.SDK_INT>=31)Toggle("壁纸动态取色",d.dynamic){d.dynamic=it;d.store()}
   Toggle("地图路线动画",d.motion){d.motion=it;d.store()}
  }
  Group{
   Text("MTR 轮次间隔",style=type.titleMedium)
   Choices(listOf("3 秒","10 秒","30 秒"),listOf(3,10,30).indexOf(d.interval)){d.interval=listOf(3,10,30)[it];d.store()}
   Toggle("保存本机历史",d.save){d.save=it;d.store()}
   Text("每轮最多 30 跳。持续追踪仅使用 ICMP，可通过通知查看进度和停止测量。",style=type.bodySmall)
  }
  Group{
   Text("IP 定位",style=type.titleMedium)
   if(d.packs.city.active)Choices(listOf("仅离线","交叉核验","在线城市"),d.source,!d.running){d.chooseSource(it)}
   Text("仅离线使用本机城市库。交叉核验会与 ipwho.is 比对，在线城市仅采用该服务的城市。启用网段库后，三种模式都会检查网络归属。",style=type.bodySmall)
   Text("橙色表示两库相距超过 50 km 或地区归属冲突，紫色表示 Anycast 多地部署。默认展示 DB-IP 候选位置，点编号可对照两个来源。距离仅表示两库差异。",style=type.bodySmall)
   Text("城市数据 © DB-IP.com · City Lite 与 ASN Lite · CC BY 4.0，城市库覆盖 IPv4，ASN 包覆盖双栈。大陆网段来自 ISPIP（IPNetDB / APNIC）。",style=type.bodySmall)
  }
  Text("径图 3.2   ·   Natural Earth 离线地图\n街道图按当前视野请求 OpenStreetMap 图块。IP 位置仅供参考。",style=type.bodySmall,color=cs.onSurfaceVariant)
 }
}
@Composable fun Toggle(s:String,on:Boolean,change:(Boolean)->Unit){
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(s,Modifier.weight(1f));Switch(on,change)}
}
