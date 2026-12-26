package tv.lanbo;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.util.LruCache;
import java.util.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;

final class Guide {
 final Main a;
 final Handler handler=new Handler(Looper.getMainLooper());
 final ArrayList<Shot> active=new ArrayList<>();
 final ArrayDeque<Tile> queue=new ArrayDeque<>();
 final LruCache<String,Frame> cache;
 static final long TTL=300_000L;
 final int thumbW,thumbH;
 static native int grab(String url,String ca,Bitmap dst,ByteBuffer flag,int slots,boolean low,int timeout,boolean fast);
 static {System.loadLibrary("grid");}
 long opened,protectUntil;
 final Handler expiry=new Handler(Looper.getMainLooper());
 final Runnable expire=this::expireFrames;
 final Runnable watch=new Runnable(){
  public void run(){
   if(!visible||active.isEmpty())return;
   monitor(false);handler.postDelayed(this,300);
  }
 };
 void scheduleExpiry(){
  expiry.removeCallbacks(expire);
  long earliest=Long.MAX_VALUE;
  for(Frame f:cache.snapshot().values())earliest=Math.min(earliest,f.time+TTL);
  if(visible)for(Tile t:tiles)if(t!=null&&t.displayed)earliest=Math.min(earliest,t.stamp+TTL);
  if(earliest!=Long.MAX_VALUE)expiry.postDelayed(expire,Math.max(1,earliest-SystemClock.elapsedRealtime()));
 }
 void expireFrames(){
  long now=SystemClock.elapsedRealtime();
  for(Map.Entry<String,Frame> item:cache.snapshot().entrySet())
   if(now-item.getValue().time>=TTL)cache.remove(item.getKey());
  if(visible)for(Tile t:tiles)if(t!=null&&t.displayed&&now-t.stamp>=TTL){
   if(ready==count){burstAt=0;opened=now;monitor(true);}
   t.image.setImageDrawable(null);t.displayed=false;ready--;t.fallback=false;
   t.state.setText("抓取中…");t.state.setVisibility(View.VISIBLE);
   if(!captureCurrent(t))queue.addLast(t);
  }
  scheduleExpiry();pump();
 }
 void destroy(){cancel();expiry.removeCallbacksAndMessages(null);pool.shutdownNow();}

