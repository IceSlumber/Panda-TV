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
 int retries,reconnects,applied=-1,limit=-1;
 long tuneAt,frameMs,lastMove,stableSince,startAt,holdUntil,firstStall;
 int recentStalls;
 double position=-1,buffer=-1;
 boolean alternative,waiting,stopped;
 volatile boolean authError;
 StreamGuard(MpvPlayer owner){
  p=owner;a=p.a;m=p.m;
  policy=new BufferPolicy(a.guide.small,a.guide.low,a.guide.tiny);
  network=(ConnectivityManager)a.getSystemService("connectivity");
 }
 long now(){return SystemClock.elapsedRealtime();}
 boolean enabled(){return a.prefs.getBoolean("resilient",true);}
 boolean reconnect(){return a.prefs.getBoolean("reconnect",true);}
 boolean canRun(){return !p.closed&&a.active&&p.attached&&!p.paused;}
 void cancel(){
  p.ui.removeCallbacks(check);p.ui.removeCallbacks(retry);p.ui.removeCallbacks(confirmBuffer);waiting=false;
 }
 void begin(){
  cancel();tuneAt=now();frameMs=0;retries=reconnects=0;alternative=stopped=false;
  holdUntil=firstStall=recentStalls=0;policy.reset(tuneAt);apply();
 }
 void started(){
  cancel();stopped=false;authError=false;startAt=lastMove=now();stableSince=0;position=buffer=-1;
  p.ui.postDelayed(check,1500);
 }
 void firstFrame(){
  if(waiting||stopped)return;
  long t=now();
  if(frameMs==0)frameMs=t-tuneAt;
  if(stableSince==0)stableSince=t;
  a.streamingUntil=t+1200;
  lastMove=t;
 }
 void apply(){
  if(p.closed)return;
  boolean dynamic=enabled();
  int level=dynamic?policy.level:0;
  int mb=dynamic||now()<policy.trimUntil?policy.limit(now()):policy.base;
  if(level==applied&&mb==limit)return;
  if(limit!=mb)m.setPropertyString("demuxer-max-bytes",mb+"MiB");
  if(level!=applied){
   m.setPropertyString("cache-secs",Integer.toString(level==0?policy.seconds:policy.target()));
   m.setPropertyString("cache-pause-wait",level==0?"0.65":policy.waitSeconds());
  }
  applied=level;limit=mb;
  Log.i("LanboGuard","tier="+level+" limit="+mb+" MiB");
 }
 void trim(){
  policy.trim(now());holdUntil=now()+6000;apply();
 }
 final Runnable confirmBuffer=this::confirmBuffering;
 void confirmBuffering(){
  if(!canRun()||waiting||stopped||!p.ready||!p.buffering)return;
  long t=now();
  if(t-firstStall>60000||recentStalls==0){firstStall=t;recentStalls=0;}
  recentStalls++;
  if(recentStalls>=3&&tryHd())return;
  policy.stress(t);stableSince=0;apply();
  a.show("缓冲中",false);
 }
 void hiccup(){
  if(!canRun()||waiting||stopped)return;
  if(p.ready&&!p.buffering){
   // Some HLS streams briefly signal paused-for-cache immediately after
   // PLAYBACK_RESTART. Keep startup settings until the first segment settles.
   long age=now()-tuneAt-frameMs;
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
   buffer=value("demuxer-cache-duration");
   if(cur>=0&&(position<0||Math.abs(cur-position)>0.05)){position=cur;lastMove=t;}
   // A real-time stream can normally have little buffered data. Protect only
   // after repeated samples with both low reserves and insufficient input.
   boolean draining=false;
   if(buffer>=0&&buffer<0.65&&t-startAt>4000){
    double rate=value("video-bitrate"),speed=value("cache-speed");
    draining=rate>0&&speed>=0&&speed*8<rate*0.8;
   }
   boolean stuck=p.buffering||t-lastMove>=2800;
   if(frameMs>0&&t-tuneAt-frameMs>=2200)policy.sample(t,buffer,stuck||draining);
   apply();
   if(stuck||policy.lowSamples>=2){holdUntil=t+2500;a.streamingUntil=holdUntil;a.guide.protect("slow");}
   if(!stuck&&stableSince==0)stableSince=t;
   if(!stuck&&stableSince!=0&&t-stableSince>=30000)retries=0;
   if(t-lastMove>13500&&(p.buffering||cur>=0&&buffer>=0&&buffer<0.3)&&a.pendingSource==null&&a.replaying==null&&reconnect()){
    failed();return;
   }
  }else if(t-startAt>18000&&a.pendingSource==null&&a.replaying==null&&reconnect()){
   failed();return;
  }
  p.ui.postDelayed(check,1500);
 }
 void stop(String reason){
  cancel();stopped=true;p.ready=p.buffering=false;p.info="mpv · 已停止";p.ui.removeCallbacks(p.retryMissing);a.message=reason;a.show(reason,false);
 }
 void failed(){
  if(!canRun()||waiting||stopped)return;
  if(authError){stop("访问被拒绝，请检查订阅授权");return;}
  if(!reconnect()||BufferPolicy.archiveOrFile(p.currentUrl)||retries>=6){
   stop("播放中断 · 左键重试");return;
  }
  p.ui.removeCallbacks(check);p.ui.removeCallbacks(confirmBuffer);p.ui.removeCallbacks(p.retryMissing);
  waiting=true;p.buffering=true;p.ready=false;
  policy.stress(now());apply();a.guide.protect("reconnect");
  if(!"yes".equals(m.getPropertyString("idle-active")))m.command(new String[]{"stop"});
  schedule(offline()?2000:BufferPolicy.delay(retries));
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
  if(retries==1&&!alternative&&a.prefs.getBoolean("backupLine",true)){
   String alt=backup();
   if(alt!=null){p.currentUrl=alt;alternative=true;}
  }
  retries++;reconnects++;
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
  for(Playlist.Channel c:a.channels){
   if(c==original||c.url.equals(original.url)||!original.name.equalsIgnoreCase(c.name))continue;
   if(original.tvg.isEmpty()?c.group.equals(original.group):original.tvg.equals(c.tvg))return c.url;
  }
  return null;
 }
 void paused(){p.ui.removeCallbacks(check);p.ui.removeCallbacks(retry);p.ui.removeCallbacks(confirmBuffer);}
 void resumed(){
  if(stopped||p.closed)return;
  lastMove=startAt=now();
  if(waiting){p.ui.removeCallbacks(retry);p.ui.post(retry);}
  else if(p.currentUrl!=null){p.ui.removeCallbacks(check);p.ui.postDelayed(check,1500);}
 }
 String diagnostics(){
  if(p.closed||p.currentUrl==null)return "等待播放";
  String video=m.getPropertyString("video-format");
  if(video==null)video=m.getPropertyString("video-codec");
  int w=(int)value("width"),h=(int)value("height");
  double speed=value("cache-speed"),rate=value("video-bitrate");
  return (a.guide.tiny?"极低内存":a.guide.small?"低内存":a.guide.low?"电视 / 节能":"标准")+"   ·   "+p.info+
    "\n"+(video==null?"正在载入":video+"  "+w+" × "+h)+"   ·   起播 "+(frameMs==0?"—":frameMs+" ms")+"   ·   掉帧 "+p.drops()+
    "\n当前缓冲 "+fmt(buffer," 秒")+"   ·   前向上限 "+limit+" MiB   ·   保护 "+applied+"/3"+
    "\n读取 "+fmt(speed/125000," Mbps")+"   ·   视频 "+fmt(rate/1000000," Mbps")+
    "\n缓冲 "+policy.stalls+" 次   ·   重连 "+reconnects+" 次   ·   "+(p.paused?"已暂停":waiting?"等待重连":alternative?"同台备用线路":"原始线路");
 }
 String fmt(double v,String unit){return v<0?"—":String.format(Locale.ROOT,"%.1f",v)+unit;}
}
