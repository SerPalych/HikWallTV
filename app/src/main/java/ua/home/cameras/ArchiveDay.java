package ua.home.cameras;

import android.os.SystemClock;
import com.hikvision.netsdk.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.BooleanSupplier;

final class ArchiveDay {
    final LocalDate date;
    final String camera;
    final BitSet records=new BitSet(86400), motion=new BitSet(86400);
    private final BitSet motionFiles=new BitSet(86400);
    boolean filesComplete, eventsComplete;

    ArchiveDay(String camera,LocalDate date){this.camera=camera;this.date=date;}

    static Boolean hasRecording(int login,int channel,LocalDate date,BooleanSupplier current){
        HCNetSDK sdk=HCNetSDK.getInstance();
        NET_DVR_FILECOND q=new NET_DVR_FILECOND();
        q.lChannel=channel;q.dwFileType=255;q.dwIsLocked=255;
        q.struStartTime=CameraFeed.time(date.atStartOfDay());q.struStopTime=CameraFeed.time(date.atTime(23,59,59));
        int search=sdk.NET_DVR_FindFile_V30(login,q);
        if(search<0)return null;
        try{
            NET_DVR_FINDDATA_V30 file=new NET_DVR_FINDDATA_V30();
            long deadline=SystemClock.elapsedRealtime()+6000;
            while(current.getAsBoolean() && SystemClock.elapsedRealtime()<deadline){
                int code=sdk.NET_DVR_FindNextFile_V30(search,file);
                if(code==HCNetSDK.NET_DVR_FILE_SUCCESS)return true;
                if(code==HCNetSDK.NET_DVR_NOMOREFILE || code==HCNetSDK.NET_DVR_FILE_NOFIND)return false;
                if(code!=HCNetSDK.NET_DVR_ISFINDING)return null;
                SystemClock.sleep(40);
            }
            return null;
        }finally{sdk.NET_DVR_FindClose_V30(search);}
    }

    void load(int login,int firstDigital,BooleanSupplier current) {
        if(login<0 || !current.getAsBoolean())return;
        HCNetSDK sdk=HCNetSDK.getInstance();
        int channel=Folders.number(camera);
        NET_DVR_FILECOND files=new NET_DVR_FILECOND();
        files.lChannel=channel;files.dwFileType=255;files.dwIsLocked=255;
        files.struStartTime=CameraFeed.time(date.atStartOfDay());
        files.struStopTime=CameraFeed.time(date.atTime(23,59,59));
        int handle=sdk.NET_DVR_FindFile_V30(login,files);
        if(handle>=0){
            NET_DVR_FINDDATA_V30 file=new NET_DVR_FINDDATA_V30();
            filesComplete=collect(handle,current,()->{
                int code=sdk.NET_DVR_FindNextFile_V30(handle,file);
                if(code==HCNetSDK.NET_DVR_FILE_SUCCESS){
                    mark(records,file.struStartTime,file.struStopTime);
                    if(file.byFileType==1 || file.byFileType==4)mark(motionFiles,file.struStartTime,file.struStopTime);
                }
                return code;
            });
        }
        if(!current.getAsBoolean())return;
        NET_DVR_SEARCH_EVENT_PARAM events=new NET_DVR_SEARCH_EVENT_PARAM();
        events.wMajorType=MAIN_EVENT_TYPE.EVENT_MOT_DET;events.wMinorType=(short)0xffff;
        events.byLockType=(byte)0xff;events.struStartTime=files.struStartTime;events.struEndTime=files.struStopTime;
        events.wMotDetChanNo[0]=(short)channel;
        int search=sdk.NET_DVR_FindFileByEvent(login,events);
        int digitalNumber=channel-firstDigital+1;
        if(search<0 && sdk.NET_DVR_GetLastError()==4 && firstDigital>1 && digitalNumber>0){
            // Some IP-only recorders number motion inputs from D1, independently of playback channels.
            events.wMotDetChanNo[0]=(short)digitalNumber;
            search=sdk.NET_DVR_FindFileByEvent(login,events);
        }
        if(search>=0){
            final int eventHandle=search;
            NET_DVR_SEARCH_EVENT_RET event=new NET_DVR_SEARCH_EVENT_RET();
            eventsComplete=collect(search,current,()->{
                int code=sdk.NET_DVR_FindNextEvent(eventHandle,event);
                if(code==HCNetSDK.NET_DVR_FILE_SUCCESS && event.wMajorType==MAIN_EVENT_TYPE.EVENT_MOT_DET &&
                    (event.dwMotDetNo==channel || event.dwMotDetNo==events.wMotDetChanNo[0]))
                    mark(motion,event.struStartTime,event.struEndTime);
                return code;
            });
        }else android.util.Log.i("ArchiveDay","event search SDK code="+sdk.NET_DVR_GetLastError());
        if(!eventsComplete || motion.isEmpty())motion.or(motionFiles);
    }
    private boolean collect(int search,BooleanSupplier current,java.util.function.IntSupplier next){
        long until=SystemClock.elapsedRealtime()+30000;
        try{
            while(current.getAsBoolean() && SystemClock.elapsedRealtime()<until){
                int code=next.getAsInt();
                if(code==HCNetSDK.NET_DVR_NOMOREFILE || code==HCNetSDK.NET_DVR_FILE_NOFIND)return true;
                if(code==HCNetSDK.NET_DVR_ISFINDING){SystemClock.sleep(40);continue;}
                if(code!=HCNetSDK.NET_DVR_FILE_SUCCESS){
                    android.util.Log.i("ArchiveDay","search result="+code+" SDK code="+HCNetSDK.getInstance().NET_DVR_GetLastError());return false;
                }
            }
            return false;
        }finally{HCNetSDK.getInstance().NET_DVR_FindClose_V30(search);}
    }
    private void mark(BitSet bits,NET_DVR_TIME from,NET_DVR_TIME to){
        try {
            int a=second(from),b=second(to);
            if(b>=a && a<86400 && b>=0)bits.set(Math.max(0,a),Math.min(86400,b+1));
        }catch(DateTimeException ignored){}
    }
    private int second(NET_DVR_TIME t){
        return (int)ChronoUnit.SECONDS.between(date.atStartOfDay(),LocalDateTime.of(t.dwYear,t.dwMonth,t.dwDay,t.dwHour,t.dwMinute,t.dwSecond));
    }
    int nearest(int second){
        if(records.isEmpty())return second;
        int last=records.length()-1;
        if(records.get(second)){
            // The last seconds alone may contain no keyframe from which the decoder can start.
            return last-second<5?Math.max(records.previousClearBit(last)+1,last-10):second;
        }
        int after=records.nextSetBit(second),before=records.previousSetBit(second);
        if(after>=0 && (before<0||after-second<=second-before))return after;
        // Start short motion clips at their beginning when opening from a gap.
        return Math.max(records.previousClearBit(before)+1,before-60);
    }
}
