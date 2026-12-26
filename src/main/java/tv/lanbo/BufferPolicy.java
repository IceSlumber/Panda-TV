package tv.lanbo;

// No Android dependencies. All time values use a monotonic clock in milliseconds.
final class BufferPolicy {
 final int base,cap,seconds;
 int level,lowSamples,stalls;
 boolean heavy,extended;
 final boolean allowExtended;
 double rate;
 int measured;
 static boolean highName(String name){
  String n=name.toUpperCase(java.util.Locale.ROOT).replace(" ","");
  return n.contains("4K")||n.contains("8K")||n.contains("超高清")||n.contains("UHD")||n.contains("2160P");
 }
 void observe(int width,int height,double bits){
  if(width>=3200||height>=1800||bits>=16000000)heavy=true;
  if(!heavy||bits<=0||bits>500000000||Double.isNaN(bits))return;
  rate=rate==0?bits:0.8*rate+0.2*bits;
  // Only expand after playback has supplied a real bitrate. Never wait for
  // this reserve before rendering. Keep 32-bit and TV budgets unchanged.
  if(allowExtended&&rate>=16000000)extended=true;
  // Round the video payload up in 4 MiB steps. Allow some room for
  // audio and packet overhead in the longer window.
  double bytes=rate/8*(extended?12*1.06:8);
  int target=Math.min(extended?56:40,Math.max(16,4*(int)Math.ceil(bytes/(4*1048576))));
  if(measured==0||target>measured||target<=measured-8)measured=target;
 }
 long lastStress,trimUntil;
 BufferPolicy(boolean small,boolean low,boolean tiny){
  this(small,low,tiny,false);
 }
 BufferPolicy(boolean small,boolean low,boolean tiny,boolean roomForUhd){
  allowExtended=roomForUhd&&!small&&!low&&!tiny;
  base=tiny?6:small?8:low?10:16;
  cap=tiny?8:small?16:24;
  seconds=low?4:6;
 }
 void reset(long now){heavy=extended=false;rate=measured=0;level=lowSamples=stalls=0;lastStress=now;}
 void trim(long now){trimUntil=now+60000;level=lowSamples=0;}
 void stress(long now){
  stalls++;lastStress=now;lowSamples=0;
  level=Math.min(3,level+1);
 }
 void sample(long now,double buffered,boolean stuck){
  // Missing properties and a single HLS segment boundary are not network failures.
  if(buffered>=0&&buffered<0.65&&stuck){
   lowSamples++;lastStress=now;
   if(lowSamples==2)level=Math.max(level,1);
  }else{
   lowSamples=0;
   if(level>0&&!stuck&&buffered>=1.5&&now-lastStress>=45000){level--;lastStress=now;}
  }
 }
 int limit(long now){
  if(now<trimUntil)return Math.min(base,8);
  if(!heavy)return Math.min(cap,base+level*4);
  // Only allow a larger high-rate window on regular 64-bit devices.
  if(extended)return Math.min(56,measured+level*4);
  if(base==16)return Math.min(40,(measured==0?32:measured)+level*4);
  return Math.min(cap,base+6+level*4);
 }
 int ahead(){return extended?12:heavy?Math.max(target(),base==16?8:6):target();}
 String recoveryWait(){
  if(!heavy)return waitSeconds();
  // A transient initial cache underrun must not impose the recovery
  // threshold used for a real stall, even on a previously weak channel.
  if(stalls==0)return "0.65";
  if(base==6)return "0.9";
  if(base==8)return level<=1?"1.4":"1.9";
  if(base==10)return level<=1?"1.6":"2.2";
  return level<=1?"1.8":level==2?"2.4":"3.2";
 }
 // Keep HLS prefetch while bounding a blocked segment request. FFmpeg
 // socket timeouts are in microseconds. Retry a failed open only once.
 static final String SEGMENT_OPTIONS="http_multiple=1,http_persistent=0,timeout=3000000,rw_timeout=3000000,seg_max_retry=1";
 static boolean boundedHttp(String url,boolean highLive,boolean fallback){
  return highLive&&!fallback&&(url.regionMatches(true,0,"http://",0,7)||
      url.regionMatches(true,0,"https://",0,8))&&!archiveOrFile(url);
 }
 static boolean starved(long still,long dry,boolean buffering,double buffer){
  return buffering&&buffer>=0&&buffer<0.15&&still>=3500&&dry>=3500;
 }
 int target(){return level==0?seconds:level==1?6:level==2?8:12;}
 String waitSeconds(){return level==0?"0.65":level==1?"1.6":level==2?"2.2":"3.0";}
 static int delay(int attempt){return Math.min(15000,500<<Math.min(5,Math.max(0,attempt)));}
 static boolean archiveOrFile(String url){
  String path=url.split("[?#]",2)[0].toLowerCase(java.util.Locale.ROOT);
  return path.endsWith(".mp4")||path.endsWith(".mkv")||path.endsWith(".webm")||path.endsWith(".mov");
 }
}
