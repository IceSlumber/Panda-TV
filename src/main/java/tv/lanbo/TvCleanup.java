package tv.lanbo;

import android.content.*;
import android.app.ActivityManager;
import android.content.pm.*;
import java.util.*;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

// The dedicated TV build only signals a fixed operation. It never handles shell commands.
final class TvCleanup {
 private static final String KEY="fireCleanup", ACTION="tv.lanbo.CLEAN_RESULT";
 private final Main a;
 private boolean listening,confirmed;
 private long ticket;
 private volatile int generation;
 private boolean authorized;
 private String status="自动模式 · 优先使用助手，离线时使用系统原生清理";
 TvCleanup(Main owner){a=owner;}
 static boolean supported(Main a){
  return BuildConfig.FIRE_CLEANUP && Build.VERSION.SDK_INT==30 &&
   "Amazon".equalsIgnoreCase(Build.MANUFACTURER) && "AFTKRT".equals(Build.MODEL)
   && "karat".equals(Build.DEVICE) && a.guide.television;
 }
 boolean enabled(){return a.prefs.getBoolean(KEY,true);}
 Set<String> keep(){return a.prefs.getStringSet("keepPackages",Collections.emptySet());}
 void keep(String pkg,boolean on){
  Set<String> next=new HashSet<>(keep());
  if(on)next.add(pkg);else next.remove(pkg);
  a.prefs.edit().putStringSet("keepPackages",next).apply();
 }
 Set<String> protectedApps(){
  Set<String> result=new HashSet<>();
  android.app.admin.DevicePolicyManager policy=a.getSystemService(android.app.admin.DevicePolicyManager.class);
  if(policy==null)throw new IllegalStateException();
  List<ComponentName> admins=policy.getActiveAdmins();
  if(admins!=null)for(ComponentName c:admins)result.add(c.getPackageName());
  return result;
 }
 boolean eligible(ApplicationInfo app){return eligible(app,protectedApps());}
 boolean eligible(ApplicationInfo app,Set<String> protectedSet){
  if(app.uid<10000||app.uid>=20000||app.uid==android.os.Process.myUid()
    ||(app.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0
    ||app.packageName.startsWith("com.amazon.")||app.packageName.startsWith("com.android.")
    ||app.packageName.startsWith("com.google.android."))return false;
  String[] group=a.getPackageManager().getPackagesForUid(app.uid);
  if(group==null||group.length!=1)return false;
  if(protectedSet.contains(app.packageName))return false;
  return true;
 }
 boolean protectedRole(String pkg){
  PackageManager pm=a.getPackageManager();
  int flags=PackageManager.MATCH_DISABLED_COMPONENTS|PackageManager.MATCH_DIRECT_BOOT_AWARE|PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
  if(!pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(pkg),flags).isEmpty())return true;
  for(String role:new String[]{"android.net.VpnService","android.view.InputMethod","android.accessibilityservice.AccessibilityService","android.net.NetworkStackService","android.net.NetworkRecommendationService"})
   if(!pm.queryIntentServices(new Intent(role).setPackage(pkg),flags).isEmpty())return true;
  return false;
 }
 boolean allow(String pkg){
  if(pkg==null||keep().contains(pkg))return false;
  try{return eligible(a.getPackageManager().getApplicationInfo(pkg,0))&&!protectedRole(pkg);}
  catch(PackageManager.NameNotFoundException|RuntimeException ex){return false;}
 }
 String summary(){return enabled()?status:"已关闭，不会停止其他应用";}
 void enable(boolean on){
  stop();
  a.prefs.edit().putBoolean(KEY,on).apply();
  status="下次打开时执行，已保留系统服务、网络和 VPN";
 }
 private final BroadcastReceiver reply=new BroadcastReceiver(){
  @Override public void onReceive(Context c,Intent i){
   if(!listening||!a.active||!enabled()||ticket!=i.getLongExtra("ticket",-1))return;
   int count=i.getIntExtra("count",-2);
   if(count==-1&&!confirmed&&isOrderedBroadcast()){
    confirmed=true;
    a.lanHandler.removeCallbacks(timeout);
    a.lanHandler.postDelayed(timeout,45000);
    setResultCode(275);
    status="助手已连接，正在清理后台应用";
   }else if(confirmed&&count==-3&&isOrderedBroadcast()){
    if(allow(i.getStringExtra("candidate"))){authorized=true;setResultCode(276);}
   }else if(confirmed&&count==-4){
    fallback();
   }else if(confirmed&&count>=0){
    int failed=i.getIntExtra("failed",0);
    long total=a.prefs.getLong("cleanupTotal",0L)+count;
    if(count>0)a.prefs.edit().putLong("cleanupTotal",total).apply();
    long before=i.getLongExtra("before",-1),after=i.getLongExtra("after",-1);
    String memory=before>0&&after>0?String.format(Locale.ROOT,"可用内存 %.0f → %.0f MiB（%+.1f MiB）",before/1024.,after/1024.,(after-before)/1024.):"未获取内存读数";
    status="助手 · 停止 "+count+" 个"+(failed>0?" · 失败 "+failed:"")+" · 累计 "+total+" 次 · "+memory;
    stop();
   }
  }
 };
 private static long available(ActivityManager am){
  ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();
  am.getMemoryInfo(m);
  return m.availMem;
 }
 private void fallback(){
  // Never repeat a cleanup after the helper was permitted to stop an app.
  boolean partial=authorized;
  stop();
  if(partial){status="助手 · 未收到完成结果，已避免重复清理";return;}
  if(!a.active||!supported(a)||!enabled())return;
  status="系统原生 · 正在清理后台";
  int token=generation;
  new Thread(()->{
   android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
   try{
    ActivityManager am=a.getSystemService(ActivityManager.class);
    List<ApplicationInfo> apps=a.getPackageManager().getInstalledApplications(0);
    Set<String> protectedSet=protectedApps();protectedSet.addAll(keep());
    long before=available(am);
    int sent=0,failed=0;
    for(ApplicationInfo app:apps){
     if(token!=generation)return;
     if(!app.enabled||(app.flags&ApplicationInfo.FLAG_STOPPED)!=0||protectedSet.contains(app.packageName)||!eligible(app,protectedSet)||protectedRole(app.packageName))continue;
     if(token!=generation||keep().contains(app.packageName))continue;
     try{am.killBackgroundProcesses(app.packageName);sent++;}
     catch(SecurityException denied){failed++;}
    }
    if(token!=generation)return;
    if(sent>0)SystemClock.sleep(1000);
    long after=available(am);
    int requests=sent,errors=failed;
    a.lanHandler.post(()->{
     if(token!=generation||!a.active)return;
     long runs=a.prefs.getLong("nativeCleanupRuns",0L)+1;
     a.prefs.edit().putLong("nativeCleanupRuns",runs).apply();
     status="原生 · 请求 "+requests+" 个"+(errors>0?" · 拒绝 "+errors:"")+" · 已执行 "+runs+" 次 · "+
       String.format(Locale.ROOT,"可用内存 %.0f → %.0f MiB（%+.1f MiB）",before/1048576.,after/1048576.,(after-before)/1048576.);
    });
   }catch(RuntimeException ex){
    a.lanHandler.post(()->{if(token==generation)status="原生 · 系统限制，清理未完成";});
   }
  },"LanboCleanup").start();
 }
 private final Runnable timeout=this::fallback;
 private void request(){
  if(!a.active||!enabled()||!supported(a))return;
  try{
   a.registerReceiver(reply,new IntentFilter(ACTION),android.Manifest.permission.DUMP,null);
   listening=true;
   ticket=SystemClock.elapsedRealtime();
   status="正在连接盒子助手";
   a.lanHandler.postDelayed(timeout,2000);
   Log.i("LanboTvClean","request "+ticket);
  }catch(SecurityException ex){fallback();}
 }
 private final Runnable launch=this::request;
 void start(){
  stop();
  if(enabled()&&supported(a))a.lanHandler.postDelayed(launch,3000);
 }
 void stop(){
  generation++;authorized=false;
  a.lanHandler.removeCallbacks(launch);a.lanHandler.removeCallbacks(timeout);
  if(listening)a.unregisterReceiver(reply);
  listening=confirmed=false;ticket=0;
 }
}