 int previousDrops,startDrops;
 void monitor(boolean reset){
  if(a.player==null)return;
  int drops=a.player.drops();
  if(reset)startDrops=drops;
  if(!reset&&drops-previousDrops>=3&&ready<count)protect("drops="+(drops-previousDrops));
  previousDrops=drops;
 }
 final Runnable resumePump=this::pump;
 void protect(String cause){
  long now=SystemClock.elapsedRealtime();
  if(!visible||now<protectUntil||active.isEmpty()&&queue.isEmpty())return;
  slowUntil=now+2300;
  protectUntil=now+1000;
  android.util.Log.i("LanboGrid","yield "+cause);
  handler.post(()->{
   if(!visible)return;
   for(Shot s:new ArrayList<>(active)){
    s.stop();
    if(!s.t.displayed&&!queue.contains(s.t))queue.addLast(s.t);
   }
   handler.removeCallbacks(resumePump);handler.postDelayed(resumePump,1030);
  });
 }
 boolean needsPlayback(){
  if(a.player==null||!a.player.getPlayWhenReady())return false;
  StreamGuard g=a.player.guard;
  if(!g.yielding())return false;
  // A transient startup pause can outlive the first decoded frame. Only
  // shorten that grace period with ample playable data, never on a stall.
  long now=SystemClock.elapsedRealtime();
  return low||!a.player.isPlaying()||g.waiting||g.policy.stalls>0||g.reconnects>0
    ||now<g.policy.trimUntil||g.frameMs<=0||now-g.tuneAt-g.frameMs<900
    ||now-g.lastMove>1800||g.value("demuxer-cache-duration")<2.0;
 }
 int ready;
 void trim(){cache.trimToSize(visible?9:0);}
 void captured(){
  ready++;monitor(false);
  if(ready==1||ready==5||ready==count)android.util.Log.i("LanboGrid","page="+(page+1)+" tiles="+ready+" ms="+(SystemClock.elapsedRealtime()-opened)+" dropped="+(previousDrops-startDrops));
 }
 void remember(Tile t,Bitmap image){
  Bitmap small=null;
  if(image.getConfig()!=Bitmap.Config.RGB_565)try{small=image.copy(Bitmap.Config.RGB_565,false);}catch(OutOfMemoryError oom){trim();}
  if(small!=null){image.recycle();image=small;}
  Frame frame=new Frame(image);
  boolean share=!t.url.isEmpty()&&(t.index!=a.pos||t.url.equals(a.channels.get(t.index).url));
  if(share)cache.put(t.url,frame);
  t.display(frame);
  if(share){
   for(Tile other:tiles)if(other!=null&&other!=t&&other.url.equals(t.url)&&queue.remove(other))other.display(frame);
  }
  scheduleExpiry();
 }
 boolean captureCurrent(Tile t){
  if(Build.VERSION.SDK_INT<24||a.replaying!=null||t.index!=a.pos||a.player==null||!a.player.isPlaying()||!a.surface.getHolder().getSurface().isValid())return false;
  Bitmap b;
  try{b=Bitmap.createBitmap(thumbW,thumbH,Bitmap.Config.ARGB_8888);}catch(OutOfMemoryError oom){trim();return false;}
  try{
   PixelCopy.request(a.surface,b,code->{
    if(!visible||tiles[t.slot]!=t){b.recycle();return;}
    if(code==PixelCopy.SUCCESS&&!damaged(b)){queue.remove(t);remember(t,b);}
    else {b.recycle();if(!t.displayed){queue.addLast(t);handler.post(this::pump);}}
   },new Handler(Looper.getMainLooper()));
   return true;
  }catch(RuntimeException ex){b.recycle();return false;}
 }
 final Tile[] tiles=new Tile[9];
 int page,count,cursor; TextView pageLabel;
 volatile boolean visible;
 long slowUntil,burstAt;
 final boolean low,small,tiny;
 final ThreadPoolExecutor pool;
 final int connections;

