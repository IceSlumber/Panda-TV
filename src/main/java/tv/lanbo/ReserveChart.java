package tv.lanbo;

import android.graphics.*;
import android.view.View;
import java.util.List;

final class ReserveChart extends View {
 final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
 final Path path=new Path();
 final float density;
 List<PlaybackTrace.Point> points;
 long end;
 double low,high;
 int goal;
 String range="";
 ReserveChart(Main a){super(a);density=getResources().getDisplayMetrics().density;}
 void update(List<PlaybackTrace.Point> samples,long now,int target){
  points=samples;end=now;goal=target;
  double min=Double.MAX_VALUE,max=-1;
  for(PlaybackTrace.Point p:points){
   double v=p.values[1];
   if(v>=0){min=Math.min(min,v);max=Math.max(max,v);}
  }
  if(max<0){low=0;high=1;range="等待采样";}
  else{
   double pad=Math.max(.05,(max-min)*.12);
   low=Math.max(0,min-pad);high=max+pad;
   range=StreamGuard.precise(low,"")+" – "+StreamGuard.precise(high," 秒");
  }
  invalidate();
 }
 float y(double v){return (float)(3*density+(getHeight()-6*density)*(high-v)/(high-low));}
 @Override protected void onDraw(Canvas c){
  if(points==null)return;
  pen.setStrokeWidth(density);pen.setColor(0xff294358);
  for(int i=0;i<=2;i++){float line=y(low+(high-low)*i/2);c.drawLine(0,line,getWidth(),line,pen);}
  if(goal>0&&goal>=low&&goal<=high){
   pen.setColor(0xffffcf85);
   for(float x=0;x<getWidth();x+=9*density)c.drawLine(x,y(goal),x+4*density,y(goal),pen);
  }
  path.rewind();long previous=0;float x=0,line=0;
  for(PlaybackTrace.Point p:points){
   if(p.values[1]<0){previous=0;continue;}
   x=(getWidth()-6*density)*(1-(end-p.time)/60000f)+3*density;line=y(p.values[1]);
   if(previous==0||p.time-previous>3500)path.moveTo(x,line);else path.lineTo(x,line);
   previous=p.time;
  }
  pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.7f*density);pen.setColor(0xff62efd0);
  c.drawPath(path,pen);pen.setStyle(Paint.Style.FILL);
  if(previous!=0&&end-previous<4000)c.drawCircle(x,line,2.7f*density,pen);
 }
}
