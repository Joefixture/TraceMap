package cn.tracemap;
import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;
import org.json.*;
import static cn.tracemap.Main.tcp443;
import static cn.tracemap.Main.udpHop;

public class TraceAppState extends Application {
    public Dashboard dashboard;
    private final Handler ui=new Handler(Looper.getMainLooper());
    @Override public void onCreate(){
        super.onCreate();
        dashboard=new Dashboard(this);
    }
    private volatile int generation;
    private ExecutorService traces = Executors.newSingleThreadExecutor();
    private final ExecutorService probes = Executors.newFixedThreadPool(4);
    private ExecutorService places = Executors.newFixedThreadPool(3);
    private final ExecutorService reverse=Executors.newFixedThreadPool(2);
    private final Map<String,String> ptrCache=new ConcurrentHashMap<>();
    private final Set<Process> activeProbes = ConcurrentHashMap.newKeySet();
    private void ptr(int id,int hop,String ip){
        if(id!=generation)return;
        try{
            String name=ptrCache.get(ip);
            if(name==null){
                name=InetAddress.getByName(ip).getCanonicalHostName();
                if(name.equals(ip)||name.length()>253||!name.matches("[A-Za-z0-9_.-]+"))name="";
                if(ptrCache.size()>512)ptrCache.clear();
                ptrCache.put(ip,name);
            }
            if(!name.isEmpty())emit(id,"ptr",hop,name);
        }catch(Exception ignored){}
    }
    private static final Pattern NODE = Pattern.compile("(?im)^\\s*From\\s+(?:(?:[^\\s(]+\\s+)?\\()?([0-9]+(?:\\.[0-9]+){3})\\b");
    private static final Pattern RTT = Pattern.compile("time([=<])([0-9.]+)\\s*ms", Pattern.CASE_INSENSITIVE);

    private synchronized int reset() {
        generation++; Main.setGeneration(generation);
        for (Process p : activeProbes) p.destroyForcibly();
        activeProbes.clear();
        return generation;
    }

    public void stopTrace() { reset(); }
    public void startTrace(String host, int mode, boolean mtr, boolean six, boolean rdns) {
        int id = reset();
        traces.execute(() -> trace(id, host.trim(), mode, mtr,six,rdns));
    }

    private void emit(int id, String kind, Object... args) {
        JSONArray data = new JSONArray().put(kind);
        for(Object arg : args) data.put(arg);
        ui.post(() -> {
            if (generation == id) dashboard.receive(data);
        });
    }

    private static final class HopResult {
        final int ttl;
        final String reply, time, status;
        final boolean arrived, unreachable;
        HopResult(int ttl, String reply, String time, String status, boolean arrived, boolean unreachable) {
            this.ttl = ttl; this.reply = reply; this.time = time; this.status = status;
            this.arrived = arrived; this.unreachable = unreachable;
        }
    }

