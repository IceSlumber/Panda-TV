package tv.lanbo;

import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import java.util.Date;
import java.util.Locale;

final class PlaybackBar extends View {
 final Main a;
 final TextPaint pen=new TextPaint(Paint.ANTI_ALIAS_FLAG);
 final Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
 final int aqua=0xff5cf2d4,soft=0xffb3cbdd,white=0xfff6fbff;
 String status="";
 boolean live;
 float unit;
 final Runnable fade=()->animate().alpha(0f).translationY(unit*7).setDuration(220).withEndAction(()->setVisibility(GONE)).start();
 PlaybackBar(Main m){super(m);a=m;setVisibility(GONE);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
 void dismiss(){
  removeCallbacks(fade);animate().cancel();setVisibility(GONE);
 }
 void display(String label,boolean timed){
  removeCallbacks(fade);animate().cancel();
  live=timed;status=label;
  if(getVisibility()!=VISIBLE){
   setTranslationY(a.dp(8));setAlpha(0);setVisibility(VISIBLE);
  }
  animate().translationY(0).alpha(1).setDuration(170).start();
  invalidate();if(timed)postDelayed(fade,3800);
 }
 @Override protected void onMeasure(int w,int h){
  int width=MeasureSpec.getSize(w),height=MeasureSpec.getSize(h);
  unit=Math.min(width/900f,height/430f);
  // Keep the whole card above the overscan area, without scaling the video.
  int bottom=a.guide.television?Math.max(Math.round(unit*16),Math.round(height*.055f)):Math.round(unit*16);
  setMeasuredDimension(width,Math.round(unit*86)+bottom);
 }
 void text(Canvas c,String s,float x,float y,float max,float size,int color,boolean bold){
  pen.setTypeface(bold?medium:Typeface.DEFAULT);pen.setTextSize(size);pen.setColor(color);
  String line=s.replace('\n',' ').replace('\r',' ').trim();
  float measured=pen.measureText(line);
  if(measured>max)pen.setTextSize(Math.max(size*.87f,size*max/measured));
  // Coordinates denote the centre of the line rather than its baseline.
  float baseline=y-(pen.ascent()+pen.descent())*.5f;
  c.drawText(TextUtils.ellipsize(line,pen,max,TextUtils.TruncateAt.END).toString(),x,baseline,pen);
 }
 void rect(Canvas c,float x,float y,float w,float h,float radius,int color){
  pen.setColor(color);c.drawRoundRect(x,y,x+w,y+h,radius,radius,pen);
 }
 void dot(Canvas c,float x,float y,float r,int color){pen.setColor(color);c.drawCircle(x,y,r,pen);}
 @Override protected void onDraw(Canvas c){
  if(unit<=0)return;
  c.save();c.scale(unit,unit);
  float sw=getWidth()/unit,w=Math.min(560,sw*.60f);
  c.translate((sw-w)/2,8);
  pen.setShader(new LinearGradient(0,0,w,78,new int[]{0xf3103043,0xf0071729,0xf2102437},null,Shader.TileMode.CLAMP));
  c.drawRoundRect(0,0,w,78,15,15,pen);pen.setShader(null);
  pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(.9f);
  rect(c,0,0,w,78,15,0x66c4eaff);
  pen.setStyle(Paint.Style.FILL);
  if(a.channels.isEmpty()||a.busy||a.pos>=a.channels.size()){
   text(c,status,24,39,w-48,18,white,true);c.restore();return;
  }
  String name=a.channels.get(a.pos).name;
  String number=String.format(Locale.US,"%02d",a.pos+1);
  float left=number.length()<=2?66:88;
  text(c,number,18,39,left-21,number.length()<=2?31:number.length()<=3?26:19,aqua,true);
  float split=left+118;
  text(c,name,left,26,split-left-10,18,white,true);
  int signal=live?aqua:status.contains("失败")?0xffff9579:0xffffcc75;
  dot(c,left+4,54,3.6f,signal);
  text(c,live?(a.replaying==null?"直播":"回看"):status,left+15,54,split-left-21,13,signal,true);
  rect(c,split,15,1,48,.5f,0x36c4d9e7);

  long now=System.currentTimeMillis();Epg.Show current=null,next=null;
  for(Epg.Show s:a.epg.row(a.pos)){
   if(s.start<=now&&s.end>now)current=s;
   if(s.start>now){next=s;break;}
  }
  float x=split+18,width=w-x-18;
  boolean error=status.contains("失败")||status.equals("播放结束");
  if(a.replaying!=null){current=a.replaying;next=null;}
  String title=error?"左键重试 · 确定选台":current==null?(a.epg.loading?"正在获取节目表":"暂无节目单"):current.title;
  text(c,title,x,next!=null&&!error?26:39,width,19,white,true);
  if(next!=null&&!error){
   text(c,"下档  "+a.epg.clock.format(new Date(next.start)),x,54,89,14,aqua,true);
   text(c,next.title,x+91,54,width-91,15,soft,false);
  }
  setContentDescription(name+" "+(live?(a.replaying==null?"直播":"回看"):status)+" "+title+(next==null?"":" 下档 "+next.title));
  c.restore();if(!live)postInvalidateDelayed(15000);
 }
}
