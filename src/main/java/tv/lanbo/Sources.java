package tv.lanbo;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.*;
import java.util.*;

final class Sources {
 static final class Entry {
  final String id,name,url;
  final boolean direct;
  Entry(String id,String name,String url,boolean direct){
   this.id=id;this.name=name;this.url=url;this.direct=direct;
  }
  String host(){return Uri.parse(url).getHost();}
 }
 final Main a;
 final SharedPreferences db;
 final List<Entry> entries=new ArrayList<>();
 Sources(Main main){
  a=main;db=a.getSharedPreferences("sources",0);
  try{
   JSONArray list=new JSONArray(db.getString("list","[]"));
   for(int i=0;i<list.length();i++){
    JSONObject j=list.getJSONObject(i);
    if(Playlist.valid(j.getString("url")))entries.add(new Entry(j.getString("id"),j.getString("name"),j.getString("url"),j.optBoolean("direct")));
   }
  }catch(JSONException ignored){}
  String current=a.prefs.getString("source","");
  if(!db.contains("list")&&Playlist.valid(current))save("",Uri.parse(current).getHost(),current,current.equals(a.prefs.getString("data","")));
 }
 Entry byId(String id){for(Entry e:entries)if(e.id.equals(id))return e;return null;}
 Entry find(String url){for(Entry e:entries)if(e.url.equals(url))return e;return null;}
 Entry staged;
 Entry current(){return staged!=null&&staged.url.equals(a.pendingSource)?staged:find(a.sourceUrl());}
 void commitEdit(){
  if(staged==null||!staged.url.equals(a.pendingSource))return;
  int i=entries.indexOf(byId(staged.id));
  if(i>=0){entries.set(i,staged);persist();}
  staged=null;
 }
 String label(){
  Entry e=current();return e!=null?e.name:a.sourceUrl().isEmpty()?"未设置":a.sourceUrl().startsWith("content:")?"本地文件":Uri.parse(a.sourceUrl()).getHost();
 }
 JSONArray list(boolean includeLinks){
  JSONArray out=new JSONArray();
  for(Entry e:entries)try{
   JSONObject j=new JSONObject().put("id",e.id).put("name",e.name).put("host",e.host()).put("direct",e.direct);
   if(includeLinks)j.put("url",e.url);out.put(j);
  }catch(JSONException impossible){throw new IllegalStateException(impossible);}
  return out;
 }
 void persist(){db.edit().putString("list",list(true).toString()).apply();}
 void check(){
  if(a.busy||a.pendingSource!=null)throw new IllegalArgumentException("正在切换，请稍候");
 }
 Entry save(String id,String name,String url,boolean direct){return save(id,name,url,direct,false);}
 Entry save(String id,String name,String url,boolean direct,boolean use){
  check();name=name.trim();url=url.trim();
  Entry old=byId(id);
  if(old==null&&!id.isEmpty())throw new IllegalArgumentException("该节目源已删除");
  if(url.isEmpty()&&old!=null)url=old.url;
  if(!Playlist.valid(url)||url.length()>4096)throw new IllegalArgumentException("请填写有效的 HTTP、HTTPS 或 RTSP 链接");
  if(name.isEmpty()||name.length()>48)throw new IllegalArgumentException("名称请填写 1 至 48 个字");
  if(find(url)!=null&&find(url)!=old)throw new IllegalArgumentException("链接已保存，请直接切换或编辑");
  Entry e=new Entry(old==null?UUID.randomUUID().toString():id,name,url,direct);
  // Keep the current subscription intact until its replacement actually plays.
  if(old!=null&&old==current()&&(!old.url.equals(url)||old.direct!=direct)){
   if(!use)throw new IllegalArgumentException("修改正在使用的地址或类型，请选择保存并切换");
   staged=e;return e;
  }
  if(old==null)entries.add(e);else entries.set(entries.indexOf(old),e);
  persist();return e;
 }
 void remove(Entry e){
  check();if(e==null)throw new IllegalArgumentException("该节目源已删除");
  if(e==current())throw new IllegalArgumentException("请先切换到其他节目源");
  entries.remove(e);persist();a.position.edit().remove(e.id).apply();
 }
 void use(Entry e){
  check();if(e==null)throw new IllegalArgumentException("请选择节目源");
  a.load(e.url,e.direct?e.url:null,false);
 }
}