    private HopResult probeHop(int id, int ttl, String ip, boolean mtr, boolean six,
                               AtomicBoolean pingAvailable, AtomicBoolean done, Set<Process> runProbes) throws Exception {
        if (generation != id || done.get()) return null;
        String out = "";
        long sent = android.os.SystemClock.elapsedRealtime();
        if (pingAvailable.get()) {
            try {
                out = ping(id, ttl, ip, mtr, runProbes, done);
                if (!mtr && out.isEmpty() && generation == id && !done.get()) {
                    sent = android.os.SystemClock.elapsedRealtime();
                    out = ping(id, ttl, ip, false, runProbes, done);
                }
            } catch (IOException e) {
                if (mtr || six) throw e;
                pingAvailable.set(false);
            }
        }
        if (generation != id || done.get()) return null;
        Matcher node = NODE.matcher(out), rtt = RTT.matcher(out);
        boolean arrived = ProbeReply.echo(out, ip);
        String reply = six ? ProbeReply.v6Reply(out, ip) : arrived ? ip : node.find() ? node.group(1) : "";
        boolean unreachable = out.toLowerCase(Locale.ROOT).contains("unreachable");
        if (ip.equals(reply) && !unreachable) arrived = true;
        long elapsed = android.os.SystemClock.elapsedRealtime() - sent;
        String time = rtt.find() ? ProbeReply.time(rtt.group(2), "<".equals(rtt.group(1)), elapsed) : "";
        String status = unreachable ? "ICMP · 不可达" : arrived ? "ICMP · 已到达" : "ICMP · 收到回应";
        if ((mtr || six) && reply.isEmpty()) status = unreachable ? "不可达" : "未回应";
        if (!reply.isEmpty() && time.isEmpty())
            time = ProbeReply.estimate(elapsed);
        if (!six && !mtr && reply.isEmpty() && !unreachable) {
            if (generation != id || done.get()) return null;
            long start = android.os.SystemClock.elapsedRealtime();
            String tcp = tcp443(ip, ttl, id);
            if (generation != id || done.get()) return null;
            if ("connected".equals(tcp)) {
                arrived = true;
                reply = ip;
                status = "TCP 443 · 已建立连接";
            } else if (tcp.startsWith("unreachable:")) {
                reply = tcp.substring("unreachable:".length());
                unreachable = true;
                status = "TCP 443 · 网络报告不可达";
            } else if (tcp.indexOf('.') >= 0) {
                reply = tcp;
                arrived = ip.equals(reply);
                status = arrived ? "TCP 443 · 已到达" : "TCP 443 · 路由器返回 TTL 超时";
            } else {
                String tcpStatus = "error".equals(tcp) ? "TCP 探测不可用" : "TCP 443 未建立连接";
                if (generation != id || done.get()) return null;
                start = android.os.SystemClock.elapsedRealtime();
                String udp = udpHop(ip, ttl, id);
                if (generation != id || done.get()) return null;
                if (udp.startsWith("unreachable:")) {
                    reply = udp.substring("unreachable:".length());
                    unreachable = true;
                    status = "UDP · 网络报告不可达";
                } else if ("arrived".equals(udp)) {
                    reply = ip;
                    arrived = true;
                    status = "UDP · 目标返回端口不可达";
                } else if ("unknown".equals(udp) || "error".equals(udp)) {
                    boolean refused = "refused".equals(tcp);
                    status = refused ? "TCP 443 · 连接被拒绝（未确认到达）"
                            : tcpStatus + ("error".equals(udp) ? "，UDP 探测不可用" : "，UDP 未获跳点地址");
                } else {
                    reply = udp;
                    arrived = ip.equals(udp);
                    status = arrived ? "UDP · 已到达" : "UDP · 路由器返回 TTL 超时";
                }
            }
            if (!reply.isEmpty()) time = (android.os.SystemClock.elapsedRealtime() - start) + " ms";
        }
        return new HopResult(ttl, reply, time, status, arrived, unreachable);
    }

