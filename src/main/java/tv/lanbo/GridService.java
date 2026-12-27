package tv.lanbo;

import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.*;

public final class GridService extends Service {
 static final int START=1,CANCEL=2,RESULT=3;
 static native int grab(String url,String ca,Bitmap dst,ByteBuffer flag,int slots,boolean low,int timeout,boolean fast);
 private final ArrayList<Job> jobs=new ArrayList<>();
 private final Handler ui=new Handler(Looper.getMainLooper(),this::receive);
 private final Messenger inbox=new Messenger(ui);
 private ThreadPoolExecutor pool;
 private String ca;
 private boolean loaded;

 @Override public IBinder onBind(Intent intent){
  int n=Math.max(2,Math.min(9,intent.getIntExtra("connections",2)));
  pool=new ThreadPoolExecutor(n,n,3,TimeUnit.SECONDS,new ArrayBlockingQueue<>(9),r->new Thread(()->{
   android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
   r.run();
  },"GridShot"));
  pool.allowCoreThreadTimeOut(true);
  ca=new java.io.File(getFilesDir(),"mpv-ca.pem").getPath();
  try{System.loadLibrary("grid");loaded=true;}catch(LinkageError ignored){}
  return inbox.getBinder();
 }
 private boolean receive(Message m){
  if(m.replyTo==null||m.sendingUid!=android.os.Process.myUid()||pool==null)return true;
  if(m.what==CANCEL){
   for(int i=jobs.size()-1;i>=0;i--){
    Job j=jobs.get(i);
    if(j.id==m.arg1&&j.client.equals(m.replyTo)){j.cancel();jobs.remove(i);break;}
   }
  }else if(m.what==START){
   Job j=new Job(m);
   jobs.add(j);
   try{if(loaded)pool.execute(j);else j.complete(null,-4);}
   catch(RejectedExecutionException ex){j.complete(null,-11);}
  }
  return true;
 }
 @Override public void onDestroy(){
  for(Job j:jobs)j.cancel();
  jobs.clear();
  if(pool!=null)pool.shutdownNow();
  pool=null;
  super.onDestroy();
 }
 private final class Job implements Runnable {
  final Messenger client;
  final int id,width;
  final boolean low,fast,directUhd;
  final String url;
  final ByteBuffer flag=ByteBuffer.allocateDirect(1);
  volatile boolean cancelled;
  Job(Message m){
   client=m.replyTo;id=m.arg1;width=m.arg2;
   Bundle b=m.getData();url=b.getString("url");low=b.getBoolean("low");directUhd=b.getBoolean("directUhd");fast=b.getBoolean("fast");
  }
  void cancel(){cancelled=true;flag.put(0,(byte)1);pool.remove(this);}
  boolean hasHeadroom(){
   android.app.ActivityManager.MemoryInfo info=new android.app.ActivityManager.MemoryInfo();
   getSystemService(android.app.ActivityManager.class).getMemoryInfo(info);
   return !info.lowMemory&&info.availMem-info.threshold>=96L*1024*1024;
  }
  public void run(){
   if(cancelled)return;
   Bitmap image=null;
   int status=-1;
   try{
    // Only relax the pixel ceiling, never the single decoder slot on TV.
    if(low&&directUhd&&!hasHeadroom()){ui.post(()->complete(null,-9));return;}
    image=Bitmap.createBitmap(width,width*9/16,Bitmap.Config.RGB_565);
    status=grab(url,ca,image,flag,low?1:2,low&&!directUhd,fast?3100:4200,fast);
    if(status==1&&Guide.damaged(image))status=-12;
   }catch(RuntimeException|LinkageError|OutOfMemoryError ignored){status=-1;}
   final Bitmap b=image;final int code=status;
   ui.post(()->complete(b,code));
  }
  void complete(Bitmap b,int code){
   try{
    if(!jobs.remove(this)||cancelled)return;
    Message reply=Message.obtain(null,RESULT,id,code);
    if(code==1)reply.obj=b;
    client.send(reply);
   }catch(RemoteException|RuntimeException ignored){
    // The client has its own deadline if transport fails.
   }finally{if(b!=null)b.recycle();}
  }
 }
}
