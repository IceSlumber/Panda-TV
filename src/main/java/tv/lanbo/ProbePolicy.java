package tv.lanbo;

import java.util.LinkedHashMap;

// Stream analysis limits, not a target buffer or a startup delay.
final class ProbePolicy {
 enum Mode { QUICK, TUNE, LIVE, NORMAL, WIDE }
 // Shorten the analysis time on a manual tune without reducing the byte
 // budget for large keyframes. Recovery and known weak routes stay conservative.
 Mode tune(String url,boolean replay,boolean retry,boolean heavy,boolean conservative){
  Mode mode=select(url,replay,retry);
  if(mode==Mode.QUICK&&heavy)mode=Mode.LIVE;
  if(conservative&&(mode==Mode.LIVE||mode==Mode.QUICK))return Mode.LIVE;
  return mode==Mode.LIVE?Mode.TUNE:mode;
 }
 // One bounded session history: true means compatibility, false means a clean live start.
 private final LinkedHashMap<String,Boolean> history=new LinkedHashMap<String,Boolean>(16,.75f,true){
  protected boolean removeEldestEntry(java.util.Map.Entry<String,Boolean> entry){return size()>64;}
 };
 Mode select(String url,boolean replay,boolean retry){
  if(retry)return Mode.WIDE;
  if(replay||BufferPolicy.archiveOrFile(url))return Mode.NORMAL;
  Boolean slow=history.get(url);
  return slow==null?Mode.LIVE:slow?Mode.WIDE:Mode.QUICK;
 }
 void remember(String url){history.put(url,true);}
 void clean(String url,Mode mode){
  if(mode==Mode.LIVE||mode==Mode.TUNE)history.put(url,false);
 }
 void reject(String url){history.remove(url);}
 static String bytes(Mode m,boolean low){
  if(m==Mode.QUICK)return "524288";
  if(m==Mode.WIDE)return "5000000";
  if(m==Mode.NORMAL)return low?"2097152":"3145728";
  return low?"786432":"1048576";
 }
 static String seconds(Mode m,boolean low){
  if(m==Mode.QUICK)return "0.25";
  if(m==Mode.TUNE)return low?"0.30":"0.32";
  if(m==Mode.WIDE)return "0";
  if(m==Mode.NORMAL)return low?"0.90":"1.50";
  return low?"0.40":"0.50";
 }
}
