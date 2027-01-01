package cn.crossdesk.mobile.session;

import org.json.JSONObject;
import java.util.ArrayDeque;
import java.util.Locale;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.input.RemoteShortcuts;

/** Monotonic, thread-safe measurements; the UI samples these once a second, as on iOS. */
public final class RemoteNetworkStatistics {
    public static final class Traffic {
        public final long inbound,outbound;public final double loss;
        public Traffic(JSONObject json){inbound=json.optLong("inbound",-1);outbound=json.optLong("outbound",-1);loss=json.optDouble("loss",Double.NaN);}
    }
    public static final class Report {
        public final Traffic[] traffic=new Traffic[4];public final int mode;public final boolean srtp;public final double rtt;
        public final String decoder,localEndpoint,remoteEndpoint,relayProtocol;
        public Report(JSONObject json){
            String[] keys={"video","audio","data","total"};
            for(int i=0;i<keys.length;i++){JSONObject item=json.optJSONObject(keys[i]);traffic[i]=item==null?null:new Traffic(item);}
            mode=json.optInt("mode",2);srtp=json.optBoolean("srtp");rtt=json.optDouble("rtt",Double.NaN);
            decoder=json.optString("decoder","");
            relayProtocol=json.optString("relayProtocol","");
            localEndpoint=json.optString("localEndpoint","");
            remoteEndpoint=json.optString("remoteEndpoint","");
        }
    }
    public static final class Snapshot {
        public final Report report;public final int fps,width,height;public final double latency,rtt;
        public final String remoteEncoder,localDecoder,host,captureMethod;
        public Snapshot(Report report,int fps,int width,int height,double latency,double rtt,
                 String remoteEncoder,String localDecoder,String host,String captureMethod) {
            this.report=report;this.fps=fps;this.width=width;this.height=height;
            this.latency=latency;this.rtt=rtt;this.remoteEncoder=remoteEncoder;
            this.localDecoder=localDecoder;this.host=host;this.captureMethod=captureMethod;
        }
        public String mode(){return report==null?"—":report.mode==0?L10n.tr("P2P 直连"):report.mode==1?L10n.tr("TURN 中继")+(report.relayProtocol.isEmpty()?"":" ("+report.relayProtocol+")"):"—";}
        public String resolution(){return width>0&&height>0?width+" × "+height:"—";}
    }
    private static final class Frame {
        public final double time,latency;public final int count;
        public Frame(double time,double latency,int count){this.time=time;this.latency=latency;this.count=count;}
    }
    private Report report;
    private String remoteEncoder="", host="—", captureMethod="";
    private double reportTime,rttTime,averageRtt=Double.NaN;
    private long lastFrameId;
    private boolean resetPending;
    private int width,height;
    private final ArrayDeque<Frame> frames=new ArrayDeque<>();
    public static double now(){return System.nanoTime()/1_000_000_000.0;}
    public synchronized void receiveHost(String platform, String version) {
        String name = platform.isEmpty() || platform.equals("unknown") ? "—" : RemoteShortcuts.platformName(platform);
        host = name.equals("—") && version.isEmpty() ? "—" : name + " / " + (version.isEmpty() ? "—" : version);
    }
    public synchronized void receiveVideoStatus(String encoder, String method) {
        remoteEncoder = encoder;
        captureMethod = method;
    }
    public synchronized void receive(Report value,double now){
        report=value;reportTime=now;
        if(!Double.isFinite(value.rtt)||value.rtt<0||value.rtt>2000)return;
        averageRtt=Double.isFinite(averageRtt)&&now-rttTime<3?averageRtt+.25*(value.rtt-averageRtt):value.rtt;rttTime=now;
    }
    public synchronized void frame(long id,double latency,int width,int height,double now){
        if(id<=lastFrameId||width<=0||height<=0)return;
        // Count skipped native frame IDs so throttled JNI stats still report true FPS.
        int delta=(lastFrameId>0&&!resetPending)?(int)Math.min(id-lastFrameId,240L):1;
        resetPending=false;lastFrameId=id;this.width=width;this.height=height;
        // Native code validates clock calibration before adding local decode/render waits.
        // A valid but slow frame must not disappear just because its delay exceeds 5 s.
        prune(now);frames.addLast(new Frame(now,Double.isFinite(latency)&&latency>=0?latency:Double.NaN,Math.max(1,delta)));
        while(frames.size()>240)frames.removeFirst();
    }
    public synchronized void resetVideo(){frames.clear();width=height=0;resetPending=true;}
    public synchronized Snapshot snapshot(double now){
        prune(now);double total=0;int count=0;int fps=0;
        for(Frame frame:frames){fps+=frame.count;if(Double.isFinite(frame.latency)){total+=frame.latency;count++;}}
        return new Snapshot(now-reportTime<3?report:null,fps,width,height,count==0?Double.NaN:total/count,now-rttTime<3?averageRtt:Double.NaN,remoteEncoder,report==null?"":report.decoder,host,captureMethod);
    }
    private void prune(double now){while(!frames.isEmpty()&&now-frames.peekFirst().time>=1)frames.removeFirst();}
    public static String bitrate(long value){return value<0?"—":value>=1_000_000?String.format(Locale.ROOT,"%.1f Mbps",value/1_000_000.0):value>=1000?String.format(Locale.ROOT,"%.0f Kbps",value/1000.0):value+" bps";}
    public static String loss(double value){return Double.isFinite(value)&&value>=0?String.format(Locale.ROOT,"%.1f%%",value*100):"—";}
    public static String latency(double value){return !Double.isFinite(value)||value<0?"—":value<1?"<1 ms":String.format(Locale.ROOT,"%.0f ms",value);}
}
