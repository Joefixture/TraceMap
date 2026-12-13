package cn.tracemap;

import java.util.regex.Pattern;
import java.util.regex.Matcher;

final class ProbeReply {
    private static final Pattern ECHO=Pattern.compile(
        "(?im)^\\s*\\d+\\s+bytes\\s+from\\s+(?:[^\\s(]+\\s*\\()?([0-9]+(?:\\.[0-9]+){3})\\)?(?=[:\\s]|$)");
    static String formatIpv6(byte[] b){
        int[] hextets=new int[8];
        for(int i=0;i<8;i++)hextets[i]=((b[2*i]&255)<<8)|(b[2*i+1]&255);
        int bestStart=-1,bestLen=0,curStart=-1,curLen=0;
        for(int i=0;i<8;i++){
            if(hextets[i]==0){
                if(curLen==0)curStart=i;
                curLen++;
                if(curLen>bestLen){bestStart=curStart;bestLen=curLen;}
            }else{
                curLen=0;
            }
        }
        if(bestLen<2){bestStart=-1;bestLen=0;}
        StringBuilder sb=new StringBuilder();
        for(int i=0;i<8;){
            if(i==bestStart){
                sb.append("::");
                i+=bestLen;
            }else{
                if(i>0&&!(bestLen>0&&i==bestStart+bestLen))sb.append(':');
                sb.append(Integer.toHexString(hextets[i]));
                i++;
            }
        }
        return sb.toString();
    }
    static String ipv6(String raw){
        if(raw.indexOf(':')<0||!raw.matches("[a-fA-F0-9:.]+"))return null;
        try {
            java.net.InetAddress ip=java.net.InetAddress.getByName(raw);
            return ip instanceof java.net.Inet6Address?formatIpv6(ip.getAddress()):null;
        }catch(Exception ignored){return null;}
    }
    static String v6Reply(String line,String target){
        String s=line.trim().toLowerCase(java.util.Locale.ROOT);
        boolean echo=s.matches("[0-9]+ bytes from .*");
        if(!echo&&!s.startsWith("from "))return "";
        String rest=s.substring(s.indexOf("from ")+5).trim();
        String token=rest.split("[\\s,%)]",2)[0];
        String addr=ipv6(token);
        if(addr==null&&token.endsWith(":"))addr=ipv6(token.substring(0,token.length()-1));
        if(addr==null){
            int lp=rest.indexOf('('),rp=lp>=0?rest.indexOf(')',lp+1):-1;
            if(rp>lp+1)addr=ipv6(rest.substring(lp+1,rp).split("%",2)[0]);
        }
        return addr!=null&&(!echo||addr.equals(target))?addr:"";
    }
    static String host(String input){
        String h=input.trim();
        if(h.length()>4096)return null;
        try{
            if(h.isEmpty())return null;
            String v6=ipv6(h);
            if(v6!=null)return v6;
            java.net.URI uri=new java.net.URI(h.matches("(?i)^https?://.*")?h:"https://"+h);
            // getHost() drops internationalized names. Validate the authority before IDN conversion.
            h=uri.getRawAuthority();
            if(h==null || h.contains("@") || h.contains("%"))return null;
            if(h.startsWith("[")){
                int close=h.indexOf(']');
                String bracketed=close>1?ipv6(h.substring(1,close)):null;
                if(close<0||bracketed==null)return null;
                String suffix=h.substring(close+1);
                if(!suffix.isEmpty()&&(!suffix.matches(":[0-9]{1,5}")||Integer.parseInt(suffix.substring(1))<1||Integer.parseInt(suffix.substring(1))>65535))return null;
                return bracketed;
            }
            int colon=h.indexOf(':');
            if(colon>=0){
                String port=h.substring(colon+1);
                if(!port.matches("[0-9]{1,5}") || Integer.parseInt(port)<1 || Integer.parseInt(port)>65535)return null;
                h=h.substring(0,colon);
            }
            h=java.net.IDN.toASCII(h,java.net.IDN.USE_STD3_ASCII_RULES);
            if(h.endsWith("."))h=h.substring(0,h.length()-1);
            if(h.isEmpty()||h.length()>253)return null;
            if(h.matches("[0-9.]+")){
                String[] parts=h.split("[.]",-1);
                if(parts.length!=4)return null;
                for(String part:parts)if(!part.matches("0|[1-9][0-9]{0,2}")||Integer.parseInt(part)>255)return null;
            }
            return h;
        }catch(Exception invalid){return null;}
    }
    static String time(String value,boolean less,long elapsed){
        try {
            double ms=Double.parseDouble(value);
            // A guest clock or malformed timestamp can make ping claim a multi-year RTT.
            if(ms>0 && ms<=Math.min(elapsed+10,4000))return (less?"<":"")+value+" ms";
        } catch(NumberFormatException ignored) {}
        return estimate(elapsed);
    }
    static String estimate(long elapsed){
        return elapsed>=0&&elapsed<=4000?"≈"+Math.max(1,elapsed)+" ms":"";
    }
    static boolean echo(String text,String target){
        Matcher m=ECHO.matcher(text);
        while(m.find())if(target.equals(m.group(1)))return true;
        return false;
    }
}
