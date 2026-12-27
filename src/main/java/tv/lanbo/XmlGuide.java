package tv.lanbo;

import android.os.SystemClock;
import android.util.Xml;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.text.SimpleDateFormat;
import org.xmlpull.v1.XmlPullParser;
import org.json.JSONArray;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.Function;
import static tv.lanbo.Epg.*;

final class XmlGuide {
 final android.content.Context a;
 final IPlayer owner;
 final SimpleDateFormat date=new SimpleDateFormat("yyyyMMddHHmmss",Locale.US);
 long nextCheck;
 XmlGuide(android.content.Context app,IPlayer client){
  a=app;owner=client;date.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
 }
 void checkpoint(int gen,boolean background)throws Exception{
  if(Thread.currentThread().isInterrupted())throw new IOException();
  if(SystemClock.elapsedRealtime()<nextCheck)return;
  for(;;){
   int state=owner.state(gen);
   if(state<0||background&&state==2)throw new IOException();
   if(!background||state==0)break;
   Thread.sleep(300);
  }
  nextCheck=SystemClock.elapsedRealtime()+250;
 }
 void fetch(DataPipe p)throws Exception{
  String url=p.get();int source=p.in.readInt(),gen=p.in.readInt();boolean background=p.in.readBoolean();
  int n=p.in.readInt();if(n<1||n>15000)throw new IOException();
  List<Playlist.Channel> channels=new ArrayList<>(n);
  for(int i=0;i<n;i++){
   Playlist.Channel c=new Playlist.Channel(p.get(),"","");c.tvg=p.get();channels.add(c);
  }
  checkpoint(gen,background);
  File tmp=File.createTempFile("xmltv-",".part",a.getCacheDir());
  try{
   if(source==0||source==3)new BaoerPage().download(a,tmp,source==3);
   else download(url,tmp,gen,background);
   for(List<Show> row:parse(tmp,channels,source,gen,background)){
    p.out.writeInt(row.size());
    for(Show show:row){p.out.writeLong(show.start);p.out.writeLong(show.end);p.send(show.title);}
   }
   p.out.flush();
  }finally{tmp.delete();}
 }
 void download(String url,File tmp,int gen,boolean background)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
  c.setConnectTimeout(6500);c.setReadTimeout(12000);c.setRequestProperty("Accept-Encoding","identity");
  try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(tmp)){
   byte[] buf=new byte[16384];int n,total=0;
   while((n=in.read(buf))!=-1){if((total+=n)>32000000)throw new IOException();checkpoint(gen,background);out.write(buf,0,n);}
  }finally{c.disconnect();}
 }
 long time(String s,int source)throws Exception{
  long t=date.parse(s.substring(0,14)).getTime();
  if(source==1||s.length()<20)return t;
  String off=s.substring(14).trim();
  if(off.length()!=5)return t;
  int minutes=(Integer.parseInt(off.substring(1,3))*60+Integer.parseInt(off.substring(3)))*(off.startsWith("-")?-1:1);
  return t+(480-minutes)*60000L;
 }
 InputStream open(File f)throws IOException{
  BufferedInputStream b=new BufferedInputStream(new FileInputStream(f),32768);b.mark(2);boolean gz=b.read()==31&&b.read()==139;b.reset();
  try{return gz?new GZIPInputStream(b,32768):b;}catch(IOException e){b.close();throw e;}
 }
 List<List<Show>> parse(File file,List<Playlist.Channel> channels,int source,int gen,boolean background)throws Exception{
  JSONArray names=new JSONArray(),labels=new JSONArray(),ids=new JSONArray(),tvg=new JSONArray();
  for(Playlist.Channel c:channels){names.put(c.name);tvg.put(c.tvg);}
  Map<String,List<Show>> map=new HashMap<>();
  JSONArray matches=null;long now=System.currentTimeMillis();
  // Baoer interleaves channel definitions and shows. Discover all labels first.
  for(int pass=0;pass<2;pass++){
   try(InputStream stream=open(file)){
    XmlPullParser x=Xml.newPullParser();x.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);x.setInput(stream,"UTF-8");
    String id=null,start=null,end=null;List<Show> bucket=null;int events=0;
    for(int ev=x.next();ev!=XmlPullParser.END_DOCUMENT;ev=x.next()){
     if(++events>4000000||Thread.currentThread().isInterrupted())throw new IOException();
     if((events&2047)==0)checkpoint(gen,background);
     if(ev==XmlPullParser.END_TAG){if("programme".equals(x.getName()))bucket=null;if("channel".equals(x.getName()))id=null;continue;}
     if(ev!=XmlPullParser.START_TAG)continue;
     String tag=x.getName();
     if(pass==0){
      if("channel".equals(tag))id=x.getAttributeValue(null,"id");
      if("display-name".equals(tag)&&id!=null){ids.put(id);labels.put(x.nextText());id=null;}
     }else if("programme".equals(tag)){
      bucket=map.get(x.getAttributeValue(null,"channel"));if(bucket==null)continue;start=x.getAttributeValue(null,"start");end=x.getAttributeValue(null,"stop");
     }else if("title".equals(tag)&&bucket!=null){
      String title=x.nextText().trim();
      try{long s=time(start,source),e=time(end,source);
       if(s<e&&e>now-7*DAY&&s<now+36*HOUR&&!title.isEmpty()&&bucket.size()<4800)bucket.add(new Show(s,e,title));
      }catch(Exception ignored){}
      bucket=null;
     }
    }
   }
   if(pass==0){
    Context cx=Context.enter();cx.setOptimizationLevel(-1);
    try{
     Scriptable scope=cx.initSafeStandardObjects();cx.evaluateString(scope,DataPipe.read(a.getAssets().open("epg.js")),"epg.js",1,null);
     Function fn=(Function)scope.get("match",scope);
     matches=new JSONArray(Context.toString(fn.call(cx,scope,scope,new Object[]{names.toString(),labels.toString(),ids.toString(),tvg.toString()})));
    }finally{Context.exit();}
    for(int i=0;i<ids.length();i++)if(matches.getJSONArray(i).length()>0)map.put(ids.getString(i),new ArrayList<>());
   }
  }
  List<List<Show>> out=new ArrayList<>();int[] score=new int[channels.size()];
  for(int i=0;i<channels.size();i++)out.add(Collections.emptyList());
  for(int i=0;i<ids.length();i++){
   List<Show> row=map.get(ids.getString(i));if(row==null||row.isEmpty())continue;
   int bonus=0;for(Show s:row)if(s.start<=now&&s.end>now){bonus=100;break;}
   JSONArray m=matches.getJSONArray(i);
   for(int j=0;j<m.length();j++){
    JSONArray pair=m.getJSONArray(j);int k=pair.getInt(0),rank=bonus+pair.getInt(1);
    if(rank>score[k]){score[k]=rank;out.set(k,row);}
   }
  }
  return out;
 }
}
