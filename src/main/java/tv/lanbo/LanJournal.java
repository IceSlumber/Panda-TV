package tv.lanbo;
import java.util.*;
import java.text.SimpleDateFormat;
import org.json.*;
import static android.os.SystemClock.elapsedRealtime;

// Bounded to this process. Never keep URLs, raw requests or browser identifiers.
final class LanJournal {
 static final LanJournal shared=new LanJournal();
 final ArrayDeque<String> events=new ArrayDeque<>();
 final LinkedHashMap<String,Long> peers=new LinkedHashMap<>();
 final Set<String> mobile=new HashSet<>();
 String scope="";
 long lastTcp,lastClient;
 synchronized void scope(String key){
  if(!key.equals(scope)){peers.clear();mobile.clear();lastClient=lastTcp=0;scope=key;}
 }
 synchronized void log(String line){
  if(events.size()>=200)events.removeFirst();
  events.addLast(System.currentTimeMillis()+" "+line);
 }
 synchronized void tcp(){lastTcp=elapsedRealtime();}
 synchronized void seen(String ip,boolean phone){
  long t=elapsedRealtime();Long last=peers.remove(ip);
  if(last==null||t-last>60000)log(phone?"移动浏览器访问成功":"浏览器访问成功");
  if(peers.size()>=8){String old=peers.keySet().iterator().next();peers.remove(old);mobile.remove(old);}
  peers.put(ip,t);if(phone)mobile.add(ip);else mobile.remove(ip);
  lastClient=t;
 }
 synchronized JSONObject report(boolean local,boolean details)throws JSONException{
  long now=elapsedRealtime();
  JSONArray clients=new JSONArray(),logs=new JSONArray();
  for(Map.Entry<String,Long> e:peers.entrySet()){
   long age=(now-e.getValue())/1000;
   if(age>1800)continue;
   clients.put(new JSONObject().put("ip",local?e.getKey():"").put("mobile",mobile.contains(e.getKey())).put("age",age));
  }
  if(details){
   SimpleDateFormat f=new SimpleDateFormat("HH:mm:ss",Locale.US);
   for(Iterator<String> it=events.descendingIterator();it.hasNext();){
    String s=it.next();int k=s.indexOf(' ');
    logs.put(f.format(new Date(Long.parseLong(s.substring(0,k))))+s.substring(k));
   }
  }
  return new JSONObject().put("peers",clients).put("events",logs)
    .put("tcp",lastTcp==0?-1:(now-lastTcp)/1000).put("last",lastClient==0?-1:(now-lastClient)/1000);
 }
}