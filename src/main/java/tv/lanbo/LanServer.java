package tv.lanbo;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

import org.json.*;
import android.os.SystemClock;

import android.os.ParcelFileDescriptor;

final class LanServer {
 final IPlayer owner;
 final ConcurrentMap<Socket,Long> clients=new ConcurrentHashMap<>();
 final Thread listener;
 boolean healthy(){
  long now=SystemClock.elapsedRealtime();
  for(Map.Entry<Socket,Long> e:clients.entrySet())if(now-e.getValue()>14000)drop(e.getKey());
  return !socket.isClosed()&&listener.isAlive();
 }
 void drop(Socket s){clients.remove(s);try{s.close();}catch(IOException ignored){}}
 // Only timestamps, no client identifiers, addresses or request contents.
 volatile long lastWeb,lastTls,lastApi,mobileWeb,mobileApi;
 final String host;
 final ServerSocket socket;
 final ThreadPoolExecutor pool=new ThreadPoolExecutor(4,4,8,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(12),r->new Thread(()->{
  android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);r.run();
 },"LanboHTTP"));
 final byte[] page;
 LanServer(android.content.Context a,String ip,IPlayer owner)throws Exception{
  this.owner=owner;
  pool.allowCoreThreadTimeOut(true);
  host=ip+":8978";
  page=DataPipe.read(a.getAssets().open("index.html")).getBytes("UTF-8");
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
  s.setSoTimeout(2400);s.setTcpNoDelay(true);InputStream in=new BufferedInputStream(s.getInputStream());
  StringBuilder head=new StringBuilder();
  long end=SystemClock.elapsedRealtime()+5000;
  while(head.length()<8192){
   int b=in.read();if(b<0||SystemClock.elapsedRealtime()>end)return;
   if(head.length()==0){
    // An HTTPS-only browser may wait for a handshake on this HTTP port.
    // Release its worker immediately so HTTP fallback can proceed.
    if(b==0x16){lastTls=SystemClock.elapsedRealtime();return;}
    s.setSoTimeout(4000);
   }
   head.append((char)b);
   if(b==10&&head.length()>=4&&head.charAt(head.length()-3)==10&&head.charAt(head.length()-2)==13)break;
  }
  String[] lines=head.toString().split("\r\n");
  Map<String,String> h=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
  for(int i=1;i<lines.length;i++){int j=lines[i].indexOf(':');if(j>0)h.put(lines[i].substring(0,j),lines[i].substring(j+1).trim());}
  if(!host.equals(h.get("Host")))return;
  String[] request=lines[0].split(" ",3);
  if(request.length!=3||!request[2].startsWith("HTTP/"))return;
  String ua=h.get("User-Agent");
  boolean mobile=ua!=null&&(ua.contains("Mobile")||ua.contains("Android")||ua.contains("iPhone")||ua.contains("iPad"));
  String path=request[1];int query=path.indexOf('?');
  if(query>=0)path=path.substring(0,query);
  if("GET".equals(request[0])||"HEAD".equals(request[0])){
   if("/health".equals(path)){
    reply(s,"200 OK","text/plain","Lanbo HTTP OK".getBytes("UTF-8"));return;
   }
   if("/favicon.ico".equals(path)){reply(s,"204 No Content","image/x-icon",new byte[0]);return;}
   if("/".equals(path)||"/index.html".equals(path)){
    headers(s,"200 OK","text/html",page.length);
    if("GET".equals(request[0])){
     s.getOutputStream().write(page);
     if(!s.getInetAddress().equals(s.getLocalAddress())){
      lastWeb=SystemClock.elapsedRealtime();if(mobile)mobileWeb=lastWeb;
     }
    }
    return;
   }
   if("/epg.json".equals(path)&&"GET".equals(request[0])){forward(s,"epg");return;}
   reply(s,"404 Not Found","text/plain",new byte[0]);return;
  }
  if(!"POST".equals(request[0])||!"/api".equals(path))return;
  if(h.containsKey("Origin")&&!("http://"+host).equals(h.get("Origin"))){reply(s,"403 Forbidden","text/plain",new byte[0]);return;}
  if(h.get("Content-Type")==null||!"application/json".equalsIgnoreCase(h.get("Content-Type").split(";")[0].trim())){reply(s,"415 Unsupported Media Type","text/plain",new byte[0]);return;}
  int n=Integer.parseInt(h.get("Content-Length"));if(n<2||n>65536)return;
  byte[] bytes=new byte[n];new DataInputStream(in).readFully(bytes);
  JSONObject req=new JSONObject(new String(bytes,"UTF-8"));
  if("editLink".equals(req.optString("op"))){
   if(!("http://"+host).equals(h.get("Origin"))){reply(s,"403 Forbidden","text/plain",new byte[0]);return;}
  }
  if(!s.getInetAddress().equals(s.getLocalAddress())){
   lastApi=SystemClock.elapsedRealtime();if(mobile)mobileApi=lastApi;
  }
  forward(s,new String(bytes,"UTF-8"));
 }
 void forward(Socket s,String request)throws Exception{
  ParcelFileDescriptor response=owner.query(request);
  if(response==null){reply(s,"503 Busy","text/plain",new byte[0]);return;}
  try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(response)){
   DataInputStream data=new DataInputStream(in);
   int n=data.readInt();
   if(n<0||n>32*1024*1024)throw new IOException();
   // Drain routine IPC replies before writing to a slow browser. Otherwise
   // one blocked TCP client can hold up the shared pipe writer and status.
   if(n<=131072){
    byte[] body=new byte[n];data.readFully(body);
    reply(s,"200 OK","application/json",body);return;
   }
   headers(s,"200 OK","application/json",n);
   OutputStream out=s.getOutputStream();
   byte[] chunk=new byte[Math.min(16384,n)];
   while(n>0){
    int count=data.read(chunk,0,Math.min(chunk.length,n));
    if(count<0)throw new EOFException();
    out.write(chunk,0,count);n-=count;
   }
   out.flush();
  }
 }
 void reply(Socket s,String status,String type,byte[] body)throws Exception{
  headers(s,status,type,body.length);s.getOutputStream().write(body);
 }
 void headers(Socket s,String status,String type,int length)throws Exception{
  OutputStream out=new BufferedOutputStream(s.getOutputStream());
  String diagnostic="";
  if(s.getInetAddress().equals(s.getLocalAddress())){
   long now=SystemClock.elapsedRealtime();
   String hint=lastTls>lastWeb&&lastTls>lastApi&&now-lastTls<120000?"tls":
       mobileWeb>mobileApi&&now-mobileWeb<60000?"mobileWeb":
       mobileApi!=0&&now-mobileApi<60000?"mobile":
       lastApi!=0&&now-lastApi<60000?"api":lastWeb!=0&&now-lastWeb<60000?"web":"idle";
   diagnostic="X-Lanbo-Reach: "+hint+"\r\n";
  }
  out.write(("HTTP/1.1 "+status+"\r\n"+diagnostic+"Content-Type: "+type+"; charset=utf-8\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'\r\nContent-Length: "+length+"\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));out.flush();
 }
}