    private void trace(int id, String host, int mode, boolean mtr, boolean six, boolean rdns) {
        AtomicBoolean done = new AtomicBoolean(false);
        Set<Process> runProbes = ConcurrentHashMap.newKeySet();
        ArrayDeque<Future<HopResult>> queue = new ArrayDeque<>();
        try {
            if (host.length()>253 || ProbeReply.ipv6(host)==null&&!host.matches("[a-zA-Z0-9](?:[a-zA-Z0-9.-]*[a-zA-Z0-9])?"))
                throw new IOException("请输入域名或 IP 地址");
            InetAddress dest = null;
            for (InetAddress addr : InetAddress.getAllByName(host))
                if (six ? addr instanceof Inet6Address : addr instanceof Inet4Address) { dest = addr; break; }
            if (dest == null) throw new IOException(six?"目标没有可用 IPv6 地址":"目标没有可用 IPv4 地址");
            String ip = dest instanceof Inet6Address ? ProbeReply.formatIpv6(dest.getAddress()) : dest.getHostAddress();
            emit(id,"target",ip);
            AtomicBoolean pingAvailable = new AtomicBoolean(true);
            final int window = 4;
            int nextSubmit = 1;
            while (nextSubmit <= window && nextSubmit <= 30 && generation == id) {
                final int h = nextSubmit++;
                queue.add(probes.submit(() -> probeHop(id, h, ip, mtr, six, pingAvailable, done, runProbes)));
            }
            for (int ttl=1; ttl<=30 && generation==id; ttl++) {
                emit(id,"progress",ttl,(mtr||six)?"ICMP":"探测中");
                Future<HopResult> f = queue.poll();
                if (f == null) return;
                HopResult r;
                try {
                    r = f.get();
                } catch (ExecutionException e) {
                    Throwable c = e.getCause();
                    if (c instanceof Exception) throw (Exception) c;
                    throw new IOException(c);
                }
                if (generation != id || r == null) return;
                emit(id,"hop",r.ttl,r.reply,r.time,r.status);
                if (!r.reply.isEmpty() && isPublic(r.reply)) {
                    final int hop = r.ttl;
                    final String router = r.reply;
                    if(rdns)reverse.execute(()->ptr(id,hop,router));
                    places.execute(() -> locate(id,hop,router,mode));
                }
                if (r.arrived || r.unreachable) {
                    done.set(true);
                    emit(id,"end",r.arrived?"已到达目标":"网络报告目标不可达"); return;
                }
                if (nextSubmit <= 30 && !done.get() && generation == id) {
                    final int h = nextSubmit++;
                    queue.add(probes.submit(() -> probeHop(id, h, ip, mtr, six, pingAvailable, done, runProbes)));
                }
            }
            emit(id,"end","已达到 30 跳上限");
        } catch(Exception e) {
            emit(id,"end",e instanceof UnknownHostException?"域名解析失败，请检查网络和目标":e.getMessage()==null?"追踪失败":e.getMessage());
        } finally {
            done.set(true);
            for (Future<?> f : queue) f.cancel(true);
            for (Process p : runProbes) { p.destroyForcibly(); activeProbes.remove(p); }
            runProbes.clear();
        }
    }

