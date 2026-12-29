package tv.lanbo;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import android.util.Log;
import static android.os.SystemClock.elapsedRealtime;

// Per-tune loopback endpoint. Only the playlist's own TS objects are addressable.
// The first range goes straight to mpv. Later ranges overlap within a bounded pool.
final class LivePipe implements Closeable {
 static final int K=1024;
 final StreamHttp.Stats stats=new StreamHttp.Stats();
 volatile int timeoutMs=3000,adaptive,completed,damaged,failures;
 volatile boolean smart=true;
 volatile long mediaEnd;
 final Map<String,Long> wallEnds=new HashMap<>();
 double average,reference;
 int slow,observations;
 volatile long trialUntil;
 long coolUntil;
 void network(double seconds,boolean auto){
  smart=auto;
  timeoutMs=seconds<0?3000:seconds<3?1800:seconds<6?2300:seconds<10?3000:seconds<20?4200:5500;
  if(!auto)adaptive=lanes;
 }
 synchronized void throughput(long bytes,long ms){
  completed++;
  if(!smart||building||urgent||pressure>0||full||bytes<512*K||ms<80||misses>0)return;
  long now=elapsedRealtime();
  double rate=bytes*8./ms;
  if(adaptive<lanes){
   average=observations++==0?rate:.6*average+.4*rate;
   if(now>=trialUntil||observations>=3&&average<reference*1.05){
    adaptive=lanes;coolUntil=now+30000;average=0;slow=observations=0;
   }
   return;
  }
  slow=average>0&&rate<average*.72?slow+1:0;
  average=average==0?rate:average*.85+rate*.15;
  if(slow>=3&&now>=coolUntil){
   reference=rate;observations=slow=0;trialUntil=now+18000;adaptive=Math.max(2,lanes-2);
  }
 }
 static long clock(String value){
  try{
   String v=value.trim().replaceFirst("Z$","+0000").replaceFirst("([+-][0-9]{2}):([0-9]{2})$","$1$2");
   int cut=v.length()-5;
   if(cut<19)return 0;
   return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ",Locale.US).parse(v.substring(0,19)+v.substring(cut)).getTime();
  }catch(Exception ignored){return 0;}
 }
 volatile int maxBlock;
 volatile int active,peak,blockKiB;
 volatile boolean full,urgent,prefetching,rescuing,building;
 volatile int checkedTs,tsSkips,badRun;
 volatile int wins,cancelledRescues,failedRescues,blocked,writeMs;
 volatile double deliveryMbps;
 private Part rescueOwner;
 synchronized boolean claim(Part part,long now){
  if(closed||rescueOwner!=null||now<rescueAfter)return false;
  rescueOwner=part;rescuing=true;rescues++;rescueAfter=now+5000;return true;
 }
 synchronized void release(Part part,int outcome){
  if(rescueOwner!=part)return;
  rescueOwner=null;rescuing=false;
  if(outcome>0)wins++;else if(outcome<0)failedRescues++;else cancelledRescues++;
 }
 volatile int rescues,liveIndex=-3;
 volatile double window,totalRate,edge=-1;
 volatile boolean incompatible;
 int ramp;
 long nextProbe;
 int misses;
 static final android.util.LruCache<String,Long> noRangeUntil=new android.util.LruCache<>(48);
 static final android.util.LruCache<String,Boolean> known=new android.util.LruCache<>(48);
 final Map<String,String> nextUrls=new HashMap<>();
 final Map<String,Double> durations=new HashMap<>(),distance=new HashMap<>();
 String nextUrl;
 double duration;
 long rescueAfter;
 static long delay(int misses){return 1000L*(misses<=1?5:misses==2?15:misses==3?30:60);}
 void rate(long bytes){
  if(duration<=0||bytes<=0)return;
  double bits=8.*bytes/duration;
  if(bits<10000||bits>500000000)return;
  totalRate=totalRate==0?bits:totalRate*.75+bits*.25;
 }
 String options(){
  return BufferPolicy.SEGMENT_OPTIONS.replace("http_multiple=1","http_multiple=0").replace("http_persistent=1","http_persistent=0").replace("3000000","7500000").replace("seg_max_retry=1","seg_max_retry=0")+",live_start_index="+liveIndex;
 }
 volatile String sourceState="正在读取清单";
 volatile int pressure;
 void releaseIdle(){synchronized(idle){idle.clear();}}
 synchronized void tune(long now,BufferPolicy policy,boolean sufficient){
  full=sufficient;
  int prior=pressure;
  pressure=now<policy.criticalUntil?2:now<policy.trimUntil?1:0;
  if(!smart||(building||urgent||now>=trialUntil)&&adaptive!=lanes){adaptive=lanes;coolUntil=now+30000;average=0;slow=observations=0;}
  parallel=Math.min(adaptive,policy.pressureLanes(now,lanes));
  if(pressure>prior){
   releaseIdle();
   Warm w=warm;
   if(w!=null){
    w.discard=true;
    if(w.ready){warm=null;try{workers.execute(w::release);}catch(RejectedExecutionException ignored){}}
   }
  }
 }
 synchronized void beginRead(){active++;peak=Math.max(peak,active);}
 synchronized void endRead(){active--;}
 int block(long size){
  int cap=pressure==2?128*K:pressure==1?256*K:urgent?512*K:maxBlock;
  // Quantize to avoid reallocating the pool for small changes in bitrate.
  int bytes=128*K;
  while(bytes<cap && (long)bytes*lanes*2<size)bytes*=2;
  return Math.min(bytes,cap);
 }
 String reason(){
  if(closed)return "补流已关闭";
  if(adaptive<lanes&&pressure==0)return "智能并发 "+adaptive+" 路试调";
  if(rescuing)return "救援阻塞块";
  if(full)return "余量达标，按需读取";
  if(pressure==2)return "内存保护，限 "+parallel+" 路";
  if(pressure==1)return "内存压力，缩小分块";
  if(!sourceState.isEmpty())return sourceState;
  if(urgent&&active>0)return "优先回填";
  if(active==0)return edge==0?"等待新分片":"等待播放器读取";
  return "并行补流";
 }
 static final Pattern RANGE=Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)",Pattern.CASE_INSENSITIVE);
 final String source;
 volatile int lanes,targetSeconds;
 final String prefix="/"+UUID.randomUUID()+"/";
 final ThreadPoolExecutor workers;
 final Map<String,String> routes=new LinkedHashMap<>();
 final ArrayDeque<byte[]> idle=new ArrayDeque<>();
 final Set<StreamHttp> pending=Collections.newSetFromMap(new ConcurrentHashMap<StreamHttp,Boolean>());
 volatile boolean closed;
 volatile int parallel;
 volatile ServerSocket server;
 volatile Socket client;
 byte[] first;
 int id;
 interface Ready {void deliver(String url);}
 LivePipe(String src,int n,int seconds){
  targetSeconds=Math.max(1,Math.min(30,seconds));
  if(n!=4&&n!=6&&n!=8)throw new IllegalArgumentException();
  maxBlock=12*1024*1024/n;
  source=src;Long skip=noRangeUntil.get(src);if(skip!=null)nextProbe=skip;lanes=n;parallel=adaptive=n;
  workers=new ThreadPoolExecutor(n,8,12,TimeUnit.SECONDS,new LinkedBlockingQueue<>(),r->new Thread(r,"LiveRange"));
  workers.allowCoreThreadTimeOut(true);
 }
 synchronized void resize(int n,int seconds){
  targetSeconds=seconds;
  if(n==lanes||closed||n<4||n>8)return;
  maxBlock=12*1024*1024/n;
  lanes=adaptive=parallel=n;trialUntil=0;average=0;observations=slow=0;
  workers.setCorePoolSize(n);
  releaseIdle();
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
   for(StreamHttp c:pending)try{c.disconnect();}catch(RuntimeException ignored){}
  },"LiveCancel").start();
 }
 StreamHttp open(String url,long start,long end)throws IOException{
  if(closed)throw new IOException();
  StreamHttp c=new StreamHttp(url,start<0&&url.equals(source)?3000:timeoutMs,stats);
  c.whole=!url.equals(source)&&start<=0;
  if(start>=0)c.setRequestProperty("Range","bytes="+start+"-"+end);
  pending.add(c);
  if(closed){done(c);throw new IOException();}
  return c;
 }
 void done(StreamHttp c){pending.remove(c);c.finish();}
 byte[] playlist()throws IOException{
  StreamHttp c=open(source,-1,0);
  try(InputStream stream=c.getInputStream()){
   BufferedReader in=new BufferedReader(new InputStreamReader(stream,"UTF-8"));
   StringBuilder data=new StringBuilder();
   int count=0;
   double span=0,seconds=0;long wall=0;
   ArrayList<String> keys=new ArrayList<>();
   ArrayList<Double> lengths=new ArrayList<>();
   boolean fixed=false;
   for(String line;(line=in.readLine())!=null;){
    line=line.trim();
    if(data.length()+line.length()>131072||count>100)throw new IOException();
    if(line.startsWith("#")){
     if(line.equals("#EXT-X-DISCONTINUITY"))wall=0;
     if(line.startsWith("#EXT-X-PROGRAM-DATE-TIME:"))wall=clock(line.substring(line.indexOf(':')+1));
     if(line.startsWith("#EXTINF:")){
      seconds=Double.parseDouble(line.substring(8).split(",",2)[0]);
      if(!(seconds>0&&seconds<=3600))seconds=0;
     }
     if(line.startsWith("#EXT-X-START:"))fixed=true;
     if(line.contains("URI=")||line.startsWith("#EXT-X-KEY")||line.startsWith("#EXT-X-ENDLIST")||
        line.startsWith("#EXT-X-BYTERANGE")||line.startsWith("#EXT-X-STREAM-INF")){incompatible=true;throw new IOException();}
    }else if(!line.isEmpty()){
     URL u=new URL(c.getURL(),line);
     if(!u.getPath().toLowerCase(Locale.ROOT).endsWith(".ts")||
        !("http".equals(u.getProtocol())||"https".equals(u.getProtocol()))){incompatible=true;throw new IOException();}
     String route=prefix+(++id)+".ts";
     routes.put(route,u.toExternalForm());
     if(wall>0&&seconds>0){wall+=Math.round(seconds*1000);wallEnds.put(route,wall);}else wall=0;
     if(routes.size()>256){
      String key=routes.keySet().iterator().next();
      wallEnds.remove(key);routes.remove(key);nextUrls.remove(key);durations.remove(key);distance.remove(key);
     }
     if(!keys.isEmpty())nextUrls.put(keys.get(keys.size()-1),u.toExternalForm());
     keys.add(route);lengths.add(seconds);seconds=0;
     count++;line=route;
    }
    data.append(line).append('\n');
   }
   if(count==0||data.indexOf("#EXTM3U")!=0||data.indexOf("#EXTINF:")<0)throw new IOException();
   int depth=0;
   for(int i=count-1;i>=0;i--){
    String key=keys.get(i);
    distance.put(key,span);durations.put(key,lengths.get(i));
    if(span<targetSeconds)depth++;
    span+=lengths.get(i);
   }
   window=span;
   if(!fixed&&pressure==0&&span>0&&!lengths.contains(0.0))
    liveIndex=-Math.min(count,Math.max(3,Math.min(depth,30)));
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
   nextUrl=nextUrls.get(args[1]);duration=durations.get(args[1]);edge=distance.get(args[1]);
   SegmentWatch watch=new SegmentWatch(out);
   long started=elapsedRealtime();
   try{
    segment(url,watch);
    if(!closed){
     Long wall=wallEnds.get(args[1]);mediaEnd=wall==null?0:wall;
     if(watch.standard){
      checkedTs++;tsSkips+=watch.skips;
      if(watch.skips>0){damaged++;badRun++;sourceState=badRun>=2?"连续分片 TS 异常":"TS 连续性异常";}
      else badRun=0;
     }
     long elapsed=Math.max(1,elapsedRealtime()-started);
     writeMs=(int)(watch.writeNanos/1000000);
     long transport=Math.max(1,elapsed-writeMs);
     deliveryMbps=watch.bytes*.008/transport;
     // Backpressure can overlap downloads. Exclude such samples from tuning.
     if(writeMs*5<elapsed)throughput(watch.bytes,transport);
    }
   }catch(Exception ex){if(!closed)failures++;throw ex;}
  }
 }
 long verify(StreamHttp c,long start,long end,long size)throws IOException{
  String h=c.getHeaderField("Content-Range");
  Matcher m=RANGE.matcher(h==null?"":h);
  if(c.getResponseCode()!=206||!m.matches())throw new IOException();
  long total=Long.parseLong(m.group(3));
  if(total<=start||total>512L*1024*1024||size>0&&total!=size||
     Long.parseLong(m.group(1))!=start||Long.parseLong(m.group(2))!=Math.min(end,total-1))throw new IOException();
  return total;
 }
 // One speculative head, never a second full segment. Transfer ownership
 // to the feed thread only after the request has finished warming up.
 final class Warm {
  final String url;
  volatile StreamHttp connection;
  volatile BufferedInputStream stream;
  volatile boolean discard,ready,ranged;
  volatile long stamp;int warmed;
  Warm(String u){url=u;}
  void run(){
   prefetching=true;
   try{
    if(closed||discard||pressure!=0)return;
    ranged=elapsedRealtime()>=nextProbe;
    connection=open(url,ranged?0:-1,256*K-1);
    beginRead();
    try{
     int code=connection.getResponseCode();
     if(code!=200&&code!=206)return;
     if(code==206)verify(connection,0,256*K-1,-1);
     stream=new BufferedInputStream(connection.getInputStream(),64*K);
     stream.mark(64*K);
     int read=0;
     while(read<64*K&&!discard&&!closed){
      int n=stream.read(warmScratch,0,Math.min(warmScratch.length,64*K-read));
      if(n<0)break;
      stats.bytes.addAndGet(n);read+=n;
      if(code==200&&read>=32*K)break;
     }
     if(read==0)return;
     warmed=read;stream.reset();stamp=elapsedRealtime();ready=true;
    }finally{endRead();}
   }catch(IOException ignored){}
   finally{prefetching=false;if(!ready||discard||closed)release();}
  }
  synchronized void release(){
   discard=true;
   if(connection!=null){done(connection);connection=null;}
  }
 }
 final byte[] warmScratch=new byte[8192];
 volatile Warm warm;
 void prefetch(){
  if(warm!=null||prefetching||closed||full||pressure!=0||parallel<2||nextUrl==null||active>=parallel||rescuing)return;
  warm=new Warm(nextUrl);workers.execute(warm::run);
 }
 final ThreadLocal<byte[]> chunks=new ThreadLocal<>();
 final class Part {
  final byte[] buf;
  final int length;
  final String url,tag;
  final long pos,size;
  int published;
  volatile boolean cancelled;
  volatile StreamHttp primary,secondary;
  boolean failed,hedged;
  int running=1;
  long progress=elapsedRealtime();
  final Future<?> task;
  Future<?> rescue;
  Part(String url,long pos,long size,String tag){
   this.url=url;this.pos=pos;this.size=size;this.tag=tag;
   int bytes=block(size);blockKiB=bytes/K;
   length=(int)Math.min(bytes,size-pos);
   byte[] reuse=null;
   synchronized(idle){
    for(Iterator<byte[]> it=idle.iterator();it.hasNext();){
     byte[] b=it.next();if(b.length==bytes){reuse=b;it.remove();break;}
    }
    int cap=pressure==0?maxBlock:pressure==1?256*K:128*K;
    int room=Math.max(0,parallel-1)*cap;
    for(byte[] b:idle)room-=b.length;
    while(!idle.isEmpty()&&room<0)room+=idle.removeLast().length;
   }
   buf=reuse==null?new byte[bytes]:reuse;
   task=workers.submit(()->fetch(false));
  }
  void cancel(){
   cancelled=true;task.cancel(true);if(rescue!=null)rescue.cancel(true);
   if(hedged)release(this,0);
   if(!closed&&hedged){
    StreamHttp x=primary,y=secondary;
    if(x!=null||y!=null)try{workers.execute(()->{
     if(x!=null)x.disconnect();
     if(y!=null)y.disconnect();
    });}catch(RejectedExecutionException ignored){}
   }
  }
  void fetch(boolean spare){
   try{
    int have=0;
    synchronized(this){if(spare)have=published;}
    byte[] temp=chunks.get();if(temp==null){temp=new byte[32*K];chunks.set(temp);}
    for(int attempt=0;!closed&&!cancelled;attempt++){
     StreamHttp c=open(url,pos+have,pos+length-1);
     if(spare)secondary=c;else primary=c;
     if(tag!=null)c.setRequestProperty("If-Range",tag);
     beginRead();
     try{
      verify(c,pos+have,pos+length-1,size);
      if(tag!=null&&c.getHeaderField("ETag")!=null&&!tag.equals(c.getHeaderField("ETag")))throw new IOException("Range version changed");
      try(InputStream in=c.getInputStream()){
       while(!closed&&!cancelled&&have<length){
        int n=in.read(temp,0,Math.min(temp.length,length-have));
        if(n<0)throw new EOFException();
        stats.bytes.addAndGet(n);
        synchronized(this){
         if(cancelled||published==length)return;
         int from=Math.max(have,published);
         if(have+n>from)System.arraycopy(temp,from-have,buf,from,have+n-from);
         have+=n;
         if(have==length||have-published>=32*K){if(have==length&&hedged)release(this,spare?1:0);published=have;progress=elapsedRealtime();notifyAll();}
        }
       }
      }
      return;
     }catch(IOException e){if(spare||attempt!=0)return;}
     finally{if(spare)secondary=null;else primary=null;endRead();done(c);}
    }
   }catch(IOException ignored){}
   finally{
    synchronized(this){if(--running==0&&published<length)failed=true;notifyAll();}
    if(spare)release(this,cancelled?0:-1);
   }
  }
  void pump(OutputStream out)throws Exception{
   int sent=0;
   while(sent<length){
    int n;
    synchronized(this){
     while(!closed&&!failed&&sent==published){
      long now=elapsedRealtime();
      if(now-progress>=(urgent?350:750))blocked=1;
      if(!hedged&&!rescuing&&pressure==0&&!full&&now>=rescueAfter&&active<parallel&&
        now-progress>=(urgent?420:850)&&length-published>=32*K&&claim(this,now)){
       hedged=true;running++;
       try{rescue=workers.submit(()->fetch(true));}
       catch(RejectedExecutionException e){running--;release(this,-1);}
      }
      wait(125);
     }
     if(closed||failed)throw new IOException();
     blocked=0;n=published;
    }
    out.write(buf,sent,n-sent);sent=n;
   }
   if(hedged)cancel();else task.get();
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
  Warm cached;synchronized(this){cached=warm;warm=null;}
  if(cached!=null&&(cached.discard||!cached.ready||pressure!=0||!cached.url.equals(url)||elapsedRealtime()-cached.stamp>3000)){
   cached.discard=true;if(cached.ready)cached.release();cached=null;
  }
  boolean probe=cached!=null?cached.ranged:elapsedRealtime()>=nextProbe;
  StreamHttp firstRange=cached!=null?cached.connection:open(url,probe?0:-1,head-1);
  int prepaid=cached==null?0:cached.warmed;
  beginRead();
  try{
   int status=firstRange.getResponseCode();
   if(status==416||status==400||status==405){
    done(firstRange);firstRange=open(url,-1,0);status=firstRange.getResponseCode();
   }
   if(status==200){
    if(probe){nextProbe=elapsedRealtime()+delay(++misses);noRangeUntil.put(source,nextProbe);ramp=4;}

    sourceState="源站不支持分段，等待重试";
    String raw=firstRange.getHeaderField("Content-Length");
    header(out,"video/mp2t",raw==null?-1:Long.parseLong(raw));
    long received=0;
    try(InputStream in=cached!=null?cached.stream:firstRange.getInputStream()){
     for(int n;!closed&&(n=in.read(scratch))!=-1;){
      stats.bytes.addAndGet(Math.max(0,n-prepaid));prepaid=Math.max(0,prepaid-n);
      out.write(scratch,0,n);received+=n;
      if(received>=128*K&&!urgent)prefetch();
     }
     if(!closed&&raw!=null&&received!=Long.parseLong(raw))throw new EOFException();
     rate(received);
    }
    return;
   }
   size=verify(firstRange,0,head-1,-1);
   rate(size);known.put(source,true);
   misses=0;nextProbe=0;noRangeUntil.remove(source);
   int ceiling=ramp==0?lanes:Math.min(lanes,ramp);
   if(ramp>0)ramp=ramp>=lanes?0:ramp+2;
   sourceState=size<=head+(long)(lanes-2)*block(size)?"分片较小，按需分块":"";
   String tag=firstRange.getHeaderField("ETag");
   if(tag!=null&&tag.startsWith("W/"))tag=null;
   header(out,"video/mp2t",size);
   // A verified 206 already establishes the byte boundaries.
   long offset=enqueue(parts,url,size,tag,head,Math.min(parallel,ceiling)-1);
   try(InputStream in=cached!=null?cached.stream:firstRange.getInputStream()){
    int remain=(int)Math.min(head,size);
    while(remain>0&&!closed){
     int n=in.read(scratch,0,Math.min(remain,scratch.length));
     if(n<0)throw new EOFException();
     stats.bytes.addAndGet(Math.max(0,n-prepaid));prepaid=Math.max(0,prepaid-n);
     out.write(scratch,0,n);remain-=n;
     if(offset>=size&&remain==0)prefetch();
    }
   }
   endRead();done(firstRange);firstRange=null;
   while(!closed&&(offset<size||!parts.isEmpty())){
    // mpv applies backpressure through the socket at its configured cache limit.
    offset=enqueue(parts,url,size,tag,offset,Math.min(parallel,ceiling));
    if(offset>=size&&parts.size()<Math.min(parallel,ceiling)&&(!urgent||parts.size()==1))prefetch();
    if(parts.isEmpty())break;
    Part p=parts.getFirst();
    p.pump(out);
    parts.removeFirst();
    int free=Math.max(0,parallel-parts.size());
    synchronized(idle){
     while(idle.size()>free||idle.size()>parallel/2)idle.removeLast();
     if(pressure==0&&!p.hedged&&idle.size()<free&&p.buf.length==block(size)){
      int pooled=0;for(byte[] b:idle)pooled+=b.length;
      if(pooled+p.buf.length<=free*maxBlock)idle.addFirst(p.buf);
     }
    }
   }
   if(!closed)Log.i("LanboPipe","lanes="+peak+" blockKiB="+blockKiB+" KiB="+size/1024+" ms="+(System.nanoTime()-start)/1000000);
  }finally{
   if(firstRange!=null){endRead();done(firstRange);}
   blocked=0;for(Part p:parts)p.cancel();
  }
 }
}
