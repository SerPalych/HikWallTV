package ua.home.cameras;

import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import com.hikvision.netsdk.*;
import org.videolan.libvlc.*;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.util.VLCVideoLayout;
import java.io.*;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** A single SDK preview or archive stream. SDK handles are owned by the wall's I/O thread. */
final class CameraFeed {
    interface Status { void show(String message); }
    final HCNetSDK sdk=HCNetSDK.getInstance();
    final int channel,streamType;
    volatile LocalDateTime recording;
    int groupEnd=-1;
    volatile boolean paused;
    final ArchiveRenderer renderer;
    final Status status;
    final Handler ui=new Handler(Looper.getMainLooper());
    final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(192);
    final LivePackets parser=new LivePackets();
    private final LiveHevcPictures hevcPictures=new LiveHevcPictures();
    private long lastRefreshRequest;
    private volatile boolean refreshPending;
    private boolean needIndependentPicture=true;
    private MediaPlayer player;
    int tileCount=1;
    volatile String codecLabel;
    private boolean smartHevc;
    private final VLCVideoLayout video;
    private LiveVideoRenderer liveVideo;
    Media media;
    final String camera;
    volatile boolean closed;
    private volatile int handle=-1;
    private RealPlayCallBack live;
    private PlaybackCallBack archive;
    private Thread writer;
    private ParcelFileDescriptor read;
    private OutputStream sink;
    private int lastFrames;
    private long progressAt=android.os.SystemClock.elapsedRealtime();
    private volatile int volume;
    private volatile boolean writerDone;

    private int liveEncoding=-1, sampleRate=8000;
    final CameraAudio sound;

    String failure;
    Boolean online;

