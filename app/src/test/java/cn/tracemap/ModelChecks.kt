package cn.tracemap

import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import java.io.RandomAccessFile
import kotlin.math.abs

fun main(){
 val a=Estimate("Tokyo JP",35.68,139.69)
 val b=Estimate("Singapore SG",1.35,103.82)
 fun locate(mode:Int,ip:String="192.0.2.1")=resolveLocation(ip,a,b,"Google",mode,"")
 check(locate(0).point==a && !locate(0).note.contains("ipwho"))
 check(locate(2).point==b && !locate(2).note.contains("DB-IP"))
 check(locate(1).alternate==b && locate(1).quality.contains("冲突"))
 check(locate(1,"1.1.1.1").quality.contains("Anycast"))
 check(!Estimate("Invalid ZZ",0.0,0.0).valid())
 val one=Hop(1,"192.0.2.1","≈42 ms","","",20.0,179.8)
 val two=one.copy(n=2,lon=-179.8)
 val cam=fit(listOf(one,two),420.0,520.0)
 check(cam.zoom>6)
 val anchor=cam.project(one.xy(),XY(0.0,0.0))
 val moved=cam.move(anchor,XY(0.0,0.0),2.0,18.0)
 check(abs(moved.project(one.xy(),XY(0.0,0.0)).x-anchor.x)<.00001)
 val stat=Sample().add(one).add(Hop(2,"","","")).add(two.copy(ip="192.0.2.2",time="12 ms"))
 check(stat.sent==3 && stat.received==2 && stat.changed==1 && stat.sum==54.0 && stat.count==2)
 val folder=Files.createTempDirectory("tm-check").toFile()
 try{
  val file=File(folder,"input")
  file.writeBytes(byteArrayOf(0,0,0,1))
  check(loadRanges(file).isEmpty())
  file.writeBytes(ByteArray(12))
  check(loadRanges(file).size==3)
  val out=File(folder,"out")
  fun build(csv:String){
   GZIPOutputStream(file.outputStream()).bufferedWriter().use{it.write(csv)}
   CityIndex.build(file,out,File(folder,"pool")){}
  }
  val row="1.0.0.0,223.255.255.255,AS,JP,Tokyo,\"Tokyo, West\",35.68,139.69\n"
  build(row)
  RandomAccessFile(out,"r").use{
   check(it.readInt()==0x47454f31 && it.readInt()==32)
   check(it.readInt()==0 && it.readInt()==-1 && it.readInt()==16777216 && it.readInt()==0)
   it.seek(40);check(it.readUTF()=="Tokyo, West JP")
  }
  check(runCatching{build(row+row)}.exceptionOrNull() is java.io.IOException)
 }finally{folder.deleteRecursively()}
 val old=listOf(one,two)
 val pending=listOf(one,Hop(2,"","","未回应"))
 check(publishedRoute(old,pending,1,false,"")==old)
 check(publishedRoute(old,pending,0,false,"")==pending)
 check(publishedRoute(old,pending,2,true,"")==listOf(one))
 val rejected=(12..30).map{Hop(it,"","","TCP 443 · 连接被拒绝（未确认到达）")}
 check(rejected.visibleRoute("").single().status.contains("12–30"))
 check(rejected.visibleRoute("",false).size==1)
 val later=two.copy(n=20)
 check((rejected.take(8)+later).visibleRoute("").last()==later)
 check(citySource(2,false)==1 && citySource(2,true)==2 && citySource(0,false)==0)
 val link=two.copy(time="192 ms")
 check(increment(one,link)==150.0)
 check(increment(one,link.copy(n=3))==null)
 check(diagnosis(listOf(one,link),listOf(3.0,null)).contains("50.0%"))
 check(mtrTable(listOf(one),emptyMap()).contains("192.0.2.1"))
 check(AsnIndex.label(13335,"Cloudflare, Inc.")=="AS13335 · Cloudflare, Inc.")
 check(AsnIndex.label(4809,"China Telecom").contains("电信 CN2"))
 val asnFolder=Files.createTempDirectory("tm-asn").toFile()
 try{
  val gz=File(asnFolder,"asn.gz")
  val idx=File(asnFolder,"asn.idx")
  fun buildAsn(csv:String){
   GZIPOutputStream(gz.outputStream()).bufferedWriter().use{it.write(csv)}
   AsnIndex.build(gz,idx){}
  }
  buildAsn(
   "0.0.0.0,0.255.255.255,0,Not routed\n"+
   "1.1.1.0,1.1.1.255,13335,\"Cloudflare, Inc.\"\n"+
   "2606:4700:4700::,2606:4700:4700::ffff,13335,\"Cloudflare, Inc.\"\n"
  )
  val db=AsnIndex(idx)
  check(db.lookup(java.net.InetAddress.getByName("0.0.0.1").address).isEmpty())
  check(db.lookup(java.net.InetAddress.getByName("1.1.1.1").address)=="AS13335 · Cloudflare, Inc.")
  check(db.lookup(java.net.InetAddress.getByName("2606:4700:4700::1111").address)=="AS13335 · Cloudflare, Inc.")
  check(runCatching{buildAsn("1.1.1.0,1.1.1.255,13335,A\n1.1.1.128,1.1.1.255,13335,A\n2606:4700::,2606:4700::1,13335,A\n")}.exceptionOrNull() is java.io.IOException)
 }finally{asnFolder.deleteRecursively()}
 println("Model checks passed")
}
