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
 int generation;
 boolean attached,closed,paused,buffering,ready,resume;
 String pending,currentUrl,info="mpv";
 int lastMode=-1;
 boolean compatibility,hasFocus;
 final Runnable retryMissing=()->{
  if(!closed&&attached&&ready&&!paused&&!buffering&&!compatibility&&
      (m.getPropertyString("audio-codec-name")==null||m.getPropertyString("video-codec")==null))retryCompatible();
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
  opt("gapless-audio","weak");opt("demuxer-lavf-probesize",low?"2097152":"3145728");
  opt("demuxer-lavf-analyzeduration",low?"0.90":"1.50");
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
  guard.begin();ui.removeCallbacks(retryMissing);compatibility=false;currentUrl=url;pending=url;paused=ready=resume=false;buffering=true;info="mpv · 正在载入";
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
  if(wideProbe!=compatibility){
   wideProbe=compatibility;
   m.setPropertyString("demuxer-lavf-probesize",compatibility?"5000000":a.guide.low?"2097152":"3145728");
   m.setPropertyString("demuxer-lavf-analyzeduration",compatibility?"0":a.guide.low?"0.90":"1.50");
  }
  generation++;guard.started();awaitingStart=true;
  m.command(new String[]{"loadfile",pending,"replace"});pending=null;play();
 }
 boolean awaitingStart,wideProbe;
 public void denied(){guard.authError=true;}
 public void update(int id){
  if(id==6||id==8||id==17||id==18||id==21||id==7||id==101||id==102)
   ui.post(()->{if(!closed)handle(id);});
 }
 void handle(int id){
  if(id==6){awaitingStart=false;return;}
  if(awaitingStart||!attached||guard.waiting||guard.stopped)return;
  if(id==7){
   int ended=generation;
   ui.postDelayed(()->{
    if(!closed&&attached&&pending==null&&ended==generation&&!guard.waiting&&!guard.stopped&&"yes".equals(m.getPropertyString("idle-active"))){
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
    ui.removeCallbacks(guard.confirmBuffer);ready=true;buffering=false;guard.firstFrame();a.commitSource();a.epg.afterFirstFrame();
    String hw=m.getPropertyString("hwdec-current");
    String codec=m.getPropertyString("audio-codec-name");
    ui.removeCallbacks(retryMissing);
    if(!compatibility&&(codec==null||m.getPropertyString("video-codec")==null))ui.postDelayed(retryMissing,1400);
    info="mpv · "+(hw==null||hw.equals("no")?"软件解码":hw)+" · "+(codec==null?"未检测到音轨":codec+" "+m.getPropertyString("audio-params/samplerate")+" Hz");
    Log.i("LanboMpv","channel="+(a.pos+1)+" "+info+" vo="+m.getPropertyString("current-vo")+" ao="+m.getPropertyString("current-ao")+" ms="+(SystemClock.elapsedRealtime()-a.switched));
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
