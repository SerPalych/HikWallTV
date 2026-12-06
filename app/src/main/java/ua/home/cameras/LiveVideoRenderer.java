package ua.home.cameras;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.TextureView;
import android.widget.FrameLayout;
import java.io.InputStream;
import java.nio.ByteBuffer;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.FrameGrabber;
import org.bytedeco.ffmpeg.avutil.AVFrame;
import java.util.concurrent.CountDownLatch;
import static org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUV420P;
import static org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUVJ420P;
import static org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_RGBA;
import static org.bytedeco.ffmpeg.global.swscale.SWS_FAST_BILINEAR;

/** Decode complete pictures from an Annex B live video stream. */
final class LiveVideoRenderer {
    private final TextureView view;
    private final CameraFeed feed;
    private LivePictureSurface surface;
    volatile int frames;

    LiveVideoRenderer(FrameLayout parent, CameraFeed feed){
        this.feed=feed;
        view=new TextureView(parent.getContext());
        parent.addView(view,new FrameLayout.LayoutParams(-1,-1));
    }

    void start(InputStream input,String format){
        FrameLayout parent=(FrameLayout)view.getParent();
        int viewWidth=parent.getWidth()>0?parent.getWidth():view.getResources().getDisplayMetrics().widthPixels;
        new Thread(()->decode(input,viewWidth,format),"live-video-"+feed.channel).start();
    }

    private void decode(InputStream input,int maxWidth,String format){
        Bitmap bitmap=null;
        try(InputStream source=input; FFmpegFrameGrabber decoder=new FFmpegFrameGrabber(source,0)){
            decoder.setFormat(format);
            decoder.setVideoOption("threads",feed.tileCount>4?"1":feed.streamType==0?"4":"2");
            decoder.setVideoOption("skip_loop_filter","all");
            decoder.setVideoOption("flags2","+fast");
            decoder.setOption("probesize","262144");
            decoder.setOption("analyzeduration","150000");
            decoder.setPixelFormat(AV_PIX_FMT_RGBA);
            decoder.setImageScalingFlags(SWS_FAST_BILINEAR);
            // Each channel owns its decoder. Probing a slow input must not hold JavaCV's process-wide codec lock.
            decoder.startUnsafe();
            int srcWidth=decoder.getImageWidth(),srcHeight=decoder.getImageHeight();
            if(srcWidth<=0 || srcHeight<=0)throw new IllegalStateException("Missing video dimensions");
            feed.decodedFormat(decoder.getVideoCodecName());
            android.util.Log.i("CameraFormat","live channel="+feed.channel+" stream="+feed.streamType+" codec="+decoder.getVideoCodecName()+" size="+srcWidth+"x"+srcHeight);
            int pixelFormat=decoder.getFormatContext().streams(decoder.getVideoStream()).codecpar().format();
            if(feed.streamType==0 && (pixelFormat==AV_PIX_FMT_YUV420P || pixelFormat==AV_PIX_FMT_YUVJ420P)
                    && useSurface()){
                decoder.setImageMode(FrameGrabber.ImageMode.RAW);
                decoder.setPixelFormat(-1);
                Frame picture;
                while(!feed.closed && (picture=decoder.grabImage())!=null){
                    surface.present((AVFrame)picture.opaque);
                    frames=surface.displayed;
                }
                return;
            }
            int width=Math.max(32,Math.min(srcWidth,Math.min(960,maxWidth))/32*32);
            int height=Math.max(2,(int)Math.round((double)width*srcHeight/srcWidth));
            decoder.setImageWidth(width);
            decoder.setImageHeight(height);
            bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            RectF bounds=new RectF();
            Frame frame;
            long nextDraw=0;
            while(!feed.closed && (frame=decoder.grabImage())!=null){
                if(!view.isAvailable() || feed.closed || SystemClock.elapsedRealtime()<nextDraw)continue;
                ByteBuffer pixels=(ByteBuffer)frame.image[0];
                pixels.position(0);
                bitmap.copyPixelsFromBuffer(pixels);
                synchronized(this){
                    if(feed.closed || !view.isAvailable())continue;
                    Canvas canvas=view.lockCanvas();
                    if(canvas==null)continue;
                    try{
                        float scale=Math.min((float)canvas.getWidth()/width,(float)canvas.getHeight()/height);
                        float x=(canvas.getWidth()-width*scale)/2,y=(canvas.getHeight()-height*scale)/2;
                        bounds.set(x,y,x+width*scale,y+height*scale);
                        canvas.drawColor(Color.BLACK);
                        canvas.drawBitmap(bitmap,null,bounds,paint);
                    }finally{view.unlockCanvasAndPost(canvas);}
                }
                frames++;
                nextDraw=SystemClock.elapsedRealtime()+(feed.tileCount>4?90:25);
            }
        }catch(Exception|LinkageError e){
            if(!feed.closed){
                android.util.Log.w("LiveVideo","Decoder failed",e);
                feed.error(AppLanguage.text(R.string.video_decode_error));
            }
        }finally{if(bitmap!=null)bitmap.recycle();}
    }

    private boolean useSurface() throws InterruptedException{
        android.app.ActivityManager am=view.getContext().getSystemService(android.app.ActivityManager.class);
        if(am.getDeviceConfigurationInfo().reqGlEsVersion<0x30000)return false;
        CountDownLatch ready=new CountDownLatch(1);
        feed.ui.post(()->{
            try{
                if(feed.closed)return;
                FrameLayout parent=(FrameLayout)view.getParent();
                surface=new LivePictureSurface(parent.getContext());
                parent.addView(surface,new FrameLayout.LayoutParams(-1,-1));
            }finally{ready.countDown();}
        });
        ready.await();
        return surface!=null;
    }
    synchronized void close(){
        if(surface!=null){
            surface.closePictures();
            if(surface.getParent()!=null)((FrameLayout)surface.getParent()).removeView(surface);
        }
        if(view.getParent()!=null)((FrameLayout)view.getParent()).removeView(view);
    }
}
