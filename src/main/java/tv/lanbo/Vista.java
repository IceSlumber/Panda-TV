package tv.lanbo;
import android.graphics.*;
import android.view.View;
final class Vista extends View {
 final Main a;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 Vista(Main m){super(m);a=m;}
 void ridge(Canvas c,int color,float... points){
  Path p=new Path();p.moveTo(0,100);
  for(int i=0;i<points.length;i+=2)p.lineTo(points[i],points[i+1]);
  p.lineTo(180,100);p.close();paint.setColor(color);c.drawPath(p,paint);
 }
 protected void onDraw(Canvas c){
  float r=new float[]{a.ratio,a.root.getWidth()/(float)Math.max(a.root.getHeight(),1),16f/9,4f/3,1,21f/9}[a.aspect()];
  float h=Math.min(getHeight()*.82f,getWidth()/r),w=h*r;
  c.save();c.translate((getWidth()-w)/2,(getHeight()-h)/2);c.scale(w/180,h/100);
  Path clip=new Path();clip.addRoundRect(0,0,180,100,13,13,Path.Direction.CW);c.clipPath(clip);
  paint.setShader(new LinearGradient(0,0,0,82,new int[]{0xff0b758f,0xff52d6d1,0xffffdfac},null,Shader.TileMode.CLAMP));
  c.drawRect(0,0,180,100,paint);paint.setShader(null);paint.setColor(0xfffff0bc);c.drawCircle(123,37,15,paint);
  ridge(c,0xff58abab,0,50,18,45,32,48,67,24,79,37,88,39,112,58,139,47,152,39,180,35);
  ridge(c,0xff26788d,0,36,14,43,41,25,66,51,76,47,102,61,125,62,170,38,180,41);
  paint.setColor(0xff73ded2);c.drawRect(0,65,180,100,paint);
  paint.setColor(0xffc9f7da);for(int i=0;i<6;i++)c.drawRoundRect(114-i*3,67+i*4,130+i*3,68+i*4,1,1,paint);
  ridge(c,0xff114556,0,37,17,47,34,51,66,70,104,81,73,92,180,93);
  ridge(c,0xff0b313e,0,75,22,77,43,84,87,92,117,82,131,77,152,69,180,53);
  c.restore();
 }
}
