package cn.tracemap

import java.util.Locale

internal fun increment(a:Hop,b:Hop):Double?{
 if(b.n!=a.n+1||a.ip.isEmpty()||b.ip.isEmpty()||a.status.substringBefore(" ·")!=b.status.substringBefore(" ·"))return null
 return (b.delay?:return null)-(a.delay?:return null)
}
internal fun diagnosis(hops:List<Hop>,series:List<Double?>):String{
 val max=hops.zipWithNext().mapNotNull{(a,b)->increment(a,b)?.let{Triple(a,b,it)}}.maxByOrNull{it.third}
 val gap=when{
  max==null->"暂无相邻同协议延迟样本"
  max.third<20->"相邻跳未见 ≥20 ms 的延迟增量"
  else->{
   val (a,b,ms)=max
   val cities=if(a.lat!=null&&b.lat!=null&&a.name!=b.name)"（${a.name} → ${b.name}）" else ""
   "第 ${a.n}→${b.n} 跳 RTT +${ms.fmt()} ms$cities"
  }
 }
 val end=if(series.isNotEmpty())"目标未回应 ${(100.0*series.count{it==null}/series.size).fmt()}%（近 ${series.size} 轮）"
  else if(hops.lastOrNull()?.reached==true)"目标已回应" else "尚未确认到达"
 return "$gap · $end"
}
internal fun mtrTable(hops:List<Hop>,stats:Map<Int,Sample>):String=buildString{
 val width=maxOf(15,hops.maxOfOrNull{it.ip.length}?:0)
 fun row(n:String,ip:String,loss:String,sent:String,last:String,avg:String,best:String,worst:String,extra:String)=
  appendLine(String.format(Locale.US,"%3s  %-${width}s %6s %5s %8s %8s %8s %8s  %s",n,ip,loss,sent,last,avg,best,worst,extra))
 row("Hop","IP","Loss%","Snt","Last","Avg","Best","Wrst","PTR / ASN")
 for(h in hops){
  val s=stats[h.n]?:Sample().add(h)
  val valid=s.count>0
  row(h.n.toString(),h.ip.ifEmpty{"*"},(100.0*(s.sent-s.received)/s.sent).fmt(),s.sent.toString(),
   h.time.removeSuffix(" ms").ifEmpty{"-"},if(valid)(s.sum/s.count).fmt() else "-",if(valid)s.min.fmt() else "-",if(valid)s.max.fmt() else "-",
   listOf(h.ptr,h.asn,if(h.ip.isEmpty())h.status else "").filter{it.isNotBlank()}.joinToString("  "))
 }
 append("RTT: ms · ≈ 含进程耗时 · 中间跳未回应不等于端到端丢包")
}
