package tv.lanbo;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;


import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import static tv.lanbo.Playlist.*;

public class Main extends Activity {
 final int mint=0xff51eed4, muted=0xffa4bcd2, navy=0xff081525;
 FrameLayout root;
 SurfaceView surface;
 LinearLayout panel;
 Guide guide; Epg epg;
 PlaybackBar notice;
 MpvPlayer player;
 List<Channel> channels=new ArrayList<>();
 int pos;
 SharedPreferences prefs,position;
 Sources sources;
 String pendingSource,pendingBase,pendingData;
 List<Channel> previousChannels;
 int previousPos;
 String sourceUrl(){return pendingSource==null?prefs.getString("source",""):pendingSource;}
 final Runnable sourceTimeout=()->{if(pendingSource!=null)rollback(true);};
 void commitSource(){
  if(pendingSource==null)return;
  prefs.edit().putString("data",pendingData).putString("base",pendingBase).putString("source",pendingSource).apply();
  clearPending();savePosition.run();message="";
 }
 void clearPending(){
  lanHandler.removeCallbacks(sourceTimeout);previousChannels=null;pendingBase=pendingSource=pendingData=null;
 }
 void rollback(boolean restart){
  if(pendingSource==null)return;
  namesFor=null;names=null;channels=previousChannels;pos=previousPos;clearPending();guide.close();epg.reset();
  if(channels.isEmpty()){
   if(player!=null){player.release();player=null;}channelKey="";notice.dismiss();home();
  }else if(restart)play(pos);
  message="节目源未能起播，已取消切换";
  if(restart)toast(message);
 }
 final Runnable savePosition=()->{
  if(pendingSource!=null||channels.isEmpty())return;
  Sources.Entry source=sources.current();
  if(position.getInt("pos",-1)==pos&&(source==null||position.getInt(source.id,-1)==pos))return;
  SharedPreferences.Editor edit=position.edit().putInt("pos",pos);
  if(source!=null)edit.putInt(source.id,pos);
  edit.apply();
 };

