package tv.lanbo;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.util.LruCache;
import java.util.*;
import android.content.*;

final class Guide {
 final Main a;
 final Handler handler=new Handler(Looper.getMainLooper());
 final ArrayList<Shot> active=new ArrayList<>();
 final ArrayDeque<Tile> queue=new ArrayDeque<>();
 final LruCache<String,Frame> cache;
 static final long TTL=300_000L;
 final int thumbW,thumbH;
 long opened;
 final Handler expiry=new Handler(Looper.getMainLooper());
 final Runnable expire=this::expireFrames;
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
   if(ready==count){opened=now;monitor(true);}
   t.image.setImageDrawable(null);t.displayed=false;ready--;t.fallback=false;
   t.state.setText("抓取中…");t.state.setVisibility(View.VISIBLE);
   if(!captureCurrent(t))queue.addLast(t);
  }
  scheduleExpiry();pump();
 }
 void destroy(){cancel();expiry.removeCallbacksAndMessages(null);disconnect();}

 int previousDrops,startDrops;
 void monitor(boolean reset){
  if(a.player==null)return;
  int drops=a.player.drops();
  if(reset){startDrops=drops;congested=false;}
  if(!reset&&drops-previousDrops>=3&&ready<count)protect("drops="+(drops-previousDrops));
  previousDrops=drops;
 }
 final Runnable resumePump=this::pump;
 // Keep the oldest capture. Put interrupted tiles back on this page only.
 void shed(){
  if(!visible||active.size()<2)return;
  for(int i=active.size()-1;i>=1;i--){
   Shot shot=active.get(i);
   if(shot.sent&&SystemClock.elapsedRealtime()-shot.started>900)continue;
   shot.stop();
   if(tiles[shot.t.slot]==shot.t&&!shot.t.displayed)queue.addFirst(shot.t);
  }
  handler.removeCallbacks(resumePump);handler.postDelayed(resumePump,1500);
 }
 void protect(String cause){
  if(visible&&ready<count)congested=true;
 }
 int ready;
 void trim(){cache.trimToSize(visible?9:0);if(!visible&&Looper.myLooper()==Looper.getMainLooper())disconnect();}
 void captured(){
  ready++;monitor(false);
  if(ready==1||ready==5||ready==count)android.util.Log.i("LanboGrid","page="+(page+1)+" tiles="+ready+" ms="+(SystemClock.elapsedRealtime()-opened)+" dropped="+(previousDrops-startDrops));
 }
 void remember(Tile t,Bitmap image){
  Bitmap small=null;
  if(image.getConfig()!=Bitmap.Config.RGB_565)try{small=image.copy(Bitmap.Config.RGB_565,false);}catch(OutOfMemoryError oom){trim();}
  if(small!=null){image.recycle();image=small;}
  Frame frame=new Frame(image);
  cache.put(t.cacheKey,frame);
  t.display(frame);
  scheduleExpiry();
 }
 boolean captureCurrent(Tile t){
  if(Build.VERSION.SDK_INT<24||a.replaying!=null||a.player!=null&&!t.url.equals(a.player.currentUrl)||t.index!=a.pos||a.player==null||!a.player.isPlaying()||!a.surface.getHolder().getSurface().isValid())return false;
  Bitmap b;
  try{b=Bitmap.createBitmap(thumbW,thumbH,Bitmap.Config.ARGB_8888);}catch(OutOfMemoryError oom){trim();return false;}
  try{
   long tune=a.switched;
   PixelCopy.request(a.surface,b,code->{
    if(!visible||tiles[t.slot]!=t||tune!=a.switched||t.index!=a.pos||a.replaying!=null||a.player==null){b.recycle();return;}
    if(!t.url.equals(a.player.currentUrl)){b.recycle();queue.addLast(t);handler.post(this::pump);return;}
    if(code==PixelCopy.SUCCESS&&!damaged(b)){
     android.util.Log.i("LanboGrid","page="+(page+1)+" index="+(t.index+1)+" result=1 surface=true");
     queue.remove(t);remember(t,b);
    }
    else {b.recycle();if(!t.displayed){queue.addLast(t);handler.post(this::pump);}}
   },new Handler(Looper.getMainLooper()));
   return true;
  }catch(RuntimeException ex){b.recycle();return false;}
 }
 final Tile[] tiles=new Tile[9];
 int page,count,cursor;
 volatile boolean visible;
 boolean congested;
 final boolean low,small,tiny,roomForUhd,wideCache,tvReserve;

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
  tvReserve=television&&!tiny&&ram.totalMem>=1536L*1024*1024;
  wideCache=!tiny&&!ram.lowMemory&&ram.totalMem>=1536L*1024*1024&&ram.availMem-ram.threshold>=128L*1024*1024;
  roomForUhd=!low&&!ram.lowMemory&&ram.totalMem>=4096L*1024*1024&&ram.availMem-ram.threshold>=512L*1024*1024;
  thumbW=tiny?224:small?256:low?320:384;thumbH=thumbW*9/16;
  cache=new LruCache<>(low?9:18);
  connections=tiny?2:small?3:low?4:9;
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
  visible=false;cancel();if(low){cache.trimToSize(9);disconnect();}toolbar=null;a.panel.setVisibility(View.GONE);a.panel.removeAllViews();Arrays.fill(tiles,null);
 }
 GridBar toolbar;
 boolean uhdHeadroom;
 void open(int index){
  if(low&&!tiny&&television){
   android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();
   a.getSystemService(android.app.ActivityManager.class).getMemoryInfo(mem);
   uhdHeadroom=!mem.lowMemory&&mem.availMem-mem.threshold>=160L*1024*1024;
  }
  cancel();monitor(true);opened=SystemClock.elapsedRealtime();ready=0;visible=true;page=index/9;cursor=index%9;count=Math.min(9,a.channels.size()-page*9);
  LinearLayout p=a.panel;
  int gap=dp(4);
  boolean reuse=toolbar!=null&&toolbar.getParent()==p&&toolbar.width==a.root.getWidth()&&toolbar.height==a.root.getHeight();
  boolean keepFocus=reuse&&toolbar.hasFocus();
  // Never detach the focused pager when replacing a page of thumbnails.
  if(reuse)p.removeViews(1,p.getChildCount()-1);
  else{
   p.removeAllViews();p.bringToFront();p.setVisibility(0);
   p.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));p.setGravity(Gravity.CENTER_HORIZONTAL);
   p.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff123449,0xff071424,0xff0a1f31}));
   int bar=dp(a.root.getHeight()<dp(400)?44:50),w=a.root.getWidth(),h=a.root.getHeight();
   // Keep previews near 16:9 even on extra-wide phones.
   int innerHeight=Math.max(3,h-bar-3*gap);
   int grid=Math.min(w-2*gap,Math.round(innerHeight*1.90f)+2*gap);
   int gridHeight=Math.min(innerHeight,Math.round((grid-2*gap)*9f/16))+2*gap;
   int extra=Math.max(0,h-bar-gap-gridHeight);
   p.setPadding(0,extra/2,0,gap+extra-extra/2);
   toolbar=new GridBar(this,w,h,grid);
   p.addView(toolbar,new LinearLayout.LayoutParams(grid,bar));
  }
  int grid=toolbar.grid;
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
    Frame f=cache.get(t.cacheKey);
    long age=f==null?Long.MAX_VALUE:SystemClock.elapsedRealtime()-f.time;
    if(age<TTL)t.display(f);else if(f!=null)cache.remove(t.cacheKey);
    if(captureCurrent(t)||t.displayed)continue;
    if(i==cursor)queue.addFirst(t);
    else queue.add(t);
   }
  }
  scheduleExpiry();
  if(!keepFocus){tiles[cursor].requestFocus();tiles[cursor].highlight(true);}
  updatePrograms();
  pump();

 }
 void updatePrograms(){
  if(!visible||toolbar==null)return;
  for(Tile t:tiles)if(t!=null){
   String now=a.epg.line(t.index,false);t.program.setText(now.isEmpty()?a.epg.loading?"正在获取节目表":"暂无节目单":now);
  }
  toolbar.pageLabel.setText((page+1)+" / "+pages());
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
 static boolean uhd(Playlist.Channel c){
  String name=c.name.toUpperCase(Locale.ROOT).replace(" ","");
  return name.contains("4K")||name.contains("8K")||name.contains("超高清")||name.contains("UHD");
 }
 static String keyFor(Playlist.Channel c,int index){
  return index+"\n"+c.group+"\n"+c.name+"\n"+c.url;
 }
 class Tile extends FrameLayout{
  boolean fallback,displayed,ring;
  final Paint outline=new Paint(Paint.ANTI_ALIAS_FLAG);
  long stamp;
  final int slot,index;
  final String url,cacheKey;
  final boolean directUhd;
  final ImageView image;
  final TextView state,program;
  Tile(int i){
   super(a);slot=i;index=page*9+i;Playlist.Channel c=a.channels.get(index);url=c.url;directUhd=uhd(c);cacheKey=keyFor(c,index);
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
    if(k==19){
     if(slot>=3)tiles[slot-3].requestFocus();else toolbar.enter();
     return true;
    }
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
  // Start immediately. Only limit new work under actual pressure,
  // never abort a running shot to wait for the playback cache.
  int allowed=Math.min(3,connections);
  // Extra TV network slots only apply to UHD pages with spare memory.
  int uhdLimit=tiny?1:2;
  if(low&&!tiny&&television){
   boolean heavy=false;
   for(Tile tile:queue)if(tile.directUhd){heavy=true;break;}
   if(heavy&&uhdHeadroom&&!congested)uhdLimit=3;
   else if(small)allowed=Math.min(allowed,3);
  }
  boolean spare=a.player!=null&&a.player.isPlaying()&&a.player.guard.buffer>8
      &&!a.player.buffering&&!a.player.guard.waiting&&!congested
      &&SystemClock.elapsedRealtime()>=a.player.guard.policy.trimUntil;
  if(spare&&!tiny){allowed=4;uhdLimit=4;}
  else if(a.player!=null&&a.player.guard.policy.protect)allowed=Math.min(allowed,1);
  else if(a.player!=null&&a.player.guard.policy.filling)allowed=Math.min(allowed,low?1:3);
  if(congested||a.player!=null&&(a.player.buffering||a.player.guard.waiting||
      SystemClock.elapsedRealtime()<a.player.guard.policy.trimUntil))allowed=Math.min(allowed,2);
  else if(a.player!=null&&a.player.isPlaying()&&a.player.guard.highApplied){
   double seconds=a.player.guard.buffer;
   if(seconds>=0&&seconds<2.0)allowed=Math.min(allowed,3);
  }
  if(a.player!=null){
   StreamGuard guard=a.player.guard;
   if(guard.building&&!spare)allowed=Math.min(allowed,low?1:2);
   if(guard.forecastSince>0||SystemClock.elapsedRealtime()<guard.policy.trimUntil)allowed=1;
   if(guard.policy.emergency&&SystemClock.elapsedRealtime()<guard.policy.criticalUntil){
    handler.postDelayed(resumePump,1500);return;
   }
  }
  int remaining=queue.size();
  while(visible&&active.size()<allowed&&!queue.isEmpty()&&remaining-- > 0){
   Tile tile=queue.remove();
   if(tiles[tile.slot]!=tile||tile.index/9!=page)continue;
   if(low&&tile.directUhd){
    // Overlap network setup while native decoding stays single-slot.
    int fetching=0;
    for(Shot running:active)if(running.t.directUhd)fetching++;
    if(fetching>=uhdLimit){queue.addLast(tile);continue;}
   }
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
 // Keep service replies separate from the page handler. A page change
 // cancels requests, but still allows late bitmaps to be released.
 int serial;
 Messenger worker;
 ServiceConnection binding;
 final Handler ipc=new Handler(Looper.getMainLooper(),this::reply);
 final Messenger client=new Messenger(ipc);
 final Runnable idle=this::disconnect;
 boolean reply(Message m){
  if(m.what!=GridService.RESULT)return true;
  Bitmap b=m.obj instanceof Bitmap?(Bitmap)m.obj:null;
  for(Shot shot:active)if(shot.id==m.arg1){
   shot.sent=false;shot.finish(b,m.arg2);return true;
  }
  if(b!=null)b.recycle();
  return true;
 }
 void disconnect(){
  ipc.removeCallbacks(idle);
  if(binding!=null){
   try{a.unbindService(binding);}catch(IllegalArgumentException ignored){}
   binding=null;worker=null;
  }
 }
 void lost(ServiceConnection old){
  if(binding!=old)return;
  disconnect();
  for(Shot s:new ArrayList<>(active)){
   s.sent=false;s.finish(null,-20);
  }
 }
 void connect(){
  ipc.removeCallbacks(idle);
  if(binding!=null)return;
  ServiceConnection link=new ServiceConnection(){
   public void onServiceConnected(ComponentName name,IBinder binder){
    if(binding!=this)return;
    worker=new Messenger(binder);
    for(Shot s:new ArrayList<>(active))s.send();
   }
   public void onServiceDisconnected(ComponentName name){lost(this);}
   public void onBindingDied(ComponentName name){lost(this);}
   public void onNullBinding(ComponentName name){lost(this);}
  };
  binding=link;
  try{
   Intent intent=new Intent(a,GridService.class).putExtra("connections",tiny?2:4);
   if(a.bindService(intent,link,Context.BIND_AUTO_CREATE|Context.BIND_NOT_FOREGROUND))return;
  }catch(RuntimeException ignored){}
  ipc.post(()->lost(link));
 }
 class Shot {
  final Tile t;
  final int id=++serial,pageNumber=page+1;
  final long started=SystemClock.elapsedRealtime();
  final boolean fast;
  boolean sent,done;
  final Runnable timeout=()->finish(null,-20);
  Shot(Tile t){this.t=t;fast=!t.fallback;}
  void start(){
   connect();
   handler.postDelayed(timeout,fast?4400:5600);
   if(worker!=null)send();
  }
  void send(){
   if(done||sent)return;
   Message m=Message.obtain(null,GridService.START,id,thumbW);
   m.replyTo=client;
   Bundle b=m.getData();b.putString("url",t.url);b.putBoolean("low",low);b.putBoolean("directUhd",t.directUhd);b.putBoolean("fast",fast);
   try{worker.send(m);sent=true;}
   catch(RemoteException|RuntimeException ex){handler.post(()->finish(null,-20));}
  }
  void stop(){
   done=true;active.remove(this);handler.removeCallbacks(timeout);
   if(sent&&worker!=null){
    Message m=Message.obtain(null,GridService.CANCEL,id,0);m.replyTo=client;
    try{worker.send(m);}catch(RemoteException|RuntimeException ignored){}
   }
   if(active.isEmpty()){
    ipc.removeCallbacks(idle);ipc.postDelayed(idle,low?1500:4000);
   }
  }
  void finish(Bitmap b,int code){
   if(done||!visible||tiles[t.slot]!=t){if(b!=null)b.recycle();return;}
   stop();
   android.util.Log.i("LanboGrid","page="+pageNumber+" index="+(t.index+1)+" result="+code+" ms="+(SystemClock.elapsedRealtime()-started)+" retry="+!fast);
   if(low&&t.directUhd&&(code!=1||SystemClock.elapsedRealtime()-started>1800))uhdHeadroom=false;
   if(b!=null)remember(t,b);
   else if(!t.fallback&&(code==-7||code==-3||code==-2||code<=-12)){
    t.fallback=true;t.state.setText("重新取帧…");queue.addLast(t);
   }else t.state.setText(code==-9?"内存不足 · 可选台":"暂无预览 · 可选台");
   handler.post(resumePump);
  }
 }
}
