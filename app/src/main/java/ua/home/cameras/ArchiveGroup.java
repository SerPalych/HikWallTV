package ua.home.cameras;

import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;

/** One recorder-time cursor for the wall. A player only receives data from its current continuous recording. */
final class ArchiveGroup {
    interface Output {
        CameraFeed open(int second,int end);
        void close(CameraFeed feed);
        void caption(String message);
    }
    static final class Channel {
        final Output output;
        ArchiveDay day;
        boolean ready;
        CameraFeed feed;
        long lastChange,lastPosition=-1,retryAt;
        Channel(Output output){this.output=output;}
        void close(){
            if(feed!=null){output.close(feed);feed=null;}
            lastPosition=-1;
        }
    }
    final List<Channel> channels=new ArrayList<>();
    final boolean keepStart;
    long position,lastTick;
    boolean finished,started;
    ArchiveGroup(int second,boolean keepStart){position=second*1000L;this.keepStart=keepStart;}
    int second(){return (int)(position/1000);}
    void tick(boolean playing){
        long now=SystemClock.elapsedRealtime();
        long delta=!playing || lastTick==0?0:Math.min(1000,now-lastTick);
        lastTick=now;
        if(finished)return;
        for(Channel ch:channels)if(!ch.ready)return;
        boolean single=channels.size()==1;
        if(!started && single && playing && !keepStart){
            ArchiveDay day=channels.get(0).day;
            if(day!=null && day.filesComplete && !day.records.isEmpty())position=day.nearest(second())*1000L;
        }
        started=true;
        int second=second(),next=86400;
        for(Channel ch:channels){
            if(ch.day!=null && ch.day.filesComplete){
                int at=ch.day.records.nextSetBit(second);
                if(at>=0)next=Math.min(next,at);
            }else if(single && ch.day!=null)next=second;
        }
        if(next==86400){
            finished=true;
            for(Channel ch:channels){ch.close();ch.output.caption(ch.day==null||!ch.day.filesComplete?
                AppLanguage.text(R.string.recordings_unavailable):AppLanguage.text(R.string.no_later_recordings));}
            return;
        }
        if(next>second && playing){position=next*1000L;second=next;}
        long limit=position+delta;
        for(Channel ch:channels){
            if(ch.feed!=null && second>ch.feed.groupEnd)ch.close();
            if(ch.day==null || (!single && !ch.day.filesComplete)){ch.output.caption(AppLanguage.text(R.string.recordings_unavailable));continue;}
            if(ch.day.filesComplete && !ch.day.records.get(second)){
                ch.output.caption(AppLanguage.text(R.string.no_recording_at_time));continue;
            }
            if(ch.feed==null){
                if(now<ch.retryAt){ch.output.caption(AppLanguage.text(R.string.reconnecting));continue;}
                int end=ch.day.filesComplete?ch.day.records.nextClearBit(second)-1:86399;
                ch.feed=ch.output.open(second,end);ch.lastChange=now;
                ch.output.caption(AppLanguage.text(R.string.loading_recording));
            }
            CameraFeed f=ch.feed;
            ArchiveRenderer decoder=f.renderer;
            if(f.failure!=null){
                ch.output.caption(f.failure);
                if(now-ch.lastChange>12000){ch.close();ch.retryAt=now+3000;}
                continue;
            }
            long available=decoder.buffered,frame=decoder.displayed;
            if(available!=ch.lastPosition){ch.lastPosition=available;ch.lastChange=now;}
            if(decoder.ended && frame>=0){
                ch.output.caption(position-frame<900?AppLanguage.text(R.string.archive_prefix)+ArchiveTimeline.clock((int)(frame/1000)):AppLanguage.text(R.string.end_of_clip));
                continue;
            }
            if(!playing)ch.lastChange=now;
            if(available<=position+100 && now-ch.lastChange>12000){
                ch.close();ch.retryAt=now+2000;ch.output.caption(AppLanguage.text(R.string.reconnecting));continue;
            }
            if(frame<0 || position-frame>1000)ch.output.caption(AppLanguage.text(R.string.buffering_recording));
            else ch.output.caption(AppLanguage.text(R.string.archive_prefix)+ArchiveTimeline.clock((int)(frame/1000)));
            if(now-ch.lastChange<5000)limit=Math.min(limit,Math.max(position,available+180));
        }
        position=Math.min(86399999,limit);
        for(Channel ch:channels)if(ch.feed!=null)ch.feed.renderer.requested=position;
        if(position==86399999){finished=true;for(Channel ch:channels)ch.close();}
    }
}
