package ua.home.cameras;

import android.content.Context;
import static ua.home.cameras.Palette.*;
import android.graphics.*;
import android.view.*;
import java.time.*;
import java.util.*;

final class ArchiveTimeline extends View {
    static final int RECORD=0xffa5a5a5,MOTION=0xffff708c,GAP=0xff393939,PLAYHEAD=0xffff0033;
    private static final int[] SPANS={86400,43200,21600,7200,3600,900,300};
    private static final int[] STEPS={900,600,300,120,60,15,5};
    interface Control {void seek(int second);void describe(String selection);}
    final Control control;
    final LocalDate date;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    int cursor,playing,zoom;
    boolean browsing;
    private boolean longSelect;
    ArchiveDay day;
    ArchiveTimeline(Context c,LocalDate date,int start,int zoom,Control control){
        super(c);this.date=date;this.cursor=this.playing=start;this.zoom=zoom;this.control=control;
        setFocusable(true);setFocusableInTouchMode(true);setOnClickListener(v->control.seek(cursor));
        setOnLongClickListener(v->{this.zoom=(this.zoom+1)%SPANS.length;update();return true;});
        update();
    }
    static String clock(int t){return String.format(Locale.ROOT,"%02d:%02d:%02d",t/3600,t/60%60,t%60);}
    private int limit(){return date.equals(LocalDate.now())?LocalTime.now().toSecondOfDay():86399;}
    private int start(){return Math.min(86400-SPANS[zoom],Math.max(0,cursor-SPANS[zoom]/2));}
    void zoomBy(int change){zoom=Math.max(0,Math.min(SPANS.length-1,zoom+change));update();}
    void progress(int second){
        playing=Math.min(86399,second);
        if(!browsing)cursor=playing;
        update();
    }
    void update(){
        String value=clock(cursor);
        if(day!=null){
            if(day.motion.get(cursor))value+=day.eventsComplete?AppLanguage.text(R.string.motion_suffix):AppLanguage.text(R.string.motion_recording_suffix);
            else if(day.records.get(cursor))value+=day.eventsComplete?AppLanguage.text(R.string.unmarked_suffix):AppLanguage.text(R.string.recording_suffix);
            else if(day.filesComplete)value+=AppLanguage.text(R.string.no_recording_suffix);
        }
        int span=SPANS[zoom];
        value+="   |   "+(span>=3600?span/3600+AppLanguage.text(R.string.hours_suffix):span/60+AppLanguage.text(R.string.minutes_suffix));
        control.describe(value);setContentDescription(AppLanguage.text(R.string.archive_timeline)+value);invalidate();
    }
    @Override public boolean onKeyDown(int key,KeyEvent event){
        if(key==KeyEvent.KEYCODE_DPAD_CENTER || key==KeyEvent.KEYCODE_ENTER){
            if(event.getRepeatCount()==0)longSelect=false;
            if(!longSelect && (event.isLongPress() || event.getEventTime()-event.getDownTime()>=ViewConfiguration.getLongPressTimeout())){
                longSelect=true;performLongClick();
            }
            return true;
        }
        if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
            browsing=true;int step=STEPS[zoom]*(event.getRepeatCount()>6?4:1);
            cursor=Math.min(limit(),Math.max(0,cursor+(key==KeyEvent.KEYCODE_DPAD_LEFT?-step:step)));update();return true;
        }
        if(key==KeyEvent.KEYCODE_PLUS || key==KeyEvent.KEYCODE_EQUALS || key==KeyEvent.KEYCODE_ZOOM_IN){zoomBy(1);return true;}
        if(key==KeyEvent.KEYCODE_MINUS || key==KeyEvent.KEYCODE_ZOOM_OUT){zoomBy(-1);return true;}
        return super.onKeyDown(key,event);
    }
    @Override public boolean onKeyUp(int key,KeyEvent event){
        if(key==KeyEvent.KEYCODE_DPAD_CENTER || key==KeyEvent.KEYCODE_ENTER){
            if(!event.isCanceled()&&!longSelect)performClick();
            longSelect=false;return true;
        }
        return super.onKeyUp(key,event);
    }
    private float d(float x){return x*getResources().getDisplayMetrics().density;}
    private float x(int second){return d(12)+(second-start())*(getWidth()-d(24))/SPANS[zoom];}
    private void bands(Canvas c,BitSet bits,int color,float y,float bottom){
        paint.setColor(color);int end=start()+SPANS[zoom];
        for(int a=bits.nextSetBit(start());a>=0 && a<end;){
            int b=bits.nextClearBit(a);
            c.drawRect(x(a),y,Math.max(x(a)+1,x(Math.min(end,b))),bottom,paint);a=bits.nextSetBit(b);
        }
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float w=getWidth(),h=getHeight();
        if(isFocused()){
            paint.setColor(FOCUS);c.drawRoundRect(0,0,w,h,d(6),d(6),paint);
        }
        paint.setColor(PANEL);c.drawRoundRect(d(2),d(2),w-d(2),h-d(2),d(4),d(4),paint);
        float a=d(18),b=d(24);paint.setColor(GAP);c.drawRect(d(12),a,w-d(12),b,paint);
        if(day!=null){bands(c,day.records,RECORD,a,b);bands(c,day.motion,MOTION,a-d(5),a-d(2));}
        paint.setTextSize(d(11));int tick=SPANS[zoom]/6;
        for(int t=((start()+tick-1)/tick)*tick;t<=start()+SPANS[zoom];t+=tick){
            float at=x(t);paint.setColor(SECONDARY);
            c.drawLine(at,b,at,b+d(3),paint);
            String label=clock(t).substring(0,zoom==6?8:5);
            c.drawText(label,Math.min(w-paint.measureText(label)-d(3),Math.max(d(3),at-paint.measureText(label)/2)),h-d(4),paint);
        }
        if(playing>=start() && playing<=start()+SPANS[zoom]){
            float px=x(playing);
            paint.setColor(PLAYHEAD);c.drawRect(px-d(1),a-d(8),px+d(1),b+d(4),paint);
            c.drawCircle(px,(a+b)/2,d(5),paint);
        }
        if(browsing && cursor!=playing){
            paint.setColor(FOCUS);c.drawRect(x(cursor)-d(1),d(6),x(cursor)+d(1),b+d(4),paint);
        }
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent e){
        if(e.getAction()==MotionEvent.ACTION_DOWN){requestFocus();return true;}
        if(e.getAction()==MotionEvent.ACTION_UP){
            cursor=Math.max(0,Math.min(limit(),start()+Math.round((e.getX()-d(12))*SPANS[zoom]/(getWidth()-d(24)))));
            browsing=true;update();performClick();return true;
        }
        return true;
    }
}
