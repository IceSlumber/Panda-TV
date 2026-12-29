package tv.lanbo;

import android.content.res.ColorStateList;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;

// Build only the visible hour rows. All programme data comes from the active EPG.
final class HourGuide extends BaseAdapter {
 final Main a;
 final Sheets sheet;
 final ListView list;
 final TextView note;
 final ArrayList<Hour> hours=new ArrayList<>();
 final ArrayList<Entry> visible=new ArrayList<>();
 long day;
 int current;
 static class Entry {
  final int hour,index;
  final ArrayList<Epg.Show> shows=new ArrayList<>(1);
  final Playlist.Channel channel;
  Entry(int h,int i,Playlist.Channel c){hour=h;index=i;channel=c;}
 }
 static final class Hour extends Entry {
  final ArrayList<Entry> rows=new ArrayList<>();
  boolean expanded;
  int position,programs;
  Hour(int h){super(h,-1,null);}
 }
 HourGuide(Main main){
  a=main;sheet=new Sheets(a);list=new ListView(a);
  note=sheet.label("",12,false);
 }
 void open(){
  sheet.pad();
  LinearLayout head=sheet.layout(true);
  sheet.slot(head,sheet.label("节目预告  ·  今天",20,true),0);
  head.addView(sheet.btn("当前时段",()->jump(current)),a.dp(94),-1);
  head.addView(sheet.btn("刷新",()->{a.epg.refresh(true);summary();}),a.dp(66),-1);
  head.addView(sheet.btn("关闭",sheet::leave),a.dp(66),-1);
  a.add(sheet.root,head,36,0);a.add(sheet.root,note,28,2);
  list.setDivider(null);list.setSelector(android.R.color.transparent);
  list.setAdapter(this);sheet.space(sheet.root,list,4);
  list.setOnItemClickListener((parent,v,pos,id)->{
   Entry e=getItem(pos);
   if(e instanceof Hour){
    Hour h=(Hour)e;
    if(h.rows.isEmpty()){a.toast("该时段暂无节目预告");return;}
    int top=v.getTop();
    h.expanded=!h.expanded;flatten();
    if(h.expanded)top=Math.min(top,Math.max(0,list.getHeight()-a.dp(136)));
    list.setSelectionFromTop(pos,top);
   }else if(e.index<a.channels.size()&&a.channels.get(e.index)==e.channel){
    sheet.dialog.dismiss();a.play(e.index);
   }else refresh();
  });
  list.setOnKeyListener((v,key,event)->{
   int pos=list.getSelectedItemPosition();
   if(event.getAction()!=KeyEvent.ACTION_DOWN||pos<0||pos>=getCount())return false;
   Entry e=getItem(pos);
   if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
    jump(e.hour+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1));return true;
   }
   return false;
  });
  a.add(sheet.root,sheet.label("上下浏览   ·   左右跳至相邻小时   ·   确定展开或收起   ·   选择频道看直播",12,false),24,4);
  sheet.show(720,450,false);
  sheet.observe(this::refresh);
  list.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
   public void onViewAttachedToWindow(View v){}
   public void onViewDetachedFromWindow(View v){list.removeCallbacks(tick);}
  });
  refresh();
  if(a.epg.rows.isEmpty()&&!a.epg.loading&&a.epg.auto())a.epg.refresh(false);
 }
 void jump(int h){
  list.requestFocus();
  list.setSelectionFromTop(hours.get(Math.max(0,Math.min(23,h))).position,a.dp(44));
 }
 void summary(){
  Hour h=hours.get(current);
  note.setText(a.epg.loading?"正在更新节目表…":a.epg.rows.isEmpty()?"暂无节目表，请刷新或检查节目表源":
    "当前时段   "+time(current)+"   ·   "+h.rows.size()+" 个频道   ·   "+h.programs+" 档节目     按频道排列");
 }
 String time(int h){return (h<10?"0":"")+h+":00";}
 void refresh(){
  if(!sheet.dialog.isShowing())return;
  long midnight=a.epg.midnight();
  int now=(int)Math.max(0,Math.min(23,(System.currentTimeMillis()-midnight)/Epg.HOUR));
  boolean reset=day!=midnight;
  int first=list.getFirstVisiblePosition();
  Entry anchor=first>=0&&first<getCount()?getItem(first):null;
  int top=list.getChildCount()==0?0:list.getChildAt(0).getTop();
  int pos=list.getSelectedItemPosition();
  Entry selected=pos>=0&&pos<getCount()?getItem(pos):null;
  day=midnight;current=now;
  for(int i=0;i<24;i++){
   Hour h=new Hour(i);
   if(hours.size()==i)hours.add(h);
   else{h.expanded=!reset&&hours.get(i).expanded;hours.set(i,h);}
  }
  for(int i=0;i<a.channels.size();i++){
   for(Epg.Show show:a.epg.row(i)){
    if(show.end<=day||show.start>=day+Epg.DAY||show.end<=show.start||TextUtils.isEmpty(show.title))continue;
    // Half-open intervals include ongoing programmes but exclude ones ending on the hour.
    int firstHour=(int)((Math.max(day,show.start)-day)/Epg.HOUR);
    for(int k=firstHour;k<24&&day+k*Epg.HOUR<show.end;k++){
     Hour h=hours.get(k);
     int count=h.rows.size();
     Entry row=count==0?null:h.rows.get(count-1);
     if(row==null||row.index!=i){
      row=new Entry(k,i,a.channels.get(i));
      h.rows.add(row);
     }
     row.shows.add(show);
     h.programs++;
    }
   }
  }
  for(Hour h:hours)for(Entry row:h.rows)if(row.shows.size()>1)
   Collections.sort(row.shows,(x,y)->Long.compare(x.start,y.start));
  flatten();summary();
  if(reset)jump(current);
  else if(selected!=null){
   View row=list.getChildAt(pos-first);
   list.setSelectionFromTop(find(selected),row==null?0:row.getTop());
  }else if(anchor!=null)list.setSelectionFromTop(find(anchor),top);
  list.removeCallbacks(tick);
  list.postDelayed(tick,Math.max(1000,day+(current+1)*Epg.HOUR-System.currentTimeMillis()+100));
 }
 final Runnable tick=this::refresh;
 int find(Entry e){
  Hour h=hours.get(e.hour);
  if(e.channel!=null&&h.expanded)for(int i=0;i<h.rows.size();i++){
   Entry item=h.rows.get(i);
   if(item.index==e.index&&item.channel==e.channel)return h.position+1+i;
  }
  return h.position;
 }
 void flatten(){
  visible.clear();
  for(Hour h:hours){
   h.position=visible.size();visible.add(h);
   if(h.expanded)visible.addAll(h.rows);
  }
  notifyDataSetChanged();
 }
 public int getCount(){return visible.size();}
 public Entry getItem(int pos){return visible.get(pos);}
 public long getItemId(int pos){return pos;}
 public int getViewTypeCount(){return 2;}
 public int getItemViewType(int pos){return getItem(pos) instanceof Hour?0:1;}
 public View getView(int pos,View old,ViewGroup parent){
  Entry e=getItem(pos);boolean group=e instanceof Hour;
  LinearLayout row=(LinearLayout)old;
  if(row==null){
   row=group?sheet.layout(true):new LinearLayout(a){
    final android.graphics.Paint rule=new android.graphics.Paint();
    { setGravity(Gravity.CENTER_VERTICAL);rule.setColor(0xff385368); }
    @Override protected void dispatchDraw(android.graphics.Canvas canvas){
     super.dispatchDraw(canvas);
     int y=getHeight()-a.dp(3);
     canvas.drawRect(a.dp(18),y,getWidth()-a.dp(10),y+1,rule);
    }
   };
   row.setLayoutParams(new AbsListView.LayoutParams(-1,group?a.dp(51):-2));
   LinearLayout card=sheet.layout(true);card.setBaselineAligned(false);card.setPadding(a.dp(12),0,a.dp(10),0);
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,group?-1:-2);lp.bottomMargin=a.dp(6);
   if(!group){
    lp.leftMargin=a.dp(8);card.setMinimumHeight(a.dp(44));
    card.setPadding(a.dp(10),a.dp(8),a.dp(10),a.dp(8));
   }
   row.addView(card,lp);card.setDuplicateParentStateEnabled(true);
   StateListDrawable bg=new StateListDrawable();
   bg.addState(new int[]{android.R.attr.state_selected},a.bg(a.mint));
   bg.addState(new int[]{android.R.attr.state_pressed},a.bg(a.mint));
   bg.addState(new int[]{android.R.attr.state_activated},a.bg(0xff18534f));
   bg.addState(new int[]{},a.bg(group?0xff203d55:0xff142e43));
   card.setBackground(bg);
   for(int i=0;i<3;i++){
    TextView t=sheet.label("",group?15:13,i==0);
    if(group){t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);}
    else{t.setLineSpacing(a.dp(3),1);t.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);}
    t.setDuplicateParentStateEnabled(true);
    t.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_selected},{android.R.attr.state_pressed},{}},
      new int[]{a.navy,a.navy,i==0?a.mint:0xffecf6ff}));
    if(group){
     if(i==2)sheet.slot(card,t,4);else card.addView(t,a.dp(i==0?158:82),-1);
    }else if(i==0)card.addView(t,a.dp(36),-2);
    else{
     LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-2,i==1?1f:3.4f);
     if(i==2)cell.leftMargin=a.dp(12);
     card.addView(t,cell);
    }
   }
  }
  row.setActivated(group&&e.hour==current);
  LinearLayout card=(LinearLayout)row.getChildAt(0);
  TextView left=(TextView)card.getChildAt(0),middle=(TextView)card.getChildAt(1),right=(TextView)card.getChildAt(2);
  if(group){
   Hour h=(Hour)e;
   left.setText((h.expanded?"▾   ":"▸   ")+time(h.hour)+" – "+time(h.hour).replace(":00",":59"));
   middle.setText(h.hour==current?"当前时段":"");
   right.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
   right.setText(h.rows.isEmpty()?"暂无预告":h.rows.size()+" 台    "+h.programs+" 档节目");
  }else{
   left.setText(Integer.toString(e.index+1));
   middle.setText(e.channel.name);
   android.text.SpannableStringBuilder text=new android.text.SpannableStringBuilder();
   long start=day+e.hour*Epg.HOUR;
   for(Epg.Show show:e.shows){
    if(text.length()>0)text.append("　　");
    int from=text.length();
    text.append(a.epg.clock.format(new Date(Math.max(start,show.start))));
    if(show.start<start)text.append(" 续");
    text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),from,text.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    text.append("\u00a0").append(show.title);
   }
   right.setText(text);
  }
  return row;
 }
}
