package tv.lanbo;

import android.content.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.lanbo.Playlist.*;

// Bulk results travel over a private socket pair. No Binder-sized playlist limit.
final class DataPipe implements Closeable {
 static final int LIST=1,EPG=2;
 final DataInputStream in;
 final DataOutputStream out;
 DataPipe(ParcelFileDescriptor fd)throws IOException{
  try{
   out=new DataOutputStream(new BufferedOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(fd.dup())));
   in=new DataInputStream(new BufferedInputStream(new ParcelFileDescriptor.AutoCloseInputStream(fd)));
  }catch(IOException e){fd.close();throw e;}
 }
 public void close()throws IOException{try{out.close();}finally{in.close();}}
 interface Exchange<T>{T run(DataPipe pipe)throws Exception;}
 // Called on the existing playlist/guide workers, never on the UI thread.
 static <T> T call(Main a,int kind,Exchange<T> work)throws Exception{
  LinkedBlockingQueue<IData> ready=new LinkedBlockingQueue<>(1);
  ServiceConnection link=new ServiceConnection(){
   public void onServiceConnected(ComponentName c,IBinder b){ready.offer(IData.Stub.asInterface(b));}
   public void onServiceDisconnected(ComponentName c){}
  };
  Context context=a.getApplicationContext();
  if(!context.bindService(new Intent(context,DataService.class),link,Context.BIND_AUTO_CREATE|Context.BIND_NOT_FOREGROUND))throw new IOException();
  try{
   IData service=ready.poll(5,TimeUnit.SECONDS);
   if(service==null)throw new IOException();
   ParcelFileDescriptor[] pair=ParcelFileDescriptor.createSocketPair();
   try(DataPipe pipe=new DataPipe(pair[0])){
    try(ParcelFileDescriptor other=pair[1]){
     service.submit(kind,other,new IPlayer.Stub(){
      public void ready(boolean ok){}
      public ParcelFileDescriptor query(String req){return null;}
      public int state(int gen){
       if(a.isDestroyed()||a.epg.generation!=gen)return -1;
       return !a.active?2:a.deferWork()?1:0;
      }
     });
    }
    return work.run(pipe);
   }
  }finally{context.unbindService(link);}
 }
 static String read(InputStream stream)throws IOException{
  try(InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[8192];int n;
   while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>4194304)throw new IOException();}
   String s=out.toString("UTF-8");return s.contains("\ufffd")?out.toString("GB18030"):s;
  }
 }
 void send(String value)throws IOException{
  byte[] b=value.getBytes("UTF-8");out.writeInt(b.length);out.write(b);
 }
 String get()throws IOException{
  int n=in.readInt();if(n<0||n>16777216)throw new IOException();
  byte[] b=new byte[n];in.readFully(b);return new String(b,"UTF-8");
 }
 static class ListResult{
  String raw,base;
  List<Channel> channels;
 }
 static ListResult playlist(Main a,String src,String data)throws Exception{
  return call(a,LIST,p->{
   p.send(src);p.out.writeBoolean(data!=null);if(data!=null)p.send(data);p.out.flush();
   ListResult r=new ListResult();r.base=p.get();r.raw=data==null?p.get():data;
   int n=p.in.readInt();if(n<1||n>15000)throw new IOException();
   r.channels=new ArrayList<>(n);
   for(int i=0;i<n;i++){
    Channel c=new Channel(p.get(),p.get(),p.get());
    c.tvg=p.get();c.template=p.get();c.days=p.in.readInt();
    c.declared=p.in.readBoolean();c.automatic=p.in.readBoolean();r.channels.add(c);
   }
   return r;
  });
 }
 void fetchList()throws Exception{
  String src=get(),base=src;boolean supplied=in.readBoolean();
  String raw=supplied?get():null;
  if(!supplied){
   HttpURLConnection c=(HttpURLConnection)new URL(src).openConnection();
   c.setConnectTimeout(10000);c.setReadTimeout(12000);
   try{
    String type=c.getContentType();base=c.getURL().toString();
    raw=type!=null&&(type.startsWith("video/")||type.contains("dash+xml"))?src:read(c.getInputStream());
    if(raw.contains("#EXT-X-"))raw="#EXT-X-STREAM";
   }finally{c.disconnect();}
  }
  List<Channel> channels=parse(raw,base);
  send(base);if(!supplied)send(raw);out.writeInt(channels.size());
  for(Channel c:channels){
   send(c.name);send(c.url);send(c.group);send(c.tvg);send(c.template);
   out.writeInt(c.days);out.writeBoolean(c.declared);out.writeBoolean(c.automatic);
  }
  out.flush();
 }
}
