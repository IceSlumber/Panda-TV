package tv.lanbo;
class TestReplay {
 public static void main(String[] args)throws Exception{
  String list="#EXTM3U\n#EXTINF:-1 catchup=\"append\" catchup-days=\"3\" catchup-source=\"?start=${start}&duration=${duration}\",Demo\nhttps://example.org/channel\n#EXTINF:-1,Live\nhttps://example.org/live";
  java.util.List<Playlist.Channel> rows=Playlist.parse(list,"");
  long now=System.currentTimeMillis()/1000*1000;
  String url=rows.get(0).replay(now-3600000,now);
  assert url.equals("https://example.org/channel?start="+(now/1000-3600)+"&duration=3600"):url;
  assert rows.get(1).replay(now-3600000,now)==null;
  assert rows.get(0).replay(now-86400000L*4,now)==null;
  assert rows.get(0).replay(now,now+100000)==null;
  Playlist.Channel c=Playlist.parse("#EXTM3U catchup='append' catchup-days=3 catchup-source='?playseek={startCN}-{endCN}'\n#EXTINF:-1,Demo\nhttps://example.org/live?key=a","").get(0);
  assert c.days==3;
  assert c.expand(c.template,0,3600000,7200000).equals("https://example.org/live?key=a&playseek=19700101080000-19700101090000");
  assert c.expand("/archive?time={utc}&end={utcend}",1000,5000,6000).equals("https://example.org/archive?time=1&end=5");
  assert c.expand("?time={bad}",0,1,2)==null;
  String live="https://example.org/gslbserv.iptv.nm.chinamobile.com/PLTV/1/224/2/1.m3u8?fmt=ts";
  Playlist.Channel auto=Playlist.parse("#EXTM3U\n#EXTINF:-1,CCTV2\n"+live,"").get(0);
  assert auto.automatic&&auto.expand(auto.template,1798153260000L,1798160400000L,now).equals(live+"&playseek=20261225070100-20261225090000");
  assert !Playlist.parse("#EXTINF:-1 catchup=none,CCTV2\n"+live,"").get(0).automatic;
  assert !Playlist.parse(live+"&playseek=foo","").get(0).automatic;
  assert !Playlist.parse(live.replace("nm.chinamobile","other"),"").get(0).automatic;
  System.out.println("Replay rules OK");
 }
}
