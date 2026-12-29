package tv.lanbo;

import android.app.AlertDialog;
import android.os.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.text.SimpleDateFormat;
import org.json.*;

final class Epg {
 final Main a;
 final Handler ui=new Handler(Looper.getMainLooper());
 final ExecutorService worker=Main.transientWorker();

 final TimeZone zone=TimeZone.getTimeZone("Asia/Shanghai");
 final SimpleDateFormat clock=new SimpleDateFormat("HH:mm",Locale.US);
 final SimpleDateFormat stamp=new SimpleDateFormat("MM-dd HH:mm",Locale.US);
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
  a=main;clock.setTimeZone(zone);stamp.setTimeZone(zone);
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
  final long priorStamp=historyNote.equals("历史节目已更新")?historyAttempt:0;
  if(hist){historyBusy=true;historyAttempt=now;historyNote="正在获取历史节目…";}
  else{loading=true;attempt=now;error="";}
  lastPairs=null;
  worker.execute(()->{
   android.os.Process.setThreadPriority(10);
   long historyStamp=priorStamp;List<List<Show>> data=initial;long ts=saved;String from=origin,issue="";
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
      if(in.available()>=8){
       long stamp=in.readLong();historyStamp=stamp;
       if(stamp>=midnight()&&stamp<=now)ui.post(()->{
        if(gen==generation){historyAttempt=stamp;historyNote="历史节目已更新";}
       });
      }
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
      try{
       if(!force)waitForPlayback(gen);
       List<List<Show>> fresh=fetch(url,channels,id,gen,!force);
       if(gen!=generation)return;
       if(hist){
        boolean past=false;
        for(List<Show> l:fresh)if(!l.isEmpty()&&l.get(0).start<midnight()&&l.get(0).end>now-7*DAY){past=true;break;}
        if(!past)throw new IOException();
       }else if(coverage(fresh)==0)throw new IOException();
       if(!hist&&ok){
        for(int k=0;k<data.size();k++)if(hasNow(data.get(k),now))fresh.set(k,Collections.emptyList());
        if(coverage(fresh)==0)continue;
       }
       data=merge(data,fresh,hist);
       if(!hist){ts=now;String label=id==2?customName:labels[id];from=ok?from+" + "+label:label;}
       save(gen,data,channels,ts,from,hist?now:historyStamp);ok=true;
       if(hist||!fallback||coverage(data)==channels.size())break;
       final List<List<Show>> partial=data;final String partialName=from;
       ui.post(()->{if(gen==generation){rows=partial;last=now;provider=partialName;changed();}});
      }catch(Exception e){android.util.Log.w("LanboEPG","provider "+id+" "+e.getClass().getSimpleName());}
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
   SystemClock.sleep(a.guide.low?750:400);
  }
 }
 List<List<Show>> fetch(String url,List<Playlist.Channel> channels,int source,int gen,boolean background)throws Exception{
  return DataPipe.call(a,DataPipe.EPG,p->{
   p.send(url);p.out.writeInt(source);p.out.writeInt(gen);p.out.writeBoolean(background);
   p.out.writeInt(channels.size());
   for(Playlist.Channel c:channels){p.send(c.name);p.send(c.tvg);}
   p.out.flush();
   List<List<Show>> fresh=new ArrayList<>(channels.size());
   for(int i=0;i<channels.size();i++){
    int n=p.in.readInt();
    if(n<0||n>4800||gen!=generation)throw new IOException();
    List<Show> row=new ArrayList<>(n);
    for(int k=0;k<n;k++)row.add(new Show(p.in.readLong(),p.in.readLong(),p.get()));
    fresh.add(row);
   }
   return fresh;
  });
 }
 List<List<Show>> merge(List<List<Show>> old,List<List<Show>> fresh,boolean hist){
  List<List<Show>> result=new ArrayList<>();long now=System.currentTimeMillis(),today=midnight();
  for(int i=0;i<fresh.size();i++){
   TreeMap<Long,Show> map=new TreeMap<>();
   List<Show> f=fresh.get(i);
   // Replace a whole broadcast day, so a second provider's slightly
   // different start times never duplicate the same programme.
   Set<Long> days=new HashSet<>();
   for(Show s:f)if(!hist||s.start<today)days.add((s.start+8*HOUR)/DAY);
   if(i<old.size())for(Show s:old.get(i))
    if(s.end>now-7*DAY&&!days.contains((s.start+8*HOUR)/DAY))map.put(s.start,s);
   for(Show s:f)if(!hist||s.start<today)map.put(s.start,s);
   result.add(new ArrayList<>(map.values()));
  }
  return result;
 }
 void save(int gen,List<List<Show>> data,List<Playlist.Channel> channels,long ts,String name,long historyStamp){
  File tmp=new File(index.getParentFile(),"index-"+System.nanoTime()+".part");
  try{
   try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
    out.writeLong(ts);out.writeUTF(name);out.writeInt(channels.size());
    for(int i=0;i<channels.size();i++){
     out.writeUTF(channels.get(i).name);out.writeUTF(channels.get(i).tvg);out.writeInt(data.get(i).size());
     for(Show s:data.get(i)){out.writeLong(s.start);out.writeLong(s.end);out.writeUTF(s.title);}
    }
    out.writeLong(historyStamp);
   }
   if(gen==generation&&tmp.renameTo(index)){
    new File(a.getCacheDir(),"guide.xml.gz").delete();
    new File(a.getCacheDir(),"epg-index-v1.bin").delete();
   }
  }catch(Exception ignored){}finally{tmp.delete();}
 }
 String status(){return (loading?"刷新中  ":error.isEmpty()?"":error+"  ")+(last==0?"暂无当天缓存":provider+" · "+coverage(rows)+"/"+rows.size()+" 台 · "+stamp.format(new Date(last)));}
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
 // Expose explicit time ranges only for an empty past day. Never cache
 // these as programme titles or overwrite a real schedule.
 List<Show> schedule(int i,int day){
  long from=midnight()-day*DAY;
  List<Show> programmes=row(i);
  if(day<1||day>6||i<0||i>=a.channels.size())return programmes;
  for(Show s:programmes)if(s.start>=from&&s.start<from+DAY)return programmes;
  List<Show> slots=new ArrayList<>(24);
  Playlist.Channel channel=a.channels.get(i);
  for(int h=0;h<24;h++){
   long t=from+h*HOUR;
   if(channel.replay(t,t+HOUR)!=null)
    slots.add(new Show(t,t+HOUR,"按时段回看至 "+clock.format(new Date(t+HOUR))+"（暂无节目单）"));
  }
  return slots;
 }
 Show findReplay(int i,long start){
  for(Show s:row(i))if(s.start==start)return s;
  long diff=midnight()-start;
  if(diff<=0||diff>6*DAY)return null;
  for(Show s:schedule(i,(int)((diff+DAY-1)/DAY)))if(s.start==start)return s;
  return null;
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

