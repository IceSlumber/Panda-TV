package tv.lanbo;
import android.app.Dialog;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.Date;
import java.text.SimpleDateFormat;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;

final class Sheets {
 final Main a;
 final Dialog dialog;
 final LinearLayout root;
 LinearLayout tabs,body;
 final int ink=0xff081827,light=0xfff2f9ff;
 int selected;
 Runnable parent;
 Sheets child(Runnable back){
  Sheets next=new Sheets(a);next.parent=back;return next;
 }
 Sheets fromSettings(int action){
  int tab=selected;
  return child(()->new Sheets(a).settings(false,tab,action));
 }
 void leave(){
  if(parent==null)dialog.dismiss();else dialog.cancel();
 }
 Sheets(Main m){
  a=m;dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
  root=layout(false);
  GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff13344a,0xff0b1e32,0xff0b1b2e});
  bg.setCornerRadius(dp(19));bg.setStroke(dp(1),0xff345067);root.setBackground(bg);root.setClipToOutline(true);
 }
 int dp(int v){return a.dp(v);}
 LinearLayout layout(boolean row){
  LinearLayout l=new LinearLayout(a);l.setOrientation(row?0:1);if(row)l.setGravity(Gravity.CENTER_VERTICAL);return l;
 }
 static TextView button(Main a,String s,boolean chosen,Runnable run){
  TextView b=a.label(s,14,Color.WHITE);b.setGravity(Gravity.CENTER);b.setSingleLine();b.setFocusable(true);
  b.setTypeface(Typeface.create("sans-serif-medium",0));
  View.OnFocusChangeListener style=(v,f)->{
   GradientDrawable shape=a.bg(f?a.mint:chosen?0xff154745:0xff1c354c);
   shape.setStroke(a.dp(1),f?0xffbbfff2:chosen?a.mint:0xff2b475d);b.setBackground(shape);
   b.setTextColor(f?a.navy:chosen?a.mint:0xffe1edf6);
  };
  b.setOnFocusChangeListener(style);style.onFocusChange(b,false);b.setOnClickListener(v->run.run());return b;
 }
 TextView btn(String s,Runnable run){return button(a,s,false,run);}
 void slot(LinearLayout l,View v,int gap){
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);p.leftMargin=dp(gap);l.addView(v,p);
 }
 void space(LinearLayout l,View v,int gap){
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,0,1);p.topMargin=dp(gap);l.addView(v,p);
 }
 TextView label(String s,int size,boolean bold){
  TextView t=a.label(s,size,bold?light:a.muted);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;
 }
 void show(int width,int height,boolean edit){
  if(a.settingsDialog!=null)a.settingsDialog.dismiss();
  a.settingsDialog=dialog;
  FrameLayout wrap=new FrameLayout(a);wrap.setBackgroundColor(0x89010810);wrap.setOnClickListener(v->leave());
  root.setClickable(true);root.setFocusable(false);wrap.setFocusable(false);
  int w=Math.min(dp(width),a.root.getWidth()-dp(26)),h=Math.min(dp(height),a.root.getHeight()-dp(22));
  FrameLayout.LayoutParams base=new FrameLayout.LayoutParams(w,h,Gravity.CENTER);

  wrap.addView(root,base);
  dialog.setContentView(wrap);
  Window window=dialog.getWindow();window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
  window.getDecorView().setSystemUiVisibility(5894);
  if(edit)window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
  dialog.setOnDismissListener(d->{if(a.settingsDialog==dialog){a.settingsDialog=null;a.reverseButton=null;a.lanAddress=null;a.qr=null;}a.full();});
  if(parent!=null)dialog.setOnCancelListener(d->{
   if(a.active&&!a.quitting&&a.settingsDialog==dialog)parent.run();
  });
  dialog.show();window.setLayout(-1,-1);
 }
 void title(LinearLayout box,String name){
  LinearLayout head=layout(true);slot(head,label(name,21,true),0);
  head.addView(btn(parent==null?"关闭":"返回",this::leave),dp(62),dp(32));a.add(box,head,36,0);
 }
 void settings(){settings(false);}
 void settings(boolean local){settings(local,0,-1);}
 void settings(boolean local,int initial,int restore){
  LinearLayout content=layout(true);root.addView(content,-1,-1);
  tabs=layout(false);tabs.setPadding(dp(13),dp(15),dp(13),dp(16));tabs.setBackgroundColor(0x77061625);
  content.addView(tabs,dp(168),-1);
  body=layout(false);body.setPadding(dp(22),dp(16),dp(22),dp(14));slot(content,body,0);
  LinearLayout brand=layout(false);
  TextView logo=label("熊猫TV",20,true);a.pandaMark(logo,24);logo.setTextColor(a.mint);a.add(brand,logo,27,0);
  TextView version=label("  v"+BuildConfig.VERSION_NAME,12,false);
  version.setSingleLine();a.add(brand,version,18,0);a.add(tabs,brand,45,0);
  String[] choices={"画面比例","播放与缓存","节目源与回看","局域网管理"};
  for(int j=0;j<choices.length;j++){
   int k=j;TextView tab=btn(choices[j],()->{if(selected!=k)page(k);enterBody();});
   tab.setOnFocusChangeListener((v,f)->{if(f&&selected!=k)page(k);styleTab(tab,k,f);});
   tab.setTextSize(15);space(tabs,tab,j==0?5:6);
  }
  TextView reverse=btn(a.reverseLabel(),()->a.setReverseTune(!a.reverseTune()));
  reverse.setTextSize(14);space(tabs,reverse,6);
  TextView quit=btn("彻底退出",()->fromSettings(-2).confirmExit());
  quit.setTextSize(15);space(tabs,quit,6);
  page(initial);
  tabs.getChildAt(restore==-2?6:initial+1).requestFocus();
  dialog.setOnKeyListener((d,key,e)->navigate(key,e));
  show(730,366,false);a.reverseButton=reverse;
  tabs.getChildAt(restore==-2?6:initial+1).requestFocus();
  if(restore>=0)actions()[restore].requestFocus();
  if(local&&actions().length==14)actions()[8+a.localAspect()].requestFocus();
 }
 void confirmExit(){
  pad();
  a.add(root,label("彻底退出熊猫TV？",20,true),36,0);
  a.add(root,label("将停止播放、预览和局域网管理，保留订阅和设置。",14,false),47,4);
  LinearLayout buttons=layout(true);a.add(root,buttons,42,10);
  TextView cancel=btn("取消",this::leave);
  slot(buttons,cancel,0);
  slot(buttons,btn("彻底退出",a::exitApp),8);
  show(460,184,false);cancel.requestFocus();
 }
 View[] actions(){
  View close=((LinearLayout)body.getChildAt(0)).getChildAt(1);
  if(selected==0){
   LinearLayout rail=(LinearLayout)body.getChildAt(2);
   View[] all=new View[body.getChildCount()>4?14:7];all[0]=close;
   for(int i=0;i<6;i++)all[i+1]=rail.getChildAt(i);
   if(all.length>7){
    LinearLayout channel=(LinearLayout)body.getChildAt(4);
    for(int i=0;i<7;i++)all[i+7]=channel.getChildAt(i);
   }
   return all;
  }
  if(selected==1)return new View[]{close,body.getChildAt(2),body.getChildAt(3),body.getChildAt(4),body.getChildAt(5),body.getChildAt(6)};
  if(selected==2){
   LinearLayout row=(LinearLayout)body.getChildAt(2);
   return new View[]{close,row.getChildAt(0),row.getChildAt(1),row.getChildAt(2),body.getChildAt(5)};
  }
  LinearLayout tools=(LinearLayout)body.getChildAt(2);
  return new View[]{close,tools.getChildAt(0),tools.getChildAt(1),tools.getChildAt(2),tools.getChildAt(3)};
 }
 void enterBody(){
  View[] v=actions();
  v[selected==0?a.aspect()+1:selected==1?3-a.mode():1].requestFocus();
 }
 boolean navigate(int key,KeyEvent event){
  if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
  if(key!=19&&key!=20&&key!=21&&key!=22)return false;
  View f=dialog.getCurrentFocus();View[] v=actions();
  int i=java.util.Arrays.asList(v).indexOf(f);
  if(i<0){
   int tab=tabs.indexOfChild(f);
   if(tab>=5){
    if(key==19)tabs.getChildAt(tab-1).requestFocus();
    else if(key==20&&tab+1<tabs.getChildCount())tabs.getChildAt(tab+1).requestFocus();
    else if(key==22)tabs.getChildAt(selected+1).requestFocus();
    return true;
   }
   if(key==20&&selected==3){tabs.getChildAt(5).requestFocus();return true;}
   if(key==22)enterBody();
   else {
    int next=Math.max(0,Math.min(3,selected+(key==20?1:key==19?-1:0)));
    tabs.getChildAt(next+1).requestFocus();
    if(selected!=next)page(next);
   }
   return true;
  }
  if(selected==3){
   if(key==21&&i>1)v[i-1].requestFocus();
   else if(key==21)tabs.getChildAt(4).requestFocus();
   else if(key==22&&i>0&&i+1<v.length)v[i+1].requestFocus();
   else if(key==19)v[0].requestFocus();
   else if(key==20&&i==0)v[1].requestFocus();
   return true;
  }
  if(selected==0&&i>0){
   boolean local=i>=7;
   if(key==21){
    if(i==(local?7:1))tabs.getChildAt(1).requestFocus();else v[i-1].requestFocus();
   }else if(key==22&&i<(local?13:6))v[i+1].requestFocus();
   else if(key==19)v[local?Math.max(1,i-7):0].requestFocus();
   else if(key==20&&!local&&v.length>7)v[8+a.localAspect()].requestFocus();
   return true;
  }
  boolean row=selected==2&&i>=1&&i<=3;
  if(key==21){
   if(row&&i>1)v[i-1].requestFocus();else tabs.getChildAt(selected+1).requestFocus();
  }else if(key==22){
   if(row&&i<3)v[i+1].requestFocus();
  }else if(key==19&&i>0){
   v[row?0:selected==2?1:i-1].requestFocus();
  }else if(key==20){
   if(i==0)enterBody();
   else if(selected==1&&i<v.length-1)v[i+1].requestFocus();
   else if(selected==2)v[4].requestFocus();
  }
  return true;
 }
 void styleTab(TextView t,int k,boolean focus){
  GradientDrawable g=a.bg(focus?a.mint:selected==k?0xff18464b:Color.TRANSPARENT);
  g.setCornerRadius(dp(12));
  if(!focus&&selected==k)g.setStroke(dp(1),0xff306e73);
  t.setTypeface(focus||selected==k?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
  t.setTextColor(focus?ink:selected==k?a.mint:0xffb9ccdf);t.setBackground(g);
 }
 void page(int k){
  selected=k;body.removeAllViews();a.lanAddress=null;a.qr=null;
  for(int j=0;j<4;j++){TextView t=(TextView)tabs.getChildAt(j+1);styleTab(t,j,t.hasFocus());}
  title(body,new String[]{"全局画面比例","播放与缓存","节目源与回看","局域网管理"}[k]);
  if(k==0){
   a.add(body,label("下方可为当前频道单独设置比例",13,false),23,1);
   options(body,false);
   if(!a.channels.isEmpty()){
    LinearLayout current=layout(true);
    TextView title=label("当前频道比例",19,true);current.addView(title,-2,-1);
    TextView name=label("     "+a.channels.get(a.pos).name,14,false);name.setSingleLine();name.setTextColor(a.mint);slot(current,name,0);
    a.add(body,current,31,14);options(body,true);
    TextView note=label(a.localAspect()<0?"跟随全局   ·   "+a.aspects[a.aspect()]:"仅本台使用   ·   "+a.aspects[a.localAspect()],13,false);
    note.setGravity(Gravity.CENTER);a.add(body,note,25,6);
   }
  }else if(k==1){
   TextView desc=label("解码器    "+a.audioInfo(),13,false);desc.setMaxLines(2);a.add(body,desc,43,3);
   String[] names={"软件解码","兼容硬解 · 复制模式","自动硬解 · 优先"};
   for(int j=2;j>=0;j--){int m=j;boolean chosen=a.mode()==j;
    space(body,button(a,names[j]+(chosen?"   ✓":""),chosen,()->{dialog.dismiss();if(!chosen)a.setMode(m);}),7);}
   space(body,btn("直播缓存   ·   "+new String[]{"标准 · 4 路","加大 · 6 路","最大 · 8 路","关闭"}[a.cacheMode()]+"    ›",()->fromSettings(4).liveCache()),6);
   space(body,btn("播放诊断与网络优化    ›",()->fromSettings(5).performance()),6);
  }else if(k==2){
   TextView source=label(a.sources.label()+"   ·   "+a.channels.size()+" 个频道",14,false);
   source.setSingleLine();source.setEllipsize(android.text.TextUtils.TruncateAt.END);a.add(body,source,32,4);
   LinearLayout row=layout(true);space(body,row,6);
   slot(row,btn("管理节目源",()->fromSettings(1).library()),0);
   slot(row,btn("本地文件",()->{dialog.dismiss();a.file();}),7);
   slot(row,btn("刷新订阅",()->{dialog.dismiss();a.refresh();}),7);
   a.add(body,label("电子节目表",16,true),26,12);
   a.add(body,label(a.epg.status(),13,false),28,1);
   space(body,btn("节目表设置与七天回看",()->fromSettings(4).epgSettings()),5);
  }else{
   LinearLayout row=layout(true);space(body,row,5);
   LinearLayout text=layout(false);text.setGravity(Gravity.CENTER_VERTICAL);slot(row,text,0);
   row.setPadding(dp(10),dp(4),dp(8),dp(4));row.setBackground(a.bg(0xff102b40));
   TextView scan=label("扫码管理  ·  手机与电脑",16,true);scan.setTextColor(a.mint);a.add(text,scan,30,0);
   a.lanAddress=label(a.lanStatus,13,false);a.add(text,a.lanAddress,87,3);
   a.qr=new ImageView(a);row.addView(a.qr,dp(128),dp(128));code(a);
   TextView result=label("同一网络内的设备均可控制播放器，请使用可信网络。",12,false);
   LinearLayout tools=layout(true);a.add(body,tools,37,3);
   slot(tools,btn("检测连接",()->a.testLan(result)),0);
   slot(tools,btn("恢复连接",()->{result.setText("正在刷新连接，若仍超时请到网络设置重连 Wi-Fi");a.restartLan();}),7);
   slot(tools,btn("记录与设置",()->fromSettings(3).lanOptions()),6);
   slot(tools,btn("网络设置",()->{
    for(String action:new String[]{android.provider.Settings.ACTION_WIFI_SETTINGS,
        android.provider.Settings.ACTION_WIRELESS_SETTINGS,android.provider.Settings.ACTION_SETTINGS}){
     try{a.startActivity(new android.content.Intent(action));return;}catch(RuntimeException ignored){}
    }
    result.setText("请从系统设置重连 Wi-Fi，再返回播放器");
   }),7);
   a.add(body,result,29,1);
  }
  String[] tips={"上、下切换全局与当前频道，按确定应用","切换解码方式会重新加载，查看诊断不影响播放","管理频道订阅、节目单和七天回看","请勿将管理端口开放到公网"};
  TextView tip=label(tips[k],12,false);tip.setSingleLine();tip.setGravity(Gravity.CENTER);
  if(a.root.getHeight()>=dp(370))a.add(body,tip,22,6);
 }
 void lanOptions(){
  pad();title(root,"局域网  ·  连接与恢复");
  LanGuard guard=a.lanGuard;
  TextView info=label(guard.info(),13,false);a.add(root,info,48,3);
  String[] keys={"lock","repair","gateway","peers"};
  String[] labels={"电视 Wi-Fi 保活","连续自检失败后恢复服务","低频网关检测","唤醒时联系近期设备"};
  for(int i=0;i<4;i+=2){
   LinearLayout line=layout(true);a.add(root,line,36,0);
   for(int k=i;k<i+2;k++){
    String key=keys[k];
    CheckBox box=new CheckBox(a);box.setText(labels[k]);box.setTextSize(13);box.setTextColor(light);
    box.setChecked(guard.option(key));
    box.setOnCheckedChangeListener((v,on)->{
     a.prefs.edit().putBoolean("lan."+key,on).apply();
     if(key.equals("lock")&&!on)guard.release();
     guard.checkNow();
    });slot(line,box,0);
   }
  }
  a.add(root,label("近期设备探测默认开启，仅联系近 15 分钟访问过的同网段地址。",12,false),26,2);
  TextView details=label("",13,false);details.setLineSpacing(dp(3),1);
  ScrollView scroll=new ScrollView(a);scroll.setFocusable(true);scroll.setBackground(a.bg(0xff10273c));
  scroll.setPadding(dp(12),dp(8),dp(12),dp(8));scroll.addView(details);space(root,scroll,6);
  Runnable update=()->{
   Remote r=a.remote;
   LanGuard.Link link=guard.link;
   String gw=link!=null&&link.gateway!=null?link.gateway.getHostAddress():"—";
   String signal="";
   if(link!=null&&link.wifi)try{
    int db=a.getApplicationContext().getSystemService(android.net.wifi.WifiManager.class).getConnectionInfo().getRssi();
    if(db<0&&db>-127)signal=" · "+db+" dBm";
   }catch(Exception ignored){}
   info.setText(guard.info()+signal);
   String banner="网关 "+gw+" · "+(guard.option("gateway")?guard.gatewayState:"检测已关闭")+" · 自动恢复 "+guard.rebuilds+" 次";
   details.setText(banner+"\n正在读取访问记录…");
   guard.probes.execute(()->{
    StringBuilder text=new StringBuilder(banner).append("\n唤醒联系 · ").append(guard.option("peers")?guard.peerState:"已关闭");
    try{
     if(r==null)throw new java.io.IOException();
     org.json.JSONObject data=new org.json.JSONObject(LanGuard.fetch(r,"/lan?detail"));
     org.json.JSONArray peers=data.getJSONArray("peers");
     text.append("\n近 30 分钟  ").append(peers.length()).append(" 个地址 · 实时通知 ").append(data.optInt("push")).append(" 路");
     long tcp=data.optLong("tcp",-1);
     text.append("\n最后收到外部 TCP 连接  ").append(tcp<0?"暂无":tcp+" 秒前");
     for(int i=0;i<peers.length();i++){
      org.json.JSONObject c=peers.getJSONObject(i);
      text.append("\n").append(c.optBoolean("mobile")?"移动端  ":"浏览器  ").append(c.optString("ip")).append("  ·  ").append(c.optLong("age")).append(" 秒前");
     }
     text.append("\n\n服务记录");
     org.json.JSONArray events=data.getJSONArray("events");
     for(int i=0;i<events.length();i++)text.append("\n").append(events.optString(i));
    }catch(Exception ex){text.append("\n服务暂不可达，请尝试恢复连接");}
    try{
     org.json.JSONArray logs=guard.log.report(true,true).getJSONArray("events");
     text.append("\n\n网络记录");
     for(int i=0;i<logs.length();i++)text.append("\n").append(logs.optString(i));
    }catch(Exception ignored){}
    a.lanHandler.post(()->{if(dialog.isShowing())details.setText(text.toString());});
   });
  };
  a.add(root,btn("刷新诊断记录",update),36,6);show(620,430,false);update.run();
 }
 static void code(Main a){
  if(a.qr==null)return;
  if(a.remote==null||!a.remote.ready()){a.qr.setImageBitmap(null);a.qr.setTag(null);return;}
  String host=a.remote.host;
  if(host.equals(a.qr.getTag()))return;
  try{
   int side=Math.min(256,a.dp(128));
   BitMatrix bits=new QRCodeWriter().encode("http://"+host+"/",BarcodeFormat.QR_CODE,side,side);
   int[] pixels=new int[side*side];for(int i=0;i<pixels.length;i++)pixels[i]=bits.get(i%side,i/side)?0xff091c2a:Color.WHITE;
   a.qr.setImageBitmap(Bitmap.createBitmap(pixels,side,side,Bitmap.Config.RGB_565));a.qr.setTag(host);
  }catch(Exception ignored){}
 }
 void options(LinearLayout parent,boolean local){
  LinearLayout rail=layout(true);GradientDrawable bg=a.bg(0xff071929);bg.setCornerRadius(dp(30));rail.setBackground(bg);rail.setPadding(dp(4),dp(4),dp(4),dp(4));
  a.add(parent,rail,45,6);
  for(int i=local?-1:0;i<a.aspects.length;i++){
   int value=i;boolean on=(local?a.localAspect():a.aspect())==i;
   TextView b=label(i<0?"跟随全局":a.aspects[i],14,true);b.setGravity(Gravity.CENTER);b.setFocusable(true);b.setSingleLine();
   b.setOnClickListener(v->{dialog.dismiss();if(local)a.setLocal(value);else a.setAspect(value);});
   View.OnFocusChangeListener focus=(v,f)->{
    GradientDrawable g=a.bg(on?a.mint:f?0xff23546a:Color.TRANSPARENT);g.setCornerRadius(dp(28));
    if(f)g.setStroke(dp(2),on?Color.WHITE:a.mint);
    b.setBackground(g);b.setTextColor(on?ink:f?Color.WHITE:0xffc2d4e5);
   };
   focus.onFocusChange(b,false);b.setOnFocusChangeListener(focus);
   rail.addView(b,new LinearLayout.LayoutParams(0,-1,i==1||i<0?1.5f:1f));
  }
 }
 void editSeconds(int mode){
  pad();title(root,"自定义缓存  ·  "+BufferPolicy.lanes(mode)+" 路");
  TextView value=label("",22,true);value.setGravity(Gravity.CENTER);value.setTextColor(a.mint);
  a.add(root,value,40,6);
  SeekBar bar=new SeekBar(a);bar.setMax(29);bar.setKeyProgressIncrement(1);
  bar.setFocusable(true);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(a.mint));
  bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
   public void onProgressChanged(SeekBar b,int pos,boolean user){value.setText((pos+1)+" 秒");}
   public void onStartTrackingTouch(SeekBar b){}
   public void onStopTrackingTouch(SeekBar b){}
  });
  int old=a.cacheSeconds(mode);bar.setProgress(old-1);value.setText(old+" 秒");
  bar.setContentDescription("缓存目标，左右键每次调整一秒");
  a.add(root,bar,44,0);
  a.add(root,label("左右键调整 1–30 秒。实际余量受直播窗口、带宽和内存限制。",13,false),36,0);
  LinearLayout buttons=layout(true);a.add(root,buttons,42,6);
  slot(buttons,btn("恢复默认 "+BufferPolicy.reserve(mode)+" 秒",()->bar.setProgress(BufferPolicy.reserve(mode)-1)),0);
  slot(buttons,button(a,"保存并应用",true,()->{
   a.setCacheSeconds(mode,bar.getProgress()+1);
   leave();
  }),8);
  show(560,252,false);bar.requestFocus();
 }
 // Both columns measure their children at natural height, including large system fonts.
 void flow(LinearLayout box,View child,int gap){
  LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
  if(android.os.Build.VERSION.SDK_INT>=26&&child.isFocusable())child.setDefaultFocusHighlightEnabled(false);
  params.topMargin=dp(gap);box.addView(child,params);
 }
 TextView reading(LinearLayout box,String value,int size,boolean accent){
  TextView t=label(value,size,accent);
  t.setSingleLine(false);t.setHorizontallyScrolling(false);
  t.setIncludeFontPadding(false);t.setLineSpacing(dp(1),1);t.setTextColor(accent?a.mint:0xffd5e4ef);
  flow(box,t,4);return t;
 }
 void block(LinearLayout box,String caption){
  if(box.getChildCount()>0){
   View rule=new View(a);rule.setBackgroundColor(0xff284455);a.add(box,rule,1,6);
  }
  TextView title=reading(box,caption,13,true);title.setPadding(0,dp(1),0,0);
 }
 void monitorLayout(String name,LinearLayout controls,LinearLayout data,int width){
  root.setPadding(dp(16),dp(8),dp(16),dp(8));
  LinearLayout head=layout(true);
  TextView heading=label(name,19,true);head.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
  TextView back=btn(parent==null?"关闭":"返回",this::leave);
  back.setSingleLine(false);back.setMinHeight(dp(34));head.addView(back,dp(70),-2);flow(root,head,0);
  LinearLayout split=layout(true);space(root,split,8);
  ScrollView left=new ScrollView(a),right=new ScrollView(a);
  left.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);left.setFocusable(false);left.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
  left.addView(controls,-1,-2);left.setPadding(0,0,dp(4),0);
  int available=Math.min(dp(884),a.root.getWidth()-dp(26))-dp(32);
  split.addView(left,Math.min(dp(width),available*39/100),-1);
  slot(split,right,10);
  right.addView(data,-1,-2);right.setPadding(dp(14),dp(5),dp(14),dp(6));
  right.setFocusable(true);right.setFocusableInTouchMode(true);
  right.setContentDescription(name+"监控，按上下键滚动");
  right.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);right.setVerticalScrollBarEnabled(true);right.setScrollbarFadingEnabled(false);
  View.OnFocusChangeListener outline=(v,f)->{
   GradientDrawable bg=a.bg(0xff081b2a);bg.setStroke(dp(1),f?a.mint:0xff254259);v.setBackground(bg);
  };
  right.setOnFocusChangeListener(outline);outline.onFocusChange(right,false);
  if(android.os.Build.VERSION.SDK_INT>=26)right.setDefaultFocusHighlightEnabled(false);
  View[] previous={controls.getChildAt(0)};
  for(int i=0;i<controls.getChildCount();i++){
   View choice=controls.getChildAt(i);
   if(!choice.isFocusable())continue;
   choice.setOnKeyListener((v,key,event)->{
    if(event.getAction()==KeyEvent.ACTION_DOWN&&key==KeyEvent.KEYCODE_DPAD_DOWN&&
       controls.indexOfChild(v)==controls.getChildCount()-2&&!controls.getChildAt(controls.getChildCount()-1).isFocusable()){
     if(left.canScrollVertically(1))left.scrollBy(0,dp(48));
     return true;
    }
    return false;
   });
  }
  dialog.setOnKeyListener((d,key,event)->{
   if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
   View focus=dialog.getCurrentFocus();
   if(key==KeyEvent.KEYCODE_DPAD_RIGHT&&left.hasFocus()){
    previous[0]=focus;right.requestFocus();return true;
   }
   if(right.hasFocus()){
    if(key==KeyEvent.KEYCODE_DPAD_LEFT){previous[0].requestFocus();return true;}
    if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN){
     int dy=Math.max(dp(32),right.getHeight()/3);
     if(key==KeyEvent.KEYCODE_DPAD_UP&&right.getScrollY()==0)back.requestFocus();
     else right.scrollBy(0,key==KeyEvent.KEYCODE_DPAD_UP?-dy:dy);
     return true;
    }
   }
   if(focus==back&&(key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT)){
    previous[0].requestFocus();return true;
   }
   return false;
  });
  TextView hint=label("→ 查看监控    ↑ ↓ 滚动    ← 返回选项"+(name.equals("直播缓存")?"      开关缓存会重载直播":""),12,false);flow(root,hint,6);
 }
 void liveCache(){
  LinearLayout choices=layout(false),stats=layout(false);
  TextView focus=null;
  for(int i=0;i<4;i++){
   int mode=i;
   String line=i==3?"关闭缓存":new String[]{"标准","加大","最大"}[i]+"  ·  "+BufferPolicy.lanes(i)+" 路  ·  "+a.cacheSeconds(i)+" 秒";
   boolean chosen=i==a.cacheMode();
   TextView item=button(a,line+(chosen?"  ✓":""),chosen,()->{
    a.setCacheMode(mode);dialog.dismiss();a.toast("已应用直播缓存设置");
   });
   if(chosen)focus=item;
   item.setSingleLine(false);item.setMinHeight(dp(46));item.setPadding(dp(4),dp(6),dp(4),dp(6));
   flow(choices,item,i==0?0:7);
  }
  int selectedMode=a.cacheMode();
  if(selectedMode!=3){
   TextView custom=btn("自定义秒数  ·  "+a.cacheSeconds(selectedMode)+" 秒  ›",()->
     child(()->child(parent).liveCache()).editSeconds(selectedMode));
   custom.setSingleLine(false);custom.setMinHeight(dp(46));flow(choices,custom,7);
  }

  TextView now=reading(stats,"",17,true),rates=reading(stats,"",13,false);
  ReserveChart chart=new ReserveChart(a);a.add(stats,chart,Math.max(70,Math.min(108,a.root.getHeight()*92/dp(480))),7);
  TextView scale=reading(stats,"",12,false);
  block(stats,"并行补流");
  TextView lanes=reading(stats,"",13,false);
  block(stats,"缓存与内存");
  TextView reserve=reading(stats,"",13,false);
  monitorLayout("直播缓存",choices,stats,220);
  show(884,510,false);focus.post(focus::requestFocus);
  now.post(new Runnable(){public void run(){
   if(!dialog.isShowing())return;
   long t=android.os.SystemClock.elapsedRealtime();
   java.util.List<PlaybackTrace.Point> points=a.trace.current(t);
   PlaybackTrace.Point last=points.isEmpty()?null:points.get(points.size()-1);
   StreamGuard g=a.player==null?null:a.player.guard;
   boolean live=g!=null&&a.replaying==null;
   boolean fresh=live&&last!=null&&t-last.time<4000&&last.time>=g.startAt;
   int goal=live?g.ahead:0;
   now.setText(!live?"仅用于直播":"当前可播 "+(fresh?StreamGuard.precise(last.values[1]," 秒"):"—")+"    ·    "+(goal>0?"目标 "+goal+" 秒":"预读关闭"));
   lanes.setText(live?g.parallelInfo():"等待直播");
   reserve.setText(live?g.metrics()+"\n"+g.memoryInfo()+"\n"+g.constraint()+" · "+g.paceReason()+" · "+g.playSpeed+"×":"等待直播");
   rates.setText("实时读取 "+(fresh?StreamGuard.precise(last.values[3]," Mbps"):"—")+"    视频码率 "+(fresh?StreamGuard.precise(last.values[2]," Mbps"):"—"));
   if(!live)points.clear();
   chart.update(points,t,goal);
   scale.setText("近 60 秒    "+chart.range+"    "+(live?"上限 "+g.limit+" MiB":""));
   now.postDelayed(this,1000);
  }});
 }
 void keepApps(){
  pad();title(root,"后台保留名单");
  a.add(root,label("勾选后自动保存。系统、桌面、输入法、无障碍和 VPN 始终受保护。",13,false),30,4);
  a.add(root,label("未勾选的后台应用可能停止下载、投屏和通知。",13,false),24,0);
  ScrollView scroll=new ScrollView(a);space(root,scroll,8);
  LinearLayout list=layout(false);scroll.addView(list);
  android.content.pm.PackageManager pm=a.getPackageManager();
  java.util.Set<String> saved=a.cleanup.keep(),admins;
  try{admins=a.cleanup.protectedApps();}catch(RuntimeException ex){a.toast("无法读取受保护应用");return;}
  for(android.content.pm.ApplicationInfo app:pm.getInstalledApplications(0)){
   if(!a.cleanup.eligible(app,admins))continue;
   String pkg=app.packageName;
   boolean locked=a.cleanup.protectedRole(pkg);
   CheckBox b=new CheckBox(a);b.setTextSize(14);b.setTextColor(locked?a.muted:light);
   b.setText(app.loadLabel(pm)+"   ·   "+pkg+(locked?"   始终保留":""));
   b.setChecked(locked||saved.contains(pkg));b.setEnabled(!locked);
   if(!locked)b.setOnCheckedChangeListener((v,on)->a.cleanup.keep(pkg,on));
   a.add(list,b,46,3);
  }
  show(640,392,false);
 }
 void monitorToggle(LinearLayout box,CheckBox option){
  option.setSingleLine(false);option.setMinHeight(dp(36));option.setTextSize(13);
  option.setPadding(dp(5),dp(3),dp(6),dp(3));
  if(android.os.Build.VERSION.SDK_INT>=26)option.setDefaultFocusHighlightEnabled(false);
  option.setButtonTintList(android.content.res.ColorStateList.valueOf(a.mint));
  View.OnFocusChangeListener style=(v,f)->{
   GradientDrawable bg=a.bg(f?0xff185454:0xff152f43);
   bg.setStroke(dp(1),f?a.mint:0xff254156);v.setBackground(bg);
  };
  option.setOnFocusChangeListener(style);style.onFocusChange(option,false);
  flow(box,option,box.getChildCount()==0?0:5);
 }
 void performance(){
  LinearLayout controls=layout(false),data=layout(false);
  block(data,"播放状态");
  int size=a.root.getHeight()<dp(510)?12:13;
  TextView stats=reading(data,"",size,false);
  block(data,"并行补流与连接");
  TextView net=reading(data,"",size,false);
  block(data,"内存与处理器");
  TextView resource=reading(data,"",size,false);
  String[] keys={"resilient","reconnect","backupLine","weakHd","smartLanes","catchUp"};
  String[] labels={"动态缓冲与弱网降速","直播断流自动恢复","断流后尝试同台备用线路","超高清频繁卡顿时切换同台高清","智能并发调度","直播延迟追赶（需可靠时间戳）"};
  for(int i=0;i<keys.length;i++){
   String key=keys[i];CheckBox box=new CheckBox(a);box.setTextColor(light);box.setText(labels[i]);box.setTextSize(13);
   box.setChecked(a.prefs.getBoolean(key,!key.equals("weakHd")&&!key.equals("catchUp")));
   box.setOnCheckedChangeListener((v,on)->{
    a.prefs.edit().putBoolean(key,on).apply();
    if(a.player!=null){a.player.guard.apply();if(key.equals("reconnect")&&!on&&a.player.guard.waiting)a.player.guard.stop("已停止重连");}
   });
   monitorToggle(controls,box);
  }
  boolean fire=a.cleanup!=null&&TvCleanup.supported(a);
  TextView detail=fire?label(a.cleanup.summary(),12,false):null;
  if(fire){
   CheckBox box=new CheckBox(a);box.setTextColor(a.mint);box.setText("打开熊猫TV时全局清理后台");
   box.setChecked(a.cleanup.enabled());
   box.setOnCheckedChangeListener((v,on)->{
    a.cleanup.enable(on);detail.setText(a.cleanup.summary());
   });
   monitorToggle(controls,box);
   TextView keep=btn("保留名单  ›",()->child(()->child(parent).performance()).keepApps());
   keep.setSingleLine(false);keep.setMinHeight(dp(39));flow(controls,keep,5);
   detail.setLineSpacing(dp(3),1);detail.setPadding(0,0,0,dp(3));flow(controls,detail,6);
  }
  monitorLayout("性能与网络",controls,data,278);
  show(884,540,false);controls.post(()->controls.getChildAt(0).requestFocus());
  Runnable update=new Runnable(){
   long wall=android.os.SystemClock.elapsedRealtime(),cpu=android.os.Process.getElapsedCpuTime();
   public void run(){
    if(!dialog.isShowing())return;
    long t=android.os.SystemClock.elapsedRealtime(),n=android.os.Process.getElapsedCpuTime();
    Runtime r=Runtime.getRuntime();
    long heap=(r.totalMemory()-r.freeMemory()+android.os.Debug.getNativeHeapAllocatedSize())/1048576;
    String usage=t-wall<500?"采集中":(100*(n-cpu)/(t-wall))+"%";
    StreamGuard g=a.player==null?null:a.player.guard;
    stats.setText(g==null?"等待播放":g.diagnostics());
    net.setText(g==null?"等待播放":g.parallelInfo()+"\n"+g.metrics()+"\n"+g.networkInfo());
    resource.setText((g==null?"":g.memoryInfo()+"\n")+"进程 CPU（单核 100%） "+usage+"   ·   Java 与原生堆 "+heap+" MiB");
    if(fire)detail.setText(a.cleanup.summary());
    wall=t;cpu=n;stats.postDelayed(this,2000);
   }
  };
  update.run();
 }
 void pad(){root.setPadding(dp(20),dp(14),dp(20),dp(16));}
 void input(){editSource(null);}
 void library(){
  pad();title(root,"我的节目源");
  ScrollView scroll=new ScrollView(a);space(root,scroll,8);
  LinearLayout list=layout(false);scroll.addView(list);
  TextView focus=null;
  for(Sources.Entry e:a.sources.entries){
   boolean current=e==a.sources.current();
   LinearLayout row=layout(true);a.add(list,row,46,5);
   TextView use=button(a,(current?"正在使用   ·   ":"")+e.name,current,()->{
    try{a.sources.use(e);dialog.dismiss();}catch(IllegalArgumentException ex){a.toast(ex.getMessage());}
   });
   use.setEllipsize(android.text.TextUtils.TruncateAt.END);slot(row,use,0);
   if(current)focus=use;
   row.addView(new View(a),dp(7),1);
   row.addView(btn("编辑",()->child(()->child(parent).library()).editSource(e)),dp(68),-1);
   row.addView(new View(a),dp(7),1);
   TextView del=btn("删除",()->new android.app.AlertDialog.Builder(a).setTitle("删除节目源？").setMessage(e.name)
    .setNegativeButton("取消",null).setPositiveButton("删除",(d,v)->{
     try{a.sources.remove(e);child(parent).library();}catch(IllegalArgumentException ex){a.toast(ex.getMessage());}
    }).show());
   del.setEnabled(!current);del.setAlpha(current?.38f:1);row.addView(del,dp(68),-1);
  }
  if(list.getChildCount()==0)a.add(list,label("保存订阅或直播链接后，可在这里切换。",14,false),48,0);
  TextView add=button(a,"＋ 添加节目源",true,()->child(()->child(parent).library()).editSource(null));
  a.add(root,add,42,9);show(584,324,false);(focus==null?add:focus).requestFocus();
 }
 EditText field(String hint,String text,boolean uri){
  EditText e=new EditText(a);e.setSingleLine();e.setInputType(uri?17:1);e.setHint(hint);e.setTextSize(15);
  e.setTextColor(light);e.setHintTextColor(a.muted);e.setBackground(a.bg(ink));e.setPadding(dp(12),0,dp(12),0);
  e.setText(text);a.add(root,e,42,8);return e;
 }
 void editSource(Sources.Entry old){
  pad();title(root,old==null?"添加节目源":"编辑节目源");
  EditText name=field("名称，例如家庭直播",old==null?"":old.name,false);
  EditText link=field("节目源链接   https://…",old==null?"":old.url,true);
  CheckBox direct=new CheckBox(a);direct.setText("单路直播地址（非频道列表）");direct.setTextColor(light);
  direct.setChecked(old!=null&&old.direct);a.add(root,direct,38,5);
  LinearLayout row=layout(true);a.add(root,row,42,7);
  slot(row,btn("返回列表",parent==null?()->new Sheets(a).library():this::leave),0);
  for(int i=0;i<2;i++){
   boolean use=i==1;
   slot(row,button(a,use?"保存并切换":"仅保存",use,()->{
    try{
     Sources.Entry saved=a.sources.save(old==null?"":old.id,name.getText().toString(),link.getText().toString(),direct.isChecked(),use);
     if(use){a.sources.use(saved);dialog.dismiss();}else leave();
    }catch(IllegalArgumentException ex){a.toast(ex.getMessage());}
   }),7);
  }
  show(570,268,true);name.requestFocus();
 }
 void observe(Runnable update){
  a.epg.onChange=update;
  dialog.setOnDismissListener(d->{if(a.epg.onChange==update)a.epg.onChange=null;if(a.settingsDialog==dialog)a.settingsDialog=null;a.full();});
 }
 void guideLibrary(){
  pad();title(root,"我的节目表源");
  GuideSources gs=a.epg.sources;
  ScrollView scroll=new ScrollView(a);space(root,scroll,8);
  LinearLayout list=layout(false);scroll.addView(list);
  TextView focus=null;
  for(Sources.Entry e:gs.entries){
   boolean active=e==gs.current();
   LinearLayout row=layout(true);a.add(list,row,44,5);
   TextView use=button(a,(active?"首选 · ":"")+e.name,active,()->{
    if(e!=gs.current())gs.select(e,a.epg.auto(),a.epg.backup());
    leave();
   });
   use.setEllipsize(android.text.TextUtils.TruncateAt.END);slot(row,use,0);
   if(active)focus=use;
   if(gs.builtin(e))continue;
   row.addView(btn("编辑",()->child(()->child(parent).guideLibrary()).editGuide(e)),dp(68),-1);
   if(!active)row.addView(btn("删除",()->new android.app.AlertDialog.Builder(a).setTitle("删除节目表源？").setMessage(e.name)
    .setNegativeButton("取消",null).setPositiveButton("删除",(d,v)->{
     try{gs.remove(e);child(parent).guideLibrary();}catch(IllegalArgumentException ex){a.toast(ex.getMessage());}
    }).show()),dp(68),-1);
  }
  LinearLayout bar=layout(true);a.add(root,bar,42,9);
  slot(bar,btn("返回设置",this::leave),0);
  slot(bar,button(a,"＋ 添加节目表源",true,()->child(()->child(parent).guideLibrary()).editGuide(null)),6);
  show(584,330,false);if(focus!=null)focus.requestFocus();
 }
 void editGuide(Sources.Entry old){
  pad();title(root,old==null?"添加节目表源":"编辑节目表源");
  EditText name=field("节目表名称",old==null?"":old.name,false);
  EditText link=field("XMLTV · https://…  支持 XML 或 XML.GZ",old==null?"":old.url,true);
  LinearLayout bar=layout(true);a.add(root,bar,42,12);
  slot(bar,btn("返回列表",this::leave),0);
  boolean active=old==a.epg.sources.current();
  for(int i=0;i<2;i++){
   boolean use=i==1;if(active&&!use)continue;
   slot(bar,button(a,active?"保存并更新":use?"保存并切换":"仅保存",use,()->{
    try{
     a.epg.sources.save(old==null?"":old.id,name.getText().toString(),link.getText().toString(),use);
     leave();
    }catch(IllegalArgumentException ex){a.toast(ex.getMessage());}
   }),6);
  }
  show(570,240,true);name.requestFocus();
 }
 void epgSettings(){
  pad();title(root,"节目表设置");
  Epg g=a.epg;ScrollView sv=new ScrollView(a);space(root,sv,5);LinearLayout l=layout(false);sv.addView(l);
  TextView summary=label("",13,false);a.add(l,summary,40,0);
  TextView sources=btn("首选节目表源   ·   "+g.sources.current().name+"    ›",()->child(()->child(parent).epgSettings()).guideLibrary());
  sources.setEllipsize(android.text.TextUtils.TruncateAt.END);a.add(l,sources,44,3);
  LinearLayout switches=layout(true);a.add(l,switches,41,2);
  CheckBox auto=new CheckBox(a),fallback=new CheckBox(a);
  auto.setText("自动更新");auto.setChecked(g.auto());fallback.setText("失败时切换备用源");fallback.setChecked(g.backup());
  slot(switches,auto,0);slot(switches,fallback,3);
  a.add(l,label("备用源补齐缺台   宝儿 EPG → epg.pw（跳过主源）",13,false),25,0);
  LinearLayout bar=layout(true);a.add(root,bar,40,6);
  slot(bar,btn("清除缓存",()->{g.clear();a.toast("已清除节目表缓存");}),0);
  slot(bar,btn("七天回看",()->{if(!a.channels.isEmpty())child(()->child(parent).epgSettings()).schedule(a.pos,1);}),6);
  slot(bar,button(a,"保存并更新",true,()->{
   try{g.sources.select(g.sources.current(),auto.isChecked(),fallback.isChecked());summary.setText("正在更新…");}
   catch(IllegalArgumentException ex){a.toast(ex.getMessage());}
  }),6);
  show(590,347,true);
  Runnable update=()->summary.setText(g.status()+"   ·   "+g.index.length()/1024+" KB   ·   支持回看 "+g.replayCount()+" 台");
  observe(update);update.run();
 }
 void replaySettings(int index,int day){
  Playlist.Channel ch=a.channels.get(index);
  pad();title(root,ch.name+" · 回看设置");
  a.add(root,label(ch.replayInfo(),13,false),26,4);
  EditText rule=field("服务商提供的回看网址或参数，留空恢复订阅",ch.custom,true);
  EditText days=field("保留天数（1 至 7）",String.valueOf(ch.customDays),false);
  days.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
  a.add(root,label("Unix 秒用 {start} 和 {end}，北京时间用 {startCN} 和 {endCN}。",12,false),26,4);
  a.add(root,label("以 ? 开头可追加参数。节目单不含录像，需直播服务商支持。",12,false),24,0);
  LinearLayout bar=layout(true);a.add(root,bar,40,6);
  slot(bar,btn("取消",this::leave),0);
  slot(bar,button(a,"保存",true,()->{
   try{
    String d=days.getText().toString();
    a.saveReplay(index,rule.getText().toString(),d.matches("[1-7]")?Integer.parseInt(d):0);
    leave();
   }catch(IllegalArgumentException ex){a.toast(ex.getMessage());}
  }),7);
  show(610,326,true);
 }
 void schedule(int i){schedule(i,0);}
 void schedule(int index,int offset){
  pad();title(root,a.channels.get(index).name+"  ·  七天回看");
  Epg g=a.epg;
  LinearLayout days=layout(true);a.add(root,days,36,6);
  ScrollView scroll=new ScrollView(a);space(root,scroll,6);LinearLayout rows=layout(false);scroll.addView(rows);
  TextView note=label("",12,false);a.add(root,note,25,3);
  int[] selected={offset};
  Runnable update=()->{
   if(index>=a.channels.size()||!dialog.isShowing())return;
   rows.removeAllViews();long now=System.currentTimeMillis(),begin=g.midnight()-selected[0]*Epg.DAY;
   int y=0;boolean replay=false;
   final int rowHeight=39,rowGap=12;
   for(Epg.Show s:g.schedule(index,selected[0])){
    if(s.start<begin||s.start>=begin+Epg.DAY)continue;
    boolean past=s.end<=now,live=!past&&s.start<=now,can=past&&a.channels.get(index).replay(s.start,s.end)!=null;
    replay|=can;
    if(live)y=Math.max(0,rows.getChildCount()-1)*(dp(rowHeight)+dp(rowGap));
    TextView b=button(a,g.clock.format(new Date(s.start))+(live?"     直播中    ":can?"     ▶ 回看    ":past?"     已播        ":"     预告        ")+s.title,live,()->{
     dialog.dismiss();if(live)a.play(index);else a.replay(index,s);
    });
    b.setGravity(Gravity.CENTER_VERTICAL);b.setPadding(dp(12),0,dp(8),0);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
    if(!live&&!can){b.setOnClickListener(null);b.setClickable(false);b.setTextColor(a.muted);}
    a.add(rows,b,rowHeight,rows.getChildCount()==0?0:rowGap);
   }
   if(rows.getChildCount()==0)a.add(rows,label(g.loading||g.historyBusy?"正在读取…":"该日期暂无节目记录",14,false),44,0);
   int top=y;scroll.post(()->scroll.scrollTo(0,top));
   note.setText((selected[0]>0?g.historyNote+"  ":"")+(replay?"选择标有 ▶ 的节目回看":a.channels.get(index).replayInfo()));
  };
  SimpleDateFormat fmt=new SimpleDateFormat("MM/dd",java.util.Locale.CHINA);fmt.setTimeZone(g.zone);
  for(int i=0;i<7;i++){
   int k=i;TextView day=button(a,i==0?"今天":i==1?"昨天":fmt.format(new Date(g.midnight()-i*Epg.DAY)),false,()->{
    selected[0]=k;
    for(int z=0;z<7;z++)days.getChildAt(z).setAlpha(z==k?1f:.62f);
    if(k>0)g.history();update.run();
   });slot(days,day,i==0?0:4);
  }
  LinearLayout bar=layout(true);a.add(root,bar,38,2);
  slot(bar,btn("节目表设置",()->child(()->child(parent).schedule(index,selected[0])).epgSettings()),0);
  slot(bar,btn("回看设置",()->child(()->child(parent).schedule(index,selected[0])).replaySettings(index,selected[0])),6);
  slot(bar,btn("刷新节目表",()->{if(selected[0]==0)g.refresh(true);else{g.historyAttempt=0;g.history();}update.run();}),6);
  slot(bar,button(a,"观看直播",true,()->{dialog.dismiss();a.play(index);}),6);
  show(650,420,false);observe(update);days.getChildAt(offset).performClick();days.getChildAt(offset).requestFocus();
 }
}
