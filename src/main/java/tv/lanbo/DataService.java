package tv.lanbo;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.io.*;
import java.util.concurrent.*;

// One data process, separate bounded queues for network control and bulk IO.
public final class DataService extends Service {
 final Handler ui=new Handler(Looper.getMainLooper());
 final ThreadPoolExecutor jobs=new ThreadPoolExecutor(2,2,8,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),r->new Thread(()->{
  android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
  r.run();
 },"LanboData"));
 LanServer server;
 final Runnable check=new Runnable(){
  public void run(){
   if(server==null)return;
   if(!server.healthy()||!server.owner.asBinder().isBinderAlive()){
    IPlayer owner=server.owner;closeServer();
    try{owner.ready(false);}catch(RemoteException ignored){}
   }else ui.postDelayed(this,5000);
  }
 };
 void closeServer(){
  ui.removeCallbacks(check);
  if(server!=null){server.close();server=null;}
 }
 volatile boolean closed;
 final IData.Stub binder=new IData.Stub(){
  public void changed(IPlayer owner){
   ui.post(()->{if(server!=null&&server.owner.asBinder().equals(owner.asBinder()))server.changed();});
  }
  public void listen(String ip,String scope,IPlayer owner){
   ui.post(()->{
    if(closed||!owner.asBinder().isBinderAlive())return;
    closeServer();
    try{
     LanJournal.shared.scope(scope);
     server=new LanServer(DataService.this,ip,owner);
     owner.ready(true);ui.postDelayed(check,5000);
    }catch(Exception ex){
     closeServer();try{owner.ready(false);}catch(RemoteException ignored){}
    }
   });
  }
  public void stopListening(IPlayer owner){
   ui.post(()->{if(server!=null&&server.owner.asBinder().equals(owner.asBinder()))closeServer();});
  }
  public void submit(int kind,ParcelFileDescriptor socket,IPlayer owner){
   try{jobs.execute(()->{
    try(DataPipe pipe=new DataPipe(socket)){
     if(kind==DataPipe.EPG)new XmlGuide(DataService.this,owner).fetch(pipe);
     else if(kind==DataPipe.LIST)pipe.fetchList();
    }catch(Exception e){android.util.Log.w("LanboData","task="+kind+" "+e.getClass().getSimpleName());}
   });}catch(RejectedExecutionException ex){try{socket.close();}catch(IOException ignored){}}
  }
 };
 @Override public IBinder onBind(Intent i){jobs.allowCoreThreadTimeOut(true);return binder;}
 @Override public void onDestroy(){closed=true;closeServer();jobs.shutdownNow();super.onDestroy();}
}
