package ua.home.cameras;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** Assemble Annex B slices before allowing the live queue to skip to an independent picture. */
final class LiveHevcPictures {
    interface Output { void picture(byte[] bytes,boolean independent); }
    private final byte[][] config=new byte[3][];
    private final ByteArrayOutputStream picture=new ByteArrayOutputStream();
    private boolean hasSlices,independent;

    void read(byte[] block,Output output){
        int start=startCode(block,0);
        while(start>=0){
            int header=start+(block[start+2]==1?3:4);
            int next=startCode(block,header);
            int end=next<0?block.length:next;
            if(header+2<end){
                int type=(block[header]&126)>>1;
                boolean firstSlice=type<32 && (block[header+2]&128)!=0;
                if(hasSlices && (firstSlice || (type>=32 && type<=35) || type==39)){
                    output.picture(picture.toByteArray(),independent);
                    picture.reset();
                    hasSlices=independent=false;
                }
                if(type>=32 && type<=34){
                    config[type-32]=Arrays.copyOfRange(block,start,end);
                }else{
                    if(firstSlice && type>=16 && type<=21){
                        independent=true;
                        for(byte[] parameter:config)if(parameter!=null)picture.write(parameter,0,parameter.length);
                    }
                    if(type<32)hasSlices=true;
                    picture.write(block,start,end-start);
                }
            }
            start=next;
        }
        if(picture.size()>12*1024*1024){picture.reset();hasSlices=independent=false;}
    }

    private static int startCode(byte[] bytes,int from){
        for(int i=from;i+3<bytes.length;i++){
            if(bytes[i]==0 && bytes[i+1]==0 && (bytes[i+2]==1 || (bytes[i+2]==0 && bytes[i+3]==1)))return i;
        }
        return -1;
    }
}
