import java.net.InetAddress;
import java.io.*;
import java.util.zip.GZIPInputStream;
import cn.tracemap.AsnIndex;
class VerifyAsn{
 public static void main(String[] args)throws Exception{
  File gz=new File(args[0]);
  File out=File.createTempFile("tracemap-asn",".idx");
  out.deleteOnExit();
  AsnIndex.build(gz,out,rows->{});
  AsnIndex db=new AsnIndex(out);
  int count=0;
  try(BufferedReader reader=new BufferedReader(new InputStreamReader(new GZIPInputStream(new FileInputStream(gz))))){
   int i=0;
   for(String s;(s=reader.readLine())!=null;){
    if(i++%239!=0)continue;
    String[] r=s.split(",",4);
    if("0".equals(r[2].trim()))continue;
    for(int j=0;j<2;j++){
     String label=db.lookup(InetAddress.getByName(r[j]).getAddress());
     if(!label.startsWith("AS"+r[2]+" "))throw new AssertionError(r[j]+" "+label+" "+r[2]);
     count++;
    }
   }
  }
  if(!db.lookup(InetAddress.getByName("127.0.0.1").getAddress()).isEmpty())throw new AssertionError();
  System.out.println("ASN boundaries passed: "+count);
 }
}