    CameraFeed(String camera,int streamType,LocalDateTime when,LibVLC engine,VLCVideoLayout view,Status status){
        this(camera,streamType,when,engine,view,status,-1);
    }
    CameraFeed(String camera,int streamType,LocalDateTime when,LibVLC engine,VLCVideoLayout view,Status status,int end){
        this.camera=camera;channel=Folders.number(camera);this.streamType=streamType;recording=when;this.status=status;
        sound=new CameraAudio();
        video=view;
        groupEnd=end;
        if(end>=0){
            player=null;
            android.view.TextureView texture=new android.view.TextureView(view.getContext());
            view.addView(texture,new android.widget.FrameLayout.LayoutParams(-1,-1));
            renderer=new ArchiveRenderer(texture,this);
        }else{
            renderer=null;
        }
    }
    void start(int login,LibVLC engine){
        if(closed)return;
        if(recording!=null){
            ui.post(()->open(engine,"ps"));
            LocalDateTime end=recording.toLocalDate().atStartOfDay().plusSeconds(groupEnd>=0?groupEnd:86399);
            handle=sdk.NET_DVR_PlayBackByTime(login,channel,time(recording),time(end));
            if(handle>=0){
                archive=(id,type,data,size)->{
                    if(!closed && (type==2||type==3) && data!=null && size>0 && size<=data.length){
                        byte[] block=Arrays.copyOf(data,size);
                        enqueue(block);
                    }
                };
                if(!sdk.NET_DVR_SetPlayDataCallBack(handle,archive)||!sdk.NET_DVR_PlayBackControl_V40(handle,1,null,0,null))
                    error(AppLanguage.text(R.string.archive_error)+sdk.NET_DVR_GetLastError());
            }
        } else {
            NET_DVR_COMPRESSIONCFG_V30 cfg=new NET_DVR_COMPRESSIONCFG_V30();
            if(sdk.NET_DVR_GetDVRConfig(login,HCNetSDK.NET_DVR_GET_COMPRESSCFG_V30,channel,cfg)){
                NET_DVR_COMPRESSION_INFO_V30 info=streamType==0?cfg.struNormHighRecordPara:cfg.struNetPara;
                if(info!=null){
                    parser.encoding=info.byVideoEncType&255;
                    smartHevc=parser.encoding==10 && info.bySmartCodec==1;
                    android.util.Log.i("CameraFormat","channel="+channel+" stream="+streamType+" encoding="+parser.encoding+" smart="+(info.bySmartCodec&255)+" wrap="+(info.byFormatType&255));
                }
                if(info!=null && (info.byStreamType&1)==1){
                    liveEncoding=info.byAudioEncType&255;
                    int[] rates={8000,16000,32000,48000,44100,8000};int code=info.byAudioSamplingRate&255;
                    if(code<rates.length)sampleRate=rates[code];
                }
            }
            NET_DVR_PREVIEWINFO opts=new NET_DVR_PREVIEWINFO();
            opts.lChannel=channel;opts.dwStreamType=streamType;opts.bBlocked=0;
            LiveHevcPictures.Output completePicture=(bytes,key)->offerLivePicture(login,bytes,key);
            live=(id,type,data,size)->{
                if(closed || data==null || size<=0 || size>data.length)return;
                synchronized(parser){
                    int pt=size>=12 && (data[0]&192)==128?data[1]&127:-1;
                    if((type==2||type==3||type==5) && sound.rtp(data,size))return;
                    if((type==3 || type==5) && pt<0 && (liveEncoding==1||liveEncoding==2)){
                        sound.accept(data,0,size,liveEncoding==2,sampleRate);return;
                    }
                    if(type!=2)return;
                    String prior=parser.demux;
                    byte[] payload=parser.read(data,size);
                    if(prior==null && parser.demux!=null)ui.post(()->open(engine,parser.demux));
                    if(payload!=null){
                        if(streamType==0 && !parser.elementary && "hevc".equals(parser.demux))hevcPictures.read(payload,completePicture);
                        else enqueue(payload);
                    }
                }
            };
            handle=sdk.NET_DVR_RealPlay_V40(login,opts,live);
            if(handle>=0){
                if(streamType==0)sdk.NET_DVR_MakeKeyFrame(login,channel);
                else sdk.NET_DVR_MakeKeyFrameSub(login,channel);
            }
        }
        if(handle<0)error(AppLanguage.text(R.string.stream_unavailable)+sdk.NET_DVR_GetLastError());
    }
    void error(String message){ui.post(()->{if(!closed){failure=message;refresh();}});}
    void decodedFormat(String codec){
        if("hevc".equals(codec))codecLabel=smartHevc?"H.265+":"H.265";
        else if("h264".equals(codec))codecLabel="H.264";
        else codecLabel=codec;
    }
    private void offerLivePicture(int login,byte[] bytes,boolean independent){
        boolean behind=queue.size()>=5;
        if(independent){
            if(behind || needIndependentPicture)queue.clear();
            needIndependentPicture=false;
        }else if(behind){
            // Ask outside the SDK callback. Switch only when a complete refresh picture arrives.
            long now=android.os.SystemClock.elapsedRealtime();
            if(!refreshPending && now-lastRefreshRequest>=1000 && handle>=0){
                refreshPending=true;
                lastRefreshRequest=now;
                new Thread(()->requestLiveKeyframe(login),"live-keyframe").start();
            }
        }
        if(!needIndependentPicture && !queue.offer(bytes))needIndependentPicture=true;
    }
    private synchronized void requestLiveKeyframe(int login){
        try{
            if(!closed && handle>=0)sdk.NET_DVR_MakeKeyFrame(login,channel);
        }finally{refreshPending=false;}
    }
    private void open(LibVLC engine,String demux){
        if(closed || read!=null)return;
        try{
            ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
            read=pipe[0];sink=new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]);
            ArchiveAudio archiveAudio="ps".equals(demux)?new ArchiveAudio():null;
            if(renderer!=null){
                archiveAudio.trackPictures=true;
                renderer.start(new ParcelFileDescriptor.AutoCloseInputStream(read),archiveAudio);
            }else if(recording==null && ("hevc".equals(demux) || "h264".equals(demux))){
                liveVideo=new LiveVideoRenderer(video,this);
                liveVideo.start(new ParcelFileDescriptor.AutoCloseInputStream(read),demux);
            }else{
                player=new MediaPlayer(engine);
                player.attachViews(video,null,false,true);
                player.setVideoScale(MediaPlayer.ScaleType.SURFACE_BEST_FIT);
                media=new Media(engine,read.getFileDescriptor());
                media.setHWDecoderEnabled(false,false);
                media.addOption(":demux="+demux);
                player.setMedia(media);player.setVolume(volume);player.play();player.setVolume(volume);
                if(paused)player.pause();
            }
            writer=new Thread(()->writeStream(archiveAudio),"camera-feed");
            writer.start();
        } catch(Exception|LinkageError e){writerDone=true;error(AppLanguage.text(R.string.decoder_error));}
    }
    private void enqueue(byte[] block){
        try{
            while(!closed && !writerDone && !queue.offer(block,100,TimeUnit.MILLISECONDS)){
                // Dropping an encoded reference picture corrupts subsequent pictures too.
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
    private void writeStream(ArchiveAudio archiveAudio){
        try{
            while(!closed){
                byte[] block=recording==null?queue.take():queue.poll(1,TimeUnit.SECONDS);
                if(block!=null){
                    if(archiveAudio==null)sink.write(block);else archiveAudio.write(sink,block);
                    continue;
                }
                int position=archiveTransferPosition();
                if(position==100 && queue.isEmpty()){
                    if(archiveAudio!=null)archiveAudio.finish(sink);
                    break;
                }
                if(position==200){error(AppLanguage.text(R.string.archive_disconnected));break;}
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(IOException e){if(!closed)error(AppLanguage.text(R.string.player_stream_error));}
        finally{writerDone=true;try{sink.close();}catch(IOException ignored){}}
    }
    private synchronized int archiveTransferPosition(){
        return closed||handle<0?-1:sdk.NET_DVR_GetPlayBackPos(handle);
    }
    void refresh(){
        if(closed || renderer!=null || paused)return;
        if(recording==null && Boolean.FALSE.equals(online)){status.show(AppLanguage.text(R.string.camera_offline));return;}
        if(failure!=null){status.show(failure);return;}
        long now=android.os.SystemClock.elapsedRealtime();
        IMedia.Stats stats=media==null?null:media.getStats();
        int displayed=liveVideo!=null?liveVideo.frames:stats!=null?stats.displayedPictures:0;
        if(displayed>lastFrames){
            lastFrames=displayed;progressAt=now;
            status.show(streamType==0?AppLanguage.text(R.string.live_main):AppLanguage.text(R.string.live_sub));
        } else if(now-progressAt>10000){
            status.show(AppLanguage.text(R.string.no_signal));
        }
    }
    boolean audible(){return volume>0;}
    void setVolume(int value){volume=value;int level=paused?0:value;if(player!=null)player.setVolume(level);sound.volume(level);}
    void pause(boolean value){
        paused=value;
        if(player!=null && media!=null){if(value)player.pause();else player.play();}
        setVolume(volume);
    }
    void detach(){
        closed=true;
        sound.close();
        if(writer!=null)writer.interrupt();
        try{if(sink!=null)sink.close();}catch(IOException ignored){}
        if(renderer!=null){
            renderer.cancel();
            if(renderer.view.getParent()!=null)((android.view.ViewGroup)renderer.view.getParent()).removeView(renderer.view);
        }else if(liveVideo!=null)liveVideo.close();
        else if(player!=null)player.detachViews();
        queue.clear();
    }
    void release(){
        stopSdk();
        if(player!=null){player.stop();player.release();}
        if(media!=null)media.release();
        try{if(read!=null)read.close();}catch(IOException ignored){}
    }
    private synchronized void stopSdk(){
        if(handle>=0){
            if(recording==null)sdk.NET_DVR_StopRealPlay(handle);else sdk.NET_DVR_StopPlayBack(handle);
            handle=-1;
        }
    }
    static NET_DVR_TIME time(LocalDateTime d){
        NET_DVR_TIME t=new NET_DVR_TIME();
        t.dwYear=d.getYear();t.dwMonth=d.getMonthValue();t.dwDay=d.getDayOfMonth();
        t.dwHour=d.getHour();t.dwMinute=d.getMinute();t.dwSecond=d.getSecond();return t;
    }
}
