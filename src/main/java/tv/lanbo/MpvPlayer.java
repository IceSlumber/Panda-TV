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
 boolean bounded;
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
  guard.cancel();generation++;
  // Stop the stream before Android invalidates the hardware decoder's target.
  if(!closed&&pending==null&&!a.channels.isEmpty())pending=currentUrl!=null?currentUrl:a.channels.get(a.pos).url;
  m.command(new String[]{"stop"});
  m.setPropertyString("force-window","no");
  m.setPropertyString("vo","null");
  m.detachSurface();attached=false;
 }
 void load(String url){
  currentUrl=url;guard.begin(url);ui.removeCallbacks(retryMissing);compatibility=missingTracks=false;pending=url;paused=ready=resume=false;buffering=true;info="mpv · 正在载入";
  a.show("缓冲中",false);
  if(!hasFocus)hasFocus=audio.requestAudioFocus(focus,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
  startPending();
 }
 void startPending(){
  if(!attached||pending==null)return;
  ready=false;buffering=true;
  if(lastMode!=a.mode()){
   lastMode=a.mode();
   m.setPropertyString("hwdec",new String[]{"no","mediacodec-copy","mediacodec,mediacodec-copy"}[lastMode]);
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
  if(useBound!=bounded){
   // Route nested HLS requests through FFmpeg for its per-read timeout.
   // Restore the original backend on ordinary tunes, replay and fallback.
   if(useBound)defaultCurl=m.getPropertyString("curl-enabled");
   if(defaultCurl!=null)m.setPropertyString("curl-enabled",useBound?"no":defaultCurl);
   m.setPropertyString("demuxer-lavf-o",useBound?BufferPolicy.SEGMENT_OPTIONS:"");
   bounded=useBound;
  }
  generation++;guard.started();awaitingStart=true;
  counted=false;loadedAt=openedMs=decodeMs=0;
  m.command(new String[]{"loadfile",pending,"replace"});pending=null;play();
 }
 boolean awaitingStart;
 public void denied(){guard.authError=true;}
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
     if(!ready&&!paused&&!guard.authError&&(probe==ProbePolicy.Mode.QUICK||probe==ProbePolicy.Mode.TUNE)){
      probes.reject(currentUrl);retryCompatible();return;
     }
     if(!ready&&!compatibility&&!paused&&!guard.authError&&a.pendingSource==null&&a.replaying!=null){retryCompatible();return;}
     if(a.pendingSource!=null){a.rollback(true);return;}
     if(a.replaying!=null){a.toast("回看已结束或链接不可用，返回直播");a.play(a.pos);return;}
     if(!paused)guard.failed();
    }
   },350);
  }else if(id==101){
   if(!paused){guard.hiccup();buffering=true;}
  }else if(id==102){
   ui.removeCallbacks(guard.confirmBuffer);
   if(ready&&buffering){buffering=false;if(!paused)a.show("",true);}
  }else if(id==21||id==17||id==18||id==8){
   Double r=m.getPropertyDouble("video-params/aspect");
   if(r!=null&&r>0&&Math.abs(a.ratio-r)>.001){a.ratio=r.floatValue();a.fit();}
   if(id==21){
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
  owner=null;closed=true;MPVLib.listener=null;ui.removeCallbacksAndMessages(null);audio.abandonAudioFocus(focus);
  a.surface.getHolder().removeCallback(this);
  surfaceDestroyed(a.surface.getHolder());m.destroy();
 }
}
