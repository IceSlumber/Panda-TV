package tv.lanbo;

import java.io.*;
import java.net.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import static android.os.SystemClock.elapsedRealtime;

// One process-wide connection pool. No media cache, cookies or persistent URL history.
final class StreamHttp {
 static final ConnectionPool pool=new ConnectionPool(5,45,TimeUnit.SECONDS);
 static final OkHttpClient client=new OkHttpClient.Builder().connectionPool(pool)
   .retryOnConnectionFailure(true).connectTimeout(2200,TimeUnit.MILLISECONDS)
   .eventListenerFactory(call->call.request().tag() instanceof Meter?(Meter)call.request().tag():okhttp3.EventListener.NONE)
   .build();
 static final android.util.LruCache<Integer,OkHttpClient> profiles=new android.util.LruCache<>(12);
 static OkHttpClient profile(int timeout){
  OkHttpClient found=profiles.get(timeout);
  if(found!=null)return found;
  found=client.newBuilder().readTimeout(timeout,TimeUnit.MILLISECONDS).build();
  profiles.put(timeout,found);return found;
 }
 static final class Stats {
  final java.util.concurrent.atomic.AtomicLong bytes=new java.util.concurrent.atomic.AtomicLong();
  volatile int requests,reused,connects,errors,firstMs,connectMs;
  volatile String protocol="";
  synchronized void acquired(boolean fresh,String proto,int ms){
   requests++;protocol=proto;
   if(!fresh)reused++;else{connects++;connectMs=ms;}
  }
  synchronized void error(){errors++;}
  String summary(){return protocol+" · 复用 "+(requests==0?0:100*reused/requests)+"% · 建连 "+connectMs+" ms · 首包 "+firstMs+" ms";}
 }
 static final class Meter extends okhttp3.EventListener {
  final Stats stats;long start=elapsedRealtime(),connecting;
  Meter(Stats s){stats=s;}
  public void connectStart(Call c,InetSocketAddress addr,Proxy proxy){connecting=elapsedRealtime();}
  public void connectionAcquired(Call c,Connection conn){
   stats.acquired(connecting>0,conn.protocol().toString(),(int)(elapsedRealtime()-connecting));connecting=0;
  }
  public void responseHeadersEnd(Call c,Response r){stats.firstMs=(int)(elapsedRealtime()-start);}
 }
 static final class Hop {
  final String target;final long until;
  Hop(String t,long end){target=t;until=end;}
 }
 static final android.util.LruCache<String,Hop> hops=new android.util.LruCache<>(64);
 final String original;
 final Stats stats;
 final Request.Builder builder=new Request.Builder().header("Accept-Encoding","identity");
 final int timeout;
 boolean whole;
 volatile Call call;
 volatile Response response;
 volatile boolean cancelled;
 StreamHttp(String url,int ms,Stats s){original=url;timeout=ms;stats=s;}
 void setRequestProperty(String k,String v){builder.header(k,v);}
 Response execute()throws IOException{
  if(cancelled)throw new InterruptedIOException();
  if(response!=null)return response;
  Hop hop=hops.get(original);
  boolean shortcut=hop!=null&&hop.until>elapsedRealtime();
  long deadline=elapsedRealtime()+timeout+2200;
  for(;;){
   try{
    Request r=builder.url(shortcut?hop.target:original).tag(new Meter(stats)).build();
    call=profile(timeout).newCall(r);
    if(!whole)call.timeout().timeout(Math.max(1,deadline-elapsedRealtime()),TimeUnit.MILLISECONDS);
    if(cancelled){call.cancel();throw new InterruptedIOException();}
    Response result=call.execute();
    if(cancelled){result.close();throw new InterruptedIOException();}
    if(shortcut&&!result.isSuccessful()){result.close();throw new IOException("Expired redirect");}
    Response prior=result.priorResponse();
    if(!shortcut&&result.isSuccessful()&&prior!=null&&prior.priorResponse()==null&&
       prior.isRedirect()&&!prior.cacheControl().noStore()&&!prior.cacheControl().noCache()&&
       prior.header("Set-Cookie")==null&&prior.header("Vary")==null&&prior.cacheControl().maxAgeSeconds()>0){
     long age=0;
     try{age=Long.parseLong(prior.header("Age","0"));}catch(NumberFormatException ignored){age=Long.MAX_VALUE;}
     long ttl=Math.min(30,prior.cacheControl().maxAgeSeconds()-Math.max(0,age));
     if(ttl>0)hops.put(original,new Hop(result.request().url().toString(),elapsedRealtime()+ttl*1000));
    }
    response=result;return result;
   }catch(IllegalArgumentException e){throw new IOException("Invalid media URL",e);}
   catch(IOException e){
    if(!cancelled)stats.error();
    if(!shortcut||cancelled||deadline-elapsedRealtime()<300)throw e;
    hops.remove(original);shortcut=false;
   }
  }
 }
 String getHeaderField(String name)throws IOException{return execute().header(name);}
 int getResponseCode()throws IOException{return execute().code();}
 URL getURL()throws IOException{return execute().request().url().url();}
 InputStream getInputStream()throws IOException{
  Response r=execute();
  if(!r.isSuccessful()||r.body()==null)throw new IOException("HTTP "+r.code());
  return r.body().byteStream();
 }
 void disconnect(){
  cancelled=true;
  Call c=call;if(c!=null)c.cancel();
 }
 void finish(){Response r=response;if(r!=null)r.close();else disconnect();}
 static void trim(){hops.evictAll();pool.evictAll();}
}