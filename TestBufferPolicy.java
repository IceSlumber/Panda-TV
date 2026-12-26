package tv.lanbo;

public class TestBufferPolicy {
 public static void main(String[] args){
  BufferPolicy tiny=new BufferPolicy(true,true,true);
  BufferPolicy small=new BufferPolicy(true,true,false);
  BufferPolicy tv=new BufferPolicy(false,true,false);
  BufferPolicy phone=new BufferPolicy(false,false,false);
  int i=0;
  for(BufferPolicy b:new BufferPolicy[]{tiny,small,tv,phone}){
   b.reset(100);
   assert b.limit(100)==new int[]{6,8,10,16}[i];
   b.sample(2000,-1,true);b.sample(3500,.25,false);
   assert b.level==0;
   b.sample(5000,.4,true);b.sample(6500,.1,true);
   assert b.level==1;
   for(int j=0;j<6;j++)b.stress(7000+j);
   assert b.level==3 && b.limit(7010)==new int[]{8,16,22,24}[i++];
   assert b.target()==12;
   b.sample(53000,2,false);assert b.level==2;
   b.sample(54000,3,false);assert b.level==2;
   b.trim(55000);b.stress(55100);assert b.limit(56000)<=8;
   b.reset(60000);assert b.level==0&&b.stalls==0;
   assert b.limit(116000)==b.base;
  }
  int[] delays={500,1000,2000,4000,8000,15000,15000};
  for(int n=0;n<delays.length;n++)assert BufferPolicy.delay(n)==delays[n];
  assert BufferPolicy.archiveOrFile("https://example.org/a.MP4?auth=1");
  assert !BufferPolicy.archiveOrFile("https://example.org/a.m3u8");
  java.util.List<Playlist.Channel> list=new java.util.ArrayList<>();
  list.add(new Playlist.Channel("A 4K","https://example.org/uhd","4K"));
  list.add(new Playlist.Channel("A+","https://example.org/plus","HD"));
  assert Playlist.hdIndex(list,list.get(0))==-1;
  list.add(new Playlist.Channel("A高清","https://example.org/hd","HD"));
  assert Playlist.hdIndex(list,list.get(0))==2;
  list.add(new Playlist.Channel("A","https://example.org/alt","HD"));
  assert Playlist.hdIndex(list,list.get(0))==-1;
  System.out.println("Buffer tiers, backoff, recovery and memory pressure OK");
 }
}
