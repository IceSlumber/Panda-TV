package tv.lanbo;

import java.io.*;

// Sample the reassembled stream, never the unordered Range responses.
final class SegmentWatch extends OutputStream {
 final OutputStream sink;
 final byte[] counters=new byte[8192],header=new byte[6];
 long bytes,writeNanos;
 int skips,sync;
 boolean standard;
 SegmentWatch(OutputStream out){sink=out;}
 public void write(int b)throws IOException{write(new byte[]{(byte)b},0,1);}
 public void write(byte[] b,int off,int len)throws IOException{
  int n=(int)Math.min(len,188L*1024-bytes);
  int i=0;
  while(i<n){
   int at=(int)((bytes+i)%188),step=Math.min(n-i,188-at);
   if(at<6){
    System.arraycopy(b,off+i,header,at,Math.min(step,6-at));
    if(at+step>=6)packet();
   }
   i+=step;
  }
  bytes+=len;long t=System.nanoTime();sink.write(b,off,len);writeNanos+=System.nanoTime()-t;
 }
 void packet(){
  if(header[0]!=0x47){if(standard)skips++;sync=0;return;}
  if(++sync>=5)standard=true;
  int pid=(header[1]&31)*256+(header[2]&255);
  if(pid==8191||(header[3]&16)==0)return;
  int seq=header[3]&15,last=counters[pid]-1;
  boolean reset=(header[3]&32)!=0&&header[4]!=0&&(header[5]&128)!=0;
  if(!reset&&last>=0&&last!=seq&&((last+1)&15)!=seq)skips++;
  counters[pid]=(byte)(seq+1);
 }
}