 boolean busy;
 volatile boolean active;
 volatile long streamingUntil;
 boolean deferWork(){return !active||guide.visible||SystemClock.elapsedRealtime()<streamingUntil;}
 float ratio=16f/9;
 ExecutorService worker=Executors.newSingleThreadExecutor();
 int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
 void full(){getWindow().getDecorView().setSystemUiVisibility(5894);}
 public void onWindowFocusChanged(boolean b){super.onWindowFocusChanged(b);if(b)full();}
 TextView label(String s,int size,int color){
  TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.CENTER_VERTICAL);return v;
 }
 GradientDrawable bg(int c){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(9));return d;}
 TextView button(String title,Runnable action){
  TextView v=label(title,16,Color.WHITE);v.setGravity(Gravity.CENTER);v.setFocusable(true);
  v.setBackground(bg(0xff1c3853));v.setOnFocusChangeListener((w,f)->{
   v.setBackground(bg(f?mint:0xff1c3853));v.setTextColor(f?navy:Color.WHITE);
  });v.setOnClickListener(w->action.run());return v;
 }
 void add(LinearLayout l,View v,int h,int gap){
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(h));p.topMargin=dp(gap);l.addView(v,p);
 }
 protected void onCreate(Bundle b){
  super.onCreate(b);full();getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  epg=new Epg(this);guide=new Guide(this);prefs=getSharedPreferences("tv",0);position=getSharedPreferences("position",0);
  sources=new Sources(this);
  root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);setContentView(root);
  surface=new SurfaceView(this);root.addView(surface);
  root.addOnLayoutChangeListener((v,l,t,r,d,ol,ot,or,od)->{if(r-l!=or-ol||d-t!=od-ot)fit();});
  surface.setOnClickListener(v->{if(panel.getVisibility()!=0)menu();});surface.setFocusable(false);
  gestures=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
   public boolean onDown(MotionEvent e){return true;}
   public boolean onSingleTapUp(MotionEvent e){
    if(ignoreSwipe)return false;

    return surface.performClick();
   }
   public void onLongPress(MotionEvent e){
    if(touchPlayback&&!ignoreSwipe&&panel.getVisibility()!=View.VISIBLE){
     ignoreSwipe=true;surface.performLongClick();
    }
   }
  });
  notice=new PlaybackBar(this);
  root.addView(notice,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
  surface.setOnLongClickListener(v->{if(!guide.visible&&player!=null&&player.isPlaying())show("",true);return true;});
  surface.setFocusable(false);
  panel=new LinearLayout(this);panel.setOrientation(1);root.addView(panel);
  String cache=prefs.getString("data","");
  if(!cache.isEmpty()){
   pos=position.getInt("pos",prefs.getInt("pos",0));load(prefs.getString("base",""),cache,true);
  }else home();
 }
 final Remote.Session lanSession=new Remote.Session();
 int missingNetwork;
 volatile Remote remote;
 TextView lanAddress; ImageView qr;
 final Handler lanHandler=new Handler(Looper.getMainLooper());
 String lanStatus="正在连接局域网…";
 final Runnable ensureLan=new Runnable(){
  public void run(){
   if(!active)return;
   try{
    String ip=Remote.localIp();
    missingNetwork=ip==null?missingNetwork+1:0;
    if(remote!=null&&(!remote.healthy()||missingNetwork>=3||ip!=null&&!remote.host.equals(ip+":8978")))stopRemote();
    if(ip!=null&&remote==null)remote=new Remote(Main.this,ip);
    lanStatus=remote==null?"等待 Wi-Fi 或有线网络，连接后自动开启":"http://"+remote.host+"\n同一局域网可免配对控制和查看订阅网址  ·  进入后台自动关闭";
   }catch(Exception ex){if(remote==null)lanStatus="局域网管理暂不可用，正在重试（端口 8978）";}
   if(lanAddress!=null&&!lanStatus.contentEquals(lanAddress.getText())){lanAddress.setText(lanStatus);Sheets.code(Main.this);}
   lanHandler.postDelayed(this,5000);
  }
 };
 String message="";
 int mode(){return prefs.getInt("mpvMode",2);}
 String audioInfo(){
  return player==null?"mpv":player.info;
 }
 void stopRemote(){if(remote!=null){remote.close();remote=null;}}
 void setMode(int m){
  if(m<0||m>2)return;
  prefs.edit().putInt("mpvMode",m).apply();if(!channels.isEmpty())play(pos);
 }
 void settings(){new Sheets(this).settings();}
 Dialog settingsDialog;
 final String[] aspects={"原始","铺满屏幕","16:9","4:3","1:1","21:9"};
 String channelKey="";
 String keyFor(int i){
  Channel c=channels.get(i);
  String id=sourceUrl()+"\n"+c.group+"\n"+c.name;
  for(Channel other:channels)if(other!=c&&other.name.equals(c.name)&&other.group.equals(c.group)){id+="\n"+c.url;break;}
  return "ratio."+UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8));
 }
 int localAspect(){return channelKey.isEmpty()?-1:prefs.getInt(channelKey,-1);}
 int currentAspect(){int local=localAspect();return local<0?aspect():local;}
 void localMenu(){if(!channels.isEmpty()&&!busy){notice.dismiss();new Sheets(this).settings(true);}}
 void setLocal(int i){
  if(channelKey.isEmpty()||i< -1||i>=aspects.length)throw new IllegalArgumentException();
  if(i<0)prefs.edit().remove(channelKey).apply();else prefs.edit().putInt(channelKey,i).apply();
  guide.close();fit();notice.invalidate();
 }
 int aspect(){return prefs.getInt("aspect",0);}
 void setAspect(int i){
  if(i<0||i>=aspects.length)throw new IllegalArgumentException();
  prefs.edit().putInt("aspect",i).apply();fit();notice.invalidate();
  if(!channels.isEmpty())guide.close();
 }
 void refresh(){
  String u=sourceUrl();if(sources.current()!=null){if(!busy&&pendingSource==null)sources.use(sources.current());return;}if(u.isEmpty()||u.startsWith("content:"))file();else load(u,null,false);
 }
 List<Channel> namesFor;
 org.json.JSONArray names,previousPairs,previousNames;
 long listVersion;
 org.json.JSONObject action(org.json.JSONObject req)throws Exception{
  String op=req.getString("op"),v=req.optString("value","");
  int n=channels.size();String u=prefs.getString("source","");
  if(op.startsWith("source")){
   if(!busy&&pendingSource==null)message="";
   try{
    if(op.equals("sourceSave")){
     Sources.Entry e=sources.save(req.optString("id"),req.optString("name"),req.optString("url"),req.optBoolean("direct"));
     if(req.optBoolean("use"))sources.use(e);
    }else if(op.equals("sourceUse"))sources.use(sources.byId(v));
    else if(op.equals("sourceDelete"))sources.remove(sources.byId(v));
   }catch(IllegalArgumentException ex){return new org.json.JSONObject().put("error",ex.getMessage());}
  }
  if(op.startsWith("guide"))try{
   GuideSources gs=epg.sources;
   if(op.equals("guideSave"))gs.select(gs.current(),req.getBoolean("auto"),req.getBoolean("backup"));
   if(op.equals("guideSourceSave"))gs.save(req.optString("id"),req.optString("name"),req.optString("url"),req.optBoolean("use"));
   if(op.equals("guideSourceUse"))gs.select(gs.get(v),epg.auto(),epg.backup());
   if(op.equals("guideSourceDelete"))gs.remove(gs.get(v));
  }catch(IllegalArgumentException ex){return new org.json.JSONObject().put("error",ex.getMessage());}
  if(op.equals("guideClear"))epg.clear();
  if(op.equals("guideHistory"))epg.history();
  if(op.equals("replayRule"))try{
   if(channelKey.isEmpty()||!channelKey.equals(req.optString("channelKey")))throw new IllegalArgumentException("频道已切换，请重新打开回看设置");
   saveReplay(pos,req.optString("rule"),req.optInt("days",7));
  }catch(IllegalArgumentException ex){return new org.json.JSONObject().put("error",ex.getMessage());}
  if(op.equals("replay")){
   if(!req.optString("channelKey").equals(channelKey))throw new IOException();
   boolean ok=false;for(Epg.Show show:epg.row(pos))if(show.start==Long.parseLong(v)){ok=replay(pos,show);break;}
   if(!ok)throw new IOException();
  }
  if(op.equals("epg"))epg.refresh(true);
  if(op.equals("localAspect")){
   if(!req.optString("channelKey").equals(channelKey))return new org.json.JSONObject().put("error","频道已切换，请重新选择");
   setLocal(Integer.parseInt(v));
  }
  if(op.equals("aspect"))setAspect(Integer.parseInt(v));
  if(op.equals("mode"))setMode(Integer.parseInt(v));
  if(op.equals("load")||op.equals("direct")||op.equals("refresh")){
   if(op.equals("refresh"))v=u;if(!valid(v)||busy)throw new IOException();
   if(op.equals("refresh")&&sources.current()!=null)sources.use(sources.current());else load(v,op.equals("direct")?v:null,false);
  }
  if(n>0){
   if(op.equals("prev"))play((pos+n-1)%n);
   if(op.equals("next"))play((pos+1)%n);
   if(op.equals("retry"))play(pos);
   if(op.equals("play")){int i=Integer.parseInt(v);if(i<0||i>=n)throw new IOException();play(i);}
  }
  if(!op.equals("status")&&settingsDialog!=null)settingsDialog.dismiss();
  if(namesFor!=channels){
   namesFor=channels;names=new org.json.JSONArray();
   for(Channel c:channels)names.put(c.name);
  }
  Sources.Entry current=sources.current();
  String stage=player==null?"等待播放":player.paused?"已暂停":player.guard.waiting?"正在重连":player.buffering?"缓冲中":player.ready?"正在播放":"播放已停止";
  org.json.JSONObject config=new org.json.JSONObject().put("replayInfo",channels.isEmpty()?"":channels.get(pos).replayInfo()).put("primary",epg.primary()).put("auto",epg.auto()).put("backup",epg.backup())
   .put("kb",epg.index.length()/1024).put("sources",epg.sources.list(false)).put("activeId",epg.sources.current().id).put("history",epg.historyNote).put("busy",epg.loading||epg.historyBusy);
  org.json.JSONArray pairs=epg.pairs();
  if(previousPairs!=pairs||previousNames!=names){
   listVersion++;previousPairs=pairs;previousNames=names;
  }
  boolean delta=op.equals("status")&&remote!=null&&remote.instance.equals(req.optString("instance"))&&req.optLong("listVersion",-1)==listVersion;
  org.json.JSONObject result=new org.json.JSONObject().put("listVersion",listVersion);
  if(!delta)result.put("epg",pairs).put("channels",names);
  return result.put("guide",config).put("replayAt",replaying==null?0:replaying.start).put("stage",replaying==null?stage:"回看 · "+replaying.title).put("sources",sources.list(false)).put("activeId",current==null?"":current.id).put("loading",busy||pendingSource!=null).put("epgStatus",epg.summary).put("pos",pos).put("audio",audioInfo()).put("mode",mode()).put("aspect",aspect()).put("localAspect",localAspect()).put("channelKey",channelKey).put("message",busy?"正在载入…":message).put("source",sources.label());
 }

 void home(){
  panel.bringToFront();panel.removeAllViews();panel.setVisibility(0);panel.setGravity(Gravity.CENTER);
  panel.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));
  panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff133959,navy,0xff08282f}));
  LinearLayout box=new LinearLayout(this);box.setOrientation(1);
  panel.addView(box,new LinearLayout.LayoutParams(dp(426),-2));
  TextView brand=label("蓝波直播    /    LANBO   TV",15,mint);brand.setLetterSpacing(.09f);add(box,brand,29,0);
  TextView title=label("添加节目源",32,Color.WHITE);title.setTypeface(Typeface.DEFAULT_BOLD);add(box,title,53,6);
  add(box,label("支持 M3U、TXT 频道列表及单路直播地址",15,muted),30,1);
  TextView input=button("输入网址",this::input);add(box,input,49,19);
  add(box,button("从本地或 U 盘导入",this::file),49,10);
  add(box,button("设置与局域网管理",this::settings),42,8);input.setFocusableInTouchMode(true);input.requestFocus();
 }
 GestureDetector gestures;
 boolean touchPlayback,ignoreSwipe;
 float startX,startY;
 int startChannel;
 @Override public boolean dispatchTouchEvent(MotionEvent e){
  int action=e.getActionMasked();
  if(action==MotionEvent.ACTION_DOWN){
   touchPlayback=active&&panel!=null&&panel.getVisibility()==View.GONE&&!channels.isEmpty();
   ignoreSwipe=false;startX=e.getX();startY=e.getY();startChannel=pos;

  }
  if(!touchPlayback){
   if(guide.visible&&action==MotionEvent.ACTION_MOVE&&e.getPointerCount()==1&&!ignoreSwipe){
    float dx=e.getX()-startX,dy=e.getY()-startY;
    if(Math.abs(dx)>dp(54)&&Math.abs(dx)>Math.abs(dy)*1.4f){
     MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
     super.dispatchTouchEvent(cancel);cancel.recycle();ignoreSwipe=true;
     guide.turn(dx<0?1:-1);return true;
    }
   }
   if(ignoreSwipe&&guide.visible)return true;
   return super.dispatchTouchEvent(e);
  }
  if(e.getPointerCount()>1||panel.getVisibility()!=View.GONE||pos!=startChannel)ignoreSwipe=true;
  gestures.onTouchEvent(e);
  if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
   touchPlayback=false;
   float dy=e.getY()-startY,dx=e.getX()-startX;
   float threshold=Math.max(dp(42),root.getHeight()*.10f);
   if(action==MotionEvent.ACTION_UP&&!ignoreSwipe&&panel.getVisibility()==View.GONE
     &&channels.size()>1&&Math.abs(dy)>=threshold&&Math.abs(dy)>Math.abs(dx)*1.35f){
    play((pos+channels.size()+(dy<0?1:-1))%channels.size());
   }
  }
  return true;
 }
 void menu(){if(!channels.isEmpty())guide.open(pos);}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 void input(){new Sheets(this).input();}
 void file(){
  try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),7);}
  catch(Exception ex){toast("系统缺少文件选择器，请使用网址");}
 }
 protected void onActivityResult(int req,int res,Intent data){
  super.onActivityResult(req,res,data);
  if(req==7&&res==RESULT_OK&&data!=null&&data.getData()!=null)load(data.getData().toString(),null,false);
 }
 String read(InputStream stream)throws Exception{
  try(InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[8192];int n;
   while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>4194304)throw new IOException();}
   String s=out.toString("UTF-8");return s.contains("\ufffd")?out.toString("GB18030"):s;
  }
 }
 void load(String src,String supplied,boolean restore){
  if(busy||pendingSource!=null)return;busy=true;message="";if(!restore){notice.bringToFront();show("正在打开节目源…",false);}
  worker.execute(()->{
   try{
    String raw=supplied,base=src;
    if(raw==null){
     if(src.startsWith("content:"))raw=read(getContentResolver().openInputStream(Uri.parse(src)));
     else if(src.matches("(?i)rtsp:.*")||Uri.parse(src).getPath().matches("(?i).*\\.(mpd|ts|mp4|flv)$"))raw=src;
     else{
      HttpURLConnection c=(HttpURLConnection)new URL(src).openConnection();
      c.setConnectTimeout(10000);c.setReadTimeout(12000);
      try{
       String type=c.getContentType();base=c.getURL().toString();
       raw=type!=null&&(type.startsWith("video/")||type.contains("dash+xml"))?src:read(c.getInputStream());
       if(raw.contains("#EXT-X-"))raw="#EXT-X-STREAM";
      }finally{c.disconnect();}
     }
    }
    List<Channel> next=parse(raw,base);
    SharedPreferences rules=getSharedPreferences("replayRules",0);
    if(!rules.getAll().isEmpty())for(Channel c:next){
     String key=c.ruleKey(restore?prefs.getString("source",src):src);c.custom=rules.getString(key,"");c.customDays=rules.getInt(key+".days",7);
    }
    String content=raw,origin=base;
    runOnUiThread(()->{
     if(isDestroyed())return;busy=false;if(!active&&!restore){message="切换已取消，请在前台重试";return;}
     if(!restore){
      savePosition.run();previousChannels=channels;previousPos=pos;
      Sources.Entry target=sources.find(src);
      pos=target==null?0:Math.max(0,position.getInt(target.id,0));
      if(!channels.isEmpty()&&src.equals(sourceUrl()))for(int i=0;i<next.size();i++)if(next.get(i).url.equals(channels.get(previousPos).url)){pos=i;break;}
      pendingSource=src;pendingBase=origin;pendingData=content;
      lanHandler.postDelayed(sourceTimeout,18000);
     }
     namesFor=null;names=null;channels=next;epg.reset();play(Math.min(pos,next.size()-1));
    });
   }catch(Exception ex){runOnUiThread(()->{busy=false;message="无法读取节目源，请检查网络、地址或列表格式";hide.run();if(channels.isEmpty())home();toast("无法读取节目源，请检查网络、地址或列表格式");});}
  });
 }

 void fit(){
  int w=root.getWidth(),h=root.getHeight();if(w*h==0)return;
  int i=currentAspect();float r=new float[]{ratio,0,16f/9,4f/3,1f,21f/9}[i];
  if(r>0){if(w>h*r)w=Math.round(h*r);else h=Math.round(w/r);}
  ViewGroup.LayoutParams old=surface.getLayoutParams();
  if(old!=null&&old.width==w&&old.height==h)return;
  surface.setLayoutParams(new FrameLayout.LayoutParams(w,h,Gravity.CENTER));
 }
 Runnable hide=()->notice.dismiss();
 void show(String text,boolean fade){notice.display(text,fade);}
 long switched;
 void saveReplay(int index,String rule,int days){
  if(busy||pendingSource!=null||index<0||index>=channels.size())throw new IllegalArgumentException("请等频道加载完成");
  Channel c=channels.get(index);rule=rule.trim();
  long t=System.currentTimeMillis();
  if(days<1||days>7||rule.length()>4096||!rule.isEmpty()&&c.expand(rule,t-3600000,t,t)==null)
   throw new IllegalArgumentException("请检查回看网址、开始时间占位符和天数（1 至 7）");
  String key=c.ruleKey(sourceUrl());
  SharedPreferences.Editor edit=getSharedPreferences("replayRules",0).edit();
  if(rule.isEmpty())edit.remove(key).remove(key+".days");else edit.putString(key,rule).putInt(key+".days",days);
  edit.apply();c.custom=rule;c.customDays=days;
 }
 Epg.Show replaying;
 boolean replay(int i,Epg.Show show){
  if(pendingSource!=null||busy)return false;
  String url=channels.get(i).replay(show.start,show.end);if(url==null)return false;
  tune(i,url,show);return true;
 }
 void play(int i){tune(i,channels.get(i).url,null);}
 void tune(int i,String url,Epg.Show show){
  replaying=show;
  switched=SystemClock.elapsedRealtime();streamingUntil=switched+3000;guide.close();pos=i;lanHandler.removeCallbacks(savePosition);lanHandler.postDelayed(savePosition,2500);panel.setVisibility(8);if(!active)return;
  Channel c=channels.get(i);channelKey=keyFor(i);fit();
  message="";
  if(player==null)player=new MpvPlayer(this);
  player.load(url);
 }
 protected void onStart(){super.onStart();active=true;lanHandler.removeCallbacks(ensureLan);ensureLan.run();epg.resume();if(!channels.isEmpty())play(pos);}
 protected void onStop(){if(pendingSource!=null)rollback(false);lanHandler.removeCallbacks(savePosition);savePosition.run();notice.dismiss();lanHandler.removeCallbacks(ensureLan);lanAddress=null;epg.stop();guide.close();stopRemote();if(settingsDialog!=null)settingsDialog.dismiss();active=false;if(player!=null){player.release();player=null;}super.onStop();}
 public void onTrimMemory(int level){
  super.onTrimMemory(level);
  if(guide!=null&&level>=10)guide.trim();
  if(player!=null&&level>=10)player.guard.trim();
 }
 protected void onDestroy(){guide.destroy();epg.destroy();worker.shutdownNow();super.onDestroy();}
 public void onBackPressed(){
  if(guide.visible)guide.close();else if(replaying!=null)play(pos);else finish();
 }
 public boolean onKeyDown(int k,KeyEvent e){
  if(guide.visible&&guide.key(k,e))return true;
  if(!channels.isEmpty()&&panel.getVisibility()!=0){
   switch(k){
    case 19:case 20:case 166:case 167:
     if(e.getRepeatCount()==0)play((pos+channels.size()+((k==19||k==167)?-1:1))%channels.size());return true;
    case 21:if(e.getRepeatCount()==0)play(pos);return true;
    case 130:if(player!=null&&player.isPlaying())show("",true);return true;
    case KeyEvent.KEYCODE_TV_ZOOM_MODE:case 22:if(e.getRepeatCount()==0)localMenu();return true;
    case 165:epg.dialog(pos);return true;
    case 82:settings();return true;
    case 23:case 66:case 160:if(e.getRepeatCount()==0)menu();return true;
    case 85:if(player!=null){if(player.getPlayWhenReady()){player.pause();show("已暂停",false);}else{player.play();hide.run();}}return true;
   }
  }
  return super.onKeyDown(k,e);
 }
}






