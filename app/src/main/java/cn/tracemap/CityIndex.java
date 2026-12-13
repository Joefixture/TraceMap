package cn.tracemap;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

// Build the IPv4 index from the verified DB-IP City Lite CSV with bounded heap usage.
public final class CityIndex {
    public interface Progress { void update(int rows); }
    private static long ip(String s) {
        long value=0,part=0;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='.'){value=value*256+part;part=0;}
            else part=part*10+c-'0';
        }
        return value*256+part;
    }
    private static void parse(String s,String[] row) throws IOException {
        int start=0,field=0;
        boolean quoted=false;
        for(int i=0;i<=s.length();i++){
            char c=i==s.length()?',':s.charAt(i);
            if(c=='"') quoted=!quoted;
            if(!quoted && c==','){
                String x=s.substring(start,i);
                if(x.startsWith("\"")) x=x.substring(1,x.length()-1).replace("\"\"","\"");
                row[field++]=x;
                if(field==8)return;
                start=i+1;
            }
        }
        throw new IOException("CSV");
    }
    public static void build(File gzip,File out,File pool,Progress callback) throws IOException {
        LinkedHashMap<String,Integer> cache=new LinkedHashMap<String,Integer>(8192,.75f,true){
            protected boolean removeEldestEntry(Map.Entry<String,Integer> entry){return size()>65536;}
        };
        long last=-1;
        int rows=0;
        String[] r=new String[8];
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new GZIPInputStream(new FileInputStream(gzip),65536),StandardCharsets.UTF_8),65536);
            DataOutputStream data=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(pool),65536));
            DataOutputStream idx=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(out),65536))){
            idx.writeInt(0x47454f31);idx.writeInt(0);
            String s;
            while((s=in.readLine())!=null){
                int colon=s.indexOf(':');
                if(colon>=0 && colon<s.indexOf(','))break;
                if((rows++ & 32767)==0)callback.update(rows);
                parse(s,r);
                long lo=ip(r[0]),hi=ip(r[1]);
                if(lo<=last||hi<lo)throw new IOException("IPv4");
                if(lo>last+1){idx.writeInt((int)(last+1));idx.writeInt(-1);}
                last=hi;
                int code=-1;
                if(r[3].length()==2 && !"ZZ".equals(r[3])&&!r[5].isEmpty()&&!r[6].isEmpty()&&!r[7].isEmpty()){
                    String key=r[5]+" "+r[3]+"|"+r[6]+"|"+r[7];
                    Integer old=cache.get(key);
                    if(old!=null)code=old;
                    else{
                        float lat=Float.parseFloat(r[6]),lon=Float.parseFloat(r[7]);
                        if(lat!=0||lon!=0){
                            code=data.size();
                            byte[] label=(r[5].trim()+" "+r[3]).getBytes(StandardCharsets.UTF_8);
                            data.writeFloat(lat);data.writeFloat(lon);data.writeShort(label.length);data.write(label);
                        }
                        cache.put(key,code);
                    }
                }
                idx.writeInt((int)lo);idx.writeInt(code);
            }
            if(last<0xdfffffffL)throw new IOException("Incomplete CSV");
            if(last<0xffffffffL){idx.writeInt((int)(last+1));idx.writeInt(-1);}
        }
        try(RandomAccessFile dest=new RandomAccessFile(out,"rw");InputStream source=new FileInputStream(pool)){
            int length=(int)dest.length();
            dest.seek(4);dest.writeInt(length);dest.seek(length);
            byte[] buf=new byte[65536];
            int n;
            while((n=source.read(buf))!=-1)dest.write(buf,0,n);
        }
    }
}
