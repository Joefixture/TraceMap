package cn.tracemap;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.*;
import java.util.zip.GZIPInputStream;

// Two sorted range arrays, followed by a shared UTF-8 string pool.
public final class AsnIndex {
    private static final int MAGIC=0x41534e31;
    private final ByteBuffer data;
    private final int v4,v6,pool;
    public AsnIndex(File file) throws IOException {
        try(FileInputStream stream=new FileInputStream(file)){
            FileChannel c=stream.getChannel();
            if(c.size()<12||c.size()>200000000)throw new IOException("ASN size");
            data=c.map(FileChannel.MapMode.READ_ONLY,0,c.size());
            v4=data.getInt(4);v6=data.getInt(8);
            if(data.getInt(0)!=MAGIC||v4<0||v6<0||12+12L*v4+36L*v6>data.limit())throw new IOException("ASN header");
            pool=12+12*v4+36*v6;
        }
    }
    private int compare(int offset,byte[] key){
        for(int i=0;i<key.length;i++){
            int d=(data.get(offset+i)&255)-(key[i]&255);
            if(d!=0)return d;
        }
        return 0;
    }
    public String lookup(byte[] ip) throws IOException {
        int len=ip.length,base=len==4?12:12+12*v4,stride=2*len+4;
        int lo=0,hi=len==4?v4:v6;
        while(lo<hi){
            int mid=(lo+hi)>>>1;
            if(compare(base+stride*mid,ip)<=0)lo=mid+1;else hi=mid;
        }
        if(lo==0)return "";
        int end=base+(lo-1)*stride+len;
        if(compare(end,ip)<0)return "";
        int off=data.getInt(end+len);
        if(off<0||off>data.limit()-pool-2)throw new IOException("ASN offset");
        ByteBuffer b=data.duplicate();b.position(pool+off);
        int n=b.getShort()&65535;
        if(n>2048||n>b.remaining())throw new IOException("ASN name");
        byte[] bytes=new byte[n];b.get(bytes);
        return new String(bytes,"UTF-8");
    }
    public static String label(long asn,String name){
        String alias="";
        if(asn==4134)alias="电信 163";
        if(asn==4809)alias="电信 CN2";
        if(asn==4837)alias="联通 4837";
        if(asn==9929)alias="联通 9929";
        if(asn==58453)alias="移动 CMI";
        if(asn==9808)alias="中国移动";
        if(asn==13335)alias="Cloudflare";
        String clean=name==null?"":name.trim();
        if(clean.isEmpty())return alias.isEmpty()?"AS"+asn:"AS"+asn+" · "+alias;
        if(!alias.isEmpty()&&clean.toLowerCase(Locale.ROOT).contains(alias.toLowerCase(Locale.ROOT)))return "AS"+asn+" · "+clean;
        return "AS"+asn+" · "+(alias.isEmpty()?clean:alias+" · "+clean);
    }
    private static int cmpBytes(byte[] a,byte[] b){
        for(int i=0;i<a.length;i++){
            int d=(a[i]&255)-(b[i]&255);
            if(d!=0)return d;
        }
        return 0;
    }
    private static byte[] parse(String ip) throws IOException {
        if(ip.indexOf(':')>=0)return InetAddress.getByName(ip).getAddress();
        byte[] a=new byte[4];int j=0,n=0;
        for(int i=0;i<=ip.length();i++){
            char c=i==ip.length()?'.':ip.charAt(i);
            if(c=='.'){if(j==4||n>255)throw new IOException("address");a[j++]=(byte)n;n=0;}
            else if(c>='0'&&c<='9')n=n*10+c-'0';else throw new IOException("address");
        }
        if(j!=4)throw new IOException("address");
        return a;
    }
    public static void build(File gz,File out,CityIndex.Progress callback)throws IOException{
        int four=0,six=0;
        byte[] prevEnd4=null,prevEnd6=null;
        HashMap<Long,Integer> offsets=new HashMap<>();
        ByteArrayOutputStream pool=new ByteArrayOutputStream();
        DataOutputStream names=new DataOutputStream(pool);
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new GZIPInputStream(new FileInputStream(gz),65536),"UTF-8"),65536);
            DataOutputStream index=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(out),65536))){
            index.writeInt(MAGIC);index.writeLong(0);
            String s;
            while((s=in.readLine())!=null){
                if(((four+six)&8191)==0)callback.update(four+six);
                if(s.length()>8192||four+six>4000000||pool.size()>32000000)throw new IOException("ASN limit");
                int a=s.indexOf(','),b=s.indexOf(',',a+1),c=s.indexOf(',',b+1);
                if(a<=0||b<=a+1||c<=b+1)throw new IOException("ASN CSV");
                long id=Long.parseLong(s.substring(b+1,c).trim());
                if(id<=0)continue;
                byte[] start=parse(s.substring(0,a)),end=parse(s.substring(a+1,b));
                if(start.length!=end.length||(start.length==4&&six>0))throw new IOException("ASN order");
                if(cmpBytes(start,end)>0)throw new IOException("ASN range");
                if(start.length==4){
                    if(prevEnd4!=null&&cmpBytes(start,prevEnd4)<=0)throw new IOException("ASN order");
                    prevEnd4=end;
                }else{
                    if(prevEnd6!=null&&cmpBytes(start,prevEnd6)<=0)throw new IOException("ASN order");
                    prevEnd6=end;
                }
                Integer offset=offsets.get(id);
                if(offset==null){
                    String name=s.substring(c+1).trim();
                    if(name.length()>=2&&name.startsWith("\"")&&name.endsWith("\""))name=name.substring(1,name.length()-1).replace("\"\"","\"");
                    byte[] bytes=label(id,name).getBytes("UTF-8");
                    if(bytes.length>2048)throw new IOException("name");
                    offset=pool.size();offsets.put(id,offset);names.writeShort(bytes.length);names.write(bytes);
                }
                index.write(start);index.write(end);index.writeInt(offset);
                if(start.length==4)four++;else six++;
            }
            if(four==0||six==0)throw new IOException("ASN empty");
            pool.writeTo(index);
        }
        try(RandomAccessFile f=new RandomAccessFile(out,"rw")){f.seek(4);f.writeInt(four);f.writeInt(six);}
    }
}
