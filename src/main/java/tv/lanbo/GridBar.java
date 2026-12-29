package tv.lanbo;

import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

final class GridBar extends LinearLayout {
 final Guide guide;
 final Main a;
 final int width,height,grid;
 final TextView pageLabel;
 final TextView[] actions=new TextView[7];
 int last=1;
 final boolean compact,iconsOnly;

 GridBar(Guide g,int w,int h,int span){
  super(g.a);guide=g;a=g.a;width=w;height=h;grid=span;
  compact=grid<a.dp(875);iconsOnly=grid<a.dp(570);
  setGravity(Gravity.CENTER_VERTICAL);
  int gap=a.dp(compact?4:7);
  TextView title=a.label(iconsOnly?"":compact?"频道速览":"频道速览   ·   "+a.channels.size()+" 台",compact?15:17,0xffeaf7ff);
  title.setTypeface(Typeface.DEFAULT_BOLD);title.setSingleLine();
  icon(title,7,a.mint);title.setPadding(gap,0,0,0);
  addView(title,new LayoutParams(0,-1,1));
  LinearLayout pager=new LinearLayout(a);pager.setGravity(Gravity.CENTER_VERTICAL);
  pager.setBackground(pill(0xff081b2b,0xff2a475c));
  pager.setPadding(a.dp(2),0,a.dp(2),0);
  addView(pager,-2,a.dp(36));
  pager.addView(action(0,"上一页",()->g.turn(-1)),a.dp(compact?38:83),a.dp(32));
  pageLabel=a.label("",13,a.mint);pageLabel.setGravity(Gravity.CENTER);pageLabel.setSingleLine();
  pageLabel.setTypeface(Typeface.DEFAULT_BOLD);
  if(android.os.Build.VERSION.SDK_INT>=26)pageLabel.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
  pager.addView(pageLabel,a.dp(compact?54:72),-1);
  pager.addView(action(1,"下一页",()->g.turn(1)),a.dp(compact?38:83),a.dp(32));
  for(int i=2;i<7;i++){
   int n=i;
   TextView b=action(i,new String[]{"节目预告","七天回看","刷新截图","设置","返回"}[i-2],()->{
    switch(n){
     case 2:new HourGuide(a).open();break;
     case 3:a.epg.dialog(g.page*9+g.cursor);break;
     case 4:for(int j=0;j<g.count;j++)g.cache.remove(g.tiles[j].cacheKey);
            g.open(g.page*9+g.cursor);break;
     case 5:a.settings();break;
     case 6:g.close();break;
    }
   });
   LayoutParams lp=new LayoutParams(a.dp(iconsOnly?36:compact?68:i<5?100:74),a.dp(34));
   lp.leftMargin=i==2?gap*2:gap;
   addView(b,lp);
  }
 }
 void enter(){actions[last].requestFocus();}
 GradientDrawable pill(int fill,int border){
  GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(a.dp(20));bg.setColor(fill);
  if(border!=0)bg.setStroke(a.dp(1),border);
  return bg;
 }
 void icon(TextView b,int i,int color){
  Symbol mark=new Symbol(i,color);int size=a.dp(i==7?20:16);
  mark.setBounds(0,0,size,size);
  b.setCompoundDrawables(i==1?null:mark,null,i==1?mark:null,null);
  b.setCompoundDrawablePadding(a.dp(5));
 }
 TextView action(int i,String label,Runnable click){
  boolean symbolOnly=iconsOnly||compact&&i<2;
  TextView b=a.label(symbolOnly?"":compact&&i==4?"刷新":compact&&i==3?"回看":compact&&i==2?"预告":label,13,0xffe1effb);
  actions[i]=b;b.setContentDescription(label);b.setSingleLine();b.setFocusable(true);
  b.setGravity(Gravity.CENTER);b.setTypeface(Typeface.create("sans-serif-medium",0));
  if(!symbolOnly)b.setPadding(a.dp(7),0,a.dp(7),0);
  b.setOnClickListener(v->click.run());
  b.setOnKeyListener((v,key,e)->{
   // Dispatch OK before a queued D-pad event can reach the tiles behind a dialog.
   if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER){
    if(e.getAction()==KeyEvent.ACTION_DOWN){if(e.getRepeatCount()==0)b.setPressed(true);}
    else if(e.getAction()==KeyEvent.ACTION_UP){
     boolean pressed=b.isPressed();b.setPressed(false);
     if(pressed&&!e.isCanceled())b.performClick();
    }
    return true;
   }
   if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;
   if(key==KeyEvent.KEYCODE_DPAD_DOWN){guide.tiles[guide.cursor].requestFocus();return true;}
   if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
    int next=i+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
    if(next>=0&&next<actions.length)actions[next].requestFocus();
    return true;
   }
   return key==KeyEvent.KEYCODE_DPAD_UP;
  });
  View.OnFocusChangeListener style=(v,on)->{
   if(on)last=i;
   int color=on?a.navy:0xffe1effb;
   b.setTextColor(color);
   b.setBackground(pill(on?a.mint:i<2?Color.TRANSPARENT:0xff1a344a,on?0xffbcfff2:i<2?0:0xff304e64));
   if(symbolOnly){
    Symbol mark=new Symbol(i,color);mark.setBounds(0,0,a.dp(16),a.dp(16));
    b.setCompoundDrawables(mark,null,null,null);
    int inset=a.dp(i<2?11:10);b.setPadding(inset,0,0,0);
   }else icon(b,i,color);
  };
  b.setOnFocusChangeListener(style);style.onFocusChange(b,false);
  return b;
 }
 static final class Symbol extends Drawable {
  final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
  final int kind;
  Symbol(int i,int color){
   kind=i==2?6:i>=3&&i<=6?i-1:i;pen.setColor(color);pen.setStyle(Paint.Style.STROKE);
   pen.setStrokeWidth(2);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
  }
  public void draw(Canvas c){
   c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);
   switch(kind){
    case 0:case 1:
     if(kind==1)c.scale(-1,1,12,12);
     c.drawLine(15,5,8,12,pen);c.drawLine(8,12,15,19,pen);break;
    case 2:
     c.drawCircle(12,12,9,pen);c.drawLine(12,7,12,12,pen);c.drawLine(12,12,16,14,pen);break;
    case 3:
     c.drawArc(4,4,20,20,-45,290,false,pen);
     c.drawLine(18,3,18,8,pen);c.drawLine(13,8,18,8,pen);break;
    case 4:
     for(int y=5;y<=19;y+=7){
      int x=y==12?16:8;
      c.drawLine(3,y,x-2,y,pen);c.drawLine(x+2,y,21,y,pen);c.drawCircle(x,y,2,pen);
     }break;
    case 5:
     c.drawLine(3,11,9,5,pen);c.drawLine(3,11,9,17,pen);
     c.drawLine(3,11,16,11,pen);c.drawArc(12,11,20,19,-90,180,false,pen);break;
    case 6:
     c.drawRoundRect(3,5,21,21,3,3,pen);c.drawLine(3,10,21,10,pen);
     c.drawLine(8,3,8,7,pen);c.drawLine(16,3,16,7,pen);
     c.drawLine(8,15,16,15,pen);break;
    default:
     pen.setStyle(Paint.Style.FILL);
     for(int y=2;y<=18;y+=8)for(int x=2;x<=18;x+=8)c.drawRoundRect(x,y,x+5,y+5,1,1,pen);
   }
   c.restore();
  }
  public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  public void setAlpha(int alpha){pen.setAlpha(alpha);}
  public void setColorFilter(ColorFilter f){pen.setColorFilter(f);}
 }
}
