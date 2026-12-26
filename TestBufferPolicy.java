package tv.lanbo;

public class TestBufferPolicy {
 static void checkUhdReserve(){
  String live="https://example.org/live?key=demo";
  assert BufferPolicy.boundedHttp(live,true,false);
  assert BufferPolicy.boundedHttp("http://example.org/stream",true,false);
  assert !BufferPolicy.boundedHttp(live,true,true);
  assert !BufferPolicy.boundedHttp(live,false,false);
  assert !BufferPolicy.boundedHttp("rtsp://example.org/stream",true,false);
  assert !BufferPolicy.boundedHttp("http://example.org/v.mp4?x=1",true,false);
  BufferPolicy rich=new BufferPolicy(false,false,false,true);
  rich.reset(0);
  rich.observe(3840,2160,-1);
  assert rich.ahead()==8&&rich.limit(0)==32;
  rich.observe(3840,2160,35000000);
  assert rich.ahead()==12&&rich.limit(3000)==56;
  assert rich.recoveryWait().equals("0.65");
  // Check capacity for a 10.85 s gap at 35 Mbps with six percent overhead.
  double rate=35000000*1.06/8;
  assert Math.min(rich.ahead(),rich.limit(3000)*1048576/rate)>10.85;
  rich.stress(20000);
  assert rich.limit(20000)==56&&rich.recoveryWait().equals("1.8");
  rich.trim(21000);
  assert rich.limit(21001)==8;
  rich.reset(22000);
  rich.observe(3840,2160,35000000);
  rich.level=1;
  assert rich.recoveryWait().equals("0.65")&&rich.limit(22000)==8;
  rich.reset(90000);rich.observe(1920,1080,6000000);
  assert rich.limit(90000)==16&&rich.ahead()==6;
  for(BufferPolicy b:new BufferPolicy[]{new BufferPolicy(true,true,true,true),
    new BufferPolicy(true,true,false,true),new BufferPolicy(false,true,false,true),
    new BufferPolicy(false,false,false,false)}){
   b.reset(0);b.observe(3840,2160,35000000);
   assert !b.extended&&b.ahead()<=8&&b.limit(3000)<=36;
  }
 }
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
  phone.observe(3840,2160,-1);
  assert phone.limit(120000)==32&&phone.ahead()==8;
  phone.stress(120100);assert phone.limit(120100)==36;
  phone.trim(121000);assert phone.limit(122000)==8;
  phone.reset(183000);assert !phone.heavy&&phone.limit(183000)==16;
  small.observe(1920,1080,20000000);assert small.heavy&&small.limit(183000)<=16;
  tiny.observe(3840,2160,36000000);assert tiny.limit(183000)<=8;
  assert BufferPolicy.starved(6500,4500,true,0.01);
  assert !BufferPolicy.starved(6500,3000,true,0.01);
  assert !BufferPolicy.starved(8000,7000,true,0.5);
  assert !BufferPolicy.starved(8000,7000,false,0);
  assert BufferPolicy.highName("卫视 4k")&&BufferPolicy.highName("超高清")&&!BufferPolicy.highName("CCTV4");
  phone.reset(200000);phone.observe(0,0,32000000);
  assert phone.recoveryWait().equals("0.65")&&phone.limit(200000)==32;
  phone.level=1;
  assert phone.recoveryWait().equals("0.65");
  phone.level=0;
  phone.stress(201000);assert phone.recoveryWait().equals("1.8");
  phone.reset(210000);phone.observe(3840,2160,36000000);
  assert phone.recoveryWait().equals("0.65")&&phone.ahead()==8;
  assert phone.limit(210000)==36;
  phone.observe(3840,2160,34000000);assert phone.limit(210001)==36;
  for(int k=0;k<10;k++)phone.observe(0,0,17000000);
  assert phone.limit(210100)<=24;
  phone.observe(0,0,200000000);assert phone.limit(210101)==40;
  assert BufferPolicy.starved(3500,3500,true,0);
  assert !BufferPolicy.starved(3499,3500,true,0);
  assert !BufferPolicy.starved(8000,6000,true,-1);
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
  list.add(new Playlist.Channel("A","https://example.org/third","other"));
  Playlist.markDuplicates(list);
  assert list.get(1).duplicate==false&&list.get(3).duplicate==false;
  list.add(new Playlist.Channel("A","https://example.org/fourth","HD"));
  Playlist.markDuplicates(list);
  assert list.get(3).duplicate&&list.get(5).duplicate&&!list.get(4).duplicate;
  checkUhdReserve();
  ListStress.check(tiny,small);
  System.out.println("Buffer tiers, backoff, recovery and memory pressure OK");
 }
}

class ListStress {
 static void check(BufferPolicy tiny,BufferPolicy small){
  java.util.ArrayList<Playlist.Channel> large=new java.util.ArrayList<>(15000);
  for(int n=0;n<15000;n++)large.add(new Playlist.Channel("Ch"+n,"https://example.org/"+n,"TV"));
  large.get(0).tvg="first";
  large.set(14999,new Playlist.Channel("Ch0","https://example.org/other","TV"));
  Playlist.markDuplicates(large);
  int duplicates=0;
  for(Playlist.Channel c:large)if(c.duplicate)duplicates++;
  assert duplicates==2;
  for(int i=0;i<1000;i++){
   long now=300000+i*1000;
   for(BufferPolicy b:new BufferPolicy[]{tiny,small}){
    b.reset(now);
    assert b.stalls==0&&!b.heavy&&b.level==0;
    if(i%2==0)b.observe(3840,2160,35000000);
    if(i%3==0)b.stress(now+100);
    if(i%100==0)b.trim(now+200);
    assert b.limit(now+500)<=(b==tiny?8:16);
   }
  }
  System.out.println("15000 channels, 1000 low-memory tune cycles OK");
 }
}
