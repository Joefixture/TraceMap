package cn.tracemap;
class ReplyTest{
 public static void main(String[] args){
  String ip="1.1.1.1";
  for(String line:new String[]{"64 bytes from 1.1.1.1: icmp_seq=1","  64 BYTES FROM 1.1.1.1 icmp_seq=1","PING test\n64 bytes from one.one (1.1.1.1): seq=1","56 bytes from 1.1.1.1"})
   if(!ProbeReply.echo(line,ip))throw new AssertionError(line);
  for(String line:new String[]{"64 bytes from 1.1.1.10:","From 1.1.1.2 Time to live exceeded","PING 1.1.1.1 (1.1.1.1)","100% packet loss",""})
   if(ProbeReply.echo(line,ip))throw new AssertionError(line);
  if(!ProbeReply.time("8813749630151002",false,170).equals("≈170 ms"))throw new AssertionError();
  if(!ProbeReply.time("0.000",false,40).equals("≈40 ms"))throw new AssertionError();
  if(!ProbeReply.time("119.7",false,127).equals("119.7 ms"))throw new AssertionError();
  if(!ProbeReply.time("x",false,5000).isEmpty())throw new AssertionError();
  for(String bad:new String[]{"https://user@example.com","1.2.3.256","1.2","01.0.0.1","-a","test name","file:///tmp",""})
   if(ProbeReply.host(bad)!=null)throw new AssertionError(bad);
  for(String good:new String[]{" example.com ","https://example.com:443/foo?abc","example.com.","example.com/path"})
   if(!"example.com".equals(ProbeReply.host(good)))throw new AssertionError(good);
  for(String bad:new String[]{"example.com:0","example.com:65536","https://例子.测试:abc","a:b:3","example.com:","https://a@例子.测试/","host%40test"})
   if(ProbeReply.host(bad)!=null)throw new AssertionError(bad);
  if(!"example.com".equals(ProbeReply.host("example.com:443")))throw new AssertionError();
  if(!ip.equals(ProbeReply.host("1.1.1.1:8080")))throw new AssertionError();
  if(!"xn--fsqu00a.xn--0zwm56d".equals(ProbeReply.host("https://例子.测试/abc")))throw new AssertionError();
  String loop=ProbeReply.ipv6("::1");
  if(!"::1".equals(ProbeReply.host("::1")))throw new AssertionError();
  if(!"::1".equals(ProbeReply.host("https://[::1]:443/test")))throw new AssertionError();
  if(!loop.equals(ProbeReply.v6Reply("64 bytes from ::1: icmp_seq=1",loop)))throw new AssertionError();
  if(ProbeReply.v6Reply("64 bytes from ::2: icmp_seq=1",loop).length()>0)throw new AssertionError();
  if(!ProbeReply.ipv6("2001:db8::12").equals(ProbeReply.v6Reply("From 2001:db8::12 icmp_seq=1 Time exceeded",loop)))throw new AssertionError();
  if(!"2606:4700:4700::1111".equals(ProbeReply.ipv6("2606:4700:4700:0:0:0:0:1111")))throw new AssertionError();
  if(!"2001:db8:0:1::2".equals(ProbeReply.ipv6("2001:db8:0:1:0:0:0:2")))throw new AssertionError();
  if(!"2001:db8::1:0:0:2".equals(ProbeReply.ipv6("2001:db8:0:0:1:0:0:2")))throw new AssertionError();
  if(!"::".equals(ProbeReply.ipv6("0:0:0:0:0:0:0:0")))throw new AssertionError();
  if(!"2001:db8::1".equals(ProbeReply.v6Reply("From 2001:db8::1, icmp_seq=1 Time exceeded",loop)))throw new AssertionError();
  if(!"fe80::1".equals(ProbeReply.v6Reply("From fe80::1%wlan0: icmp_seq=1 Time exceeded",loop)))throw new AssertionError();
  if(!"2001:4860:4860::8888".equals(ProbeReply.v6Reply("64 bytes from dns.google (2001:4860:4860::8888): icmp_seq=1","2001:4860:4860::8888")))throw new AssertionError();
  System.out.println("47 checks passed");
 }
}
