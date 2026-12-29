package tv.lanbo;

import android.os.SystemClock;
import org.json.*;
import java.util.*;

// Single writer on the playback UI thread. Snapshots are copied under the
// lock, then encoded by Remote's binder thread without holding the lock.
final class PlaybackTrace {
 static final long BEFORE=60000,AFTER=15000;
 static final int MAX_EVENTS=12;
 static final class Point {
  final long time,wall;
  final int channel;
  final String name,kind;
  final double[] values;
  Point(long t,int c,String n,String k,double... v){
   time=t;wall=System.currentTimeMillis();channel=c;name=n;kind=k;values=v;
  }
  String transfer,pace,constraint;
  double trend=Double.NaN;
  static final String[] keys={"position","buffer","video","read","drops","waiting","age","limit","tier","flow","earlyProtection","avOffsetMs","reserve","target",
    "playSpeed","slowSeconds","capacity","network","effective","totalRate","used","free","eta","lanes","parallel","active","peak","blocked","rescueWins","rescueFailed","rescueCancelled","writeMs","window","edge","damaged","failures","firstMs","requests","reused","prefetch","timeoutMs","pressure","segmentMbps","checkedTs","tsSkips"};
  JSONObject json()throws JSONException{
   JSONObject o=new JSONObject().put("t",time).put("wall",wall).put("ch",channel).put("name",name).put("kind",kind);
   if(transfer!=null)o.put("transfer",transfer);
   if(kind.equals("sample")){
    o.put("paceReason",pace).put("constraint",constraint);
    if(!Double.isNaN(trend)&&!Double.isInfinite(trend))o.put("trend",Math.round(trend*1000)/1000.);
    for(int i=0;i<keys.length;i++){
     double v=values[i];
     if(v>=0&&!Double.isInfinite(v))o.put(keys[i],Math.round(v*1000)/1000.0);
    }
   }
   return o;
  }
 }
 static final class Incident {
  final Point trigger;
  final ArrayList<Point> points;
  Incident(Point p,Collection<Point> history){trigger=p;points=new ArrayList<>(history);}
 }
 private final ArrayDeque<Point> recent=new ArrayDeque<>();
 private final ArrayDeque<Incident> saved=new ArrayDeque<>();
 private int channel;
 private String name="";
 private long lastError;
 private String error="";
 private void trim(long now){
  while(!recent.isEmpty()&&now-recent.peekFirst().time>BEFORE)recent.removeFirst();
 }
 synchronized void tune(int number,String title){
  channel=number;
  name=title!=null&&title.length()<=64&&!title.contains("://")&&!title.contains("?")?title:"频道 "+number;
  lastError=0;
  mark("选台",false);
 }
 synchronized void sample(long t,double pos,double buffer,double rate,double speed,int drops,boolean waiting,long age,int limit,int tier,double flow,boolean protect,double skew,boolean reserve,int target,StreamGuard g){
  LivePipe l=g.p.pipe;
  Point point=new Point(t,channel,name,"sample",pos,buffer,rate/1e6,speed/125000,drops,waiting?1:0,age,limit,tier,flow,protect?1:0,skew,reserve?1:0,target,
   g.playSpeed,g.refilling?(t-g.refillAt)/1000.:0,g.attainable,g.networkMbps,g.effective,g.policy.payload>0?g.policy.payload/1e6:-1,
   g.used,g.policy.availableMiB,g.eta,l==null?-1:l.lanes,l==null?-1:l.parallel,l==null?-1:l.active,l==null?-1:l.peak,
   l==null?-1:l.blocked,l==null?-1:l.wins,l==null?-1:l.failedRescues,l==null?-1:l.cancelledRescues,l==null?-1:l.writeMs,
   l==null?-1:l.window,l==null?-1:l.edge,l==null?-1:l.damaged,l==null?-1:l.failures,l==null?-1:l.stats.firstMs,
   l==null?-1:l.stats.requests,l==null?-1:l.stats.reused,l==null?-1:l.prefetching?1:0,l==null?-1:l.timeoutMs,
   t<g.policy.criticalUntil?2:t<g.policy.trimUntil?1:0,l==null?-1:l.deliveryMbps,l==null?-1:l.checkedTs,l==null?-1:l.tsSkips);
  point.transfer=l==null?g.p.directReason:l.reason();
  point.pace=g.paceReason();point.constraint=g.constraint();point.trend=g.slope;add(point,false);
 }
 synchronized List<Point> current(long now){
  trim(now);
  ArrayList<Point> points=new ArrayList<>(recent.size());
  for(Point p:recent){
   if(p.kind.equals("选台"))points.clear();
   else if(p.kind.equals("sample"))points.add(p);
  }
  return points;
 }
 synchronized void mark(String label,boolean incident){
  add(new Point(SystemClock.elapsedRealtime(),channel,name,label),incident);
 }
 synchronized void warning(String label){
  long t=SystemClock.elapsedRealtime();
  if(t-lastError<1000||label.equals(error)&&t-lastError<5000)return;
  error=label;lastError=t;
  mark(label,true);
 }
 private void add(Point p,boolean incident){
  trim(p.time);
  if(recent.size()>=224)recent.removeFirst();
  recent.addLast(p);
  for(Iterator<Incident> it=saved.descendingIterator();it.hasNext();){
   Incident e=it.next();
   if(p.time-e.trigger.time>AFTER)break;
   if(e.points.size()<300)e.points.add(p);
  }
  if(incident){
   if(saved.size()>=MAX_EVENTS)saved.removeFirst();
   saved.addLast(new Incident(p,recent));
  }
 }
 JSONObject snapshot(long selected,boolean all)throws JSONException{
  List<Point> live;
  ArrayList<Incident> list=new ArrayList<>();
  long now;
  synchronized(this){
   now=SystemClock.elapsedRealtime();trim(now);live=new ArrayList<>(recent);
   for(Incident e:saved)list.add(new Incident(e.trigger,all||selected==e.trigger.time?e.points:Collections.emptyList()));
  }
  JSONArray events=new JSONArray();
  for(Incident e:list){
   JSONObject o=e.trigger.json();
   if(!e.points.isEmpty())o.put("points",encode(e.points));
   events.put(o);
  }
  return new JSONObject().put("now",now).put("recent",encode(live)).put("events",events);
 }
 static JSONArray encode(List<Point> entries)throws JSONException{
  JSONArray a=new JSONArray();
  for(Point p:entries)a.put(p.json());
  return a;
 }
}