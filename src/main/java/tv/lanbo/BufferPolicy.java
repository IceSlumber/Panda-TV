package tv.lanbo;

// No Android dependencies. All time values use a monotonic clock in milliseconds.
final class BufferPolicy {
 final int base,cap,seconds;
 int level,lowSamples,stalls;
 boolean slowRefill;
 int sluggish;
 void endWait(){sluggish=0;slowRefill=false;}
 void observeRefill(double previous,double current,long elapsed,long stalled){
  if(stalls==0||elapsed<250||elapsed>900||previous<0||current<0)return;
  double gain=(current-previous)*1000/elapsed;
  sluggish=gain>.05&&gain<.8?sluggish+1:0;
  if(sluggish>=2&&stalled>=1200&&base>=10&&current<1.8){
   slowRefill=true;
  }
 }
 // All rates are seconds of newly playable content per second. Hysteresis
 // avoids flapping at segment boundaries; a short live window is normal.
 int thinSamples,balancedSamples;
 boolean protect;
 void resetReserve(){thinSamples=balancedSamples=0;protect=false;}
 boolean reserve(double previous,double current,double flow,boolean waiting){
  if(current<0||flow<0){resetReserve();return false;}
  boolean falling=runningLow(previous,current,flow)||
      (current<4&&flow<.75&&previous>current&&current<5*(1-flow));
  // Steady low-latency streams may never build a multi-second window.
  boolean stable=!waiting&&Math.abs(flow-1)<.075&&Math.abs(current-previous)<.12;
  balancedSamples=stable?Math.min(3,balancedSamples+1):0;
  if(balancedSamples>=3){protect=false;thinSamples=0;return false;}
  boolean thin=current<1.15&&(flow<.98||thinSamples>0&&flow<=1.08);
  thinSamples=thin&&!waiting?Math.min(3,thinSamples+1):0;
  boolean old=protect;
  if(waiting||falling||thinSamples>=2)protect=true;
  else if(current>=3||current>=1.5&&flow>=1.4)protect=false;
  return !old&&protect;
 }
 static boolean startupWait(long age,int reconnects,int stalls){
  return age>=0&&age<=350&&reconnects==0&&stalls==0;
 }
 static boolean earlyDry(long age,double buffered){
  return age>=2200&&age<=35000&&buffered>=0&&buffered<.35;
 }
 String firstRefill(boolean recentDry){
  if(!recentDry||base==6)return "0.65";
  return base==8?"0.85":"1.0";
 }
 // Media seconds added per elapsed second. The video bitrate omits audio,
 // mux padding and overhead, and cache-speed can stay stale during a stall.
 static double flow(double oldPos,double pos,double oldBuf,double buf,long ms){
  if(ms<200||ms>4000||oldPos<0||pos<0||oldBuf<0||buf<0||pos<oldPos-.1||pos-oldPos>ms*.001+1)return -1;
  return Math.max(0,((pos-oldPos)+(buf-oldBuf))*1000/ms);
 }
 static boolean runningLow(double previous,double current,double flow){
  return current>=0&&current<2.5&&previous-current>.35&&flow>=0&&flow<.8;
 }
 boolean heavy,extended,fullSmallWindow;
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
  // At 24 Mbps the 14 MiB initial budget buys less than five seconds.
  // Use the existing 16 MiB cap once measured, without waiting for a stall.
  // Latch until retune to avoid repeated resizing as the bitrate fluctuates.
  if(base==8&&rate>=24000000)fullSmallWindow=true;
  if(allowExtended&&rate>=16000000)extended=true;
  // Round the video payload up in 4 MiB steps. Allow some room for
  // audio and packet overhead in the longer window.
  double bytes=rate/8*(extended?12*1.06:8);
  int target=Math.min(extended?56:40,Math.max(16,4*(int)Math.ceil(bytes/(4*1048576))));
  if(measured==0||target>measured||target<=measured-8)measured=target;
 }
 long lastStress,trimUntil,criticalUntil;
 long lastMemory,availableMiB=-1;
 int safeSamples;
 boolean emergency;
 int dynamicMiB;
 final boolean tvReserve;
 int tvBudget;
 long thresholdMiB,budgetSample=-1;
 void measuredBudget(int mode,double used,double seconds){
  if(!tvReserve||reserve(mode)==0)return;
  int max=presetMiB(mode);
  // Include packet overhead seen by the demuxer and retain the high water
  // mark until retune. A short low-bitrate scene should not shrink the queue.
  if(used>0&&seconds>=5){
   int observed=8*(int)Math.ceil(used*goal(mode)*1.35/(seconds*8));
   dynamicMiB=Math.min(max,Math.max(dynamicMiB,observed));
  }
  int baseline=mode==0?40:mode==1?48:80;
  if(budgetSample==lastMemory)return;
  budgetSample=lastMemory;
  if(thresholdMiB<=0||emergency){tvBudget=baseline;return;}
  double occupied=used>=0?used:Math.max(0,seconds)*payload/8388608.;
  long spare=Math.max(0,availableMiB-thresholdMiB-64);
  int safe=8*(int)((occupied+spare)/8);
  tvBudget=Math.min(max,Math.max(baseline,safe));
 }
 double payload;
 void memory(long now,long free,long threshold,boolean low){
  lastMemory=now;availableMiB=free;thresholdMiB=threshold;
  if(threshold<=0)return;
  emergency=free<threshold*3/4;
  if(low||free<threshold){
   safeSamples=0;
   trimUntil=Math.max(trimUntil,now+6500);
   if(emergency)criticalUntil=Math.max(criticalUntil,now+6500);
  }else if(now<trimUntil&&free>threshold+64){
   if(++safeSamples>=2){
    if(now<criticalUntil){criticalUntil=now;trimUntil=now+8000;}
    else trimUntil=now;
    safeSamples=0;
   }
  }else safeSamples=0;
 }
 void payload(double bits,int mode){
  if(bits<100000||bits>500000000||Double.isNaN(bits)||base==6||reserve(mode)==0)return;
  payload=payload==0?bits:payload*.8+bits*.2;
  int wanted=4*(int)Math.ceil(payload*goal(mode)*(tvReserve?1.35:1.15)/33554432.);
  int next=Math.min(presetMiB(mode),Math.max(16,wanted));
  if(next>dynamicMiB||!tvReserve&&next<=dynamicMiB-8)dynamicMiB=next;
 }
 BufferPolicy(boolean small,boolean low,boolean tiny){
  this(small,low,tiny,false);
 }
 BufferPolicy(boolean small,boolean low,boolean tiny,boolean roomForUhd){
  this(small,low,tiny,roomForUhd,false);
 }
 BufferPolicy(boolean small,boolean low,boolean tiny,boolean roomForUhd,boolean tvReserve){
  this.tvReserve=tvReserve&&!tiny;
  allowExtended=roomForUhd&&!small&&!low&&!tiny;
  base=tiny?6:small?8:low?10:16;
  cap=tiny?8:small?16:24;
  seconds=low?4:6;
 }
 void reset(long now){budgetSample=-1;tvBudget=0;dynamicMiB=0;payload=0;refillLeft=REFILL_MS;refillAfter=0;refillSpent=0;resetReserve();endWait();filling=heavy=extended=fullSmallWindow=false;rate=measured=0;level=lowSamples=stalls=0;lastStress=now;}
 void trim(long now){trim(now,true);}
 void trim(long now,boolean critical){
  safeSamples=0;filling=false;level=lowSamples=0;
  if(critical)criticalUntil=Math.max(criticalUntil,now+60000);
  trimUntil=Math.max(criticalUntil,now+15000);
 }
 int pressureMiB(long now){
  return now<criticalUntil||base==6?Math.min(base,8):32;
 }
 int pressureLanes(long now,int lanes){
  if(now>=criticalUntil)return lanes;
  if(emergency)return 1;
  if(safeSamples>0&&base!=6)return Math.min(4,lanes);
  return Math.min(2,lanes);
 }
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
 // Presets raise ceilings, not startup waits. Android memory pressure wins.
 static int lanes(int mode){return mode>=0&&mode<3?4+mode*2:0;}
 int customSeconds;
 int goal(int mode){return lanes(mode)==0?0:customSeconds>0?Math.min(30,customSeconds):reserve(mode);}
 static int reserve(int mode){return lanes(mode)*5/2;}
 int presetMiB(int mode){
  if(lanes(mode)==0)return 0;
  if(tvReserve)return mode==0?80:mode==1?128:160;
  if(mode==0)return base==6?8:base==16?56:40;
  boolean max=mode==2;
  if(base==6)return max?12:10;
  if(base==8)return max?80:48;
  if(base==10)return max?80:48;
  return allowExtended?(max?128:64):(max?80:48);
 }
 int budget(long t,int mode,int normal){
  if(t<trimUntil){
   int cap=pressureMiB(t);
   if(base!=6&&payload>0&&!emergency){
    int wanted=(int)Math.ceil(payload*(t<criticalUntil?3:9)/8388608.);
    cap=t<criticalUntil?Math.min(16,Math.max(8,wanted)):Math.min(40,Math.max(24,wanted));
   }
   return Math.min(presetMiB(mode),cap);
  }
  if(mode==3)return base;
  if(tvReserve){
   int initial=mode==0?40:mode==1?48:80;
   return Math.min(tvBudget>0?tvBudget:initial,Math.max(initial,dynamicMiB));
  }
  return Math.max(normal,dynamicMiB>0?dynamicMiB:presetMiB(mode));
 }
 int windowSeconds(long t,int mode,int normal){
  return t<criticalUntil?Math.min(normal,goal(mode)):goal(mode);
 }
 String resumeThreshold(long t,int mode,String normal){
  if(t<trimUntil||mode==0||stalls==0||base==6)return normal;
  // Avoid repeatedly resuming on a fraction of a high-bitrate segment.
  double wait=mode==1?2.5:stalls==1?3.0:4.0;
  if(rate>0)wait=Math.min(wait,.75*presetMiB(mode)*8388608.0/rate);
  return wait>Double.parseDouble(normal)?Double.toString(Math.floor(wait*10)/10):normal;
 }
 int limit(long now){
  if(now<trimUntil)return pressureMiB(now);
  if(!heavy)return Math.min(cap,base+level*4);
  // Only allow a larger high-rate window on regular 64-bit devices.
  // A brief low-rate scene must not shrink the initial budget while filling.
  // This is a ceiling, not an upfront allocation.
  int window=filling&&allowExtended?Math.max(32,measured):measured;
  if(extended)return Math.min(56,window+level*4);
  if(base==16)return Math.min(40,(window==0?32:window)+level*4);
  if(fullSmallWindow)return cap;
  return Math.min(cap,base+6+level*4);
 }
 int ahead(){return extended?12:heavy?Math.max(target(),base==16?8:6):target();}
 String recoveryWait(){
  if(!heavy)return waitSeconds();
  // A transient initial cache underrun must not impose the recovery
  // threshold used for a real stall, even on a previously weak channel.
  if(stalls==0)return "0.65";
  if(slowRefill&&base==16)return level==1?"2.6":"3.2";
  if(slowRefill&&base==10)return "2.2";
  if(base==6)return "0.9";
  if(base==8)return level<=1?"1.4":"1.9";
  if(base==10)return level<=1?"1.6":"2.2";
  return level<=1?"1.8":level==2?"2.4":"3.2";
 }
 // Keep HLS prefetch while bounding a blocked segment request. FFmpeg
 // socket timeouts are in microseconds. Retry a failed open only once.
 static final String SEGMENT_OPTIONS="http_multiple=1,http_persistent=1,timeout=3000000,rw_timeout=3000000,seg_max_retry=1";
 // Limit additional live latency to about 2 seconds per manual tune.
 // Stop as soon as the reserve recovers. A second dip may use the remainder.
 static final long REFILL_MS=40000;
 long refillLeft=REFILL_MS,refillAfter;
 long refillSpent;
 int safeGoal(int mode){return Math.min(goal(mode),6+2*mode);}
 boolean pacedRefill(int mode,long now,long age,double current,double flow,boolean active){
  if(!heavy||base==6||now<trimUntil||age<(mode==2?1500:2500)||current<0||flow<0)return false;
  int target=safeGoal(mode);
  if(active)return current<target;
  if(now<refillAfter||refillLeft<3000)return false;
  double start=mode==0?2:mode==1?4:target-1;
  return current<Math.min(Math.max(.8,start),target*.9)&&flow<(mode==0?1.05:mode==1?1.12:1.18);
 }
 void finishRefill(long now,long elapsed){
  refillSpent+=Math.max(0,elapsed);
  refillLeft=Math.max(0,refillLeft-Math.max(0,elapsed));
  refillAfter=now+3000;
 }
 // Slow only under refill pressure. Keep the full network prefetch goal.
 static double refillSpeed(int target,double seconds,double flow,double average,double prior){
  int ceiling=Math.min(10,target);
  if(!(seconds>=0&&seconds<ceiling&&flow>=0))return 1;
  if(flow>=1.25&&average>=1.18)return 1;
  // Recover immediately on the way up, require a real dip on the way down.
  if(prior>=1&&seconds>=ceiling-Math.min(.5,ceiling*.1))return 1;
  if(seconds<2&&(prior!=.97||seconds<1.8))return .95;
  if(seconds<5&&(prior!=.98||seconds<4.7))return .97;
  if(seconds<8&&(prior!=.99||seconds<7.6))return .98;
  return .99;
 }
 boolean filling;
 void rendered(long now){
  filling=heavy&&now>=trimUntil;
 }
 boolean prioritize(long now,long age,double secondsAhead){
  if(!filling)return false;
  double target=base==6?1:base==8?2:base==10?3:4;
  if(now<trimUntil||age>=15000||secondsAhead>=target||secondsAhead<0&&age>3500)filling=false;
  return filling;
 }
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
