package tv.lanbo;

// No Android dependencies. All time values use a monotonic clock in milliseconds.
final class BufferPolicy {
 final int base,cap,seconds;
 int level,lowSamples,stalls;
 long lastStress,trimUntil;
 BufferPolicy(boolean small,boolean low,boolean tiny){
  base=tiny?6:small?8:low?10:16;
  cap=tiny?8:small?16:24;
  seconds=low?4:6;
 }
 void reset(long now){level=lowSamples=stalls=0;lastStress=now;}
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
 int limit(long now){return now<trimUntil?Math.min(base,8):Math.min(cap,base+level*4);}
 int target(){return level==0?seconds:level==1?6:level==2?8:12;}
 String waitSeconds(){return level==0?"0.65":level==1?"1.0":level==2?"1.6":"2.5";}
 static int delay(int attempt){return Math.min(15000,500<<Math.min(5,Math.max(0,attempt)));}
 static boolean archiveOrFile(String url){
  String path=url.split("[?#]",2)[0].toLowerCase(java.util.Locale.ROOT);
  return path.endsWith(".mp4")||path.endsWith(".mkv")||path.endsWith(".webm")||path.endsWith(".mov");
 }
}
