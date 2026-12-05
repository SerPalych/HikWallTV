package ua.home.cameras;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Receives mono G.711 from the recorder. SDK callbacks never wait on the audio device. */
final class CameraAudio {
    private final ArrayBlockingQueue<short[]> pcm=new ArrayBlockingQueue<>(64);
    private Thread writer;
    private volatile int volume;
    private volatile boolean closed;
    private AudioTrack track;
    synchronized void volume(int value){
        volume=value;
        if(value==0)pcm.clear();
        if(track!=null)track.setVolume(value/100f);
    }
    boolean rtp(byte[] data,int size){
        if(size<12 || (data[0]&192)!=128)return false;
        int pt=data[1]&127;
        if(pt!=0 && pt!=8)return false;
        int start=12+4*(data[0]&15);
        if((data[0]&16)!=0){
            if(start+4>size)return true;
            start+=4+4*((data[start+2]&255)*256+(data[start+3]&255));
        }
        if((data[0]&32)!=0)size-=data[size-1]&255;
        if(start<size)accept(data,start,size,pt==8,8000);
        return true;
    }
    void accept(byte[] data,int begin,int end,boolean alaw,int rate){
        if(closed||volume==0||begin>=end)return;
        short[] samples=new short[end-begin];
        for(int i=begin;i<end;i++)samples[i-begin]=decode(data[i],alaw);
        accept(samples,rate);
    }
    void accept(short[] samples,int rate){
        synchronized(this){
            if(closed||volume==0)return;
            if(writer==null){writer=new Thread(()->play(rate),"camera-audio");writer.start();}
            if(!pcm.offer(samples)){pcm.poll();pcm.offer(samples);}
        }
    }
    static short decode(byte sample,boolean alaw){
            int v=(sample&255)^(alaw?0x55:0xff),exponent=(v>>4)&7;
            int level;
            if(alaw){
                level=(v&15)<<4;
                level=exponent==0?level+8:(level+264)<<(exponent-1);
                return (short)((v&128)!=0?level:-level);
            }else{
                level=((((v&15)<<3)+132)<<exponent)-132;
                return (short)((v&128)==0?level:-level);
            }
    }
    private void play(int rate){
        AudioTrack device=null;
        try{
            int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            device=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()).setAudioFormat(new AudioFormat.Builder()
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(rate/4,min)).build();
            synchronized(this){if(closed)return;track=device;device.setVolume(volume/100f);device.play();}
            while(!closed){
                short[] buf=pcm.poll(1,TimeUnit.SECONDS);if(buf==null||volume==0)continue;
                for(int i=0;i<buf.length && !closed;){
                    int written=device.write(buf,i,buf.length-i,AudioTrack.WRITE_BLOCKING);if(written<=0)break;i+=written;
                }
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(IllegalStateException|IllegalArgumentException e){android.util.Log.w("CameraAudio","AudioTrack unavailable",e);}
        finally{
            synchronized(this){track=null;}
            if(device!=null)device.release();
        }
    }
    synchronized void close(){closed=true;pcm.clear();if(track!=null)track.setVolume(0);if(writer!=null)writer.interrupt();}
}
