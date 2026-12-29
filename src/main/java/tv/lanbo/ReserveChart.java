package tv.lanbo;

import android.graphics.*;
import android.view.View;
import java.util.List;
import java.util.Locale;

final class ReserveChart extends View {
 private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final Path line=new Path(),area=new Path();
 private final float density;
 private float[] xs=new float[64],ys=new float[64];
 private Shader wash,stroke;
 private List<PlaybackTrace.Point> points;
 private long end;
 private double low,high;
 private int goal;
 private final String[] ticks=new String[3];
 String range="";
 ReserveChart(Main a){
  super(a);density=getResources().getDisplayMetrics().density;
  pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
  pen.setTextSize(10.5f*density);pen.setTextAlign(Paint.Align.RIGHT);
 }
 void update(List<PlaybackTrace.Point> samples,long now,int target){
  points=samples;end=now;goal=target;
  double min=Double.MAX_VALUE,max=-1;
  for(PlaybackTrace.Point p:points){
   double v=p.values[1];
   if(v>=0&&!Double.isInfinite(v)){min=Math.min(min,v);max=Math.max(max,v);}
  }
  range=max<0?"等待采样":"最低 "+StreamGuard.precise(min," 秒")+"    最高 "+StreamGuard.precise(max," 秒");
  if(max<0){min=0;max=0;}
  double pad=Math.max(.25,(max-min)*.12);
  low=Math.max(0,Math.floor((min-pad)*2)/2);high=Math.ceil((max+pad)*2)/2;
  if(high-low<1)high=low+1;
  for(int i=0;i<3;i++)ticks[i]=String.format(Locale.ROOT,"%.2f",low+(high-low)*i/2);
  if(xs.length<samples.size()){xs=new float[samples.size()*2];ys=new float[xs.length];}
  invalidate();
 }
 @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
  if(w<=0||h<=0)return;
  wash=new LinearGradient(0,0,0,h,new int[]{0x8540f8ce,0x3822cbbd,0x021092b5},null,Shader.TileMode.CLAMP);
  stroke=new LinearGradient(0,0,w,0,0xff42bfff,0xff69ffcc,Shader.TileMode.CLAMP);
 }
 private float y(double value){
  return (float)(8*density+(getHeight()-16*density)*(high-value)/(high-low));
 }
 // Harmonic means give a shared tangent at each sample, zero at local extrema.
 private float tangent(int i,int n){
  if(i==0||i==n-1)return 0;
  float a=(ys[i]-ys[i-1])/(xs[i]-xs[i-1]),b=(ys[i+1]-ys[i])/(xs[i+1]-xs[i]);
  return a*b<=0?0:2*a*b/(a+b);
 }
 private void segment(Canvas c,int n){
  if(n==0)return;
  if(n==1){pen.setColor(0xff67edd2);c.drawCircle(xs[0],ys[0],1.8f*density,pen);return;}
  line.rewind();line.moveTo(xs[0],ys[0]);
  float m=0;
  for(int i=1;i<n;i++){
   float d=(xs[i]-xs[i-1])/3,next=tangent(i,n);
   line.cubicTo(xs[i-1]+d,ys[i-1]+m*d,xs[i]-d,ys[i]-next*d,xs[i],ys[i]);
   m=next;
  }
  area.set(line);area.lineTo(xs[n-1],getHeight());area.lineTo(xs[0],getHeight());area.close();
  pen.setColor(Color.WHITE);pen.setShader(wash);c.drawPath(area,pen);
  pen.setStyle(Paint.Style.STROKE);pen.setShader(stroke);pen.setStrokeWidth(2*density);c.drawPath(line,pen);
  pen.setShader(null);pen.setStyle(Paint.Style.FILL);
 }
 @Override protected void onDraw(Canvas c){
  if(points==null)return;
  float left=pen.measureText(ticks[2])+9*density,right=getWidth()-8*density;
  if(right<=left||getHeight()<=16*density)return;
  pen.setStrokeWidth(.7f*density);
  for(int i=0;i<3;i++){
   float yy=y(low+(high-low)*i/2);
   pen.setColor(0xff95b4c9);c.drawText(ticks[i],left-8*density,yy+3.5f*density,pen);
   pen.setColor(0x424c7693);c.drawLine(left,yy,right,yy,pen);
  }
  pen.setColor(0x304b819c);
  for(int i=0;i<=4;i++){
   float x=left+(right-left)*i/4;c.drawLine(x,y(high),x,y(low),pen);
  }
  int n=0;long previous=0;
  for(PlaybackTrace.Point p:points){
   double v=p.values[1];float x=right-(right-left)*(end-p.time)/60000f;
   boolean valid=v>=0&&!Double.isInfinite(v)&&x>=left&&x<=right;
   if(!valid||n>0&&(p.time-previous>3500||x<=xs[n-1])){segment(c,n);n=0;}
   if(!valid)continue;
   xs[n]=x;ys[n++]=y(v);previous=p.time;
  }
  segment(c,n);
  if(goal>0&&goal>=low&&goal<=high){
   pen.setColor(0xd9ffcf85);pen.setStrokeWidth(density);
   for(float x=left;x<right;x+=9*density)c.drawLine(x,y(goal),x+4*density,y(goal),pen);
  }
  if(n>0&&end-previous<4000){
   float x=xs[n-1],yy=ys[n-1];
   pen.setColor(0x3664ffcb);c.drawCircle(x,yy,7*density,pen);
   pen.setColor(0xff6affd2);c.drawCircle(x,yy,3.8f*density,pen);
   pen.setColor(0xffffffff);c.drawCircle(x,yy,2*density,pen);
  }
 }
}
