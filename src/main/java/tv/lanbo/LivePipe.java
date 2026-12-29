package tv.lanbo;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import android.util.Log;

// Per-tune loopback endpoint. Only the playlist's own TS objects are addressable.
// The first range goes straight to mpv. Later ranges overlap within a bounded pool.
final class LivePipe implements Closeable {
 static final int K=1024;
 final int maxBlock;
 volatile int active,peak,blockKiB;
 volatile boolean full;
 volatile String sourceState="正在读取清单";
 volatile int pressure;
 void tune(long now,BufferPolicy policy,boolean sufficient){
  full=sufficient;
  pressure=now<policy.criticalUntil?2:now<policy.trimUntil?1:0;
  parallel=policy.pressureLanes(now,lanes);
 }
 synchronized void beginRead(){active++;peak=Math.max(peak,active);}
 synchronized void endRead(){active--;}
 int block(long size){
  int cap=pressure==2?256*K:pressure==1?512*K:maxBlock;
  // Quantize to avoid reallocating the pool for small changes in bitrate.
  int bytes=128*K;
  while(bytes<cap && (long)bytes*lanes*2<size)bytes*=2;
  return Math.min(bytes,cap);
 }
 String reason(){
  if(closed)return "补流已关闭";
  if(!sourceState.isEmpty())return sourceState;
  if(pressure==2)return "严重内存压力，暂限 2 路";
  if(pressure==1)return "内存压力，缩小分块";
  if(full)return "余量达标，按需读取";
  if(active==0)return "等待读取";
  return "并行补流";
 }
 static final Pattern RANGE=Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)",Pattern.CASE_INSENSITIVE);
 final String source;
 final int lanes;
 final String prefix="/"+UUID.randomUUID()+"/";
 final ExecutorService workers;
 final Map<String,String> routes=new LinkedHashMap<>();
 final ArrayDeque<byte[]> idle=new ArrayDeque<>();
 final Set<HttpURLConnection> pending=Collections.newSetFromMap(new ConcurrentHashMap<HttpURLConnection,Boolean>());
 volatile boolean closed;
 volatile int parallel;
 volatile ServerSocket server;
 volatile Socket client;
 byte[] first;
 int id;
 interface Ready {void deliver(String url);}
 LivePipe(String src,int n){
  if(n!=4&&n!=6&&n!=8)throw new IllegalArgumentException();
  maxBlock=12*1024*1024/n;
  source=src;lanes=n;parallel=n;
  workers=Executors.newFixedThreadPool(n,r->new Thread(r,"LiveRange"));
 }
 void start(Ready ready){
  new Thread(()->{
   boolean announced=false;
   try(ServerSocket local=new ServerSocket(0,3,InetAddress.getByName("127.0.0.1"))){
    server=local;
    if(closed)return;
    first=playlist();
    if(closed)return;
    announced=true;
    ready.deliver("http://127.0.0.1:"+local.getLocalPort()+prefix+"live.m3u8");
    while(!closed){
     try(Socket c=local.accept()){
      client=c;if(closed)return;
      c.setSoTimeout(2000);
      serve(c);
     }catch(Exception e){
      if(!closed){sourceState="分片读取异常";Log.w("LanboPipe","read "+e.getClass().getSimpleName());}
     }finally{client=null;}
    }
   }catch(Exception|OutOfMemoryError e){
    if(!closed&&!announced)ready.deliver(null);
   }finally{close();}
  },"LiveFeed").start();
 }
 static void shut(Closeable c){if(c!=null)try{c.close();}catch(IOException ignored){}}
 public synchronized void close(){
  if(closed)return;
  closed=true;shut(server);shut(client);workers.shutdownNow();
  if(!pending.isEmpty())new Thread(()->{
   for(HttpURLConnection c:pending)try{c.disconnect();}catch(RuntimeException ignored){}
  },"LiveCancel").start();
 }
 HttpURLConnection open(String url,long start,long end)throws IOException{
  if(closed)throw new IOException();
  HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
  c.setConnectTimeout(2200);c.setReadTimeout(3000);
  c.setUseCaches(false);c.setRequestProperty("Accept-Encoding","identity");
  if(start>=0)c.setRequestProperty("Range","bytes="+start+"-"+end);
  pending.add(c);
  if(closed){done(c);throw new IOException();}
  return c;
 }
 void done(HttpURLConnection c){pending.remove(c);c.disconnect();}
 byte[] playlist()throws IOException{
  HttpURLConnection c=open(source,-1,0);
  try(InputStream stream=c.getInputStream()){
   BufferedReader in=new BufferedReader(new InputStreamReader(stream,"UTF-8"));
   StringBuilder data=new StringBuilder();
   int count=0;
   for(String line;(line=in.readLine())!=null;){
    line=line.trim();
    if(data.length()+line.length()>131072||count>100)throw new IOException();
    if(line.startsWith("#")){
     if(line.contains("URI=")||line.startsWith("#EXT-X-KEY")||line.startsWith("#EXT-X-ENDLIST")||
        line.startsWith("#EXT-X-BYTERANGE")||line.startsWith("#EXT-X-STREAM-INF"))throw new IOException();
    }else if(!line.isEmpty()){
     URL u=new URL(c.getURL(),line);
     if(!u.getPath().toLowerCase(Locale.ROOT).endsWith(".ts")||
        !("http".equals(u.getProtocol())||"https".equals(u.getProtocol())))throw new IOException();
     String route=prefix+(++id)+".ts";
     routes.put(route,u.toExternalForm());
     if(routes.size()>256)routes.remove(routes.keySet().iterator().next());
     count++;line=route;
    }
    data.append(line).append('\n');
   }
   if(count==0||data.indexOf("#EXTM3U")!=0||data.indexOf("#EXTINF:")<0)throw new IOException();
   return data.toString().getBytes("UTF-8");
  }finally{done(c);}
 }
 void header(OutputStream out,String mime,long n)throws IOException{
  out.write(("HTTP/1.1 200 OK\r\nContent-Type: "+mime+"\r\nConnection: close\r\nCache-Control: no-store\r\n"+
       (n<0?"":"Content-Length: "+n+"\r\n")+"\r\n").getBytes("US-ASCII"));
 }
 void serve(Socket s)throws Exception{
  BufferedInputStream in=new BufferedInputStream(s.getInputStream());
  StringBuilder req=new StringBuilder();
  while(req.length()<8192){
   int b=in.read();if(b<0)return;req.append((char)b);
   if(b==10&&req.length()>=4&&req.charAt(req.length()-3)==10)break;
  }
  String[] args=req.toString().split(" ",3);
  if(args.length!=3||!"GET".equals(args[0])||!args[1].startsWith(prefix))return;
  OutputStream out=s.getOutputStream();
  if(args[1].equals(prefix+"live.m3u8")){
   byte[] data=first!=null?first:playlist();first=null;
   header(out,"application/vnd.apple.mpegurl",data.length);out.write(data);
  }else{
   String url=routes.get(args[1]);if(url==null)return;
   segment(url,out);
  }
 }
 long verify(HttpURLConnection c,long start,long end,long size)throws IOException{
  String h=c.getHeaderField("Content-Range");
  Matcher m=RANGE.matcher(h==null?"":h);
  if(c.getResponseCode()!=206||!m.matches())throw new IOException();
  long total=Long.parseLong(m.group(3));
  if(total<=start||total>512L*1024*1024||size>0&&total!=size||
     Long.parseLong(m.group(1))!=start||Long.parseLong(m.group(2))!=Math.min(end,total-1))throw new IOException();
  return total;
 }
 final class Part {
  final byte[] buf;
  final int length;
  int published;
  boolean failed;
  synchronized void publish(int n){published=n;notifyAll();}
  void pump(OutputStream out)throws Exception{
   int sent=0;
   while(sent<length){
    int n;
    synchronized(this){
     while(!closed&&!failed&&sent==published)wait(250);
     if(closed||failed)throw new IOException();
     n=published;
    }
    out.write(buf,sent,n-sent);
    sent=n;
   }
   task.get();
  }
  final Future<?> task;
  Part(String url,long pos,long size,String tag){
   int bytes=block(size);
   blockKiB=bytes/K;
   length=(int)Math.min(bytes,size-pos);
   if(!idle.isEmpty()&&idle.peekFirst().length!=bytes)idle.clear();
   buf=idle.isEmpty()?new byte[bytes]:idle.removeFirst();
   task=workers.submit(()->{
    boolean complete=false;
    try{
    int have=0;
    for(int attempt=0;!closed;attempt++){
     HttpURLConnection c=open(url,pos+have,pos+length-1);
     if(tag!=null)c.setRequestProperty("If-Range",tag);
     beginRead();
     try{
      verify(c,pos+have,pos+length-1,size);
      try(InputStream in=c.getInputStream()){
       while(have<length&&!closed){
        int n=in.read(buf,have,Math.min(65536,length-have));
        if(n<0)throw new EOFException();
        have+=n;
        if(have==length||have-published>=32768)publish(have);
       }
      }
      complete=true;return null;
     }catch(IOException e){if(attempt!=0)throw e;}
     finally{endRead();done(c);}
    }
    throw new IOException();
    }finally{if(!complete)synchronized(this){failed=true;notifyAll();}}
   });
  }
 }
 final byte[] scratch=new byte[65536];
 long enqueue(ArrayDeque<Part> parts,String url,long size,String tag,long offset,int slots){
  while(!closed&&offset<size&&parts.size()<slots){
   Part part=new Part(url,offset,size,tag);
   parts.addLast(part);
   offset+=part.length;
  }
  return offset;
 }
 void segment(String url,OutputStream out)throws Exception{
  long start=System.nanoTime(),size;
  peak=0;blockKiB=0;sourceState="探测分段支持";
  ArrayDeque<Part> parts=new ArrayDeque<>();
  int head=pressure==2?128*K:256*K;
  HttpURLConnection firstRange=open(url,0,head-1);
  beginRead();
  try{
   int status=firstRange.getResponseCode();
   if(status==200){
    sourceState="源站忽略 Range，单路读取";
    String raw=firstRange.getHeaderField("Content-Length");
    header(out,"video/mp2t",raw==null?-1:Long.parseLong(raw));
    try(InputStream in=firstRange.getInputStream()){
     for(int n;!closed&&(n=in.read(scratch))!=-1;)out.write(scratch,0,n);
    }
    return;
   }
   size=verify(firstRange,0,head-1,-1);
   sourceState=size<=head+(long)(lanes-2)*block(size)?"分片较小，按需分块":"";
   String tag=firstRange.getHeaderField("ETag");
   if(tag!=null&&tag.startsWith("W/"))tag=null;
   header(out,"video/mp2t",size);
   long offset=head;
   try(InputStream in=firstRange.getInputStream()){
    int remain=(int)Math.min(head,size);
    while(remain>0&&!closed){
     int n=in.read(scratch,0,Math.min(remain,scratch.length));
     if(n<0)throw new EOFException();
     out.write(scratch,0,n);remain-=n;
     if(parts.isEmpty()&&offset<size&&remain<=head-64*K){
      offset=enqueue(parts,url,size,tag,offset,parallel-1);
     }
    }
   }
   endRead();done(firstRange);firstRange=null;
   while(!closed&&(offset<size||!parts.isEmpty())){
    // mpv applies backpressure through the socket at its configured cache limit.
    offset=enqueue(parts,url,size,tag,offset,parallel);
    if(parts.isEmpty())break;
    Part p=parts.getFirst();
    p.pump(out);
    parts.removeFirst();
    int free=Math.max(0,parallel-parts.size());
    while(idle.size()>free)idle.removeLast();
    if(idle.size()<free&&p.buf.length==block(size))idle.addLast(p.buf);
   }
   if(!closed)Log.i("LanboPipe","lanes="+peak+" blockKiB="+blockKiB+" KiB="+size/1024+" ms="+(System.nanoTime()-start)/1000000);
  }finally{
   if(firstRange!=null){endRead();done(firstRange);}
   for(Part p:parts)p.task.cancel(true);
  }
 }
}