 final boolean television;
 Guide(Main activity){
  a=activity;
  television=(a.getResources().getConfiguration().uiMode&15)==4||a.getPackageManager().hasSystemFeature("android.software.leanback")||Build.MODEL.startsWith("AFT");
  android.app.ActivityManager am=(android.app.ActivityManager)a.getSystemService("activity");
  android.app.ActivityManager.MemoryInfo ram=new android.app.ActivityManager.MemoryInfo();
  am.getMemoryInfo(ram);
  tiny=am.isLowRamDevice()||am.getMemoryClass()<=64||ram.totalMem<=1100L*1024*1024;
  small=tiny||!android.os.Process.is64Bit()||am.isLowRamDevice()||am.getMemoryClass()<=128;
  low=small||television||Runtime.getRuntime().availableProcessors()<=4;
  thumbW=tiny?224:small?256:low?320:384;thumbH=thumbW*9/16;
  cache=new LruCache<>(low?9:18);
  connections=tiny?2:small?3:low?4:9;
  pool=new ThreadPoolExecutor(connections,connections,8,TimeUnit.SECONDS,new ArrayBlockingQueue<>(9),r->new Thread(()->{
   android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);r.run();
  },"GridShot"));
  pool.allowCoreThreadTimeOut(true);
 }
 static class Frame {
  final Bitmap image;
  final long time=SystemClock.elapsedRealtime();
  Frame(Bitmap b){image=b;}
 }
 int dp(int n){return a.dp(n);}
 int pages(){return (a.channels.size()+8)/9;}
 void cancel(){
  queue.clear();
  handler.removeCallbacksAndMessages(null);
  for(Shot shot:new ArrayList<>(active))shot.stop();
 }
 void close(){
  if(!visible)return;
  visible=false;cancel();if(low)cache.trimToSize(9);pageLabel=null;a.panel.setVisibility(View.GONE);a.panel.removeAllViews();Arrays.fill(tiles,null);
 }
 TextView control(String title,Runnable run){
  TextView v=Sheets.button(a,title,false,run);v.setTextSize(13);int pad=dp(a.root.getWidth()<dp(650)?7:10);v.setPadding(pad,0,pad,0);
  return v;
 }
 void open(int index){
  cancel();burstAt=0;monitor(true);opened=SystemClock.elapsedRealtime();ready=0;visible=true;page=index/9;cursor=index%9;count=Math.min(9,a.channels.size()-page*9);
  LinearLayout p=a.panel;p.removeAllViews();p.bringToFront();p.setVisibility(0);
  p.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));p.setGravity(Gravity.CENTER_HORIZONTAL);
  p.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff123449,0xff071424,0xff0a1f31}));
  int gap=dp(4),bar=dp(38),w=a.root.getWidth(),h=a.root.getHeight();
  // Keep previews near 16:9 even on extra-wide phones.
  int innerHeight=Math.max(3,h-bar-3*gap);
  int grid=Math.min(w-2*gap,Math.round(innerHeight*1.90f)+2*gap);
  int gridHeight=Math.min(innerHeight,Math.round((grid-2*gap)*9f/16))+2*gap;
  int extra=Math.max(0,h-bar-gap-gridHeight);
  p.setPadding(0,extra/2,0,gap+extra-extra/2);
  LinearLayout top=new LinearLayout(a);top.setGravity(Gravity.CENTER_VERTICAL);
  boolean compact=grid<dp(660);
  top.setPadding(0,0,0,0);
  TextView title=a.label(compact?"频道速览":"频道速览   ·   "+a.channels.size()+" 台",compact?14:17,a.mint);
  title.setSingleLine();title.setTypeface(Typeface.DEFAULT_BOLD);
  top.addView(title,new LinearLayout.LayoutParams(0,-1,1));
  top.addView(control(compact?"‹":"‹  上一页",()->turn(-1)),-2,dp(31));
  pageLabel=a.label("",13,a.muted);pageLabel.setSingleLine();pageLabel.setGravity(Gravity.CENTER);
  top.addView(pageLabel,dp(62),-1);
  top.addView(control(compact?"›":"下一页  ›",()->turn(1)),-2,dp(31));
  top.addView(new View(a),dp(12),1);
  top.addView(control(compact?"回看":"七天回看",()->a.epg.dialog(page*9+cursor)),-2,dp(31));
  top.addView(new View(a),dp(6),1);
  top.addView(control("刷新截图",()->{for(int i=0;i<count;i++)cache.remove(tiles[i].url);open(page*9+cursor);}),-2,dp(31));
  top.addView(new View(a),dp(8),1);
  top.addView(control("设置",a::settings),-2,dp(31));
  top.addView(new View(a),dp(8),1);
  top.addView(control("返回",this::close),-2,dp(31));
  p.addView(top,new LinearLayout.LayoutParams(grid,bar));
  LinearLayout body=new LinearLayout(a);body.setOrientation(1);
  p.addView(body,new LinearLayout.LayoutParams(grid,0,1));
  Arrays.fill(tiles,null);
  for(int r=0;r<3;r++){
   LinearLayout row=new LinearLayout(a);body.addView(row,new LinearLayout.LayoutParams(-1,0,1));
   for(int col=0;col<3;col++){
    int i=r*3+col;
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
    lp.setMargins(col==0?0:gap,r==0?0:gap,0,0);
    if(i>=count){row.addView(new View(a),lp);continue;}
    Tile t=new Tile(i);tiles[i]=t;row.addView(t,lp);
    Frame f=cache.get(t.url);
    long age=f==null?Long.MAX_VALUE:SystemClock.elapsedRealtime()-f.time;
    if(age<TTL)t.display(f);else if(f!=null)cache.remove(t.url);
    if(captureCurrent(t)||t.displayed)continue;
    // Start any full-resolution UHD preview in the first wave.
    Playlist.Channel c=a.channels.get(t.index);
    if(i==cursor||t.url.equals(c.url)&&c.name.toUpperCase(Locale.ROOT).endsWith("4K"))queue.addFirst(t);
    else queue.add(t);
   }
  }
  scheduleExpiry();
  tiles[cursor].requestFocus();tiles[cursor].highlight(true);updatePrograms();
  handler.post(resumePump);

 }
 void updatePrograms(){
  if(!visible||pageLabel==null)return;
  for(Tile t:tiles)if(t!=null){
   String now=a.epg.line(t.index,false);t.program.setText(now.isEmpty()?a.epg.loading?"正在获取节目表":"暂无节目单":now);
  }
  pageLabel.setText((page+1)+" / "+pages());
 }
 void turn(int delta){
  if(pages()<2)return;
  int next=(page+delta+pages())%pages();
  open(Math.min(a.channels.size()-1,next*9+cursor));
 }
 boolean key(int k,KeyEvent e){
  if(k==165){a.epg.dialog(page*9+cursor);return true;}
  if(k==82){if(e.getRepeatCount()==0)a.settings();return true;}
  if(k==92||k==93||k==166||k==167){
   if(e.getRepeatCount()==0)turn(k==92||k==166?-1:1);return true;
  }
  return false;
 }
 // Only resolve a substitute for a visible UHD tile. Playback always uses the original index.
 String previewUrl(Playlist.Channel c){
  String name=c.name.toUpperCase(Locale.ROOT).replace(" ","");
  if(!name.endsWith("4K")&&!name.endsWith("8K"))return c.url;
  int hd=Playlist.hdIndex(a.channels,c);
  if(hd>=0)return a.channels.get(hd).url;
  return low?"":c.url;
 }
 class Tile extends FrameLayout{
  boolean fallback,displayed,ring;
  final Paint outline=new Paint(Paint.ANTI_ALIAS_FLAG);
  long stamp;
  final int slot,index;
  final String url;
  final ImageView image;
  final TextView state,program;
  Tile(int i){
   super(a);slot=i;index=page*9+i;Playlist.Channel c=a.channels.get(index);url=previewUrl(c);
   setFocusable(true);setFocusableInTouchMode(true);setClickable(true);setClipToOutline(true);
   setBackground(a.bg(0xff183149));setPadding(0,0,0,0);
   setOutlineProvider(new ViewOutlineProvider(){
    public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(9));}
   });
   if(Build.VERSION.SDK_INT>=26)setDefaultFocusHighlightEnabled(false);
   outline.setStyle(Paint.Style.STROKE);outline.setColor(a.mint);outline.setStrokeWidth(dp(2));
   image=new ImageView(a);image.setScaleType(ImageView.ScaleType.CENTER_CROP);addView(image,new FrameLayout.LayoutParams(-1,-1));
   state=a.label("抓取中…",12,a.muted);state.setGravity(Gravity.CENTER);addView(state);
   TextView name=a.label("  "+(index+1)+"    "+c.name,14,Color.WHITE);name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.END);
   name.setTypeface(Typeface.DEFAULT_BOLD);name.setGravity(Gravity.BOTTOM);name.setPadding(dp(6),0,dp(7),dp(21));
   name.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,0xff020c16}));
   addView(name,new FrameLayout.LayoutParams(-1,dp(50),Gravity.BOTTOM));
   program=a.label("",11,0xffdbf3ff);program.setSingleLine();program.setEllipsize(android.text.TextUtils.TruncateAt.END);
   program.setPadding(dp(11),0,dp(8),dp(6));
   addView(program,new FrameLayout.LayoutParams(-1,dp(23),Gravity.BOTTOM));
   setOnLongClickListener(v->{a.epg.dialog(index);return true;});
   if(index!=a.pos&&!url.isEmpty()&&!url.equals(c.url)){
    TextView hint=a.label("  同台高清预览  ",10,Color.WHITE);hint.setBackground(a.bg(0xb008192d));
    FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(-2,dp(18),Gravity.TOP|Gravity.END);
    badge.setMargins(0,dp(5),dp(5),0);addView(hint,badge);
   }
   if(index==a.pos){
    TextView on=a.label("  正在播放  ",10,a.navy);on.setBackground(a.bg(a.mint));
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,dp(18),Gravity.TOP|Gravity.END);lp.setMargins(0,dp(5),dp(5),0);addView(on,lp);
   }
   setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN)v.requestFocus();return false;});
   setOnClickListener(v->a.play(index));
   setOnFocusChangeListener((v,f)->{if(f){cursor=slot;if(queue.remove(this))queue.addFirst(this);updatePrograms();}highlight(f);});
   setOnKeyListener((v,k,e)->{
    if(e.getAction()!=0)return false;
    if(k==21||k==22){
     int d=k==21?-1:1;
     if((d<0&&slot%3==0)||(d>0&&(slot%3==2||slot==count-1))){
      int next=(page+d+pages())%pages();
      if(pages()>1)open(Math.min(a.channels.size()-1,next*9+slot/3*3+(d<0?2:0)));
     }else tiles[slot+d].requestFocus();
     return true;
    }
    if(k==19&&slot>=3){tiles[slot-3].requestFocus();return true;}
    if(k==20&&slot+3<count){tiles[slot+3].requestFocus();return true;}
    return false;
   });
   highlight(false);
  }
  void highlight(boolean selected){ring=selected;invalidate();}
  @Override protected void dispatchDraw(Canvas canvas){
   super.dispatchDraw(canvas);
   if(ring){
    float m=outline.getStrokeWidth()/2,r=dp(9)-m;
    canvas.drawRoundRect(m,m,getWidth()-m,getHeight()-m,r,r,outline);
   }
  }
  void display(Frame frame){
   stamp=frame.time;Bitmap b=frame.image;
   image.setImageBitmap(b);state.setVisibility(GONE);
   if(!displayed){displayed=true;captured();}
  }
 }
 void pump(){
  handler.removeCallbacks(resumePump);
  if(!visible||queue.isEmpty())return;
  if(SystemClock.elapsedRealtime()<protectUntil||needsPlayback()){
   handler.postDelayed(resumePump,260);return;
  }
  // Cache level can persist long after the interruption. Use current
  // playback health to ramp back up, without increasing decoder concurrency.
  int allowed=connections;
  long now=SystemClock.elapsedRealtime();
  if(now<slowUntil){
   allowed=1;handler.postDelayed(resumePump,slowUntil-now);
  }else if(a.player!=null&&a.player.getPlayWhenReady()){
   StreamGuard guard=a.player.guard;
   double reserve=guard.buffer;
   if(active.isEmpty()||reserve<0.9)reserve=guard.value("demuxer-cache-duration");
   if(guard.policy.lowSamples>0||now<guard.policy.trimUntil)allowed=Math.min(2,allowed);
   else if(reserve<0.9)allowed=Math.min(allowed,low?2:5);
   else if(reserve<2.0){
    double rate=guard.value("video-bitrate"),speed=guard.value("cache-speed");
    if(rate>0&&speed>=0&&speed*8<rate*0.9)allowed=Math.min(allowed,low?2:4);
   }
  }
  // Stagger connection setup so a single origin with a small accept
  // queue does not lose the last few connections to a TCP retransmit.
  if(allowed>4){
   if(burstAt==0)burstAt=now+55;
   if(now<burstAt){allowed=4;handler.postDelayed(resumePump,burstAt-now);}
  }
  int remaining=queue.size();
  while(visible&&active.size()<allowed&&!queue.isEmpty()&&remaining-- > 0){
   Tile tile=queue.remove();
   if(tiles[tile.slot]!=tile||tile.index/9!=page)continue;
   if(tile.url.isEmpty()){tile.state.setText("超高清 · 可选台");continue;}
   boolean fetching=false;
   for(Shot running:active)if(running.t.url.equals(tile.url)){fetching=true;break;}
   if(fetching){queue.addLast(tile);continue;}
   Frame shared=cache.get(tile.url);
   if(!tile.fallback&&shared!=null&&shared.time>=opened){tile.display(shared);continue;}
   Shot s=new Shot(tile);active.add(s);
   try{s.start();}catch(RuntimeException ex){handler.post(()->s.finish(null,-11));break;}
  }
 }
 // Check for large uniform strips of uninitialized YUV data, not ordinary green scenery.
 static boolean damaged(Bitmap image){
  if(image==null)return true;
  int w=image.getWidth(),h=image.getHeight(),solid=0,green=0,total=0,bands=0;
  int[] line=new int[w];
  for(int y=2;y<h;y+=4){
   image.getPixels(line,0,w,0,y,w,1);
   int run=0,longest=0;
   for(int x=2;x<w;x+=4){
    int p=line[x],r=Color.red(p),g=Color.green(p),b=Color.blue(p);
    total++;
    if(r+g+b<10||Color.alpha(p)==0)solid++;
    if(g>=85&&r<22&&b<22){
     green++;longest=Math.max(longest,++run);
    }else run=0;
   }
   // Require a broad strip on consecutive rows. A green logo or a
   // vertical colour bar is valid content, not a damaged half-frame.
   bands=longest>=w/8?bands+1:0;
   if(bands>=3)return true;
  }
  return green*3>total||solid==total;
 }
 class Shot implements Runnable {
  final Tile t;
  final ByteBuffer flag=ByteBuffer.allocateDirect(1);
  final int pageNumber=page+1;
  final long started=SystemClock.elapsedRealtime();
  final int timeout;
  final boolean fast;
  volatile boolean done;
  Shot(Tile t){this.t=t;fast=!t.fallback;timeout=fast?3100:4200;}
  void start(){
   if(active.size()==1){handler.removeCallbacks(watch);handler.postDelayed(watch,300);}
   pool.execute(this);
  }
  void stop(){
   done=true;flag.put(0,(byte)1);active.remove(this);pool.remove(this);
  }
  public void run(){
   if(done)return;
   Bitmap b=null;int status=-1;
   try{
    b=Bitmap.createBitmap(thumbW,thumbH,Bitmap.Config.RGB_565);
    status=grab(t.url,new java.io.File(a.getFilesDir(),"mpv-ca.pem").getPath(),b,flag,low?1:2,low,timeout,fast);
    if(status==1&&damaged(b))status=-12;
   }catch(RuntimeException|OutOfMemoryError ignored){status=-1;}
   if(status!=1||done){if(b!=null)b.recycle();b=null;}
   if(done)return;
   final Bitmap result=b;final int code=status;
   handler.post(()->finish(result,code));
  }
  void finish(Bitmap b,int code){
   if(done||!visible||tiles[t.slot]!=t){if(b!=null)b.recycle();return;}
   stop();
   android.util.Log.i("LanboGrid","page="+pageNumber+" index="+(t.index+1)+" result="+code+" ms="+(SystemClock.elapsedRealtime()-started)+" retry="+!fast);
   if(b!=null)remember(t,b);
   else if(!t.fallback&&(code==-7||code==-3||code==-2||code<=-12)){
    t.fallback=true;t.state.setText("重新取帧…");queue.addLast(t);
   }else t.state.setText("暂无预览 · 可选台");
   handler.post(resumePump);
  }
 }
}
