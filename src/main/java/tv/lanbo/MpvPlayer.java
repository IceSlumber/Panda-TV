package tv.lanbo;

import android.view.SurfaceHolder;
import android.os.*;
import android.media.AudioManager;
import android.util.Log;
import is.xyz.mpv.MPVLib;
import java.io.*;

final class MpvPlayer implements SurfaceHolder.Callback, MPVLib.Listener {
 // The JNI wrapper owns one process-wide mpv handle.
 static MpvPlayer owner;
 final Main a;
 final MPVLib m=new MPVLib();
 final Handler ui=new Handler(Looper.getMainLooper());
 final AudioManager audio;
 final StreamGuard guard;
 volatile int generation;
 boolean counted;
 long loadedAt,openedMs,decodeMs;
 boolean attached,closed,paused,buffering,ready,resume;
 String pending,currentUrl,info="mpv";
 int lastMode=-1;
 boolean bounded,direct;
 String defaultCurl;
 final ProbePolicy probes=new ProbePolicy();
 ProbePolicy.Mode probe=ProbePolicy.Mode.TUNE;
 boolean compatibility,hasFocus,missingTracks;
 final Runnable retryMissing=()->{
  if(!closed&&attached&&ready&&!paused&&!buffering&&!compatibility&&
      (m.getPropertyString("audio-codec-name")==null||m.getPropertyString("video-codec")==null)){missingTracks=true;retryCompatible();}
 };
 void retryCompatible(){
  compatibility=true;pending=currentUrl;ready=false;buffering=true;
  a.show("兼容载入",false);startPending();
 }
 final AudioManager.OnAudioFocusChangeListener focus=change->{
  if(closed)return;
  if(change<0){hasFocus=change!=AudioManager.AUDIOFOCUS_LOSS;resume=!paused&&change!=AudioManager.AUDIOFOCUS_LOSS;pause();}
  else if(resume){resume=false;play();}
 };

