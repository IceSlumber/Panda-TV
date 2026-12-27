package tv.lanbo;

import android.content.Context;
import android.os.*;
import android.webkit.*;
import android.util.Base64;
import java.io.*;
import java.util.concurrent.*;
import org.json.JSONTokener;

// Used only in :data. The page has no native bridge or access to local files.
final class BaoerPage {
 static final String HOME="https://baoer.org.cn/";
 final Handler ui=new Handler(Looper.getMainLooper());
 final BlockingQueue<String> replies=new LinkedBlockingQueue<>(2);
 volatile boolean closed;
 WebView view;
 boolean started;
 void eval(String js){
  if(closed)return;
  try{view.evaluateJavascript(js,v->replies.offer(v==null?"null":v));}
  catch(RuntimeException ex){replies.offer("null");}
 }
 @android.annotation.SuppressLint("SetJavaScriptEnabled")
 void open(Context context,String script){
  if(closed)return;
  try{
   view=new WebView(context.getApplicationContext());
   WebSettings s=view.getSettings();
   s.setAllowFileAccess(false);s.setAllowContentAccess(false);
   s.setBlockNetworkImage(true);s.setCacheMode(WebSettings.LOAD_NO_CACHE);
   s.setJavaScriptEnabled(true);
   view.setWebViewClient(new WebViewClient(){
    public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
    public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
     return r.getUrl().toString().startsWith(HOME)?null:
       new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
    }
    public void onPageFinished(WebView w,String url){
     if(!started&&!closed&&HOME.equals(url)){
      started=true;eval(script);
     }
    }
    public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail d){
     replies.offer("null");return true;
    }
   });
   view.loadUrl(HOME);
  }catch(Throwable ex){replies.offer("null");}
 }
 void download(Context context,File file,boolean history)throws Exception{
  String script=DataPipe.read(context.getAssets().open("baoer.js"))+
     "\nstartBaoer("+history+")";
  long until=SystemClock.elapsedRealtime()+35000;
  try(OutputStream out=new BufferedOutputStream(new FileOutputStream(file))){
   ui.post(()->open(context,script));
   int total=0;
   while(SystemClock.elapsedRealtime()<until){
    String encoded=replies.poll(12,TimeUnit.SECONDS);
    if(encoded==null)throw new IOException("page timeout");
    Object value=new JSONTokener(encoded).nextValue();
    if(!(value instanceof String))throw new IOException("page failed");
    String v=(String)value;
    if("end".equals(v)&&total>128)return;
    if("wait".equals(v))Thread.sleep(75);
    else if(v.startsWith(":")){
     byte[] data=Base64.decode(v.substring(1),Base64.DEFAULT);
     if((total+=data.length)>32000000)throw new IOException();
     out.write(data);
    }else throw new IOException("invalid guide");
    ui.post(()->eval("readBaoer()"));
   }
   throw new IOException("download timeout");
  }finally{
   closed=true;
   ui.post(()->{if(view!=null){view.destroy();view=null;}});
  }
 }
}
