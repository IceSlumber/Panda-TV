package tv.lanbo;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

final class Playlist {
 static class Channel {
  final String name,url,group;
  String tvg="",template="";
  int days=7,customDays=7;
  String custom="",aspectKey;
  boolean declared,automatic,duplicate;
  void detect(String mode){
   if(declared||!mode.isEmpty()||days==0)return;
   URI uri=URI.create(url);
   String path=uri.getRawPath(),query=uri.getRawQuery();
   if(path==null||!path.startsWith("/gslbserv.iptv.nm.chinamobile.com/PLTV/")||
      !path.endsWith(".m3u8")||uri.getFragment()!=null||
      query!=null&&query.toLowerCase(Locale.ROOT).contains("playseek="))return;
   template="?playseek={startCN}-{endCN}";
   automatic=true;
  }
  String ruleKey(String source){
   String id=source+"\n"+group+"\n"+name+"\n"+url;
   return UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
  }
  static String stamp(long time){
   java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyyMMddHHmmss",Locale.US);
   f.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));return f.format(new Date(time));
  }
  String expand(String rule,long start,long end,long now){
   if(rule.isEmpty())return null;
   String t=rule.replace("${","{");
   if(!t.contains("{utc}")&&!t.contains("{start}")&&!t.contains("{startCN}"))return null;
   t=t.replace("{utc}",""+start/1000).replace("{start}",""+start/1000)
    .replace("{end}",""+end/1000).replace("{utcend}",""+end/1000)
    .replace("{duration}",""+((end-start)/1000)).replace("{lutc}",""+now/1000);
   if(t.contains("{startCN}"))t=t.replace("{startCN}",stamp(start));
   if(t.contains("{endCN}"))t=t.replace("{endCN}",stamp(end));
   if(t.startsWith("?")||t.startsWith("&"))t="{url}"+(url.contains("?")?"&":"?")+t.substring(1);
   if(t.startsWith("{url}"))t=url+t.substring(5);
   if(t.startsWith("/"))try{t=new URL(new URL(url),t).toString();}catch(Exception ex){return null;}
   return !t.contains("{")&&valid(t)?t:null;
  }
  String replay(long start,long end){
   long now=System.currentTimeMillis();
   int window=custom.isEmpty()?days:customDays;
   if(end>now||start>=end||start<now-window*86400000L)return null;
   return expand(custom.isEmpty()?template:custom,start,end,now);
  }
  String replayInfo(){
   long t=System.currentTimeMillis();
   if(replay(t-3600000,t-1000)!=null)return (!custom.isEmpty()?"自定义回看":automatic?"自动识别回看":"订阅回看")+" · 最长 "+(custom.isEmpty()?days:customDays)+" 天，实际以服务商为准";
   return declared?"订阅的回看规则不可用，请核对服务商格式":"该频道未提供回看地址，仅能查看节目单";
  }
  Channel(String n,String u,String g){name=n;url=u;group=g;}
 }
 // A distinct HD listing is a different channel selection. Never use partial
 // name matches or silently choose one of several providers with the same name.
 static int hdIndex(List<Channel> channels,Channel current){
  String name=current.name.toUpperCase(Locale.ROOT).replace(" ","");
  if(!name.endsWith("4K")&&!name.endsWith("8K"))return -1;
  String base=name.substring(0,name.length()-2);
  if(base.isEmpty())return -1;
  int found=-1;
  for(int i=0;i<channels.size();i++){
   Channel other=channels.get(i);
   String n=other.name.replace(" ","");
   if((n.equalsIgnoreCase(base)||n.equalsIgnoreCase(base+"高清"))&&!current.url.equals(other.url)){
    if(found!=-1)return -1;
    found=i;
   }
  }
  return found;
 }
 static Pattern attribute(String key){
  return Pattern.compile("(?:^|\\s)"+key+"\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s,]+))",Pattern.CASE_INSENSITIVE);
 }
 static final Pattern TVG=attribute("tvg-id"),MODE=attribute("catchup"),RULE=attribute("catchup-source"),DAYS=attribute("catchup-days");
 static String attr(String text,Pattern key){
  Matcher m=key.matcher(text);
  if(m.find())for(int i=1;i<=3;i++)if(m.group(i)!=null)return m.group(i);
  return "";
 }
 static final Pattern GROUP=Pattern.compile("group-title=\"([^\"]*)\"",Pattern.CASE_INSENSITIVE);
 static boolean valid(String s){
  if(s==null||s.indexOf("://")<0)return false;
  try{ URI u=new URI(s); return u.getHost()!=null && ("http".equalsIgnoreCase(u.getScheme())||"https".equalsIgnoreCase(u.getScheme())||"rtsp".equalsIgnoreCase(u.getScheme())); }catch(Exception e){return false;}
 }
 // Compute once on the loading worker rather than scanning the playlist
 // on every remote-control press. Preserve the existing aspect-key format.
 static void markDuplicates(List<Channel> list){
  HashMap<String,Channel> seen=new HashMap<>();
  for(Channel c:list){
   Channel previous=seen.put(c.group+"\n"+c.name,c);
   if(previous!=null)c.duplicate=previous.duplicate=true;
  }
 }
 static List<Channel> parse(String data,String base)throws Exception{
  ArrayList<Channel> out=new ArrayList<>();
  if(data.contains("#EXT-X-") && valid(base)){out.add(new Channel("直播频道",base,"HLS"));return out;}
  String meta="",header="",name="",group="",section="";
  BufferedReader r=new BufferedReader(new StringReader(data));
  String s;
  while((s=r.readLine())!=null){
   s=s.replace("\ufeff","").trim();
   if(s.isEmpty())continue;
   if(s.startsWith("#EXTINF")){
    meta=s;name=s.substring(s.lastIndexOf(',')+1).trim();
    Matcher m=GROUP.matcher(s); group=m.find()?m.group(1):section;continue;
   }
   if(s.startsWith("#EXTM3U"))header=s;
   if(s.startsWith("#EXTGRP:"))group=s.substring(8).trim();
   if(s.startsWith("#"))continue;
   int c=s.indexOf(',');
   if(c>0 && !valid(s) && name.isEmpty()){
    name=s.substring(0,c).trim();s=s.substring(c+1).trim();
    if(s.equalsIgnoreCase("#genre#")){section=name;name="";continue;}
    group=section;
   }
   if(!valid(s)&&valid(base)&&!name.isEmpty())try{s=new URL(new URL(base),s).toString();}catch(Exception ignored){}
   if(valid(s)){
    Channel ch=new Channel(name.isEmpty()?"频道 "+(out.size()+1):name,s,group);
    String mode="";
    if(!meta.isEmpty()){
     String attrs=meta+" "+header;
     ch.tvg=attr(meta,TVG);
     mode=attr(attrs,MODE);String t=attr(attrs,RULE);
     ch.declared=!t.isEmpty()||!mode.isEmpty()&&!mode.equalsIgnoreCase("none")&&!mode.equalsIgnoreCase("off");
     if(mode.equalsIgnoreCase("none")||mode.equalsIgnoreCase("off"))t="";
     if(mode.equalsIgnoreCase("append")&&!t.isEmpty()&&!t.startsWith("?")&&!t.startsWith("&"))t="{url}"+t;
     ch.template=t.replace("&amp;","&");
     String window=attr(attrs,DAYS);
     if(!window.isEmpty())try{ch.days=Math.min(7,Math.max(0,Integer.parseInt(window)));}catch(NumberFormatException ignored){}
    }
    ch.detect(mode);
    out.add(ch);
   }
   meta="";
   name="";group="";
   if(out.size()>=15000)break;
  }
  if(out.isEmpty())throw new IOException();
  return out;
 }
}
