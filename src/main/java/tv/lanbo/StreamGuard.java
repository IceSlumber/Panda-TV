package tv.lanbo;

import android.net.ConnectivityManager;
import android.os.SystemClock;
import android.util.Log;
import java.util.Locale;
import is.xyz.mpv.MPVLib;

final class StreamGuard {
 final MpvPlayer p;
 final Main a;
 final MPVLib m;
 final BufferPolicy policy;
 final ConnectivityManager network;
 int retries,reconnects,applied=-1,limit=-1,ahead=-1;
 long tuneAt,frameMs,lastMove,stableSince,startAt,holdUntil,firstStall;
 int recentStalls;
 String appliedWait;
 double position=-1,buffer=-1;
 boolean alternative,waiting,stopped,highApplied,prebuffer;
 boolean earlyProtection,initialWait,drainedBeforePause;
 final android.util.LruCache<String,Long> earlyDryUntil=new android.util.LruCache<>(48);
 long drySince,lastSample,waitingSince;
 double lastPos=-1;
 int lastDrops;
 long lastTraceIssue,lastReserveAlert;
 boolean fastRecovery,checkedStartup;
 final android.util.LruCache<String,Long> goodRoutes=new android.util.LruCache<>(32);
 // Session-only hints. No additional requests or persistent history.
 final android.util.LruCache<String,Boolean> heavyUrls=new android.util.LruCache<>(64);
 final android.util.LruCache<String,Long> weakUntil=new android.util.LruCache<>(48);
 volatile boolean authError;
 StreamGuard(MpvPlayer owner){
  p=owner;a=p.a;m=p.m;
  policy=new BufferPolicy(a.guide.small,a.guide.low,a.guide.tiny,a.guide.roomForUhd);
  network=(ConnectivityManager)a.getSystemService("connectivity");
 }
 long now(){return SystemClock.elapsedRealtime();}
 boolean cacheOff;
 boolean enabled(){return (a.replaying!=null||a.cacheMode()!=3)&&a.prefs.getBoolean("resilient",true);}
 boolean reconnect(){return a.prefs.getBoolean("reconnect",true);}
 boolean canRun(){return !p.closed&&a.active&&p.attached&&!p.paused;}
 boolean refilling;
 long refillAt;
 final Runnable endRefill=()->setRefill(false);
 void setRefill(boolean on){
  if(on==refilling)return;
  if(on)refillAt=now();else policy.finishRefill(now(),now()-refillAt);
  refilling=on;
  p.ui.removeCallbacks(endRefill);
  if(p.closed)return;
  m.setPropertyString("speed",on?"0.95":"1");
  if(on)p.ui.postDelayed(endRefill,policy.refillLeft);
  a.trace.mark(on?"低余量补充":"恢复常速",false);
 }
 void cancel(){
  setRefill(false);
  p.ui.removeCallbacks(check);p.ui.removeCallbacks(retry);p.ui.removeCallbacks(confirmBuffer);waiting=false;
 }
 void begin(String url){
  setRefill(false);
  if(a.pos>=0&&a.pos<a.channels.size())a.trace.tune(a.pos+1,a.channels.get(a.pos).name);
  cancel();tuneAt=now();frameMs=0;retries=reconnects=0;alternative=stopped=fastRecovery=checkedStartup=false;
  earlyProtection=false;holdUntil=firstStall=recentStalls=0;policy.reset(tuneAt);
  if(a.replaying==null&&enabled()&&!BufferPolicy.archiveOrFile(url)){
   if(a.cacheMode()==2)policy.refillLeft=200000;
   policy.heavy=heavyUrls.get(url)!=null||a.pos>=0&&a.pos<a.channels.size()&&BufferPolicy.highName(a.channels.get(a.pos).name);
   Long protect=earlyDryUntil.get(url);
   earlyProtection=protect!=null&&protect>tuneAt;
   Long until=weakUntil.get(url);
   if(until!=null&&until>tuneAt)policy.level=1;
  }
  apply();
 }
 void started(){
  drainedBeforePause=initialWait=policy.filling=false;policy.resetReserve();lastReserveAlert=0;lastSample=waitingSince=lastTraceIssue=0;lastPos=-1;lastDrops=0;policy.endWait();
  cancel();stopped=false;authError=false;startAt=lastMove=now();stableSince=drySince=0;position=buffer=-1;
  // Never gate manual tunes on filling the live reserve.
  boolean live=a.replaying==null&&p.currentUrl!=null&&!BufferPolicy.archiveOrFile(p.currentUrl);
  boolean recover=live&&enabled()&&reconnects>0;
  if(recover!=prebuffer){
   m.setPropertyString("cache-pause-initial",recover?"yes":"no");
   prebuffer=recover;
  }
  p.ui.postDelayed(check,1500);
 }
 void firstFrame(){
  if(waiting||stopped)return;
  long t=now();
  boolean first=frameMs==0;
  if(first)frameMs=t-tuneAt;
  drySince=0;
  if(a.replaying==null&&enabled()){
   policy.observe((int)value("width"),(int)value("height"),value("video-bitrate"));
   if(first)policy.rendered(t);
   apply();
  }
  if(stableSince==0)stableSince=t;
  a.streamingUntil=t+(policy.filling?2300:1200);
  lastMove=t;
 }
 void apply(){
  if(p.closed)return;
  boolean dynamic=enabled();
  if(!dynamic)policy.filling=false;
  if(!dynamic||now()<policy.trimUntil)setRefill(false);
  int level=dynamic?policy.level:0;
  int mb=dynamic||now()<policy.trimUntil?policy.limit(now()):policy.base;
  boolean high=dynamic&&policy.heavy&&now()>=policy.trimUntil;
  int seconds=high?policy.ahead():level==0?policy.seconds:policy.target();
  String wait=high?policy.recoveryWait():level==0?"0.65":policy.waitSeconds();
  // No forced prebuffer. Only if mpv pauses by itself on a recently
  // starved live stream, leave a little more media before resuming.
  if(dynamic&&earlyProtection&&reconnects==0&&policy.stalls==0&&now()>=policy.trimUntil)
   wait=policy.firstRefill(true);
  if(a.replaying==null&&p.currentUrl!=null&&!BufferPolicy.archiveOrFile(p.currentUrl)){
   long t=now();
   int preset=a.cacheMode();
   if(preset!=3){
    mb=policy.budget(t,preset,mb);
    if(preset==2&&policy.base==8&&!a.guide.wideCache)mb=Math.min(mb,48);
    seconds=policy.windowSeconds(t,preset,seconds);
    if(dynamic)wait=policy.resumeThreshold(t,preset,wait);
   }
  }
  boolean off=a.replaying==null&&a.cacheMode()==3;
  if(off){seconds=0;mb=policy.base;}
  if(off!=cacheOff){
   cacheOff=off;
   m.setPropertyString("cache",off?"no":"yes");
   m.setPropertyString("cache-pause",off?"no":"yes");
   m.setPropertyString("demuxer-readahead-secs",off?"0":a.guide.small?"2":a.guide.low?"3":"4");
  }
  if(level==applied&&mb==limit&&high==highApplied&&seconds==ahead&&wait.equals(appliedWait))return;
  if(high&&p.currentUrl!=null)heavyUrls.put(p.currentUrl,true);
  if(limit!=mb)m.setPropertyString("demuxer-max-bytes",mb+"MiB");
  if(seconds!=ahead)m.setPropertyString("cache-secs",Integer.toString(seconds));
  ahead=seconds;
  // A remembered weak channel can have the same tier as the previous
  // one but still needs the fast startup threshold on a manual tune.
  if(!wait.equals(appliedWait))m.setPropertyString("cache-pause-wait",wait);
  appliedWait=wait;
  applied=level;limit=mb;highApplied=high;
  Log.i("LanboGuard","tier="+level+" limit="+mb+" MiB ahead="+seconds);
 }
 void trim(int level){
  long t=now();
  policy.trim(t,level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
  if(p.pipe!=null)p.pipe.tune(t,policy,false);
  Log.i("LanboGuard","memory level="+level+" cap="+policy.pressureMiB(t));
  holdUntil=t+6000;apply();
 }
 void resumedBuffer(){
  waitingSince=0;drainedBeforePause=initialWait=false;
  policy.endWait();apply();
 }
 final Runnable confirmBuffer=this::confirmBuffering;
 void confirmBuffering(){
  if(!canRun()||waiting||stopped||!p.ready||!p.buffering)return;
  long t=now();
  // A late first segment is already filling the initial window. Escalating
  // the target here would prolong startup and count a false playback stall.
  if(initialWait){
   a.trace.mark("起播等待较长",true);
   a.show("正在载入",false);
   return;
  }
  if(t-firstStall>60000||recentStalls==0){firstStall=t;recentStalls=0;}
  recentStalls++;
  a.trace.mark("缓冲确认",true);
  if(p.currentUrl!=null&&a.replaying==null){
   if(enabled()&&frameMs>0&&BufferPolicy.earlyDry(t-tuneAt-frameMs,buffer))
    earlyDryUntil.put(p.currentUrl,t+600000);
   weakUntil.put(p.currentUrl,t+600000);
   if(!p.compatibility)p.probes.reject(p.currentUrl);
  }
  if(recentStalls>=3&&tryHd())return;
  // A brief burst after sustained depletion is not evidence that the next
  // segment will arrive in time. Do not lower the normal recovery floor.
  if(drainedBeforePause&&highApplied&&a.replaying==null)policy.slowRefill=true;
  policy.stress(t);stableSince=0;apply();
  a.show("缓冲中",false);
 }
 void hiccup(){
  if(!canRun()||waiting||stopped)return;
  if(p.ready&&!p.buffering){
   setRefill(false);
   waitingSince=now();
   p.ui.removeCallbacks(check);p.ui.postDelayed(check,250);
   // Some HLS streams briefly signal paused-for-cache immediately after
   // PLAYBACK_RESTART. Keep startup settings until the first segment settles.
   long age=now()-tuneAt-frameMs;
   initialWait=BufferPolicy.startupWait(age,reconnects,policy.stalls);
   drainedBeforePause=!initialWait&&age>=2500&&policy.protect&&buffer>=0&&buffer<1.15;
   long delay=reconnects==0&&policy.stalls==0?Math.max(550,2200-age):550;
   p.ui.removeCallbacks(confirmBuffer);p.ui.postDelayed(confirmBuffer,delay);
  }
  holdUntil=now()+2800;a.streamingUntil=holdUntil;a.guide.protect("buffer");
 }
 boolean yielding(){return !p.paused&&!stopped&&(waiting||p.buffering||!p.ready||now()<holdUntil);}
 boolean offline(){
  if(p.currentUrl!=null&&p.currentUrl.startsWith("http://127.0.0.1:"))return false;
  try{return network!=null&&network.getActiveNetwork()==null;}catch(RuntimeException e){return false;}
 }
 double value(String key){Double d=m.getPropertyDouble(key);return d==null||Double.isNaN(d)?-1:d;}
 final Runnable check=this::sample;
 void sample(){
  if(!canRun()||waiting||stopped)return;
  long t=now();
  if(p.buffering||!p.ready)a.streamingUntil=t+2800;
  if(p.ready&&!p.awaitingStart){
   double cur=value("time-pos");
   double previous=buffer;
   buffer=value("demuxer-cache-duration");
   if(p.pipe!=null)p.pipe.tune(t,policy,ahead>0&&buffer>=ahead);
   double rate=value("video-bitrate");
   if(a.replaying==null&&enabled())policy.observe(0,0,rate);
   if(policy.heavy&&p.currentUrl!=null&&p.probe==ProbePolicy.Mode.QUICK)p.probes.reject(p.currentUrl);
   if(policy.prioritize(t,t-tuneAt-frameMs,buffer)||policy.heavy&&buffer>=0&&buffer<2.0)
    a.streamingUntil=t+2000;
   if(!p.buffering||buffer<0||buffer>=0.15||buffer>previous+0.002)drySince=0;
   else if(drySince==0)drySince=t;
   if(cur>=0&&(position<0||Math.abs(cur-position)>0.05)){position=cur;lastMove=t;}
   // Distinguish incoming playable duration from video bitrate.
   double speed=value("cache-speed");
   long elapsed=t-lastSample;
   double flow=BufferPolicy.flow(lastPos,cur,previous,buffer,elapsed);
   int drops=p.drops();
   Double sync=m.getPropertyDouble("avsync");
   double skew=sync==null?-1:Math.abs(sync)*1000;
   boolean reserveEntered=false;
   boolean adaptive=enabled()&&a.replaying==null;
   setRefill(adaptive&&p.bounded&&!p.buffering&&frameMs>0&&reconnects==0&&
       cur>lastPos&&lastPos>=0&&drops-lastDrops<10&&skew<200&&
       (a.cacheMode()==2&&p.pipe!=null?
        policy.deepRefill(t,t-tuneAt-frameMs,buffer,flow,refilling):
        policy.refill(t,t-tuneAt-frameMs,previous,buffer,flow,refilling)));
   if(adaptive&&!initialWait&&t-startAt>2500)
    reserveEntered=policy.reserve(previous,buffer,flow,p.buffering);
   if(!adaptive)policy.resetReserve();
   a.trace.sample(t,cur,buffer,rate,speed,drops,p.buffering,t-tuneAt,limit,applied,flow,earlyProtection,skew,policy.protect,a.replaying==null?ahead:-1,parallelInfo());
   if(lastSample!=0&&t-startAt>4000&&t-lastTraceIssue>8000&&!p.buffering&&elapsed<=3000){
    String issue=null;
    if(drops-lastDrops>=5)issue="掉帧增加";
    else if(lastPos>=0&&cur>=0&&(cur<lastPos-.5||cur-lastPos>elapsed*.001+1.5))issue="播放位置跳变";
    else if(skew>300&&skew<60000)issue="音画偏差";
    else if(t-lastMove>=3000&&buffer>=1)issue="有缓存但播放停滞";
    if(issue!=null){a.trace.mark(issue,true);lastTraceIssue=t;}
   }
   lastSample=t;lastPos=cur;lastDrops=drops;
   boolean draining=t-startAt>4000&&buffer>=0&&buffer<0.65&&
       (flow>=0?flow<.8:rate>0&&speed>=0&&speed*8<rate*0.8);
   if(earlyProtection&&(t-startAt>=35000||reconnects>0))earlyProtection=false;
   if(adaptive){
    if(t-startAt>2500){
     if(reserveEntered&&!p.buffering&&t-lastReserveAlert>15000){
      a.trace.mark("缓存余量偏低",true);lastReserveAlert=t;
     }
     if(policy.protect){
      holdUntil=t+3000;a.streamingUntil=holdUntil;
      // Remember repeated near-empty samples only for the affected URL.
      if(policy.thinSamples>=2&&buffer<.85&&t-startAt<=35000&&
         p.currentUrl!=null&&!earlyProtection&&policy.heavy){
       earlyDryUntil.put(p.currentUrl,t+600000);
       earlyProtection=true;
      }
     }
    }
    if(!initialWait&&p.buffering&&waitingSince!=0&&policy.heavy&&policy.base>=10&&t>=policy.trimUntil)
     policy.observeRefill(previous,buffer,elapsed,t-waitingSince);
   }
   boolean stuck=p.buffering||t-lastMove>=2800;
   if(!initialWait&&frameMs>0&&t-tuneAt-frameMs>=2200)policy.sample(t,buffer,stuck||draining);
   apply();
   if(stuck||policy.lowSamples>=2){holdUntil=t+2500;a.streamingUntil=holdUntil;a.guide.protect("slow");}
   if(stuck)stableSince=0;
   if(!stuck&&stableSince==0)stableSince=t;
   if(alternative&&!stuck&&t-stableSince>=8000)goodRoutes.put(p.currentUrl,t+600000);
   if(!stuck&&stableSince!=0&&t-stableSince>=30000)retries=0;
   boolean empty=drySince!=0&&BufferPolicy.starved(t-lastMove,t-drySince,p.buffering,buffer);
   boolean growing=buffer>=0&&buffer>previous+0.002;
   if((empty||t-lastMove>13500&&!growing&&(p.buffering||cur>=0&&buffer>=0&&buffer<0.3))&&a.pendingSource==null&&a.replaying==null&&reconnect()){
    Log.i("LanboGuard","stall="+(empty?"empty":"stalled")+" stillMs="+(t-lastMove)+" dryMs="+(drySince==0?0:t-drySince));
    fastRecovery=empty;failed();return;
   }
  }else if(!checkedStartup&&retries==0&&p.loadedAt==0&&t-startAt>=4000&&
           a.pendingSource==null&&a.replaying==null&&reconnect()&&!authError&&a.prefs.getBoolean("backupLine",true)){
   checkedStartup=true;
   if(!offline()&&backup()!=null){
    fastRecovery=true;failed();return;
   }
  }else if(t-startAt>18000&&a.pendingSource==null&&a.replaying==null&&reconnect()){
   failed();return;
  }
  p.ui.postDelayed(check,p.ready&&(p.buffering||policy.lowSamples>0)?500:1500);
 }
 void stop(String reason){
  cancel();stopped=true;p.ready=p.buffering=false;p.info="mpv · 已停止";p.ui.removeCallbacks(p.retryMissing);a.message=reason;a.show(reason,false);
 }
 void failed(){
  setRefill(false);
  if(!canRun()||waiting||stopped)return;
  if(authError){a.trace.mark("授权失败",true);stop("访问被拒绝，请检查订阅授权");return;}
  if(!reconnect()||BufferPolicy.archiveOrFile(p.currentUrl)||retries>=6){
   stop("播放中断 · 左键重试");return;
  }
  p.ui.removeCallbacks(check);p.ui.removeCallbacks(confirmBuffer);p.ui.removeCallbacks(p.retryMissing);
  a.trace.mark(fastRecovery?"快速重连":"连接中断",true);
  waiting=true;p.buffering=true;p.ready=false;
  goodRoutes.remove(p.currentUrl);
  policy.endWait();
  if(!fastRecovery||policy.stalls==0)policy.stress(now());
  apply();a.guide.protect("reconnect");
  if(!"yes".equals(m.getPropertyString("idle-active")))m.command(new String[]{"stop"});
  schedule(offline()?2000:fastRecovery&&retries==0?0:BufferPolicy.delay(retries));
 }
 void schedule(int ms){
  a.streamingUntil=now()+ms+2000;
  a.show(offline()?"等待网络恢复":"重新连接 · "+(retries+1)+"/6",false);
  p.ui.postDelayed(retry,ms);
 }
 final Runnable retry=this::retryNow;
 void retryNow(){
  if(!waiting||!canRun())return;
  if(!reconnect()){stop("已停止重连 · 左键重试");return;}
  if(offline()){a.streamingUntil=now()+3500;p.ui.postDelayed(retry,2000);return;}
  if(retries>=2&&tryHd())return;
  if((retries==1||fastRecovery)&&a.prefs.getBoolean("backupLine",true)){
   String alt=backup();
   if(alt!=null){p.currentUrl=alt;p.missingTracks=false;alternative=true;}
  }
  fastRecovery=false;retries++;reconnects++;
  Log.i("LanboGuard","retry="+retries+" backup="+alternative);
  p.compatibility=!alternative&&frameMs==0&&retries==1;
  p.pending=p.currentUrl;p.info="mpv · 正在恢复";a.message="";
  p.startPending();
 }
 boolean tryHd(){
  if(!a.prefs.getBoolean("weakHd",false)||a.busy||a.channels.isEmpty()||a.guide.visible||a.settingsDialog!=null||a.replaying!=null||a.pendingSource!=null)return false;
  int hd=Playlist.hdIndex(a.channels,a.channels.get(a.pos));
  if(hd<0)return false;
  a.play(hd);
  a.toast("网络不稳，已切换至 "+a.channels.get(hd).name+" 高清线路");
  return true;
 }
 String backup(){
  if(a.channels.isEmpty()||a.replaying!=null||a.pendingSource!=null)return null;
  Playlist.Channel original=a.channels.get(a.pos);
  String candidate=null;long t=now();
  for(Playlist.Channel c:a.channels){
   if(c==original||c.url.equals(original.url)||c.url.equals(p.currentUrl)||!original.name.equalsIgnoreCase(c.name))continue;
   if(original.tvg.isEmpty()?c.group.equals(original.group):original.tvg.equals(c.tvg))return c.url;
  }
  return null;
 }
 void paused(){setRefill(false);p.ui.removeCallbacks(check);p.ui.removeCallbacks(retry);p.ui.removeCallbacks(confirmBuffer);}
 void resumed(){
  if(stopped||p.closed)return;
  resumedBuffer();policy.resetReserve();lastSample=waitingSince=0;lastPos=-1;drySince=0;lastMove=startAt=now();
  if(waiting){p.ui.removeCallbacks(retry);p.ui.post(retry);}
  else if(p.currentUrl!=null){p.ui.removeCallbacks(check);p.ui.postDelayed(check,1500);}
 }
 String parallelInfo(){
  LivePipe l=p.pipe;
  if(waiting)return "等待重连 · 将重新探测多路";
  if(l==null)return "直连 · "+p.directReason;
  return "并发 "+l.active+"/"+l.lanes+" · 峰值 "+l.peak+(l.blockKiB>0?" · "+l.blockKiB+" KiB":"")+" · "+l.reason();
 }
 String diagnostics(){
  if(p.closed||p.currentUrl==null)return "等待播放";
  String video=m.getPropertyString("video-format");
  if(video==null)video=m.getPropertyString("video-codec");
  int w=(int)value("width"),h=(int)value("height");
  double speed=value("cache-speed"),rate=value("video-bitrate");
  return (a.guide.tiny?"极低内存":a.guide.small?"低内存":a.guide.low?"电视 / 节能":"标准")+"   ·   "+p.info+
    "\n"+(video==null?"正在载入":video+"  "+w+" × "+h)+"   ·   起播 "+(frameMs==0?"—":frameMs+" ms")+"   ·   掉帧 "+p.drops()+
    "\n本次加载 "+(p.loadedAt==0?"—":p.openedMs+" ms")+"   ·   播放准备 "+(p.loadedAt==0?"—":p.decodeMs+" ms")+"   ·   "+p.probe+
    "\n当前缓冲 "+precise(buffer," 秒")+"   ·   前向上限 "+limit+" MiB   ·   保护 "+applied+"/3"+(refilling?" · 0.95×":"")+
    "\n读取 "+precise(speed/125000," Mbps")+"   ·   视频 "+precise(rate/1000000," Mbps")+
    "\n缓冲 "+policy.stalls+" 次   ·   重连 "+reconnects+" 次   ·   "+(p.paused?"已暂停":waiting?"等待重连":alternative?"同台备用线路":"原始线路")+"\n"+parallelInfo();
 }
 static String precise(double v,String unit){return v<0?"—":String.format(Locale.ROOT,"%.2f",v)+unit;}
}
