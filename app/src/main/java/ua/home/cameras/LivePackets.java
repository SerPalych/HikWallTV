package ua.home.cameras;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** Unpacks H.264/H.265 over RTP from the native DVR preview callback. */
final class LivePackets {
    String demux;
    int encoding=-1;
    boolean elementary;
    private boolean rawPs;
    private int payloadType = -1;
    private int expectedSequence;
    private ByteArrayOutputStream fragment;
    private static final byte[] START = {0,0,0,1};

    byte[] read(byte[] p, int n) {
        if (p == null || n < 4 || n > p.length) return null;
        if(elementary || rawPs)return Arrays.copyOf(p,n);
        if (demux == null && p[0]==0 && p[1]==0 && p[2]==1 && (p[3]&255)==186) {
            rawPs=true;
            demux="ps";
            return Arrays.copyOf(p,n);
        }
        if(demux==null && p[0]==0 && p[1]==0){
            int header=p[2]==1?3:p[2]==0 && p[3]==1?4:-1;
            if(header>=0 && header+1<n){
                demux=codec(p,header,n,false);
                if(demux!=null){elementary=true;return Arrays.copyOf(p,n);}
            }
        }
        if (n<12 || (p[0]&192)!=128) return null;
        int off=12+4*(p[0]&15);
        if ((p[0]&16)!=0) {
            if(off+4>n)return null;
            off+=4+4*word(p,off+2);
        }
        if((p[0]&32)!=0)n-=p[n-1]&255;
        if(off+2>n)return null;
        int pt=p[1]&127, avc=p[off]&31, hevc=(p[off]&126)>>1;
        if(demux==null) {
            if(off+4<=n && p[off]==0 && p[off+1]==0 && p[off+2]==1 && (p[off+3]&255)==186)demux="ps";
            else demux=codec(p,off,n,true);
            if(demux==null)return null;
            payloadType=pt;
        }
        if(pt!=payloadType)return null;
        if("ps".equals(demux))return Arrays.copyOfRange(p,off,n);
        int seq=word(p,2);
        if(seq!=expectedSequence)fragment=null;
        expectedSequence=(seq+1)&65535;
        boolean h265="hevc".equals(demux);
        int kind=h265?hevc:avc;
        if(kind==(h265?49:28)) {
            int header=off+(h265?2:1);
            if(header+1>=n)return null;
            int flags=p[header]&255;
            if((flags&128)!=0){
                fragment=new ByteArrayOutputStream();
                fragment.write(START,0,4);
                if(h265){fragment.write((p[off]&129)|((flags&63)<<1));fragment.write(p[off+1]);}
                else fragment.write((p[off]&224)|(flags&31));
            }
            if(fragment==null)return null;
            fragment.write(p,header+1,n-header-1);
            if(fragment.size()>8*1024*1024){fragment=null;return null;}
            if((flags&64)==0)return null;
            byte[] result=fragment.toByteArray(); fragment=null;return result;
        }
        if(kind!=(h265?48:24)){
            if(kind>(h265?47:23))return null;
            byte[] unit=new byte[4+n-off];
            unit[3]=1;
            System.arraycopy(p,off,unit,4,n-off);
            return unit;
        }
        ByteArrayOutputStream out=new ByteArrayOutputStream(n-off);
        off+=h265?2:1;
        while(off+2<=n){int len=word(p,off);off+=2;if(len==0||off+len>n)return null;
            out.write(START,0,4);out.write(p,off,len);off+=len;}
        return out.toByteArray();
    }
    private String codec(byte[] p,int off,int end,boolean rtp){
        int avc=p[off]&31,hevc=(p[off]&126)>>1;
        if(hevc>=32 && hevc<=34 && (p[off]&1)==0 && (p[off+1]&7)!=0)return "hevc";
        if(avc==7)return "h264";
        if(rtp && avc==24 && off+3<end && (p[off+3]&31)==7)return "h264";
        if(rtp && hevc==48 && off+4<end && ((p[off+4]&126)>>1)==32)return "hevc";
        if(rtp && hevc==49 && off+2<end && (p[off+2]&0xbf)==(128|32))return "hevc";
        if(rtp && avc==28 && off+2<end && (p[off+1]&0x9f)==(128|7))return "h264";
        if(encoding==10 && hevc<=31 && (p[off+1]&7)!=0)return "hevc";
        if((encoding==1 || encoding==0) && (avc==5 || avc==8))return "h264";
        return null;
    }
    private static int word(byte[] b,int i){return ((b[i]&255)<<8)|(b[i+1]&255);}
}