    private String ping(int id,int ttl,String ip,boolean mtr,Set<Process> runProbes,AtomicBoolean done) throws Exception {
        boolean six=ip.contains(":");
        Process p;
        synchronized(this) {
            if(id!=generation || done.get()) throw new IOException("已停止");
            // With a deadline, some ping versions retry until a reply arrives despite -c 1.

            List<String> command=new ArrayList<>();
            if(six&&new File("/system/bin/ping6").canExecute())command.add("/system/bin/ping6");
            else {command.add("/system/bin/ping");if(six)command.add("-6");}
            Collections.addAll(command,"-n","-c","1","-W","1","-t",String.valueOf(ttl),ip);
            ProcessBuilder cmd=new ProcessBuilder(command);
            p = cmd.redirectErrorStream(true).start();
            activeProbes.add(p);
            runProbes.add(p);
        }
        Runnable watchdog=()->{if(p.isAlive())p.destroyForcibly();};
        ui.postDelayed(watchdog,3000);
        try {
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(p.getInputStream(),"UTF-8"))) {
                String line;
                while((line=reader.readLine())!=null) {
                    if(line.contains("not permitted") || line.contains("Permission denied"))
                        throw new IOException("系统无法执行 ICMP 探测");
                    if(six&&(line.contains("Network is unreachable")||line.contains("No route to host")||line.contains("invalid option")))throw new IOException("当前网络或系统不支持 IPv6 探测");
                    if(six&&!ProbeReply.v6Reply(line,ip).isEmpty() || NODE.matcher(line).find() || ProbeReply.echo(line,ip) ||
                       line.toLowerCase(Locale.ROOT).contains("unreachable"))return line;
                }
            }
            // A transient exit code from ping does not terminate a multi-round measurement.
            return "";
        } finally {
            ui.removeCallbacks(watchdog);
            p.destroyForcibly();
            activeProbes.remove(p);
            runProbes.remove(p);
        }
    }

    private static boolean isPublic(String ip) throws Exception {
        InetAddress a = InetAddress.getByName(ip);
        byte[] b = a.getAddress();
        int x=b[0]&255,y=b[1]&255,z=b[2]&255;
        if(b.length==16)return (x&224)==32 && !(x==32&&y==1&&z==13&&(b[3]&255)==184);
        return !(a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || x==0 || x>=224 ||
            x==100 && y>=64 && y<=127 || x==192 && (y==0 && (z==0||z==2) || y==88 && z==99) ||
            x==198 && (y==18 || y==19 || y==51 && z==100) || x==203 && y==0 && z==113);
    }

    private final Map<String,JSONObject> cache = new ConcurrentHashMap<>();
    private volatile Geo geo;
    private volatile AsnIndex asnIndex;
    public synchronized void clearGeo(){geo=null;asnIndex=null;}
    private synchronized AsnIndex asns() throws IOException {
        if(!OfflinePacksKt.enabled(this,"asn.idx"))return null;
        if(asnIndex==null)asnIndex=new AsnIndex(getFileStreamPath("asn.idx"));
        return asnIndex;
    }
    private synchronized Geo database() {
        if(geo==null) geo=new Geo(getApplicationContext());
        return geo;
    }
    private JSONObject online(String ip) throws Exception {
        JSONObject obj=cache.get(ip);
        if(obj!=null)return obj;
        HttpURLConnection c=(HttpURLConnection)new URL("https://ipwho.is/"+ip).openConnection();
        try{
            c.setUseCaches(false);c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(3500);c.setReadTimeout(3500);
            obj=new JSONObject(read(c.getInputStream()));
            if(!obj.optBoolean("success")||!ip.equalsIgnoreCase(obj.optString("ip")) && !(ip.contains(":")&&ip.equals(ProbeReply.ipv6(obj.optString("ip")))))throw new IOException();
            if(cache.size()>256)cache.clear();
            cache.put(ip,obj);
            return obj;
        }finally{c.disconnect();}
    }
    private void locate(int id,int hop,String ip,int mode) {
        if(id!=generation)return;
        String offline="";
        try{
            AsnIndex db=asns();
            if(db!=null)offline=db.lookup(InetAddress.getByName(ip).getAddress());
            if(!offline.isEmpty())emit(id,"asn",hop,offline);
        }catch(Exception ignored){}
        if(mode<0)return;
        Estimate local=null, remote=null;
        String net="", asn="";
        try{
            if(!ip.contains(":")){Geo db=database();
            net=db.network(ip);
            if(mode!=2)local=db.lookup(ip);}
        }catch(Exception ignored){}
        if(mode!=0 && id==generation){
            try{
                JSONObject o=online(ip);
                JSONObject org=o.optJSONObject("connection");
                if(org!=null){
                    if(org.optInt("asn")>0)asn="AS"+org.optInt("asn");
                    if(!org.optString("isp").isEmpty())asn+=(asn.isEmpty()?"":" · ")+org.optString("isp");
                }
                if(!o.isNull("city")&&!o.isNull("country_code"))
                    remote=new Estimate(o.getString("city").trim()+" "+o.getString("country_code"),o.getDouble("latitude"),o.getDouble("longitude"));
            }catch(Exception ignored){}
        }
        if(offline.isEmpty()&&!asn.isEmpty())emit(id,"asn",hop,asn);
        Location result=GeoKt.resolveLocation(ip,local,remote,net,mode,"");
        Estimate pos=result.getPoint(), alt=result.getAlternate();
        emit(id,"place",hop,pos==null?JSONObject.NULL:pos.getLon(),pos==null?JSONObject.NULL:pos.getLat(),
            result.getLabel(),result.getNote(),result.getQuality(), alt==null?JSONObject.NULL:new JSONArray(java.util.Arrays.asList(alt.getCity(),alt.getLat(),alt.getLon())));
    }
    private static String read(InputStream in) throws IOException {
        try(BufferedReader r=new BufferedReader(new InputStreamReader(in,"UTF-8"))) {
            StringBuilder s=new StringBuilder(); String line;
            while((line=r.readLine())!=null && s.length()<65536) s.append(line).append('\n');
            return s.toString();
        }
    }

}
