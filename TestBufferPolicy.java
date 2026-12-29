package tv.lanbo;
public class TestBufferPolicy {
 static void checkUhdReserve(){
  assert !BufferPolicy.SEGMENT_OPTIONS.contains("recv_buffer_size");
  for(boolean tiny:new boolean[]{false,true}){
   BufferPolicy box=new BufferPolicy(true,true,tiny,true);
   for(int i=0;i<1000;i++){
    long t=i*70000L;
    box.reset(t);box.observe(3840,2160,-1);box.rendered(t);
    assert box.limit(t)==(tiny?8:14);
    assert box.prioritize(t+50,50,.8);
    box.observe(3840,2160,24000000);
    assert box.limit(t+200)==(tiny?8:16);
    box.observe(3840,2160,8000000);
    assert box.limit(t+400)==(tiny?8:16);
    assert !box.prioritize(t+1000,1000,tiny?1:2);
    box.trim(t+1100);assert box.limit(t+1100)<=8;
    box.reset(t+1200);box.observe(3840,2160,35000000);
    box.rendered(t+1400);assert !box.filling&&box.limit(t+1400)<=8;
   }
  }
  assert BufferPolicy.SEGMENT_OPTIONS.contains("http_persistent=1");
  BufferPolicy boxPolicy=new BufferPolicy(true,true,false);
  boxPolicy.reset(0);boxPolicy.heavy=true;
  assert !boxPolicy.pacedRefill(0,2000,2000,.8,1,false);
  assert !boxPolicy.pacedRefill(0,3000,3000,2.1,.5,false);
  assert !boxPolicy.pacedRefill(0,3000,3000,.8,1.4,false);
  assert boxPolicy.pacedRefill(0,4000,4000,.8,.98,false);
  assert boxPolicy.pacedRefill(0,6000,6000,1.9,1.5,true);
  assert boxPolicy.pacedRefill(0,8000,8000,2.5,1.1,true);
  assert !boxPolicy.pacedRefill(0,8000,8000,6,1.1,true);
  boxPolicy.finishRefill(8000,4000);
  assert boxPolicy.refillLeft==36000;
  assert !boxPolicy.pacedRefill(0,9000,9000,.4,.8,false);
  assert boxPolicy.pacedRefill(0,12000,12000,.4,.8,false);
  boxPolicy.finishRefill(13000,1000);
  assert boxPolicy.pacedRefill(0,18000,18000,.4,.8,false);
  boxPolicy.reset(14000);
  assert !boxPolicy.pacedRefill(0,18000,4000,.5,1,false);
  boxPolicy.heavy=true;
  assert boxPolicy.pacedRefill(0,18000,4000,.5,1,false);
  assert boxPolicy.refillLeft==40000;
  boxPolicy.finishRefill(56000,38000);
  assert !boxPolicy.pacedRefill(0,60000,46000,.4,.8,false);
  boxPolicy.reset(61000);boxPolicy.heavy=true;
  boxPolicy.trim(62000);
  assert !boxPolicy.pacedRefill(0,63000,6000,.5,1,true);
  BufferPolicy minimal=new BufferPolicy(true,true,true);
  minimal.heavy=true;
  assert !minimal.pacedRefill(0,4000,4000,.6,.9,false);
  String live="https://example.org/live?key=demo";
  assert BufferPolicy.boundedHttp(live,true,false);
  assert BufferPolicy.boundedHttp("http://example.org/stream",true,false);
  assert !BufferPolicy.boundedHttp(live,true,true);
  assert !BufferPolicy.boundedHttp(live,false,false);
  assert !BufferPolicy.boundedHttp("rtsp://example.org/stream",true,false);
  assert !BufferPolicy.boundedHttp("http://example.org/v.mp4?x=1",true,false);
  BufferPolicy rich=new BufferPolicy(false,false,false,true);
  rich.reset(0);
  rich.rendered(50);assert !rich.filling;
  rich.heavy=true;rich.rendered(100);
  rich.observe(3840,2160,8000000);
  assert rich.limit(4500)==32;
  assert rich.prioritize(5000,4900,3.5)&&!rich.prioritize(6000,5900,4);
  assert !rich.prioritize(7000,6900,2)&&rich.limit(7000)==16;
  rich.rendered(8000);assert !rich.prioritize(23000,15000,.2);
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
   b.rendered(3100);assert b.prioritize(3700,600,.2);
   b.reset(4200);assert !b.filling;
  }
 }
 static void checkPacing(){
  double prior=1;
  double[] levels={.8,2,5,8,10,15};
  double[] speeds={.95,.97,.98,.99,1,1};
  for(int i=0;i<levels.length;i++){
   prior=BufferPolicy.refillSpeed(30,levels[i],1,1,prior);
   assert prior==speeds[i];
  }
  assert BufferPolicy.refillSpeed(3,3,.9,.9,.97)==1;
  assert BufferPolicy.refillSpeed(20,3,1.5,1.3,.97)==1;
  assert BufferPolicy.refillSpeed(20,1.9,1,1,.97)==.97;
  assert BufferPolicy.refillSpeed(20,4.9,1,1,.98)==.98;
  assert BufferPolicy.refillSpeed(20,7.9,1,1,.99)==.99;
  assert BufferPolicy.refillSpeed(20,9.9,1,1,1)==1;
  assert BufferPolicy.refillSpeed(20,-1,1,1,.97)==1;
  assert BufferPolicy.refillSpeed(0,1,1,1,.97)==1;
 }
 public static void main(String[] args){
  checkPacing();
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
  BufferPolicy pressure=new BufferPolicy(true,true,false,false);
  pressure.trim(100,false);
  assert pressure.budget(101,2,80)==32&&pressure.pressureLanes(101,8)==8;
  assert pressure.pressureLanes(15100,8)==8;
  pressure.trim(16000,true);pressure.trim(17000,false);
  assert pressure.limit(18000)==8&&pressure.pressureLanes(18000,8)==2;
  assert pressure.pressureLanes(76000,8)==8;
  for(int tier=0;tier<4;tier++){
   BufferPolicy p=new BufferPolicy(tier<2,tier<3,tier==0,true);
   p.reset(0);p.observe(3840,2160,32000000);
   assert p.budget(10,0,p.limit(10))>=p.limit(10);
   for(int mode=0;mode<4;mode++){
    assert BufferPolicy.lanes(mode)==new int[]{4,6,8,0}[mode];
    assert p.windowSeconds(10,mode,4)==new int[]{10,15,20,0}[mode];
   }
   assert p.budget(10,2,p.limit(10))==new int[]{12,80,80,128}[tier];
   assert p.resumeThreshold(10,2,"0.65").equals("0.65");
   assert !p.pacedRefill(2,10,500,.5,.5,false);
   assert !p.pacedRefill(2,10,3000,20,.9,true);
   assert !p.pacedRefill(2,10,3000,7,1.4,false);
   assert p.pacedRefill(2,10,3000,7,1.0,false)==(tier>0);
   p.stress(12);
   if(tier>0)assert p.resumeThreshold(14,2,"1.4").equals("3.0");
   p.trim(100);
   assert !p.pacedRefill(2,101,3000,7,.9,true);
   assert p.budget(101,2,48)<=8&&p.windowSeconds(101,2,4)==4;
   assert p.budget(60101,2,8)==p.presetMiB(2);
  }
  assert BufferPolicy.earlyDry(12000,.021)&&BufferPolicy.earlyDry(2900,0);
  BufferPolicy margin=new BufferPolicy(false,false,false,true);
  assert !margin.reserve(1.3,1.1,.92,false);
  assert margin.reserve(1.1,.6,.96,false)&&margin.protect;
  assert !margin.reserve(.6,1.2,1.2,false)&&margin.protect;
  assert !margin.reserve(1.2,3.2,1.3,false)&&!margin.protect;
  assert margin.reserve(4.6,3.2,.25,false);
  for(int n=0;n<4;n++)margin.reserve(.45,.45,1,false);
  assert !margin.protect;
  margin.reset(0);assert !margin.protect&&margin.thinSamples==0;
  assert !margin.reserve(-1,1.3,-1,false);
  assert !margin.reserve(6,5,.2,false);
  assert !margin.reserve(1.3,1.2,1.01,false);
  assert !BufferPolicy.earlyDry(1000,.1)&&!BufferPolicy.earlyDry(12000,-1);
  assert !BufferPolicy.earlyDry(12000,2)&&!BufferPolicy.earlyDry(40000,0);
  assert tiny.firstRefill(true).equals("0.65")&&phone.firstRefill(false).equals("0.65");
  assert phone.firstRefill(true).equals("1.0");
  assert BufferPolicy.startupWait(3,0,0)&&BufferPolicy.startupWait(350,0,0);
  assert !BufferPolicy.startupWait(360,0,0)&&!BufferPolicy.startupWait(2,1,0)&&!BufferPolicy.startupWait(2,0,1);
  assert BufferPolicy.runningLow(1.557,.299,BufferPolicy.flow(38.59,40.09,1.557,.299,1500));
  assert !BufferPolicy.runningLow(1.6,1.5,.95);
  assert BufferPolicy.flow(38,1,1,0,1500)<0;
  assert BufferPolicy.flow(1,2,-1,0,1500)<0;
  BufferPolicy first=new BufferPolicy(false,false,false);
  first.heavy=true;
  first.stress(6000);
  first.observeRefill(.405,.725,500,1250);
  first.observeRefill(.725,.917,500,1750);
  assert first.slowRefill&&first.recoveryWait().equals("2.6");
  first.endWait();assert first.recoveryWait().equals("1.8");
  first.observeRefill(.9,1.4,500,1600);
  assert first.recoveryWait().equals("1.8");
  first.endWait();
  first.stress(7000);
  first.observeRefill(.9,1.4,500,1600);
  assert first.recoveryWait().equals("2.4");
  first.slowRefill=true;
  assert first.recoveryWait().equals("3.2");
  first.reset(9000);
  assert !first.slowRefill;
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
