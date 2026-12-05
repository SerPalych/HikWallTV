package ua.home.cameras;

import java.io.*;
import java.util.Arrays;

/** Convert Hikvision private G.711 PES to timestamped LPCM that the TV's MPEG-PS player understands. */
final class ArchiveAudio {
    private final java.util.ArrayDeque<long[]> anchors=new java.util.ArrayDeque<>();
    boolean trackPictures;
    private long pendingClock=-1;
    private byte[] tail=new byte[0];
    private final int[] codecs=new int[256];
    private static int u16(byte[] b,int n){return ((b[n]&255)<<8)|(b[n+1]&255);}

    void finish(OutputStream sink) throws IOException {
        sink.write(tail);
        tail=new byte[0];
    }

    void write(OutputStream sink,byte[] chunk) throws IOException {
        byte[] b=chunk;
        if(tail.length!=0){
            b=Arrays.copyOf(tail,tail.length+chunk.length);
            System.arraycopy(chunk,0,b,tail.length,chunk.length);
        }
        int pos=0;
        while(pos+6<=b.length){
            int start=pos;
            while(pos+6<=b.length && !(b[pos]==0 && b[pos+1]==0 && b[pos+2]==1 && (b[pos+3]&255)>=185))pos++;
            if(pos>start)sink.write(b,start,pos-start);
            if(pos+6>b.length)break;
            int sid=b[pos+3]&255,length=6+u16(b,pos+4);
            if(sid==186){
                if(pos+14>b.length)break;
                length=(b[pos+4]&0xc0)==0x40?14+(b[pos+13]&7):12;
            }else if(sid==185)length=4;
            if(pos+length>b.length)break;
            if(sid==188)map(b,pos,length);
            if(trackPictures && pendingClock>=0 && sid==224 && length>=14 && (b[pos+7]&0x80)!=0){
                int q=pos+9;
                long pts=((long)(b[q]&14)<<29)|((long)(b[q+1]&255)<<22)|((long)(b[q+2]&254)<<14)|
                         ((b[q+3]&255)<<7)|((b[q+4]&254)>>1);
                synchronized(this){
                    anchors.addLast(new long[]{pts,pendingClock});
                    pendingClock=-1;
                }
            }
            if((codecs[sid]==0x90||codecs[sid]==0x91) && length>9 && (b[pos+6]&0xc0)==0x80)
                pcm(sink,b,pos,length,codecs[sid]==0x90);
            else sink.write(b,pos,length);
            pos+=length;
        }
        tail=Arrays.copyOfRange(b,pos,b.length);
    }
    private void map(byte[] b,int start,int length){
        if(length<16)return;
        int i=start+10+u16(b,start+8);
        if(i+2>start+length-4)return;
        // Hikvision's program-stream map carries the camera time at this keyframe.
        for(int d=start+10;d+2<=i;){
            int size=b[d+1]&255;
            if(d+2+size>i)break;
            if((b[d]&255)==0x40 && size>=9 && b[d+2]=='H' && b[d+3]=='K'){
                int v=(u16(b,d+7)<<16)|u16(b,d+9);
                int hour=v>>>18&31,min=v>>>12&63,sec=v>>>6&63;
                if(hour<24 && min<60 && sec<60){
                    pendingClock=((hour*60L+min)*60+sec)*1000;
                }
            }
            d+=2+size;
        }
        int end=Math.min(start+length-4,i+2+u16(b,i));
        for(i+=2;i+4<=end;i+=4+u16(b,i+2))codecs[b[i+1]&255]=b[i]&255;
    }
    synchronized long frameTime(long micros,long fallback){
        long pts=micros*9/100;
        long[] chosen=null;
        for(long[] anchor:anchors){
            long diff=((pts-anchor[0]+(1L<<32))&0x1ffffffffL)-(1L<<32);
            if(chosen!=null && diff<0)break;
            chosen=anchor;
        }
        if(chosen==null)return fallback;
        while(anchors.peekFirst()!=chosen)anchors.removeFirst();
        long diff=((pts-chosen[0]+(1L<<32))&0x1ffffffffL)-(1L<<32);
        return Math.abs(diff)>90000L*300?fallback:chosen[1]+diff/90;
    }
    private void pcm(OutputStream sink,byte[] b,int p,int len,boolean alaw)throws IOException{
        int header=9+(b[p+8]&255),start=p+header,end=p+len;
        if(start>=end){sink.write(b,p,len);return;}
        if(end-start>4 && b[start]==0 && b[start+1]==1 && b[start+3]==0 && (b[start+2]&255)*2==end-start-4)start+=4;
        for(int at=start;at<end;){
            int samples=Math.min(5000,end-at);
            byte[] pes=new byte[header+7+12*samples];
            System.arraycopy(b,p,pes,0,header);pes[3]=(byte)0xbd;
            int size=pes.length-6;pes[4]=(byte)(size>>8);pes[5]=(byte)size;
            if(at!=start && (pes[7]&0x80)!=0 && header>=14){
                long pts=((long)(pes[9]&14)<<29)|((long)(pes[10]&255)<<22)|((long)(pes[11]&254)<<14)|((pes[12]&255)<<7)|((pes[13]&254)>>1);
                pts+=(at-start)*90000L/8000;
                pes[9]=(byte)((pes[9]&0xf1)|((pts>>>29)&14));pes[10]=(byte)(pts>>>22);pes[11]=(byte)((pts>>>14)|1);
                pes[12]=(byte)(pts>>>7);pes[13]=(byte)((pts<<1)|1);
            }
            pes[header]=(byte)0xa0;pes[header+1]=1;pes[header+3]=4;pes[header+6]=(byte)0x80;
            int dst=header+7;
            for(int i=at;i<at+samples;i++){
                int s=CameraAudio.decode(b[i],alaw),next=i+1<end?CameraAudio.decode(b[i+1],alaw):s;
                for(int j=0;j<6;j++){int v=s+(next-s)*j/6;pes[dst++]=(byte)(v>>8);pes[dst++]=(byte)v;}
            }
            sink.write(pes);at+=samples;
        }
    }
}
