package tv.lanbo;

import android.util.LruCache;
import static android.os.SystemClock.elapsedRealtime;

// Only keep short-lived aggregates. No URL, token or viewing history is written to disk.
final class RouteBook {
 static final LruCache<String,Grade> records=new LruCache<>(96);
 static class Grade {
  long time=elapsedRealtime(),cool;
  int stalls,early;
  double startup=0.6,flow=1,success=1,response=.35;
  double score(){
   return 35*Math.max(0,1-stalls*.3)+25*Math.min(1,flow/1.5)+15*success+
    15*Math.max(0,1-startup/3)+10*Math.max(0,1-response/2);
  }
 }
 static Grade lookup(String url,boolean create){
  if(url==null)return null;
  Grade g=records.get(url);
  if(g!=null&&elapsedRealtime()-g.time>600000){records.remove(url);g=null;}
  if(g==null&&create){g=new Grade();records.put(url,g);}
  return g;
 }
 static void fail(String url,boolean early,boolean hard){
  Grade g=lookup(url,true);if(g==null)return;
  g.time=elapsedRealtime();g.stalls=Math.min(5,g.stalls+1);
  if(early)g.early=Math.min(4,g.early+1);
  if(hard)g.cool=g.time+30000;
 }
 static String best(Main a,String current,boolean manual){
  if(a.pos<0||a.pos>=a.channels.size()||a.replaying!=null||a.pendingSource!=null)return null;
  Playlist.Channel original=a.channels.get(a.pos);
  Grade old=lookup(current,false);
  if(manual&&(old==null||old.stalls==0||!original.url.equals(current)))return null;
  double best=manual?old.score()+6:-1;
  String result=null;
  for(Playlist.Channel c:a.channels){
   if(c.url.equals(current)||!original.name.equalsIgnoreCase(c.name)||
     !(original.tvg.isEmpty()?c.group.equals(original.group):original.tvg.equals(c.tvg))||
     BufferPolicy.archiveOrFile(c.url))continue;
   Grade g=lookup(c.url,false);
   if(g!=null&&g.cool>elapsedRealtime()||manual&&g==null)continue;
   double score=g==null?65:g.score();
   if(score>best){best=score;result=c.url;}
  }
  return result;
 }
 static void sample(String url,LivePipe l,double flow,boolean stable){
  Grade g=lookup(url,true);if(g==null)return;
  g.time=elapsedRealtime();
  if(flow>=0)g.flow=.75*g.flow+.25*Math.min(2,flow);
  if(stable){g.stalls=Math.max(0,g.stalls-1);g.early=Math.max(0,g.early-1);g.cool=0;}
  if(l!=null){
   g.response=.8*g.response+.2*l.stats.firstMs/1000.;
   g.success=(l.completed+1.)/(1.+l.completed+l.failures+l.damaged);
  }
 }
}