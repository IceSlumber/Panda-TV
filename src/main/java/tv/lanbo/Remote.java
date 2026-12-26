package tv.lanbo;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

import org.json.*;
import android.os.SystemClock;

final class Remote {
 final Main app;
 static final class Session {
 final String instance=UUID.randomUUID().toString();
 final Map<String,String> handled=new LinkedHashMap<String,String>(){
  protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>96;}
 };
 }
 final String instance;
 final Map<String,String> handled;
 final ConcurrentMap<Socket,Long> clients=new ConcurrentHashMap<>();
 final Thread listener;
 boolean healthy(){
  long now=SystemClock.elapsedRealtime();
  for(Map.Entry<Socket,Long> e:clients.entrySet())if(now-e.getValue()>14000)drop(e.getKey());
  return !socket.isClosed()&&listener.isAlive();
 }
 void drop(Socket s){clients.remove(s);try{s.close();}catch(IOException ignored){}}
 JSONObject run(JSONObject request)throws Exception{
  return app.action(request).put("instance",instance);
 }
 final String host;
 final ServerSocket socket;
 final ThreadPoolExecutor pool=new ThreadPoolExecutor(6,6,12,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(18));
 volatile byte[] lastStatus;
 volatile long lastAt;
 FutureTask<byte[]> refresh;
 synchronized FutureTask<byte[]> statusJob(){
  if(refresh==null||refresh.isDone()){
   refresh=new FutureTask<>(()->{
    if(app.remote!=this)throw new IOException();
    byte[] result=run(new JSONObject().put("op","status")).toString().getBytes("UTF-8");
    lastStatus=result;lastAt=SystemClock.elapsedRealtime();return result;
   });
   app.runOnUiThread(refresh);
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

 final byte[] page;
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
 Remote(Main a,String ip)throws Exception{
  app=a;instance=a.lanSession.instance;handled=a.lanSession.handled;
  pool.allowCoreThreadTimeOut(true);
  host=ip+":8978";
  page=a.read(a.getAssets().open("index.html")).getBytes("UTF-8");
  socket=new ServerSocket();
  try{
   socket.setReuseAddress(true);
   socket.bind(new InetSocketAddress(InetAddress.getByName(ip),8978),40);
  }catch(IOException e){socket.close();throw e;}
  listener=new Thread(()->{
   int errors=0;
   while(!socket.isClosed())try{
    Socket client=socket.accept();errors=0;
    if(!client.getInetAddress().isSiteLocalAddress()){client.close();continue;}
    clients.put(client,SystemClock.elapsedRealtime());
    try{pool.execute(()->{try{serve(client);}catch(Exception ignored){}finally{drop(client);}});}
    catch(RejectedExecutionException busy){drop(client);}
   }catch(IOException e){if(socket.isClosed()||++errors>=5)break;try{Thread.sleep(200);}catch(InterruptedException stop){break;}}
  },"Lanbo-LAN");listener.start();
 }
 void close(){try{socket.close();}catch(Exception ignored){}for(Socket s:clients.keySet())drop(s);pool.shutdownNow();}
 void serve(Socket s)throws Exception{
  s.setSoTimeout(1100);s.setTcpNoDelay(true);InputStream in=new BufferedInputStream(s.getInputStream());
  StringBuilder head=new StringBuilder();
  long end=SystemClock.elapsedRealtime()+5000;
  while(head.length()<8192){
   int b=in.read();if(b<0||SystemClock.elapsedRealtime()>end)return;
   if(head.length()==0)s.setSoTimeout(4000);
   head.append((char)b);
   if(b==10&&head.length()>=4&&head.charAt(head.length()-3)==10&&head.charAt(head.length()-2)==13)break;
  }
  String[] lines=head.toString().split("\r\n");
  Map<String,String> h=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
  for(int i=1;i<lines.length;i++){int j=lines[i].indexOf(':');if(j>0)h.put(lines[i].substring(0,j),lines[i].substring(j+1).trim());}
  if(!host.equals(h.get("Host")))return;
  if(lines[0].startsWith("GET /favicon.ico ")){reply(s,"204 No Content","image/x-icon",new byte[0]);return;}
  if(lines[0].startsWith("GET / HTTP/")){reply(s,"200 OK","text/html",page);return;}
  if(lines[0].startsWith("GET /epg.json HTTP/")){
   FutureTask<String> get=new FutureTask<>(()->{
    if(app.remote!=this)return "{}";
    JSONArray data=new JSONArray();
    for(int i=0;i<app.channels.size();i++)data.put(new JSONObject().put("channel",app.channels.get(i).name).put("now",app.epg.line(i,false)).put("next",app.epg.line(i,true)));
    return new JSONObject().put("status",app.epg.status()).put("channels",data).toString();
   });
   app.runOnUiThread(get);reply(s,"200 OK","application/json",get.get(6,TimeUnit.SECONDS).getBytes("UTF-8"));return;
  }
  if(!lines[0].startsWith("POST /api HTTP/")||h.containsKey("Origin")&&!("http://"+host).equals(h.get("Origin")))return;
  if(h.get("Content-Type")==null||!"application/json".equalsIgnoreCase(h.get("Content-Type").split(";")[0].trim())){reply(s,"415 Unsupported Media Type","text/plain",new byte[0]);return;}
  int n=Integer.parseInt(h.get("Content-Length"));if(n<2||n>65536)return;
  byte[] bytes=new byte[n];new DataInputStream(in).readFully(bytes);
  JSONObject req=new JSONObject(new String(bytes,"UTF-8"));
  if("editLink".equals(req.optString("op"))){
   if(!("http://"+host).equals(h.get("Origin"))){reply(s,"403 Forbidden","text/plain",new byte[0]);return;}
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
   app.runOnUiThread(lookup);reply(s,"200 OK","application/json",lookup.get(5,TimeUnit.SECONDS).getBytes("UTF-8"));return;
  }
  if("schedule".equals(req.optString("op"))){
   FutureTask<String> read=new FutureTask<>(()->{
    Epg g=app.epg;int offset=Math.max(0,Math.min(6,req.optInt("day",0)));
    long start=g.midnight()-offset*Epg.DAY;JSONArray items=new JSONArray();
    if(!app.channels.isEmpty())for(Epg.Show show:g.row(app.pos)){
     if(show.start<start||show.start>=start+Epg.DAY)continue;
     items.put(new JSONArray().put(show.start).put(show.end).put(show.title).put(app.channels.get(app.pos).replay(show.start,show.end)!=null));
    }
    return new JSONObject().put("items",items).put("key",app.channelKey).toString();
   });
   app.runOnUiThread(read);reply(s,"200 OK","application/json",read.get(4,TimeUnit.SECONDS).getBytes("UTF-8"));return;
  }
  if("status".equals(req.optString("op"))){
   if(req.has("listVersion")&&instance.equals(req.optString("instance"))){
    FutureTask<byte[]> delta=new FutureTask<>(()->{
     if(app.remote!=this)throw new IOException();
     return run(req).toString().getBytes("UTF-8");
    });
    app.runOnUiThread(delta);
    try{reply(s,"200 OK","application/json",delta.get(4,TimeUnit.SECONDS));}
    catch(TimeoutException ex){delta.cancel(false);reply(s,"503 Busy","text/plain",new byte[0]);}
   }else reply(s,"200 OK","application/json",snapshot());
   return;
  }
  FutureTask<String> task=new FutureTask<>(()->{
   if(app.remote!=this)return "{}";
   try{
    String id=req.optString("requestId","");
    if(id.length()>80)throw new IOException();
    if(!id.isEmpty()&&!instance.equals(req.optString("instance")))
     return new JSONObject().put("error","播放器已重新启动，请核对当前频道后操作").put("restart",true).toString();
    if(!id.isEmpty()&&handled.containsKey(id)){
     String error=handled.get(id);
     return error.isEmpty()?run(new JSONObject().put("op","status")).toString():error;
    }
    JSONObject result=run(req);
    String json=result.toString();
    if(!id.isEmpty())handled.put(id,result.has("error")?json:"");
    if(!result.has("error")){lastStatus=json.getBytes("UTF-8");lastAt=SystemClock.elapsedRealtime();}
    return json;
   }catch(Exception ex){return "{\"error\":\"操作未完成，请检查地址或频道\"}";}
  });
  app.runOnUiThread(task);
  try{reply(s,"200 OK","application/json",task.get(6,TimeUnit.SECONDS).getBytes("UTF-8"));}
  catch(TimeoutException ex){task.cancel(false);reply(s,"503 Busy","text/plain",new byte[0]);}
 }
 void reply(Socket s,String status,String type,byte[] body)throws Exception{
  OutputStream out=new BufferedOutputStream(s.getOutputStream());
  out.write(("HTTP/1.1 "+status+"\r\nContent-Type: "+type+"; charset=utf-8\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));out.write(body);out.flush();
 }
}
