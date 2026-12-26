package tv.lanbo;

import static tv.lanbo.ProbePolicy.Mode.*;

public class TestProbePolicy {
 public static void main(String[] args){
  ProbePolicy p=new ProbePolicy();
  String first="https://example.org/live.m3u8";
  for(String src:new String[]{first,"http://example.org/main.ts","udp://239.0.0.1:1234","rtsp://example.org/live","https://example.org/stream?id=1"})
   assert p.select(src,false,false)==LIVE;
  assert p.select(first,true,false)==NORMAL;
  assert p.select("https://example.org/a.mp4?x=1",false,false)==NORMAL;
  assert p.select(first,false,true)==WIDE;
  assert p.select(first,false,false)==LIVE;
  p.clean(first,LIVE);
  assert p.select(first,false,false)==QUICK;
  assert p.select(first,true,false)==NORMAL;
  assert p.select(first,false,true)==WIDE;
  p.reject(first);
  assert p.select(first,false,false)==LIVE;
  p.remember(first);
  assert p.select(first,false,false)==WIDE;
  assert p.select(first+"?other",false,false)==LIVE;
  for(int i=0;i<64;i++)p.remember("stream"+i);
  assert p.select(first,false,false)==LIVE;
  assert p.tune(first,false,false,true,false)==TUNE;
  assert p.tune(first,false,false,true,true)==LIVE;
  assert p.tune(first,true,false,true,false)==NORMAL;
  assert p.tune(first,false,true,true,false)==WIDE;
  p.clean(first,TUNE);
  assert p.tune(first,false,false,false,false)==QUICK;
  assert p.tune(first,false,false,true,false)==TUNE;
  assert p.tune(first,false,false,false,true)==LIVE;
  p.remember(first);
  assert p.tune(first,false,false,true,false)==WIDE;
  for(boolean low:new boolean[]{true,false}){
   assert ProbePolicy.bytes(TUNE,low).equals(ProbePolicy.bytes(LIVE,low));
   assert Double.parseDouble(ProbePolicy.seconds(TUNE,low))<Double.parseDouble(ProbePolicy.seconds(LIVE,low));
   assert Double.parseDouble(ProbePolicy.seconds(TUNE,low))>Double.parseDouble(ProbePolicy.seconds(QUICK,low));
   assert Integer.parseInt(ProbePolicy.bytes(LIVE,low))<Integer.parseInt(ProbePolicy.bytes(NORMAL,low));
   assert Double.parseDouble(ProbePolicy.seconds(LIVE,low))<Double.parseDouble(ProbePolicy.seconds(NORMAL,low));
  }
  System.out.println("Live, replay, retry and bounded compatibility history OK");
 }
}
