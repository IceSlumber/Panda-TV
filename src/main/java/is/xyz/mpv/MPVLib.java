package is.xyz.mpv;
import android.content.Context;
import android.view.Surface;
public final class MPVLib {
 static { System.loadLibrary("mpv"); System.loadLibrary("player"); }
 public native void create(Context context);
 public native void init();
 public native void destroy();
 public native void attachSurface(Surface surface);
 public native void detachSurface();
 public native void command(String[] args);
 public native int setOptionString(String key,String value);
 public native String getPropertyString(String key);
 public native Integer getPropertyInt(String key);
 public native Double getPropertyDouble(String key);
 public native void setPropertyString(String key,String value);
 public native void setPropertyBoolean(String key,boolean value);
 public native void observeProperty(String key,int type);
 public interface Listener { void update(int event); void denied(); void warning(String prefix,String text); }
 public static volatile Listener listener;
 public static void event(int id){Listener l=listener;if(l!=null)l.update(id);}
 public static void eventProperty(String k,boolean v){if("paused-for-cache".equals(k))event(v?101:102);}
 public static void eventProperty(String k,long v){}
 public static void eventProperty(String k,double v){}
 public static void eventProperty(String k,String v){}
 public static void eventProperty(String k){}
 public static void logMessage(String prefix,int level,String text){
  Listener l=listener;
  if(l!=null&&level<=30&&text!=null&&(text.contains("HTTP error 401")||text.contains("HTTP error 403")||text.contains("403 Forbidden")||text.contains("401 Unauthorized")))l.denied();
  if(l!=null&&text!=null&&level<=30&&(level<=20||text.contains("Failed to open segment")||text.contains("timed out")||text.contains("corrupt")||text.contains("discontinuity")))l.warning(prefix,text);
  if(level<=20)android.util.Log.w("LanboMpv",prefix+" error"+(prefix.equals("vd")&&text.matches("[a-zA-Z0-9 ._()+,!?-]+\\s*")?" "+text.trim():""));
 }
}
