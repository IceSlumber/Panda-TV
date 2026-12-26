package tv.lanbo;

import android.app.AlertDialog;
import android.os.*;
import android.util.Xml;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.zip.GZIPInputStream;
import java.text.SimpleDateFormat;
import org.xmlpull.v1.XmlPullParser;
import org.json.*;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.Function;

final class Epg {
 final Main a;
 final Handler ui=new Handler(Looper.getMainLooper());
 final ExecutorService worker=Executors.newSingleThreadExecutor();

 final TimeZone zone=TimeZone.getTimeZone("Asia/Shanghai");
 final SimpleDateFormat clock=new SimpleDateFormat("HH:mm",Locale.US);
 final SimpleDateFormat stamp=new SimpleDateFormat("MM-dd HH:mm",Locale.US);
 final SimpleDateFormat date=new SimpleDateFormat("yyyyMMddHHmmss",Locale.US);
 List<List<Show>> rows=Collections.emptyList();
 final String[] labels={"宝儿 EPG","epg.pw","自定义 XMLTV"};
 final String[] endpoints={"https://baoer.org.cn/e.xml.gz","https://epg.pw/xmltv/epg_CN.xml.gz"};
 final android.content.SharedPreferences prefs;
 final File index;
 final GuideSources sources;
 String provider="",historyNote="";
 volatile int generation;
 boolean loading,historyBusy;
 long last,attempt,historyAttempt;
 String error="";
 static final long HOUR=3600000,DAY=24*HOUR;
 static class Show{
  final long start,end;final String title;
  Show(long s,long e,String t){start=s;end=e;title=t;}
 }
 Epg(Main main){
  a=main;clock.setTimeZone(zone);stamp.setTimeZone(zone);date.setTimeZone(zone);
  prefs=a.getSharedPreferences("xmltv",0);index=new File(a.getCacheDir(),"epg-v3.bin");sources=new GuideSources(this);
 }
 int primary(){return prefs.getInt("primary",0);}
 boolean auto(){return prefs.getBoolean("auto",true);}
 boolean backup(){return prefs.getBoolean("backup",true);}
 String custom(){return prefs.getString("custom","");}
 long midnight(){Calendar c=Calendar.getInstance(zone);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();}
 void invalidateJobs(){cancelStartup();generation++;wantHistory=false;loading=historyBusy=false;lastPairs=null;historyNote="";historyAttempt=0;}
 void clear(){
  invalidateJobs();rows=Collections.emptyList();provider=error="";last=0;attempt=System.currentTimeMillis();
  index.delete();new File(a.getCacheDir(),"guide.xml.gz").delete();new File(a.getCacheDir(),"epg-index-v1.bin").delete();
  changed();
 }
 final Runnable tick=new Runnable(){public void run(){
  if(!a.active)return;
  long now=System.currentTimeMillis();
  if(!deferred&&!a.deferWork()&&auto()&&!loading&&!historyBusy&&(last<midnight()||now-last>=6*HOUR||coverage(rows)==0)&&now-attempt>600000)refresh(false);
  if(a.guide.visible)a.guide.updatePrograms();ui.postDelayed(this,60000);
 }};
 boolean deferred;
 final Runnable startup=this::startDeferred;
 void startDeferred(){if(deferred&&a.active&&!loading&&!historyBusy)refresh(false);}
 void cancelStartup(){deferred=false;ui.removeCallbacks(startup);}
 void afterFirstFrame(){
  if(deferred){ui.removeCallbacks(startup);ui.postDelayed(startup,500);}
 }
 void resume(){ui.removeCallbacks(tick);ui.post(tick);if(deferred)ui.postDelayed(startup,3500);}
 void stop(){ui.removeCallbacks(tick);ui.removeCallbacks(startup);}
 void destroy(){generation++;stop();worker.shutdownNow();}
 void reset(){invalidateJobs();lastRows=null;rows=Collections.emptyList();last=attempt=0;provider=error="";
  if(a.guide.low){deferred=true;ui.postDelayed(startup,3500);}else refresh(false);
 }
 void changed(){lastRows=null;lastPairs=null;a.guide.updatePrograms();a.notice.invalidate();if(onChange!=null)onChange.run();}
 Runnable onChange;
 void refresh(boolean force){cancelStartup();request(force,false);}
 void history(){
  if(deferred)refresh(false);
  if(historyBusy)return;
  if(loading){wantHistory=true;return;}
  if(System.currentTimeMillis()-historyAttempt<60000)return;
  if(historyAttempt>0&&historyAttempt>=midnight()&&historyNote.equals("历史节目已更新"))return;
  request(true,true);
 }
 boolean wantHistory;
 boolean hasNow(List<Show> list,long now){for(Show s:list)if(s.start<=now&&s.end>now)return true;return false;}
 int coverage(List<List<Show>> data){
  long now=System.currentTimeMillis();int n=0;
  for(List<Show> r:data)for(Show s:r)if(s.start<=now&&s.end>now){n++;break;}
  return n;
 }
 void request(boolean force,boolean hist){
  if(a.channels.isEmpty()||loading||historyBusy)return;
  final int gen=generation,first=primary();final boolean fallback=backup(),automatic=auto();
  final String address=custom(),customName=sources.current().name;final List<Playlist.Channel> channels=a.channels;
  final List<List<Show>> initial=rows;final long saved=last;final String origin=provider;
  final long now=System.currentTimeMillis();
  if(hist){historyBusy=true;historyAttempt=now;historyNote="正在获取历史节目…";}
  else{loading=true;attempt=now;error="";}
  lastPairs=null;
  worker.execute(()->{
   android.os.Process.setThreadPriority(10);
   List<List<Show>> data=initial;long ts=saved;String from=origin,issue="";
   try{
    if(gen!=generation)return;
    if(!hist&&!force&&initial.isEmpty()&&index.isFile()){
     try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(index)))){
      long when=in.readLong();String name=in.readUTF();
      if(in.readInt()!=channels.size())throw new IOException();
      List<List<Show>> restored=new ArrayList<>();
      for(Playlist.Channel c:channels){
       if(!in.readUTF().equals(c.name)||!in.readUTF().equals(c.tvg))throw new IOException();
       List<Show> list=new ArrayList<>();int count=in.readInt();
       if(count<0||count>5000)throw new IOException();
       for(int j=0;j<count;j++){Show s=new Show(in.readLong(),in.readLong(),in.readUTF());if(s.end>now-7*DAY)list.add(s);}
       restored.add(list);
      }
      data=restored;ts=when;from=name;
     }catch(Exception ignored){}
    }
    if(!force&&ts>0&&data!=initial&&automatic&&(ts<midnight()||now-ts>=6*HOUR||coverage(data)==0)){
     final List<List<Show>> restored=data;final long savedAt=ts;final String originLabel=from;
     ui.post(()->{if(gen==generation){rows=restored;last=savedAt;provider=originLabel;changed();}});
    }
    if(force||automatic&&(ts<midnight()||now-ts>=6*HOUR||coverage(data)==0)){
     boolean ok=false;
     for(int id:hist?new int[]{3}:first==2?new int[]{2,0,1}:new int[]{first,1-first}){
      if(gen!=generation)return;
      if(!hist&&id!=first&&!fallback)break;
      String url=id==3?"https://baoer.org.cn/x.xml.gz":id==2?address:endpoints[id];
      File tmp=new File(a.getCacheDir(),"xmltv-"+System.nanoTime()+".part");
      try{
       if(!force)waitForPlayback(gen);
       download(url,tmp,gen,!force);
       List<List<Show>> fresh=parse(tmp,channels,id,gen,!force);
       if(hist){
        boolean past=false;
        for(List<Show> l:fresh)if(!l.isEmpty()&&l.get(0).start<midnight()){past=true;break;}
        if(!past)throw new IOException();
       }else if(coverage(fresh)==0)throw new IOException();
       if(!hist&&ok){
        for(int k=0;k<data.size();k++)if(hasNow(data.get(k),now))fresh.set(k,Collections.emptyList());
        if(coverage(fresh)==0)continue;
       }
       data=merge(data,fresh,hist);
       if(!hist){ts=now;String label=id==2?customName:labels[id];from=ok?from+" + "+label:label;}
       save(gen,data,channels,ts,from);ok=true;
       if(hist||!fallback||coverage(data)==channels.size())break;
       final List<List<Show>> partial=data;final String partialName=from;
       ui.post(()->{if(gen==generation){rows=partial;last=now;provider=partialName;changed();}});
      }catch(Exception e){android.util.Log.w("LanboEPG","provider "+id+" "+e.getClass().getSimpleName());}
      finally{tmp.delete();}
     }
     if(!ok)issue=hist?"七天源暂不可用，显示本机记录":"更新失败，保留原数据";
     else if(hist)issue="历史节目已更新";
    }
   }finally{
    final List<List<Show>> result=data;final long when=ts;final String name=from,msg=issue;
    ui.post(()->{
     if(gen!=generation)return;
     rows=result;last=when;provider=name;loading=historyBusy=false;
     if(hist)historyNote=msg;else error=msg;
     android.util.Log.i("LanboEPG",status()+" "+historyNote+" replay="+replayCount());
     changed();if(wantHistory){wantHistory=false;history();}
    });
   }
  });
 }
 int replayCount(){int n=0;long t=System.currentTimeMillis();for(Playlist.Channel c:a.channels)if(c.replay(t-HOUR,t-1000)!=null)n++;return n;}
 void waitForPlayback(int gen)throws IOException{
  while(a.deferWork()){
   if(!a.active||gen!=generation||Thread.currentThread().isInterrupted())throw new IOException();
   SystemClock.sleep(300);
  }
 }
 void download(String url,File tmp,int gen,boolean background)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
  c.setConnectTimeout(6500);c.setReadTimeout(12000);c.setRequestProperty("Accept-Encoding","identity");
  try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(tmp)){
   byte[] buf=new byte[16384];int n,total=0;
   while((n=in.read(buf))!=-1){if((total+=n)>32000000||generation!=gen)throw new IOException();if(background&&a.deferWork())waitForPlayback(gen);out.write(buf,0,n);}
  }finally{c.disconnect();}
 }
 List<List<Show>> merge(List<List<Show>> old,List<List<Show>> fresh,boolean hist){
  List<List<Show>> result=new ArrayList<>();long now=System.currentTimeMillis();
  for(int i=0;i<fresh.size();i++){
   TreeMap<Long,Show> map=new TreeMap<>();
   List<Show> f=fresh.get(i);
   if(i<old.size())for(Show s:old.get(i))if(s.end>now-7*DAY&&(hist||s.end<=now||f.isEmpty()))map.put(s.start,s);
   for(Show s:f)if(!hist||s.end<=now)map.put(s.start,s);
   result.add(new ArrayList<>(map.values()));
  }
  return result;
 }
 void save(int gen,List<List<Show>> data,List<Playlist.Channel> channels,long ts,String name){
  File tmp=new File(index.getParentFile(),"index-"+System.nanoTime()+".part");
  try{
   try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
    out.writeLong(ts);out.writeUTF(name);out.writeInt(channels.size());
    for(int i=0;i<channels.size();i++){
     out.writeUTF(channels.get(i).name);out.writeUTF(channels.get(i).tvg);out.writeInt(data.get(i).size());
     for(Show s:data.get(i)){out.writeLong(s.start);out.writeLong(s.end);out.writeUTF(s.title);}
    }
   }
   if(gen==generation&&tmp.renameTo(index)){
    new File(a.getCacheDir(),"guide.xml.gz").delete();
    new File(a.getCacheDir(),"epg-index-v1.bin").delete();
   }
  }catch(Exception ignored){}finally{tmp.delete();}
 }
 String status(){return (loading?"刷新中  ":error.isEmpty()?"":error+"  ")+(last==0?"暂无当天缓存":provider+" · "+coverage(rows)+"/"+rows.size()+" 台 · "+stamp.format(new Date(last)));}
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
     if(++events>4000000||gen!=generation)throw new IOException();
     if(background&&(events&2047)==0&&a.deferWork())waitForPlayback(gen);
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
     Scriptable scope=cx.initSafeStandardObjects();cx.evaluateString(scope,a.read(a.getAssets().open("epg.js")),"epg.js",1,null);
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
 List<Show> row(int i){
  return i>=0&&i<rows.size()?rows.get(i):Collections.emptyList();
 }
 String line(int i,boolean next){
  long now=System.currentTimeMillis();
  for(Show s:row(i))if(s.end>now&&(next?s.start>now:s.start<=now))return (next?clock.format(new Date(s.start))+"  ":"")+s.title;
  return "";
 }
 String detail(int i){
  String current=line(i,false),next=line(i,true);
  return (current.isEmpty()?loading?"正在获取节目表":"暂无节目单":current)+(next.isEmpty()?"":"\n下档  "+next);
 }
 void dialog(int i){if(i>=0&&i<a.channels.size())new Sheets(a).schedule(i);}
 List<List<Show>> lastRows;
 JSONArray lastPairs;
 long lastMinute;
 String summary;
 boolean wasLoading;
 String oldError;
 JSONArray pairs(){
  long minute=System.currentTimeMillis()/60000;
  if(lastRows==rows&&lastPairs!=null&&lastMinute==minute&&lastPairs.length()==a.channels.size()&&loading==wasLoading&&error.equals(oldError))return lastPairs;
  lastRows=rows;lastMinute=minute;wasLoading=loading;oldError=error;
  summary=status();
  JSONArray all=new JSONArray();
  for(int i=0;i<a.channels.size();i++)all.put(new JSONArray().put(line(i,false)).put(line(i,true)));
  return lastPairs=all;
 }
}