 MpvPlayer(Main activity){
  if(owner!=null){
   Main old=owner.a;
   old.guide.close();old.player=null;owner.release();
  }
  a=activity;owner=this;guard=new StreamGuard(this);
  audio=(AudioManager)a.getSystemService("audio");
  File ca=new File(a.getFilesDir(),"mpv-ca.pem");
  File temp=new File(a.getFilesDir(),"mpv-ca.tmp");
  if(!ca.isFile()||ca.length()==0||ca.lastModified()<new File(a.getApplicationInfo().sourceDir).lastModified())try{
   try(InputStream in=a.getAssets().open("cacert.pem");OutputStream out=new FileOutputStream(temp)){
   byte[] b=new byte[16384];int n;while((n=in.read(b))>0)out.write(b,0,n);
   }
   if(!temp.renameTo(ca))throw new IOException();
  }catch(IOException e){temp.delete();Log.e("LanboMpv","CA",e);}
  m.create(a.getApplicationContext());
  opt("config","no");opt("profile","fast");opt("vo","gpu");
  opt("ytdl","no");opt("load-scripts","no");opt("osc","no");
  opt("gpu-context","android");opt("opengl-es","yes");
  opt("hwdec-codecs","h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1");
  opt("ao","audiotrack,opensles");opt("audio-channels","stereo");
  opt("tls-verify","yes");opt("tls-ca-file",ca.getAbsolutePath());
  opt("keepaspect","no");opt("osd-level","0");opt("sub-auto","no");
  opt("idle","yes");opt("network-timeout","9");opt("cache","yes");
  boolean low=a.guide.low,small=a.guide.small;
  opt("cache-pause-initial","no");opt("cache-pause-wait","0.65");
  opt("cache-on-disk","no");opt("cache-secs",low?"4":"6");
  opt("demuxer-max-bytes",guard.policy.base+"MiB");
  opt("demuxer-max-back-bytes","0");opt("demuxer-readahead-secs",small?"2":low?"3":"4");
  opt("vd-lavc-threads",low?"2":"3");opt("audio-buffer","0.12");opt("stream-buffer-size","128KiB");
  opt("audio-pitch-correction","yes");opt("video-sync","audio");opt("framedrop","vo");
  opt("gapless-audio","weak");opt("demuxer-lavf-probesize",ProbePolicy.bytes(probe,low));
  opt("demuxer-lavf-analyzeduration",ProbePolicy.seconds(probe,low));
  m.init();MPVLib.listener=this;m.observeProperty("paused-for-cache",3);
  SurfaceHolder h=a.surface.getHolder();h.addCallback(this);
  if(h.getSurface().isValid())surfaceCreated(h);
 }
 void opt(String k,String v){if(m.setOptionString(k,v)<0)Log.w("LanboMpv","option "+k);}
 public void surfaceCreated(SurfaceHolder h){
  if(closed||attached)return;
  m.attachSurface(h.getSurface());attached=true;
  direct=false;
  m.setPropertyString("vo","gpu");
  m.setPropertyString("force-window","yes");
  surfaceChanged(h,0,h.getSurfaceFrame().width(),h.getSurfaceFrame().height());
  startPending();
 }
 public void surfaceChanged(SurfaceHolder h,int format,int w,int height){
  if(attached&&w>0&&height>0)m.setPropertyString("android-surface-size",w+"x"+height);
 }
 public void surfaceDestroyed(SurfaceHolder h){
  if(!attached)return;
  stopPipe();guard.cancel();generation++;
  // Stop the stream before Android invalidates the hardware decoder's target.
  if(!closed&&pending==null&&!a.channels.isEmpty())pending=currentUrl!=null?currentUrl:a.channels.get(a.pos).url;
  m.command(new String[]{"stop"});
  m.setPropertyString("force-window","no");
  m.setPropertyString("vo","null");
  m.detachSurface();attached=false;
 }
 // Session-only hints, invalidated when the physical network changes.
 final android.util.LruCache<String,Long> incompatibleUntil=new android.util.LruCache<>(48);
 final android.util.LruCache<String,Long> slowUntil=new android.util.LruCache<>(48);
 String capabilityScope="";
 boolean decoderRecovery;
 void load(String url){
  decoderRecovery=false;
  String preferred=a.prefs.getBoolean("backupLine",true)&&guard.enabled()?RouteBook.best(a,url,true):null;
  if(preferred!=null)url=preferred;
  currentUrl=url;guard.begin(url);ui.removeCallbacks(retryMissing);compatibility=missingTracks=false;pending=url;paused=ready=resume=false;buffering=true;info="mpv · 正在载入";
  guard.alternative=preferred!=null;
  a.show("缓冲中",false);
  if(!hasFocus)hasFocus=audio.requestAudioFocus(focus,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
  startPending();
 }
 void startPending(){
  if(!attached||pending==null)return;
  stopPipe();ready=false;buffering=true;
  int requested=decoderRecovery&&a.mode()==2?1:a.mode();
  if(lastMode!=requested){
   lastMode=requested;
   m.setPropertyString("hwdec",new String[]{"no","mediacodec-copy","mediacodec,mediacodec-copy"}[lastMode]);
  }
  // Fire TV can expose the uncropped buffer (green padding around SD
  // AVC video) through the GPU texture path. Present directly on that
  // platform even without an UHD hint. Keep the user's explicit modes.
  // Leave GPU output available for software decoding and compatibility retries.
  boolean nextDirect=a.guide.television&&a.guide.small&&lastMode==2&&
      (guard.policy.heavy||Build.MODEL.startsWith("AFT"))&&
      a.replaying==null&&!compatibility&&guard.reconnects==0;
  if(direct!=nextDirect){
   direct=nextDirect;
   m.setPropertyString("force-window","no");
   m.setPropertyString("vo",direct?"mediacodec_embed":"gpu");
   if(!direct)m.setPropertyString("force-window","yes");
  }
  ProbePolicy.Mode next=probes.tune(pending,a.replaying!=null,compatibility,guard.policy.heavy,
     guard.reconnects>0||guard.policy.level>0);
  compatibility=next==ProbePolicy.Mode.WIDE;
  if(probe!=next){
   boolean low=a.guide.low;
   String bytes=ProbePolicy.bytes(next,low);
   if(!bytes.equals(ProbePolicy.bytes(probe,low)))m.setPropertyString("demuxer-lavf-probesize",bytes);
   m.setPropertyString("demuxer-lavf-analyzeduration",ProbePolicy.seconds(next,low));
   probe=next;
  }
  boolean useBound=BufferPolicy.boundedHttp(pending,guard.policy.heavy&&a.replaying==null&&guard.enabled(),
     compatibility||guard.reconnects>0&&guard.frameMs==0);
  boolean range=BufferPolicy.boundedHttp(pending,a.replaying==null,compatibility&&guard.reconnects==0)
      &&!a.guide.tiny&&BufferPolicy.lanes(a.cacheMode())>0
      &&pending.toLowerCase(java.util.Locale.ROOT).split("[?#]",2)[0].endsWith(".m3u8");
  String scope=a.lanGuard.scope;
  if(!capabilityScope.equals(scope)){
   incompatibleUntil.evictAll();slowUntil.evictAll();LivePipe.noRangeUntil.evictAll();
   LivePipe.known.evictAll();capabilityScope=scope;
  }
  Long skip=incompatibleUntil.get(pending);
  boolean bypass=range&&skip!=null&&skip>SystemClock.elapsedRealtime();
  if(bypass)range=false;
  useBound|=range;
  if(useBound!=bounded){
   // Route nested HLS requests through FFmpeg for its per-read timeout.
   // Restore the original backend on ordinary tunes, replay and fallback.
   if(useBound)defaultCurl=m.getPropertyString("curl-enabled");
   if(defaultCurl!=null)m.setPropertyString("curl-enabled",useBound?"no":defaultCurl);

   bounded=useBound;
  }
  String path=pending.toLowerCase(java.util.Locale.ROOT).split("[?#]",2)[0];
  boolean continuous=a.replaying==null&&guard.reconnect()&&(path.startsWith("http://")||path.startsWith("https://"))&&
    (path.endsWith(".ts")||path.endsWith(".mpegts"))&&!BufferPolicy.archiveOrFile(pending);
  if(continuous&&!bounded){
   defaultCurl=m.getPropertyString("curl-enabled");
   if(defaultCurl!=null)m.setPropertyString("curl-enabled","no");
   bounded=true;
  }
  String options=continuous?"rw_timeout=3000000,reconnect=1,reconnect_streamed=1,reconnect_delay_max=1":
    useBound?BufferPolicy.SEGMENT_OPTIONS:"";
  m.setPropertyString("demuxer-lavf-o",options);
  generation++;guard.started();awaitingStart=true;
  counted=false;loadedAt=openedMs=decodeMs=0;
  String url=pending;pending=null;
  if(!range){
   directReason=bypass?"近期清单不兼容，暂用直连":a.replaying!=null?"回看直连":a.cacheMode()==3?"预读关闭":a.guide.tiny?"极低内存设备":compatibility?"兼容直连":"非适用 HLS 直播";
   startUrl(url);return;
  }
  directReason="清单探测超时";
  int token=generation;
  LivePipe session=new LivePipe(url,BufferPolicy.lanes(a.cacheMode()),a.cacheSeconds(a.cacheMode()));
  session.tune(SystemClock.elapsedRealtime(),guard.policy,false);
  pipe=session;
  Runnable fallback=()->{
   if(!closed&&token==generation&&pipe==session){
    if(session.incompatible)incompatibleUntil.put(url,SystemClock.elapsedRealtime()+90000);
    else slowUntil.put(url,SystemClock.elapsedRealtime()+30000);
    stopPipe();startUrl(url);if(!session.incompatible)scheduleProbe();
   }
  };
  Long slow=slowUntil.get(url);
  ui.postDelayed(fallback,slow!=null&&slow>SystemClock.elapsedRealtime()&&guard.reconnects==0?1200:2200);
  session.start(local->ui.post(()->{
   if(closed||generation!=token||pipe!=session)return;
   ui.removeCallbacks(fallback);
   if(local==null){directReason="清单不兼容或不可用";fallback.run();return;}
   incompatibleUntil.remove(url);slowUntil.remove(url);
   m.setPropertyString("demuxer-lavf-o",session.options());
   startUrl(local);
  }));
 }
 String directReason="正在连接";
 LivePipe pipe;
 LivePipe probing;
 int attempts;
 long confirmedUntil;
 final Runnable retryPipe=this::probeDirect;
 void scheduleProbe(){
  ui.removeCallbacks(retryPipe);
  if(closed||pipe!=null||currentUrl==null||guard.stopped)return;
  if(attempts==0&&LivePipe.known.get(currentUrl)!=null)directReason="曾支持多路，等待重试";
  ui.postDelayed(retryPipe,LivePipe.delay(++attempts));
 }
 void probeDirect(){
  if(closed||!attached||pipe!=null||guard.waiting||guard.stopped||a.replaying!=null||a.cacheMode()==3)return;
  if(paused||!ready||SystemClock.elapsedRealtime()<guard.policy.trimUntil){scheduleProbe();return;}
  int token=generation;
  LivePipe test=new LivePipe(currentUrl,BufferPolicy.lanes(a.cacheMode()),a.cacheSeconds(a.cacheMode()));
  probing=test;
  new Thread(()->{
   boolean supported=false;
   try{
    test.playlist();
    String url=null;
    for(String u:test.routes.values())url=u;
    StreamHttp c=test.open(url,0,0);
    try{test.verify(c,0,0,-1);supported=true;}finally{test.done(c);}
   }catch(Exception ignored){}finally{test.close();}
   boolean ok=supported;
   ui.post(()->{
    if(closed||token!=generation||probing!=test)return;
    probing=null;
    if(ok){
     LivePipe.known.put(currentUrl,true);LivePipe.noRangeUntil.remove(currentUrl);slowUntil.remove(currentUrl);confirmedUntil=SystemClock.elapsedRealtime()+90000;
     directReason="多路可用，缓冲耗尽时恢复";attempts=3;
    }else directReason="暂未恢复多路，后台重试";
    if(!test.incompatible)scheduleProbe();
   });
  },"LiveProbe").start();
 }
 void stopPipe(){
  ui.removeCallbacks(retryPipe);attempts=0;confirmedUntil=0;
  if(probing!=null){probing.close();probing=null;}
  if(pipe!=null){pipe.close();pipe=null;}
 }
 void startUrl(String url){
  m.command(new String[]{"loadfile",url,"replace"});play();
 }
 boolean awaitingStart;
 public void denied(){guard.authError=true;}
 private final java.util.concurrent.atomic.AtomicLong nextWarning=new java.util.concurrent.atomic.AtomicLong();
 public void warning(String prefix,String text){
  long t=SystemClock.elapsedRealtime(),limit=nextWarning.get();
  if(t<limit||!nextWarning.compareAndSet(limit,t+500))return;
  String reason=classify(prefix,text);
  int token=generation;
  ui.post(()->{if(!closed&&token==generation&&!guard.waiting&&!guard.stopped){
   // A cancelled demuxer may still report truncated input during replace.
   if(awaitingStart||loadedAt==0&&SystemClock.elapsedRealtime()-guard.startAt<150)return;
   if(reason.equals("视频解码异常"))guard.decoderFault=guard.now();
   a.trace.warning(reason);
  }});
 }
 static String classify(String prefix,String text){
  String s=text.toLowerCase(java.util.Locale.ROOT);
  if(s.contains("timed out")||s.contains("timeout"))return "网络读写超时";
  if(s.contains("http error"))return "HTTP 请求错误";
  if(s.contains("segment"))return "HLS 分片异常";
  if(s.contains("timestamp")||s.contains("non-monoton")||s.contains("discontinuity"))return "时间戳异常";
  if(s.contains("reset by peer")||s.contains("connection refused"))return "连接被关闭";
  if(s.contains("corrupt")||s.contains("invalid data"))return "数据损坏";
  if(s.contains("mediacodec")||prefix.equals("vd"))return "视频解码异常";
  if(prefix.contains("video"))return "FFmpeg 视频异常";
  if(prefix.contains("audio"))return "FFmpeg 音频异常";
  return "播放器读流异常";
 }
 public void update(int id){
  if(id==6||id==8||id==17||id==18||id==21||id==7||id==101||id==102)
   {int token=generation;ui.post(()->{if(!closed&&token==generation)handle(id);});}
 }
 void handle(int id){
  if(id==6){awaitingStart=false;return;}
  if(awaitingStart||!attached||guard.waiting||guard.stopped)return;
  if(id==8&&loadedAt==0)loadedAt=SystemClock.elapsedRealtime();
  if(id==7){
   int ended=generation;
   ui.postDelayed(()->{
    if(!closed&&attached&&pending==null&&ended==generation&&!guard.waiting&&!guard.stopped&&"yes".equals(m.getPropertyString("idle-active"))){
     if(!ready&&!paused&&!guard.authError&&(direct||probe==ProbePolicy.Mode.QUICK||probe==ProbePolicy.Mode.TUNE)){
      probes.reject(currentUrl);retryCompatible();return;
     }
     if(!ready&&!compatibility&&!paused&&!guard.authError&&a.pendingSource==null&&a.replaying!=null){retryCompatible();return;}
     if(a.pendingSource!=null){a.rollback(true);return;}
     if(a.replaying!=null){a.toast("回看已结束或链接不可用，返回直播");a.play(a.pos);return;}
     if(!paused)guard.failed();
    }
   },350);
  }else if(id==101){
   if(!paused){if(ready&&!buffering)a.trace.mark("等待数据",false);guard.hiccup();buffering=true;}
  }else if(id==102){
   ui.removeCallbacks(guard.confirmBuffer);guard.resumedBuffer();
   if(ready&&buffering){a.trace.mark("继续播放",false);buffering=false;if(!paused)a.show("",true);}
  }else if(id==21||id==17||id==18||id==8){
   Double r=m.getPropertyDouble("video-params/aspect");
   if(r!=null&&r>0&&Math.abs(a.ratio-r)>.001){a.ratio=r.floatValue();a.fit();}
   if(id==21){
    if(direct&&!"mediacodec".equals(m.getPropertyString("hwdec-current"))){retryCompatible();return;}
    long event=SystemClock.elapsedRealtime();
    if(!counted&&loadedAt>=guard.startAt&&loadedAt<=event){
     openedMs=loadedAt-guard.startAt;decodeMs=event-loadedAt;
    }
    ui.removeCallbacks(guard.confirmBuffer);ready=true;buffering=false;guard.firstFrame();a.commitSource();a.epg.afterFirstFrame();
    String hw=m.getPropertyString("hwdec-current");
    String codec=m.getPropertyString("audio-codec-name");
    ui.removeCallbacks(retryMissing);
    boolean complete=codec!=null&&m.getPropertyString("video-codec")!=null;
    if(!compatibility&&!complete)ui.postDelayed(retryMissing,800);
    if(complete&&missingTracks&&compatibility&&a.replaying==null)probes.remember(currentUrl);
    if(!counted&&complete&&a.replaying==null&&guard.reconnects==0){
     if(guard.policy.heavy||guard.frameMs>1800){if(!compatibility)probes.reject(currentUrl);}
     else probes.clean(currentUrl,probe);
    }
    if(!counted&&bounded){
     String format=m.getPropertyString("file-format");
     Log.i("LanboMpv","hls="+("hls".equals(format)||"hls,applehttp".equals(format))+
       " curl="+m.getPropertyString("curl-enabled")+" timeoutOption="+
       String.valueOf(m.getPropertyString("demuxer-lavf-o")).contains("rw_timeout"));
    }
    if(!counted)a.trace.mark("开始播放 · "+("mediacodec".equals(hw)?"硬解":hw==null||hw.equals("no")?"软解":"硬解复制"),false);
    counted=true;
    if(complete)missingTracks=false;
    info="mpv · "+(hw==null||hw.equals("no")?"软件解码":hw)+" · "+(codec==null?"未检测到音轨":codec+" "+m.getPropertyString("audio-params/samplerate")+" Hz");
    Log.i("LanboMpv","channel="+(a.pos+1)+" "+info+" probe="+probe+" open="+openedMs+" restart="+decodeMs+" vo="+m.getPropertyString("current-vo")+" ao="+m.getPropertyString("current-ao")+" ms="+(SystemClock.elapsedRealtime()-a.switched));
    a.show(paused?"已暂停":"",!paused);
   }
  }
 }
 int drops(){Integer n=m.getPropertyInt("frame-drop-count");return n==null?0:n;}
 boolean isPlaying(){return ready&&!buffering&&!paused;}
 boolean getPlayWhenReady(){return !paused;}
 void pause(){guard.paused();paused=true;m.setPropertyBoolean("pause",true);}
 void play(){
  boolean unpause=paused;paused=false;m.setPropertyBoolean("pause",false);
  if(unpause){
   if(!awaitingStart&&!guard.waiting&&"yes".equals(m.getPropertyString("idle-active"))&&a.replaying==null)guard.failed();
   else guard.resumed();
  }
 }
 void release(){
  if(closed)return;
  stopPipe();owner=null;closed=true;MPVLib.listener=null;ui.removeCallbacksAndMessages(null);audio.abandonAudioFocus(focus);
  a.surface.getHolder().removeCallback(this);
  surfaceDestroyed(a.surface.getHolder());m.destroy();
 }
}
