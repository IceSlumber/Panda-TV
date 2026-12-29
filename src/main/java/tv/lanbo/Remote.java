package tv.lanbo;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

import org.json.*;

import android.os.*;
import android.content.*;

final class Remote implements ServiceConnection {
 final Main app;
 static final class Session {
 final String instance=UUID.randomUUID().toString();
 final Map<String,String> handled=new LinkedHashMap<String,String>(){
  protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>96;}
 };
 }
 final String instance;
 final Map<String,String> handled;
 JSONObject run(JSONObject request)throws Exception{
  return app.action(request).put("instance",instance);
 }
 final String host;
 volatile byte[] lastStatus;
 volatile long lastAt;
 FutureTask<byte[]> refresh;
 synchronized FutureTask<byte[]> statusJob(){
  if(refresh==null||refresh.isDone()){
   refresh=new FutureTask<>(()->{
    FutureTask<JSONObject> capture=new FutureTask<>(()->{
     if(app.remote!=this)throw new IOException();
     return run(new JSONObject().put("op","status"));
    });
    app.runOnUiThread(capture);
    byte[] result=capture.get(4,TimeUnit.SECONDS).toString().getBytes("UTF-8");
    lastStatus=result;lastAt=SystemClock.elapsedRealtime();return result;
   });
   output.execute(refresh);
  }
  return refresh;
 }
 byte[] snapshot()throws Exception{
  byte[] old=lastStatus;
  long age=SystemClock.elapsedRealtime()-lastAt;
  if(old!=null&&age<950)return old;
  try{return statusJob().get(old!=null&&age<12000?650:4000,TimeUnit.MILLISECONDS);}
  catch(TimeoutException ex){if(old!=null&&age<12000)return old;throw ex;}
 }

 static String localIp()throws SocketException{
  String ip=null;
  for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces())){
   if(!n.isUp()||!n.getName().matches("(wlan|eth|en|ap|swlan).*"))continue;
   for(InetAddress addr:Collections.list(n.getInetAddresses()))
    if(addr instanceof Inet4Address && addr.isSiteLocalAddress())ip=addr.getHostAddress();
   if(ip!=null&&n.getName().startsWith("wlan"))break;
  }
  return ip;
 }
 final String ip;
 private IData service;
 private volatile boolean failed,online;
 private final long started=SystemClock.elapsedRealtime();
 private final ThreadPoolExecutor output=new ThreadPoolExecutor(2,2,5,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8));
 Remote(Main a,String ip)throws Exception{
  app=a;this.ip=ip;host=ip+":8978";
  instance=a.lanSession.instance;handled=a.lanSession.handled;
  output.allowCoreThreadTimeOut(true);
  if(!a.bindService(new Intent(a,DataService.class),this,Context.BIND_AUTO_CREATE|Context.BIND_NOT_FOREGROUND))throw new IOException();
 }
 boolean healthy(){return !failed&&(online||SystemClock.elapsedRealtime()-started<9000);}
 boolean ready(){return online&&!failed;}
 public void onServiceConnected(ComponentName name,IBinder binder){
  if(app.remote!=this)return;
  service=IData.Stub.asInterface(binder);
  try{service.listen(ip,app.lanGuard.scope,client);}catch(RemoteException e){failed=true;}
 }
 void rebind(){
  if(service!=null&&ready())try{service.listen(ip,app.lanGuard.scope,client);}catch(RemoteException e){lost();}
 }
 void changed(){
  if(service!=null&&ready())try{service.changed(client);}catch(RemoteException e){lost();}
 }
 void lost(){
  failed=true;
  app.lanHandler.post(()->{
   if(app.active&&app.remote==this)app.restartLan();
  });
 }
 public void onServiceDisconnected(ComponentName c){lost();}
 public void onBindingDied(ComponentName c){lost();}
 public void onNullBinding(ComponentName c){failed=true;}
 void close(){
  failed=true;
  try{if(service!=null)service.stopListening(client);}catch(RemoteException ignored){}
  app.unbindService(this);output.shutdown();
 }
 final IPlayer.Stub client=new IPlayer.Stub(){
  public void ready(boolean ok){
   if(failed)return;
   online=ok;failed=!ok;
   app.lanHandler.post(()->{
    if(app.active&&app.remote==Remote.this&&ok){
     app.applyNetwork(ip);
    }
   });
  }
  public int state(int gen){return -1;}
  public ParcelFileDescriptor query(String request){
   if(failed||!app.active||app.remote!=Remote.this)return null;
   try{
    byte[] body=respond(request);
    ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
    try{
     output.execute(()->{
      try(DataOutputStream out=new DataOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]))){
       out.writeInt(body.length);out.write(body);
      }catch(IOException ignored){}
     });
    }catch(RejectedExecutionException ex){pipe[0].close();pipe[1].close();return null;}
    return pipe[0];
   }catch(Exception e){return null;}
  }
 };
 byte[] respond(String request)throws Exception{
  if("epg".equals(request)){
   FutureTask<JSONObject> get=new FutureTask<>(()->{
    if(app.remote!=this)throw new IOException();
    return run(new JSONObject().put("op","status"));
   });
   app.runOnUiThread(get);
   JSONObject state=get.get(6,TimeUnit.SECONDS);
   JSONArray names=state.getJSONArray("channels"),pairs=state.getJSONArray("epg"),data=new JSONArray();
   for(int i=0;i<names.length();i++){
    JSONArray pair=pairs.getJSONArray(i);
    data.put(new JSONObject().put("channel",names.getString(i)).put("now",pair.getString(0)).put("next",pair.getString(1)));
   }
   return new JSONObject().put("status",state.optString("epgStatus")).put("channels",data).toString().getBytes("UTF-8");
  }
  JSONObject req=new JSONObject(request);
  if("lanPing".equals(req.optString("op"))){
   FutureTask<String> ping=new FutureTask<>(()->new JSONObject().put("instance",instance).toString());
   app.runOnUiThread(ping);
   return ping.get(1500,TimeUnit.MILLISECONDS).getBytes("UTF-8");
  }
  if("diagnose".equals(req.optString("op"))){
   return app.trace.snapshot(req.optLong("event",-1),req.optBoolean("all")).toString().getBytes("UTF-8");
  }
  if("editLink".equals(req.optString("op"))){
   FutureTask<String> lookup=new FutureTask<>(()->{
    if(app.remote!=this)throw new IOException();
    if(req.optBoolean("replay")){
     if(app.channels.isEmpty()||!app.channelKey.equals(req.optString("channelKey")))return "{}";
     Playlist.Channel c=app.channels.get(app.pos);
     return new JSONObject().put("rule",c.custom).put("days",c.customDays).toString();
    }
    String id=req.getString("id");
    Sources.Entry e=req.optBoolean("guide")?app.epg.sources.get(id):app.sources.byId(id);
    if(e==null)return new JSONObject().put("error","该订阅已删除").toString();
    return new JSONObject().put("url",e.url).put("name",e.name).put("direct",e.direct).toString();
   });
   app.runOnUiThread(lookup);return lookup.get(5,TimeUnit.SECONDS).getBytes("UTF-8");
  }
  if("schedule".equals(req.optString("op"))){
   FutureTask<String> read=new FutureTask<>(()->{
    Epg g=app.epg;int offset=Math.max(0,Math.min(6,req.optInt("day",0)));
    long start=g.midnight()-offset*Epg.DAY;JSONArray items=new JSONArray();
    if(!app.channels.isEmpty())for(Epg.Show show:g.schedule(app.pos,offset)){
     if(show.start<start||show.start>=start+Epg.DAY)continue;
     items.put(new JSONArray().put(show.start).put(show.end).put(show.title).put(app.channels.get(app.pos).replay(show.start,show.end)!=null));
    }
    return new JSONObject().put("items",items).put("key",app.channelKey).toString();
   });
   app.runOnUiThread(read);return read.get(4,TimeUnit.SECONDS).getBytes("UTF-8");
  }
  if("status".equals(req.optString("op"))){
   if(req.has("listVersion")&&instance.equals(req.optString("instance"))){
    FutureTask<JSONObject> delta=new FutureTask<>(()->{
     if(app.remote!=this)throw new IOException();
     return run(req);
    });
    app.runOnUiThread(delta);
    try{return delta.get(4,TimeUnit.SECONDS).toString().getBytes("UTF-8");}
    catch(TimeoutException ex){delta.cancel(false);throw ex;}
   }
   return snapshot();
  }
  FutureTask<JSONObject> task=new FutureTask<>(()->{
   if(app.remote!=this)return new JSONObject();
   try{
    String id=req.optString("requestId","");
    if(id.length()>80)throw new IOException();
    if(!id.isEmpty()&&!instance.equals(req.optString("instance")))
     return new JSONObject().put("error","播放器已重新启动，请核对当前频道后操作").put("restart",true);
    if(!id.isEmpty()&&handled.containsKey(id)){
     String error=handled.get(id);
     return error.isEmpty()?run(new JSONObject().put("op","status")):new JSONObject(error);
    }
    JSONObject result=run(req);
    if(!id.isEmpty())handled.put(id,result.has("error")?result.toString():"");
    if(!result.has("error"))lastStatus=null;
    return result;
   }catch(Exception ex){return new JSONObject().put("error","操作未完成，请检查地址或频道");}
  });
  app.runOnUiThread(task);
  try{return task.get(6,TimeUnit.SECONDS).toString().getBytes("UTF-8");}
  catch(TimeoutException ex){task.cancel(false);throw ex;}
 }
}
