package ua.home.cameras;

import android.graphics.*;
import android.view.TextureView;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import static org.bytedeco.ffmpeg.global.avutil.*;

/** Presents decoded pictures against recorder time, with a single clock shared by all tiles. */
final class ArchiveRenderer {
    final TextureView view;
    final CameraFeed feed;
    volatile long requested,buffered=-1,displayed=-1;
    volatile boolean ended;
    boolean single;
    private Thread worker;

    ArchiveRenderer(TextureView view,CameraFeed feed){
        this.view=view;this.feed=feed;requested=feed.recording.toLocalTime().toSecondOfDay()*1000L;
    }
    void start(InputStream input,ArchiveAudio packets){
        worker=new Thread(()->decode(input,packets),"archive-decoder-"+feed.channel);
        worker.start();
    }
    synchronized void cancel(){if(worker!=null)worker.interrupt();}
    private void decode(InputStream input,ArchiveAudio packets){
        Bitmap bitmap=null;
        try(InputStream source=input;FFmpegFrameGrabber decoder=new FFmpegFrameGrabber(source,0)){
            decoder.setFormat("mpeg");
            decoder.setOption("probesize","524288");decoder.setOption("analyzeduration","350000");
            decoder.setVideoOption("threads",single?"4":feed.tileCount>4?"1":"2");decoder.setVideoOption("skip_loop_filter","all");
            decoder.setImageScalingFlags(org.bytedeco.ffmpeg.global.swscale.SWS_FAST_BILINEAR);
            decoder.setPixelFormat(AV_PIX_FMT_RGBA);
            decoder.setAudioChannels(1);decoder.setSampleRate(16000);decoder.setSampleFormat(AV_SAMPLE_FMT_S16);
            decoder.startUnsafe();
            feed.decodedFormat(decoder.getVideoCodecName());
            android.util.Log.i("CameraFormat","archive channel="+feed.channel+" codec="+decoder.getVideoCodecName()+" tiles="+feed.tileCount);
            int originalWidth=decoder.getImageWidth(),originalHeight=decoder.getImageHeight();
            if(originalWidth<=0 || originalHeight<=0)throw new IllegalStateException("No video track");
            int width=Math.min(single?1280:640,Math.max(32,originalWidth/32*32));
            int height=Math.max(2,(int)Math.round(width*(double)originalHeight/originalWidth));
            decoder.setImageWidth(width);decoder.setImageHeight(height);
            bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            long firstPts=-1,origin=feed.recording.toLocalTime().toSecondOfDay()*1000L;
            Frame frame;
            while(!feed.closed && (frame=decoder.grab())!=null){
                if(frame.image==null && frame.samples==null)continue;
                if(firstPts<0)firstPts=frame.timestamp;
                long when=packets.frameTime(frame.timestamp,origin+(frame.timestamp-firstPts)/1000);
                if(frame.image==null){
                    if(!feed.paused && feed.audible() && Math.abs(when-requested)<350 && frame.samples[0] instanceof ShortBuffer){
                        ShortBuffer data=(ShortBuffer)frame.samples[0];short[] samples=new short[data.remaining()];
                        data.get(samples);
                        feed.sound.accept(samples,16000);
                    }
                    continue;
                }
                buffered=when;
                while(!feed.closed && when>requested+80)Thread.sleep(15);
                if(feed.closed)break;
                if(when<requested-650 || displayed>=0 && when>=displayed && when-displayed<65)continue;
                synchronized(this){
                if(feed.closed || !view.isAvailable())continue;
                ByteBuffer pixels=(ByteBuffer)frame.image[0];pixels.position(0);bitmap.copyPixelsFromBuffer(pixels);
                Canvas canvas=view.lockCanvas();
                if(canvas==null)continue;
                try{
                    float scale=Math.min(canvas.getWidth()/(float)width,canvas.getHeight()/(float)height);
                    float x=(canvas.getWidth()-width*scale)/2,y=(canvas.getHeight()-height*scale)/2;
                    canvas.drawColor(Color.BLACK);canvas.drawBitmap(bitmap,null,new RectF(x,y,x+width*scale,y+height*scale),paint);
                }finally{view.unlockCanvasAndPost(canvas);}
                displayed=when;
                }
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(Exception|LinkageError e){
            if(!feed.closed){android.util.Log.e("ArchiveRenderer","channel="+feed.channel,e);feed.error(AppLanguage.text(R.string.recording_decode_error));}
        }finally{ended=true;if(bitmap!=null)bitmap.recycle();}
    }
}
