package tv.lanbo;

import java.util.*;
import org.json.*;
import android.content.SharedPreferences;
import tv.lanbo.Sources.Entry;

final class GuideSources {
 final Epg g;
 final List<Entry> entries=new ArrayList<>();
 GuideSources(Epg epg){
  g=epg;
  for(int i=0;i<2;i++)entries.add(new Entry("builtin"+i,g.labels[i],g.endpoints[i],false));
  try{
   JSONArray all=new JSONArray(g.prefs.getString("subscriptions","[]"));
   for(int i=0;i<all.length();i++){
    JSONObject e=all.getJSONObject(i);
    entries.add(new Entry(e.getString("id"),e.getString("name"),e.getString("url"),false));
   }
  }catch(JSONException ignored){}
  String old=g.custom();
  if(!old.isEmpty()&&find(old)==null){
   entries.add(new Entry(UUID.randomUUID().toString(),"自定义 XMLTV",old,false));
   persist(g.prefs.edit()).apply();
  }
 }
 Entry find(String url){for(Entry e:entries)if(e.url.equals(url))return e;return null;}
 Entry get(String id){
  for(Entry e:entries)if(e.id.equals(id))return e;
  throw new IllegalArgumentException("节目表源已变更，请刷新列表");
 }
 Entry current(){
  Entry e=g.primary()==2?find(g.custom()):entries.get(g.primary());
  return e==null?entries.get(0):e;
 }
 boolean builtin(Entry e){return e==entries.get(0)||e==entries.get(1);}
 JSONArray list(boolean storage){
  JSONArray out=new JSONArray();
  for(Entry e:entries)try{
   if(storage&&builtin(e))continue;
   JSONObject row=new JSONObject().put("id",e.id).put("name",e.name);
   if(storage)row.put("url",e.url);
   else row.put("host",e.host()).put("builtin",builtin(e));
   out.put(row);
  }catch(JSONException impossible){throw new IllegalStateException(impossible);}
  return out;
 }
 SharedPreferences.Editor persist(SharedPreferences.Editor edit){
  return edit.putString("subscriptions",list(true).toString());
 }
 void select(Entry e,boolean auto,boolean backup){
  if(!entries.contains(e))throw new IllegalArgumentException("请选择节目表源");
  persist(g.prefs.edit()).putInt("primary",Math.min(2,entries.indexOf(e)))
   .putString("custom",builtin(e)?"":e.url).putBoolean("auto",auto).putBoolean("backup",backup).apply();
  g.invalidateJobs();g.refresh(true);
 }
 void save(String id,String name,String url,boolean use){
  Entry old=id.isEmpty()?null:get(id);
  if(old!=null&&builtin(old))throw new IllegalArgumentException("内置源不可修改");
  name=name.trim();url=url.trim();
  if(name.isEmpty()||name.length()>48)throw new IllegalArgumentException("名称请填写 1 至 48 个字");
  if(url.length()>4096||!Playlist.valid(url)||!url.matches("(?i)https?://.+"))throw new IllegalArgumentException("请填写有效的 HTTP 或 HTTPS 节目表链接");
  if(find(url)!=null&&find(url)!=old)throw new IllegalArgumentException("该链接已存在，请直接切换");
  boolean active=current()==old;
  Entry e=new Entry(old==null?UUID.randomUUID().toString():id,name,url,false);
  if(old==null)entries.add(e);else entries.set(entries.indexOf(old),e);
  if(use||active)select(e,g.auto(),g.backup());else persist(g.prefs.edit()).apply();
 }
 void remove(Entry e){
  if(builtin(e)||e==current())throw new IllegalArgumentException("不能删除内置源或使用中的节目表源");
  entries.remove(e);persist(g.prefs.edit()).apply();
 }
}
