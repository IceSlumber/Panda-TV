package tv.lanbo;

import android.content.*;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;
import static android.os.SystemClock.elapsedRealtime;

// Physical LAN only. Never change the default network used by playback.
final class LanGuard {
 final Main a;
 final LanJournal log=new LanJournal();
 final java.util.concurrent.ExecutorService probes=Main.transientWorker();
 WifiManager.WifiLock lock;
 ConnectivityManager.NetworkCallback callback;
 boolean registered,busy;
 long lastRebind=-60000;
 int errors,rebuilds,epoch;
 long next,lastRepair=-60000,lastGateway=-120000,wakeAt,lastPeer=-60000;
 volatile Link link;
 volatile String gatewayState="待检查";
 volatile String peerState="等待唤醒";
 int wakeId,peerRounds;boolean peerBusy;
 String state="等待服务",last="暂无访问";
 int lastHash;
 static final class Link {
  final String ip,iface,key;
  final boolean wifi,vpn;
  final InetAddress gateway,local;
  final int prefix;
  final Network network;
  Link(Network n,LinkProperties props,LinkAddress address,boolean wifi,boolean vpn){
   network=n;this.wifi=wifi;this.vpn=vpn;iface=props.getInterfaceName();local=address.getAddress();
   ip=local.getHostAddress();prefix=address.getPrefixLength();
   InetAddress gw=null;
   for(RouteInfo r:props.getRoutes())if(r.isDefaultRoute()&&r.getGateway() instanceof Inet4Address){gw=r.getGateway();break;}
   gateway=gw;key=n+" "+iface+" "+ip+"/"+prefix+" "+gw;
  }
 }
 LanGuard(Main app){a=app;}
 boolean option(String key){return a.prefs.getBoolean("lan."+key,true);}
 String address()throws Exception{
  ConnectivityManager cm=a.getSystemService(ConnectivityManager.class);
  Network active=cm.getActiveNetwork();
  NetworkCapabilities def=active==null?null:cm.getNetworkCapabilities(active);
  boolean vpn=def!=null&&def.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
  Link best=null;
  for(Network n:cm.getAllNetworks()){
   NetworkCapabilities c=cm.getNetworkCapabilities(n);
   if(c==null||c.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;
   boolean wifi=c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
   if(!wifi&&!c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))continue;
   LinkProperties props=cm.getLinkProperties(n);if(props==null)continue;
   for(LinkAddress addr:props.getLinkAddresses()){
    if(!(addr.getAddress() instanceof Inet4Address)||!addr.getAddress().isSiteLocalAddress())continue;
    if(best==null||n.equals(active)||!best.network.equals(active)&&wifi&&!best.wifi)
     best=new Link(n,props,addr,wifi,vpn);
   }
  }
  link=best;return best==null?Remote.localIp():best.ip;
 }
 final Runnable recheck=()->checkNow();
 void checkNow(){
  if(!a.active)return;
  next=0;a.lanHandler.removeCallbacks(a.ensureLan);a.ensureLan.run();
 }
 final BroadcastReceiver screen=new BroadcastReceiver(){
  public void onReceive(Context ctx,Intent i){wake();}
 };
 void wake(){
  wakeId++;peerRounds=0;peerBusy=false;wakeAt=elapsedRealtime();peerState=wakeAt-lastPeer<60000?"近期已联系":"等待网络就绪";log.log("进入前台或唤醒");next=0;
  a.lanHandler.removeCallbacks(recheck);
  for(int delay:new int[]{1000,5000,15000,30000,50000})a.lanHandler.postDelayed(recheck,delay);
 }
 void start(){
  wake();
  if(!registered)try{
   a.registerReceiver(screen,new IntentFilter(Intent.ACTION_SCREEN_ON));registered=true;
  }catch(RuntimeException ignored){}
  if(callback!=null)return;
  try{
   callback=new ConnectivityManager.NetworkCallback(){
    void update(){a.lanHandler.post(()->{
     if(callback!=this||!a.active)return;
     a.lanHandler.removeCallbacks(networkRefresh);a.lanHandler.postDelayed(networkRefresh,400);
    });}
    public void onAvailable(Network n){update();}
    public void onLost(Network n){update();}
    public void onLinkPropertiesChanged(Network n,LinkProperties p){update();}
   };
   a.getSystemService(ConnectivityManager.class).registerNetworkCallback(new NetworkRequest.Builder()
     .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build(),callback);
  }catch(RuntimeException ex){callback=null;log.log("网络监听不可用，保留定时检查");}
 }
 final Runnable networkRefresh=()->checkNow();
 volatile String scope="";
 void bind(String ip){
  Link l=link;
  if(l==null||!l.ip.equals(ip)){release();return;}
  if(!scope.equals(l.key)){
   scope=l.key;lastPeer=-60000;release();next=0;lastGateway=-120000;gatewayState="待检查";errors=0;
   log.log("网络接口更新 "+l.iface);
  }
  if(!a.guide.television||!l.wifi||!option("lock")){release();return;}
  try{
   if(lock!=null&&lock.isHeld())return;
   WifiManager wifi=a.getApplicationContext().getSystemService(WifiManager.class);
   lock=wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"Lanbo:LAN");
   lock.setReferenceCounted(false);lock.acquire();log.log("已申请 Wi-Fi 保活");
  }catch(RuntimeException ignored){release();}
 }
 void release(){
  try{if(lock!=null&&lock.isHeld())lock.release();}catch(RuntimeException ignored){}
  lock=null;
 }
 String info(){
  Link l=link;
  return (l==null?"网络识别中":(l.wifi?"Wi-Fi":"有线")+" · "+l.iface+(l.vpn?" · VPN":"")+
    (l.wifi?" · 保活"+(lock!=null&&lock.isHeld()?"已持有":"未持有"):""))+"\n"+state+" · "+last;
 }
 static String fetch(Remote r,String path)throws Exception{
  URL url=new URL("http://"+r.host+path);
  Link l=r.app.lanGuard.link;
  HttpURLConnection c=(HttpURLConnection)(l!=null&&l.ip.equals(r.ip)?
    l.network.openConnection(url,java.net.Proxy.NO_PROXY):url.openConnection(java.net.Proxy.NO_PROXY));
  try{
   c.setConnectTimeout(1100);c.setReadTimeout(2000);c.setUseCaches(false);
   if(path.equals("/api")){
    c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
    try(OutputStream out=c.getOutputStream()){out.write("{\"op\":\"lanPing\"}".getBytes("UTF-8"));}
   }
   try(InputStream in=c.getInputStream()){return DataPipe.read(in);}
  }finally{c.disconnect();}
 }
 void tick(Remote r){
  if(r==null||!r.ready())return;
  bind(r.ip);
  int hash=Objects.hash(a.pos,a.listVersion,a.busy,a.message,a.replaying,a.player!=null&&a.player.buffering,a.player!=null&&a.player.paused,a.cacheMode(),a.aspect());
  if(lastHash!=hash){lastHash=hash;r.changed();}
  long t=elapsedRealtime();if(busy||t<next)return;
  next=t+30000;busy=true;int token=epoch;
  Link l=link;
  boolean gateway=option("gateway")&&t-lastGateway>=90000;
  int wakeToken=wakeId;
  boolean peers=option("peers")&&!peerBusy&&peerRounds<3&&t-wakeAt<=60000&&t-lastPeer>=60000;
  if(peers)peerBusy=true;
  if(gateway)lastGateway=t;

  probes.execute(()->{
   long start=elapsedRealtime();
   boolean web=false,api=false;
   JSONObject report=null;
   try{
    web="Lanbo HTTP OK".equals(fetch(r,"/health").trim());
    api=r.instance.equals(new JSONObject(fetch(r,"/api")).optString("instance"));
    report=new JSONObject(fetch(r,"/lan"));
   }catch(Exception ignored){}
   final boolean ok=web&&api;
   final String result=ok?"本机 "+(elapsedRealtime()-start)+" ms":web?"接口超时":"HTTP 未响应";
   final JSONObject snapshot=report;
   a.lanHandler.post(()->{
    if(token!=epoch)return;busy=false;
    if(!a.active||r!=a.remote)return;
    state=result;
    if(snapshot!=null){
     long age=snapshot.optLong("last",-1);
     last=age<0?"暂无访问":age<60?"刚刚访问":(age/60)+" 分钟前访问";
    }
    if(ok){if(errors>0)log.log("服务恢复");errors=0;return;}
    errors++;log.log(result);next=0;
    if(errors==2&&option("repair")&&elapsedRealtime()-lastRebind>=60000){
     lastRebind=elapsedRealtime();log.log("复查失败，重新绑定监听端口");r.rebind();
    }
    if(errors>=3&&option("repair")&&elapsedRealtime()-lastRepair>=60000){
     lastRepair=elapsedRealtime();errors=0;rebuilds++;log.log("连续自检失败，重建管理服务");a.restartLan();
    }
   });
   boolean valid=l!=null&&a.remote==r&&l.ip.equals(r.ip)&&l.key.equals(scope);
   if(peers){
    int tried=0,answers=0;
    JSONArray list=valid&&ok&&snapshot!=null?snapshot.optJSONArray("peers"):null;
    if(list!=null)for(int i=list.length()-1;i>=0&&a.remote==r&&option("peers")&&l.key.equals(scope);i--)try{
     JSONObject item=list.getJSONObject(i);
     if(item.optLong("age")>900)continue;
     InetAddress target=InetAddress.getByName(item.getString("ip"));
     if(sameSubnet(l,target)&&!target.equals(l.local)&&!target.equals(l.gateway)){
      tried++;if(reachable(l,target))answers++;
     }
    }catch(Exception ignored){}
    int count=tried,hits=answers;
    a.lanHandler.post(()->{
     if(token!=epoch||wakeToken!=wakeId)return;
     peerBusy=false;
     if(!a.active||a.remote!=r||!option("peers")||!valid||!l.key.equals(scope))return;
     if(count==0){peerState=list==null?"等待自检完成":"暂无近期同网段设备";return;}
     peerRounds++;
     peerState="已联系 "+count+" 台 · 响应 "+hits+" 台 · 第 "+peerRounds+" 轮";
     log.log(peerState);
     if(hits==count||peerRounds>=3)lastPeer=elapsedRealtime();
    });
   }
   if(!valid)return;
   if(gateway&&l.gateway!=null){
    gatewayState=reachable(l,l.gateway)?"有响应":"未响应或禁用探测";
   }
  });
 }
 static boolean sameSubnet(Link l,InetAddress addr){
  if(!(addr instanceof Inet4Address)||!addr.isSiteLocalAddress()||l.prefix<8||l.prefix>30)return false;
  byte[] x=l.local.getAddress(),y=addr.getAddress();
  for(int b=0;b<l.prefix;b++)if(((x[b/8]^y[b/8])&(128>>(b%8)))!=0)return false;
  return true;
 }
 static boolean reachable(Link l,InetAddress target){
  try{
   NetworkInterface net=NetworkInterface.getByName(l.iface);
   return net!=null&&target.isReachable(net,1,350);
  }catch(Exception ignored){return false;}
 }
 void stop(){
  epoch++;busy=peerBusy=false;errors=0;release();
  a.lanHandler.removeCallbacks(recheck);a.lanHandler.removeCallbacks(networkRefresh);
  if(registered){a.unregisterReceiver(screen);registered=false;}
  if(callback!=null)try{a.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}
  callback=null;
 }
}