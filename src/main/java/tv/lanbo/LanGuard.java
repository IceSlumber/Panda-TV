package tv.lanbo;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.*;
import android.net.wifi.WifiManager;

// All state changes run on Main's handler. No polling or traffic to other hosts.
final class LanGuard {
 private final Main app;
 private WifiManager.WifiLock lock;
 private ConnectivityManager.NetworkCallback callback;
 private final Runnable refresh;

 LanGuard(Main a){
  app=a;
  refresh=()->{if(a.active)a.restartLan();};
 }
 void start(){
  if(callback!=null)return;
  try{
   ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
   NetworkRequest req=new NetworkRequest.Builder()
       .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
       .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build();
   callback=new ConnectivityManager.NetworkCallback(){
    final java.util.Set<Network> seen=new java.util.HashSet<>();
    boolean disconnected;
    private void changed(Network net,boolean up){
     app.lanHandler.post(()->{
      if(callback!=this||!app.active)return;
      if(up){
       if(!seen.add(net))return;
       // The first notification describes an already connected interface.
       if(!disconnected&&seen.size()==1)return;
      }else{
       if(!seen.remove(net))return;
       disconnected=true;
       release();
      }
      // A new network may have the same DHCP address as the old one.
      app.lanHandler.removeCallbacks(refresh);
      app.lanHandler.postDelayed(refresh,up?250:1200);
     });
    }
    public void onAvailable(Network n){changed(n,true);}
    public void onLost(Network n){changed(n,false);}
   };
   cm.registerNetworkCallback(req,callback);
  }catch(RuntimeException ignored){callback=null;} // existing address check remains active
 }
 void bind(String ip){
  release();
  if(!app.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK))return;
  try{
   ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
   Network net=cm.getActiveNetwork();
   if(net==null)return;
   NetworkCapabilities caps=cm.getNetworkCapabilities(net);
   LinkProperties links=cm.getLinkProperties(net);
   if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||links==null)return;
   for(LinkAddress addr:links.getLinkAddresses()){
    if(!ip.equals(addr.getAddress().getHostAddress()))continue;
    WifiManager wifi=app.getApplicationContext().getSystemService(WifiManager.class);
    lock=wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"Lanbo:LAN");
    lock.setReferenceCounted(false);
    lock.acquire();
    return;
   }
  }catch(RuntimeException ignored){release();}
 }
 void release(){
  try{if(lock!=null&&lock.isHeld())lock.release();}catch(RuntimeException ignored){}
  lock=null;
 }
 void stop(){
  app.lanHandler.removeCallbacks(refresh);
  if(callback!=null)try{
   app.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(callback);
  }catch(RuntimeException ignored){}
  callback=null;
  release();
 }
}
