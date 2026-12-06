package ua.home.cameras;

import android.app.*;
import static ua.home.cameras.Palette.*;
import android.content.Intent;
import android.net.TrafficStats;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.hikvision.netsdk.*;
import org.json.JSONArray;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.util.VLCVideoLayout;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

public class Wall extends LocalizedActivity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Map<String,Integer> logins=new HashMap<>();
    private final Map<String,NET_DVR_DEVICEINFO_V30> deviceInfo=new HashMap<>();
    private final Set<String> offlineCameras=new HashSet<>();
    private int statusVersion;
    private final Map<String,Integer> ipOnlyStart=new HashMap<>();
    private final List<CameraFeed> feeds=new ArrayList<>();
    private Folders db;
    private LibVLC engine;
    private String folder,single,selected;
    private enum LiveView { GRID, SINGLE }
    private LiveView returnToLive;
    private String expandedCamera;
    private LinearLayout videoGrid;
    private ScrollView sidebar;
    private TextView sidebarButton;
    private boolean sidebarOpen;
    private View header,archivePanel;
    private enum Transport { PLAYING, PAUSED, STOPPED }
    private Transport transport=Transport.PLAYING;
    private final Set<String> hiddenCameras=new HashSet<>();
    private final Map<String,ArchiveDay> cameraDays=new HashMap<>();
    private final Map<String,Long> dayLoadedAt=new HashMap<>();
    private final Map<String,View> tiles=new LinkedHashMap<>();
    private final List<TextView> archiveButtons=new ArrayList<>();
    private TextView dateButton,lastArchiveButton,archiveSource;
    private TextView bitrate;
    private TextView resourceUsage;
    private TvStats tvStats;
    private long sampledBytes=-1,sampledAt;
    private String rateText="—";
    private String restoreControl;
    private LocalDateTime archive;
    private boolean keepArchiveStart;
    private volatile ArchiveGroup group;
    private final Runnable syncGroup=new Runnable(){public void run(){
        if(!active || group==null)return;
        group.tick(transport==Transport.PLAYING);
        ui.postDelayed(this,100);
    }};
    private ArchiveTimeline timeline;
    private ArchiveDay index;
    private volatile int searchVersion;
    private volatile int calendarVersion;
    private long indexedAt,nextStatusCheck;
    private boolean checkingStatus, searching;
    private int archiveZoom;
    private boolean active;
    private int volume;
    private boolean muted;
    private final Runnable refresh=new Runnable(){public void run(){
        if(!active)return;
        updateBitrate();
        for(CameraFeed feed:feeds)feed.refresh();
        if(archive!=null && timeline!=null && (group!=null || !feeds.isEmpty())){
            timeline.progress(archivePosition());
            if(archive.toLocalDate().equals(LocalDate.now()) && index!=null && !searching && SystemClock.elapsedRealtime()-indexedAt>60000)loadIndex();
        }
        if((archive==null || (sidebarOpen && expandedCamera==null)) && !checkingStatus &&
                SystemClock.elapsedRealtime()>=nextStatusCheck)checkOnline();
        ui.postDelayed(this,1500);
    }};

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        db=new Folders(this);folder=getIntent().getStringExtra("folder");single=getIntent().getStringExtra("camera");
        sidebarOpen=db.prefs.getBoolean("sidebarOpen",true);
        archiveZoom=db.prefs.getInt("archiveZoom",0);
        volume=db.prefs.getInt("volume",75);muted=db.prefs.getBoolean("muted",false);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        if(state!=null){folder=state.getString("folder",folder);single=state.getString("single");selected=state.getString("selected");
            expandedCamera=state.getString("expandedCamera");
            if(state.containsKey("returnToLive"))returnToLive=LiveView.valueOf(state.getString("returnToLive"));
            transport=Transport.valueOf(state.getString("transport","PLAYING"));
            archive=state.getString("playbackAt")==null?null:LocalDateTime.parse(state.getString("playbackAt"));
            List<String> saved=state.getStringArrayList("hiddenCameras");if(saved!=null)hiddenCameras.addAll(saved);
        }else if(getIntent().getBooleanExtra("resumeSelection",false) && Objects.equals(folder,db.prefs.getString("selectionFolder",null))){
            hiddenCameras.addAll(db.prefs.getStringSet("hiddenCameras",Collections.emptySet()));
        }
        if(folder==null){finish();return;}
        if(state==null && getIntent().getBooleanExtra("liveStart",false)){
            db.prefs.edit().remove("archiveCamera").remove("archiveTime").apply();
        }else if(state==null && single!=null && single.equals(db.prefs.getString("archiveCamera",null))){
            String time=db.prefs.getString("archiveTime",null);
            if(time!=null)try{archive=LocalDateTime.parse(time);}catch(java.time.format.DateTimeParseException ignored){}
            if(archive!=null)selectMembers(db.members(folder),Collections.singleton(single));
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        engine=new LibVLC(this,new ArrayList<>(Arrays.asList("--stats")));
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);state.putString("folder",folder);state.putString("single",single);state.putString("selected",selected);
        state.putStringArrayList("hiddenCameras",new ArrayList<>(hiddenCameras));
        if(archive!=null)state.putString("playbackAt",archive.toLocalDate().atStartOfDay().plusSeconds(archivePosition()).toString());
        state.putString("expandedCamera",expandedCamera);
        if(returnToLive!=null)state.putString("returnToLive",returnToLive.name());
        state.putString("transport",transport.name());
    }
    @Override protected void onStart(){super.onStart();if(engine==null)return;active=true;
        tvStats=new TvStats(getSystemService(ActivityManager.class));
        sampledBytes=-1;rateText="—";render();ui.post(refresh);}
    @Override protected void onStop(){active=false;searchVersion++;calendarVersion++;searching=false;ui.removeCallbacks(refresh);savePosition();clearFeeds();
        if(tvStats!=null){tvStats.stop();tvStats=null;}
        offlineCameras.clear();statusVersion++;
        io.execute(()->{for(int id:logins.values())if(id>=0)HCNetSDK.getInstance().NET_DVR_Logout_V30(id);logins.clear();deviceInfo.clear();ipOnlyStart.clear();});
        super.onStop();
    }
    @Override protected void onDestroy(){if(engine!=null)io.execute(engine::release);io.shutdown();super.onDestroy();}
    private int archivePosition(){
        if(group!=null)return group.second();
        return archive.toLocalTime().toSecondOfDay();
    }
    private void savePosition(){
        if(timeline!=null){archiveZoom=timeline.zoom;db.prefs.edit().putInt("archiveZoom",archiveZoom).apply();}
        if(archive!=null && (group!=null || !feeds.isEmpty())){
            archive=archive.toLocalDate().atStartOfDay().plusSeconds(archivePosition());db.prefs.edit().putString("archiveTime",archive.toString()).apply();
        }
    }
    private void clearFeeds(){
        ui.removeCallbacks(syncGroup);
        group=null;
        for(CameraFeed feed:feeds){feed.detach();io.execute(feed::release);}feeds.clear();
    }
    private int login(String host) throws Exception{
        Integer cached=logins.get(host);if(cached!=null)return cached;
        JSONArray pair=Folders.credentials(this,host);
        if(pair==null)return -1;
        HCNetSDK sdk=HCNetSDK.getInstance();
        if(!sdk.NET_DVR_Init())return -1;
        NET_DVR_DEVICEINFO_V30 info=new NET_DVR_DEVICEINFO_V30();
        int id=RecorderEndpoint.login(sdk,host,pair.getString(0),pair.getString(1),info);
        if(id<0 && connectionError(sdk.NET_DVR_GetLastError()))throw new java.net.ConnectException();
        ipOnlyStart.put(host,id>=0 && info.byChanNum==0?info.byStartDChan&255:0);
        if(id>=0){logins.put(host,id);deviceInfo.put(host,info);}
        return id;
    }
    private static boolean connectionError(int code){
        // HCNetSDK connection, send, receive and network timeout errors.
        return code>=7 && code<=10;
    }
    private void show(String id,String camera,LocalDateTime when){
        View focused=getCurrentFocus();
        boolean keepVideoFocus=archive!=null && when!=null && tiles.containsValue(focused);
        if(when!=null && archiveButtons.contains(focused))restoreControl=(String)focused.getTag();
        if(when==null)restoreControl=null;
        if(timeline!=null)archiveZoom=timeline.zoom;
        if(archive==null && when!=null)expandedCamera=null;
        if(when==null){returnToLive=null;expandedCamera=null;transport=Transport.PLAYING;}
        if(when==null || archive==null || !archive.toLocalDate().equals(when.toLocalDate())){
            cameraDays.clear();dayLoadedAt.clear();
        }
        if(when==null || archive==null || !Objects.equals(single,camera) || !archive.toLocalDate().equals(when.toLocalDate())){
            searchVersion++;searching=false;index=null;
        }
        selected=camera!=null?camera:(Objects.equals(folder,id)?single:null);
        folder=id;single=camera;archive=when;
        db.prefs.edit().putString("archiveTime",when==null?null:when.toString()).putString("archiveCamera",when==null?null:camera).apply();
        render();
        if(keepVideoFocus && tiles.containsKey(single))tiles.get(single).requestFocus();
    }
    private void pageCamera(List<String> members,String current,int direction){
        int next=Math.floorMod(members.indexOf(current)+direction,members.size());
        String camera=members.get(next);
        if(expandedCamera!=null){
            if(single!=null)single=camera;
            setExpandedCamera(camera);
        }else show(folder,camera,null);
    }
    private void library(){
        startActivity(new Intent(this,Devices.class).putExtra("menu",true));
    }
    @Override public void onBackPressed(){
        if(expandedCamera!=null){setExpandedCamera(null);return;}
        if(single!=null)leaveCameraView();else finish();
    }
    private void leaveCameraView(){
        show(folder,returnToLive==LiveView.SINGLE?single:null,null);
    }
    private void setExpandedCamera(String camera){
        String focus=camera!=null?camera:expandedCamera;
        expandedCamera=camera;
        if(archive==null){
            selected=focus;
            render();
            return;
        }
        View target=tiles.get(camera);
        boolean full=target!=null;
        header.setVisibility(full?View.GONE:View.VISIBLE);
        sidebar.setVisibility(sidebarOpen && !full?View.VISIBLE:View.GONE);
        archivePanel.setVisibility(full?View.GONE:View.VISIBLE);
        for(int i=0;i<videoGrid.getChildCount();i++){
            LinearLayout row=(LinearLayout)videoGrid.getChildAt(i);
            row.setVisibility(!full||target.getParent()==row?View.VISIBLE:View.GONE);
            for(int j=0;j<row.getChildCount();j++){
                View tile=row.getChildAt(j);
                tile.setVisibility(!full||tile==target?View.VISIBLE:View.GONE);
            }
        }
        View activeTile=tiles.get(focus);
        if(activeTile!=null && !activeTile.requestFocus() && activeTile.isInTouchMode())activeTile.requestFocusFromTouch();
    }
    @Override public boolean onKeyUp(int key,KeyEvent event){
        if(key==KeyEvent.KEYCODE_MENU){library();return true;}return super.onKeyUp(key,event);
    }

    private int dp(int v){return Math.round(getResources().getDisplayMetrics().density*v);}
    private void updateBitrate(){
        int uid=android.os.Process.myUid();
        long rx=TrafficStats.getUidRxBytes(uid),tx=TrafficStats.getUidTxBytes(uid);
        long now=SystemClock.elapsedRealtime();
        if(rx<0||tx<0){sampledBytes=-1;rateText="—";}
        else{
            long bytes=rx+tx;
            if(sampledBytes>=0 && bytes>=sampledBytes && now>sampledAt){
                double kilobits=(bytes-sampledBytes)*8d/(now-sampledAt);
                rateText=kilobits>=1000?String.format(AppLanguage.locale(),AppLanguage.text(R.string.bitrate_mbit),kilobits/1000):
                        String.format(AppLanguage.locale(),AppLanguage.text(R.string.bitrate_kbit),kilobits);
            }
            sampledAt=now;sampledBytes=bytes;
        }
        bitrate.setText("↕ "+rateText);
        bitrate.setContentDescription(AppLanguage.text(R.string.app_traffic)+rateText);
        String usage=tvStats.label;
        if(!usage.contentEquals(resourceUsage.getText()))resourceUsage.setText(usage);
    }
    private LinearLayout box(boolean vertical,int color){
        LinearLayout l=new LinearLayout(this);l.setOrientation(vertical?1:0);l.setBackgroundColor(color);return l;
    }
    private TextView text(String title,int size,int color){
        TextView t=new TextView(this);t.setText(title);t.setTextSize(size);t.setTextColor(color);t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);t.setGravity(Gravity.CENTER_VERTICAL);return t;
    }
    private GradientDrawable shape(int fill,int border){
        GradientDrawable bg=new GradientDrawable();bg.setColor(fill);bg.setCornerRadius(dp(8));bg.setStroke(dp(2),border);return bg;
    }
    private void focusStyle(View v,int normal){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},shape(BUTTON,FOCUS));
        states.addState(new int[]{},shape(normal,normal));v.setBackground(states);v.setFocusable(true);
    }
    private TextView action(LinearLayout parent,String title,Runnable click){
        TextView t=text(title,13,TEXT);focusStyle(t,BUTTON);t.setGravity(Gravity.CENTER);
        t.setPadding(dp(9),0,dp(9),0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(34));lp.setMargins(dp(2),dp(2),dp(2),dp(2));
        if(parent.getOrientation()==1)lp.width=-1;parent.addView(t,lp);
        t.setOnClickListener(v->click.run());return t;
    }
    private void selectMembers(List<String> members,Collection<String> chosen){
        hiddenCameras.clear();
        hiddenCameras.addAll(members);
        hiddenCameras.removeAll(chosen);
    }
    private void applySelection(String id,List<String> chosen,String focusTag){
        returnToLive=null;
        List<String> members=db.members(id);
        int second=archive==null?0:(focusTag==null && timeline!=null?timeline.cursor:archivePosition());
        LocalDateTime when=archive==null?null:archive.toLocalDate().atStartOfDay().plusSeconds(second);
        selectMembers(members,chosen);
        String primary=when==null || chosen.isEmpty()?null:chosen.contains(single)?single:chosen.get(0);
        expandedCamera=null;
        keepArchiveStart=when!=null;
        show(id,primary,when);
        View row=focusTag==null?null:sidebar.findViewWithTag(focusTag);
        if(sidebarOpen && row!=null && !row.requestFocus())row.requestFocusFromTouch();
    }
    private void toggleCamera(String cam,boolean checked){
        Set<String> chosen=new HashSet<>(tiles.keySet());
        if(checked)chosen.add(cam);else chosen.remove(cam);
        List<String> ordered=db.members(folder);
        ordered.retainAll(chosen);
        applySelection(folder,ordered,cam);
    }
    private void updateSidebar(){
        sidebar.setVisibility(sidebarOpen?View.VISIBLE:View.GONE);
        sidebarButton.setText(sidebarOpen?"◀":"▶");
        sidebarButton.setContentDescription(sidebarOpen?AppLanguage.text(R.string.collapse_sidebar):AppLanguage.text(R.string.expand_sidebar));
    }
    private void navigationGroup(LinearLayout rows,String id,List<String> shown){
        TextView row=action(rows,db.name(id),()->applySelection(id,db.members(id),id));
        row.setTag(id);
        row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8),0,dp(4),0);
        if(!folder.equals(id))return;
        row.setTypeface(null,Typeface.BOLD);
        for(String cam:db.members(id)){
            CheckBox check=new CheckBox(this);
            check.setTag(cam);check.setTextSize(13);
            check.setSingleLine(true);
            check.setEllipsize(android.text.TextUtils.TruncateAt.END);
            styleCameraRow(check,cam);
            check.setChecked(shown.contains(cam));focusStyle(check,PANEL);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(34));
            lp.setMargins(dp(8),dp(1),dp(2),dp(1));rows.addView(check,lp);
            check.setOnClickListener(v->toggleCamera(cam,check.isChecked()));
        }
    }
    private void styleCameraRow(CheckBox check,String cam){
        boolean offline=offlineCameras.contains(cam);
        int color=offline?SECONDARY:TEXT;
        check.setText(db.label(cam)+(offline?AppLanguage.text(R.string.offline):""));
        check.setTextColor(color);
        check.setButtonTintList(android.content.res.ColorStateList.valueOf(color));
    }
    private void navigation(LinearLayout body,List<String> shown){
        sidebar=new ScrollView(this);
        body.addView(sidebar,new LinearLayout.LayoutParams(dp(165),-1));
        sidebar.setBackground(shape(PANEL,PANEL));sidebar.setClipToOutline(true);
        LinearLayout rows=box(true,PANEL);
        sidebar.addView(rows);
        List<String> hosts=new ArrayList<>(getSharedPreferences("Devices",0)
            .getStringSet("devices",Collections.emptySet()));
        hosts.sort(Comparator.comparing(h->db.name(Folders.recorder(h))));
        for(String host:hosts){
            String id=Folders.recorder(host);
            navigationGroup(rows,id,shown);
        }
        List<String> groups=db.list("custom");
        if(!groups.isEmpty()){
            TextView label=text(AppLanguage.text(R.string.folders),13,TEXT);
            label.setPadding(dp(8),dp(6),0,0);rows.addView(label);
            for(String id:groups){
                navigationGroup(rows,id,shown);
            }
        }
        updateSidebar();
    }
    private void render(){
        timeline=null;nextStatusCheck=0;statusVersion++;
        tiles.clear();archiveButtons.clear();lastArchiveButton=null;dateButton=null;archiveSource=null;
        clearFeeds();
        if(folder.startsWith("rec/") && !getSharedPreferences("Devices",0).getStringSet("devices",Collections.emptySet()).contains(folder.substring(4))){
            Set<String> hosts=new TreeSet<>(getSharedPreferences("Devices",0).getStringSet("devices",Collections.emptySet()));
            folder=hosts.isEmpty()?"home":Folders.recorder(hosts.iterator().next());
            single=null;archive=null;expandedCamera=null;returnToLive=null;transport=Transport.PLAYING;
            hiddenCameras.clear();cameraDays.clear();dayLoadedAt.clear();index=null;
        }
        List<String> members=db.members(folder);
        hiddenCameras.retainAll(members);
        List<String> visible=new ArrayList<>(members);
        visible.removeAll(hiddenCameras);
        if(!visible.contains(single))single=archive!=null && !visible.isEmpty()?visible.get(0):null;
        if(index!=null && !Objects.equals(index.camera,single))index=null;
        if(!visible.contains(expandedCamera))expandedCamera=null;
        String liveCamera=archive==null && expandedCamera!=null?expandedCamera:single;
        List<String> shown=(archive==null || returnToLive!=null) && liveCamera!=null?Collections.singletonList(liveCamera):visible;
        if(archive!=null && transport!=Transport.STOPPED && !shown.isEmpty())
            group=new ArchiveGroup(archive.toLocalTime().toSecondOfDay(),keepArchiveStart);
        keepArchiveStart=false;
        if(!shown.contains(expandedCamera))expandedCamera=null;
        if(!shown.contains(selected))selected=shown.isEmpty()?null:shown.get(0);
        String focusCamera=selected;
        db.remember(folder,archive==null || returnToLive==LiveView.SINGLE?single:null);
        db.prefs.edit().putString("selectionFolder",folder).putStringSet("hiddenCameras",new HashSet<>(hiddenCameras)).apply();
        LinearLayout root=box(true,BASE);root.setPadding(dp(10),dp(5),dp(10),dp(5));
        setContentView(root);
        LinearLayout top=box(false,Color.TRANSPARENT);top.setGravity(Gravity.CENTER_VERTICAL);root.addView(top,-1,dp(51));
        header=top;
        action(top,AppLanguage.text(R.string.menu_button),this::library);
        sidebarButton=action(top,"",()->{
            sidebarOpen=!sidebarOpen;
            db.prefs.edit().putBoolean("sidebarOpen",sidebarOpen).apply();
            updateSidebar();
            if(sidebarOpen)sidebar.requestFocus(View.FOCUS_DOWN);
        });
        LinearLayout heading=box(true,Color.TRANSPARENT);heading.setPadding(dp(12),0,dp(5),0);heading.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(heading,new LinearLayout.LayoutParams(0,-1,1));
        String mode=archive==null?AppLanguage.text(R.string.live):AppLanguage.text(R.string.playback);
        TextView title=text(single==null?db.name(folder):db.label(single),18,TEXT);title.setTypeface(null,Typeface.BOLD);heading.addView(title);
        heading.addView(text(single==null?mode+AppLanguage.text(R.string.group_count)+shown.size():mode+"   ·   "+db.name(folder),11,SECONDARY));
        LinearLayout metrics=box(true,Color.TRANSPARENT);metrics.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        metrics.setPadding(0,0,dp(8),0);top.addView(metrics,dp(124),-1);
        bitrate=text("↕ "+rateText,14,TEXT);metrics.addView(bitrate);
        resourceUsage=text(tvStats.label,12,SECONDARY);metrics.addView(resourceUsage);
        bitrate.setGravity(Gravity.END);resourceUsage.setGravity(Gravity.END);
        if(single!=null)action(top,AppLanguage.text(R.string.all_cameras),()->applySelection(folder,db.members(folder),folder));
        if(selected!=null){
            if(archive!=null)action(top,AppLanguage.text(R.string.cameras),this::chooseArchiveCameras);
            action(top,AppLanguage.text(R.string.sound),this::soundMenu);
            if(archive==null)action(top,AppLanguage.text(R.string.stream),this::streamMenu);
        }
        if(!members.isEmpty())action(top,archive==null?AppLanguage.text(R.string.playback):AppLanguage.text(R.string.live),()->{
            if(archive==null){
                if(single!=null)selectMembers(members,Collections.singleton(single));
                openDate(LocalDate.now());
            }else leaveCameraView();
        });
        TextClock clock=new TextClock(this);clock.setFormat24Hour("HH:mm");clock.setFormat12Hour("HH:mm");clock.setTextColor(TEXT);clock.setTextSize(15);
        clock.setPadding(dp(12),0,dp(4),0);top.addView(clock);
        LinearLayout body=box(false,Color.TRANSPARENT);root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        navigation(body,shown);
        LinearLayout grid=box(true,Color.TRANSPARENT);body.addView(grid,new LinearLayout.LayoutParams(0,-1,1));
        videoGrid=grid;
        if(shown.isEmpty()){
            grid.setGravity(Gravity.CENTER);
            grid.addView(text(members.isEmpty()?AppLanguage.text(R.string.add_from_menu):AppLanguage.text(R.string.select_sidebar),18,TEXT));
            return;
        }
        int columns=(int)Math.ceil(Math.sqrt(shown.size()));
        int rows=(shown.size()+columns-1)/columns;
        for(int r=0;r<rows;r++){
            LinearLayout line=box(false,Color.TRANSPARENT);grid.addView(line,new LinearLayout.LayoutParams(-1,0,1));
            for(int c=0;c<columns;c++){
                int index=r*columns+c;
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(dp(2),dp(2),dp(2),dp(2));
                if(index>=shown.size()){line.addView(new View(this),lp);continue;}
                String cam=shown.get(index);LinearLayout tile=box(true,PANEL);line.addView(tile,lp);focusStyle(tile,PANEL);
                tiles.put(cam,tile);tile.setId(View.generateViewId());tile.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                tile.setPadding(dp(2),dp(2),dp(2),dp(2));
                tile.setClipToOutline(true);tile.setOnFocusChangeListener((v,on)->{if(on){
                    selected=cam;audioSelection();
                    if(archive!=null && shown.size()>1 && !cam.equals(single)){
                        selectArchiveSource(cam);title.setText(db.label(cam));
                    }
                }});
                tile.setOnClickListener(v->{if(expandedCamera!=null)setExpandedCamera(null);
                    else if(archive!=null && shown.size()>1)setExpandedCamera(expandedCamera==null?cam:null);
                    else if(archive!=null){if(timeline!=null)timeline.requestFocus();}
                    else if(single==null)show(folder,cam,null);else if(members.size()>1)show(folder,null,null);else streamMenu();});
                tile.setOnLongClickListener(v->{cameraMenu(cam);return true;});
                tile.setOnKeyListener(new View.OnKeyListener(){
                    boolean held,longPress;
                    final Runnable open=()->{
                        if(held&&!longPress&&tile.isAttachedToWindow()&&tile.hasFocus()&&hasWindowFocus()){
                            longPress=true;tile.setPressed(false);tile.performLongClick();
                        }
                    };
                    public boolean onKey(View v,int key,KeyEvent event){
                        if(archive==null && (single!=null || expandedCamera!=null) && visible.size()>1 &&
                                (key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT)){
                            if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0)
                                pageCamera(visible,cam,key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
                            return true;
                        }
                        if(key!=KeyEvent.KEYCODE_DPAD_CENTER&&key!=KeyEvent.KEYCODE_ENTER&&key!=KeyEvent.KEYCODE_NUMPAD_ENTER)return false;
                        if(event.getAction()==KeyEvent.ACTION_DOWN){
                            if(event.getRepeatCount()==0){
                                held=true;longPress=false;tile.setPressed(true);
                                tile.removeCallbacks(open);tile.postDelayed(open,ViewConfiguration.getLongPressTimeout());
                            }else if(event.isLongPress()||event.getEventTime()-event.getDownTime()>=ViewConfiguration.getLongPressTimeout())open.run();
                            return true;
                        }
                        if(event.getAction()==KeyEvent.ACTION_UP){
                            tile.removeCallbacks(open);tile.setPressed(false);
                            boolean click=held&&!longPress&&!event.isCanceled();held=false;
                            if(click)tile.performClick();return true;
                        }
                        return false;
                    }
                });
                VLCVideoLayout video=new VLCVideoLayout(this);video.setBackgroundColor(Color.BLACK);
                FrameLayout picture=new FrameLayout(this);tile.addView(picture,new LinearLayout.LayoutParams(-1,0,1));
                picture.addView(video,-1,-1);
                TextView overlay=text("",16,TEXT);overlay.setGravity(Gravity.CENTER);
                overlay.setBackgroundColor(0xcf0f0f0f);overlay.setVisibility(View.GONE);picture.addView(overlay,-1,-1);
                LinearLayout caption=box(false,PANEL);caption.setPadding(dp(5),0,dp(5),0);tile.addView(caption,-1,dp(24));
                TextView name=text(db.label(cam),13,TEXT);name.setTypeface(null,Typeface.BOLD);caption.addView(name,new LinearLayout.LayoutParams(0,-1,1));
                TextView state=text(AppLanguage.text(R.string.connecting),10,SECONDARY);caption.addView(state,-2,-1);
                int type=db.stream(cam,shown.size()==1);
                CameraFeed.Status captionStatus=message->{
                    boolean liveStatus=message.equals(AppLanguage.text(R.string.live_main)) || message.equals(AppLanguage.text(R.string.live_sub));
                    String label=liveStatus?"●  "+message:message;
                    if(label.contentEquals(state.getText()))return;
                    state.setText(label);
                    state.setTextColor(liveStatus?TEXT:SECONDARY);
                    boolean problem=!liveStatus&&!message.startsWith(AppLanguage.text(R.string.archive_prefix));
                    overlay.setVisibility(problem?View.VISIBLE:View.GONE);if(problem)overlay.setText(message);
                };
                ArchiveDay cached=cameraDays.get(cam);
                if(archive!=null && transport==Transport.STOPPED){captionStatus.show(AppLanguage.text(R.string.playback_stopped));continue;}
                long age=SystemClock.elapsedRealtime()-dayLoadedAt.getOrDefault(cam,0L);
                boolean useCache=cached!=null && (!cached.date.equals(LocalDate.now())||age<60000);
                if(group!=null){
                    overlay.setBackgroundColor(BASE);
                    addGroupChannel(cam,type,video,captionStatus,useCache?cached:null);
                    continue;
                }
                CameraFeed feed=new CameraFeed(cam,type,null,engine,video,captionStatus);
                feed.tileCount=shown.size();
                feeds.add(feed);feed.setVolume(cam.equals(selected)&&!muted?volume:0);
                io.execute(()->{
                    if(feed.closed)return;
                    try{int id=login(Folders.host(cam));if(id<0){feed.error(AppLanguage.text(R.string.login_required));return;}
                        feed.start(id,engine);}
                    catch(Exception|LinkageError e){feed.error(AppLanguage.text(R.string.recorder_unavailable));}
                });
            }
        }
        View target=tiles.get(focusCamera);
        if(target!=null && !target.requestFocus() && target.isInTouchMode())target.requestFocusFromTouch();
        if(archive!=null){archiveBar(root);if(expandedCamera!=null)setExpandedCamera(expandedCamera);}
        else if(expandedCamera!=null){
            header.setVisibility(View.GONE);
            sidebar.setVisibility(View.GONE);
        }
        if(group!=null)ui.post(syncGroup);
    }
    private void addGroupChannel(String cam,int type,VLCVideoLayout video,CameraFeed.Status status,ArchiveDay cached){
        ArchiveGroup owner=group;
        LocalDate date=archive.toLocalDate();
        String host=Folders.host(cam);
        ArchiveGroup.Channel channel=new ArchiveGroup.Channel(new ArchiveGroup.Output(){
            public CameraFeed open(int second,int end){
                CameraFeed f=new CameraFeed(cam,type,date.atStartOfDay().plusSeconds(second),engine,video,status,end);
                f.renderer.single=owner.channels.size()==1;
                f.tileCount=owner.channels.size();
                f.paused=transport==Transport.PAUSED;
                feeds.add(f);f.setVolume(cam.equals(selected)&&!muted?volume:0);
                io.execute(()->{if(!f.closed)f.start(logins.get(host),engine);});
                return f;
            }
            public void close(CameraFeed f){feeds.remove(f);f.detach();io.execute(f::release);}
            public void caption(String message){status.show(message);}
        });
        owner.channels.add(channel);
        io.execute(()->{
            if(group!=owner)return;
            ArchiveDay day=cached!=null?cached:new ArchiveDay(cam,date);
            try{
                int id=login(host);
                if(id>=0 && cached==null)day.load(id,ipOnlyStart.getOrDefault(host,0),()->group==owner);
                boolean connected=id>=0;
                ui.post(()->{
                    if(group!=owner)return;
                    channel.day=connected?day:null;channel.ready=true;
                    if(connected){cameraDays.put(cam,day);if(cached==null)dayLoadedAt.put(cam,SystemClock.elapsedRealtime());}
                    if(cam.equals(single)){index=channel.day;indexedAt=SystemClock.elapsedRealtime();bindIndex();}
                });
            }catch(Exception|LinkageError e){ui.post(()->channel.ready=true);}
        });
    }
    private void chooseArchiveCameras(){
        List<String> members=db.members(folder);
        String[] names=new String[members.size()];boolean[] checked=new boolean[names.length];
        for(int i=0;i<names.length;i++){
            String cam=members.get(i);names[i]=db.label(cam);
            checked[i]=tiles.containsKey(cam);
        }
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.archive_cameras))
                .setMultiChoiceItems(names,checked,(d,i,on)->checked[i]=on)
                .setPositiveButton(AppLanguage.text(R.string.view),null).setNegativeButton(AppLanguage.text(R.string.cancel),null).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            ArrayList<String> chosen=new ArrayList<>();
            for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(members.get(i));
            dialog.dismiss();applySelection(folder,chosen,null);
        });
    }
    private void selectArchiveSource(String cam){
        single=cam;searchVersion++;searching=false;index=cameraDays.get(cam);
        indexedAt=dayLoadedAt.getOrDefault(cam,SystemClock.elapsedRealtime());
        db.prefs.edit().putString("archiveCamera",cam).apply();
        if(timeline!=null){timeline.browsing=false;timeline.progress(archivePosition());bindIndex();}
    }
    private void audioSelection(){
        for(CameraFeed f:feeds)f.setVolume(f.camera.equals(selected)&&!muted?volume:0);
    }
    private String cameraDescription(String cam){
        for(CameraFeed feed:feeds)if(cam.equals(feed.camera) && feed.codecLabel!=null)
            return db.label(cam)+" · "+feed.codecLabel;
        return db.label(cam);
    }
    private void cameraMenu(String cam){
        selected=cam;audioSelection();
        if(archive!=null && !cam.equals(single))selectArchiveSource(cam);
        String toggle=muted?AppLanguage.text(R.string.unmute):AppLanguage.text(R.string.mute);
        String full=AppLanguage.text(expandedCamera==null?R.string.full_screen:R.string.exit_full_screen);
        String[] items=archive==null?new String[]{full,AppLanguage.text(R.string.sound),toggle,AppLanguage.text(R.string.stream),AppLanguage.text(R.string.playback),AppLanguage.text(R.string.remove_camera)}:
                new String[]{full,AppLanguage.text(R.string.sound),toggle,AppLanguage.text(R.string.archive_cameras),AppLanguage.text(R.string.remove_camera)};
        new AlertDialog.Builder(this).setTitle(cameraDescription(cam)).setItems(items,(d,i)->{
            if(i==items.length-1){
                Devices.confirmRemoval(this,db,Folders.host(cam),cam,()->{
                    savePosition();searchVersion++;calendarVersion++;searching=false;
                    cameraDays.remove(cam);dayLoadedAt.remove(cam);render();
                });
                return;
            }
            if(i==0){setExpandedCamera(expandedCamera==null?cam:null);return;}
            if(i==1){soundMenu();return;}
            if(i==2){muted=!muted;db.prefs.edit().putBoolean("muted",muted).apply();audioSelection();return;}
            if(i==4){
                returnToLive=single==null?LiveView.GRID:LiveView.SINGLE;
                openDate(LocalDate.now(),cam);return;
            }
            if(archive==null)streamMenu();else chooseArchiveCameras();
        }).show();
    }
    private void soundMenu(){
        LinearLayout options=box(true,PANEL);options.setPadding(dp(16),dp(8),dp(16),dp(8));
        TextView level=text("",15,TEXT);options.addView(level);
        SeekBar slider=new SeekBar(this);slider.setMax(100);slider.setKeyProgressIncrement(5);slider.setProgress(volume);
        options.addView(slider,-1,dp(38));
        CheckBox silent=new CheckBox(this);silent.setText(AppLanguage.text(R.string.mute));silent.setChecked(muted);options.addView(silent);
        Runnable update=()->{
            level.setText(AppLanguage.text(R.string.volume)+volume+" %");audioSelection();
            db.prefs.edit().putInt("volume",volume).putBoolean("muted",muted).apply();
        };
        silent.setOnCheckedChangeListener((b,on)->{muted=on;update.run();});
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int v,boolean byUser){if(byUser){volume=v;silent.setChecked(false);update.run();}}
            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });
        level.setText(AppLanguage.text(R.string.volume)+volume+" %");new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.audio_prefix)+db.label(selected))
                .setView(options).setPositiveButton(AppLanguage.text(R.string.done),null).show();
        slider.requestFocus();
    }
    private void streamMenu(){
        if(selected==null)return;
        String cam=selected;
        String[] options={AppLanguage.text(R.string.automatic),AppLanguage.text(R.string.main_stream),AppLanguage.text(R.string.substream)};
        int choice=db.prefs.getInt("stream/"+cam,-1)+1;
        new AlertDialog.Builder(this).setTitle(cameraDescription(cam)).setSingleChoiceItems(options,choice,(dialog,i)->{
            dialog.dismiss();db.streamChoice(cam,i-1);render();
        }).setNegativeButton(AppLanguage.text(R.string.close),null).show();
    }
    private void checkOnline(){
        int version=statusVersion;
        Map<String,List<String>> hosts=new LinkedHashMap<>();
        for(String cam:db.members(folder))hosts.computeIfAbsent(Folders.host(cam),h->new ArrayList<>()).add(cam);
        checkingStatus=true;nextStatusCheck=SystemClock.elapsedRealtime()+15000;
        io.execute(()->{
            Map<String,Boolean> states=new HashMap<>();
            HCNetSDK sdk=HCNetSDK.getInstance();
            for(Map.Entry<String,List<String>> entry:hosts.entrySet()){
                String host=entry.getKey();
                boolean direct=db.prefs.getBoolean("direct/"+host,false);
                try{
                    int id=login(host);
                    if(id<0)continue;
                    if(direct){
                        NET_DVR_WORKSTATE_V30 work=new NET_DVR_WORKSTATE_V30();
                        boolean ok=sdk.NET_DVR_GetDVRWorkState_V30(id,work);
                        if(!ok && connectionError(sdk.NET_DVR_GetLastError()))throw new java.net.ConnectException();
                        if(ok && work.struChanStatic!=null &&
                                work.struChanStatic.length>0 && work.struChanStatic[0]!=null){
                            int signal=work.struChanStatic[0].bySignalStatic;
                            if(signal==0 || signal==1)for(String cam:entry.getValue())states.put(cam,signal==0);
                        }
                    }else{
                        for(RecorderChannel channel:RecorderChannel.read(sdk,id,deviceInfo.get(host),entry.getValue()))
                            states.put(host+"#"+channel.number,channel.online);
                    }
                }catch(java.net.ConnectException unreachable){
                    if(direct)for(String cam:entry.getValue())states.put(cam,false);
                }catch(Exception | LinkageError ignored){}
            }
            ui.post(()->{
                checkingStatus=false;
                if(!active || statusVersion!=version)return;
                for(List<String> cameras:hosts.values())for(String cam:cameras){
                    boolean offline=Boolean.FALSE.equals(states.get(cam));
                    boolean changed=offline?offlineCameras.add(cam):offlineCameras.remove(cam);
                    if(changed){
                        CheckBox row=sidebar.findViewWithTag(cam);
                        if(row!=null)styleCameraRow(row,cam);
                    }
                }
                if(archive==null)for(CameraFeed feed:feeds){
                    feed.online=states.get(feed.camera);feed.refresh();
                }
            });
        });
    }
    private TextView legend;
    private void setTransport(Transport next){
        if(archive==null || next==transport || (transport==Transport.STOPPED && next==Transport.PAUSED))return;
        Transport old=transport;
        int at=archivePosition();
        transport=next;
        if(next==Transport.STOPPED || old==Transport.STOPPED){
            show(folder,single,archive.toLocalDate().atStartOfDay().plusSeconds(at));
        }else{
            if(group!=null){group.lastTick=0;if(timeline!=null)timeline.progress(group.second());}
            for(CameraFeed f:feeds)f.pause(next==Transport.PAUSED);
            updateTransportButtons();
        }
    }
    private void updateTransportButtons(){
        String current=transport==Transport.PLAYING?"play":transport==Transport.PAUSED?"pause":"stop";
        for(TextView b:archiveButtons)if(Arrays.asList("play","pause","stop").contains(b.getTag()))
            b.setTextColor(current.equals(b.getTag())?TEXT:SECONDARY);
    }
    private void openDate(LocalDate date){
        openDate(date,selected);
    }
    private void openDate(LocalDate date,String camera){
        int second=timeline==null?Math.max(0,LocalTime.now().toSecondOfDay()-300):timeline.cursor;
        if(date.equals(LocalDate.now()))second=Math.min(second,Math.max(0,LocalTime.now().toSecondOfDay()-5));
        show(folder,camera,date.atStartOfDay().plusSeconds(second));
    }
    private void skipArchive(int seconds){
        LocalDateTime current=archive.toLocalDate().atStartOfDay().plusSeconds(archivePosition());
        LocalDateTime target=current.plusSeconds(seconds);
        LocalDateTime now=LocalDateTime.now().withNano(0);
        if(target.isAfter(now))target=now;
        if(target.equals(current))return;
        keepArchiveStart=true;
        show(folder,single,target);
    }
    private TextView archiveButton(LinearLayout row,String role,String label,Runnable click){
        TextView b=action(row,label,click);b.setTag(role);b.setId(View.generateViewId());
        b.setFocusableInTouchMode(true);
        b.setOnFocusChangeListener((v,on)->{if(on)lastArchiveButton=b;});
        archiveButtons.add(b);return b;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(archive!=null){
            Transport target=null;
            switch(e.getKeyCode()){
                case KeyEvent.KEYCODE_MEDIA_PLAY:target=Transport.PLAYING;break;
                case KeyEvent.KEYCODE_MEDIA_PAUSE:target=Transport.PAUSED;break;
                case KeyEvent.KEYCODE_MEDIA_STOP:target=Transport.STOPPED;break;
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:target=transport==Transport.PLAYING?Transport.PAUSED:Transport.PLAYING;break;
            }
            if(target!=null){if(e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0)setTransport(target);return true;}
        }
        if(timeline!=null && e.getAction()==KeyEvent.ACTION_DOWN){
            int key=e.getKeyCode();View focus=getCurrentFocus();
            if(focus==timeline && key==KeyEvent.KEYCODE_DPAD_UP){
                (lastArchiveButton==null?dateButton:lastArchiveButton).requestFocus();return true;
            }
            int i=archiveButtons.indexOf(focus);
            if(i>=0){
                if(key==KeyEvent.KEYCODE_DPAD_DOWN){timeline.requestFocus();return true;}
                if(key==KeyEvent.KEYCODE_DPAD_UP){
                    View tile=tiles.get(single);if(tile!=null)tile.requestFocus();return true;
                }
                if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
                    int step=key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1;
                    for(int j=i+step;j>=0&&j<archiveButtons.size();j+=step){
                        TextView target=archiveButtons.get(j);
                        if(target.isEnabled()){target.requestFocus();break;}
                    }
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(e);
    }
    private void archiveBar(LinearLayout root){
        LinearLayout bar=box(true,PANEL);bar.setBackground(shape(PANEL,PANEL));bar.setClipToOutline(true);bar.setPadding(dp(7),dp(2),dp(7),dp(3));root.addView(bar,-1,-2);
        archivePanel=bar;
        LinearLayout controls=box(false,PANEL);controls.setGravity(Gravity.CENTER_VERTICAL);bar.addView(controls,-1,dp(38));
        LocalDate day=archive.toLocalDate();
        archiveButton(controls,"play","▶",()->setTransport(Transport.PLAYING)).setContentDescription(AppLanguage.text(R.string.play));
        archiveButton(controls,"pause","Ⅱ",()->setTransport(Transport.PAUSED)).setContentDescription(AppLanguage.text(R.string.pause));
        archiveButton(controls,"stop","■",()->setTransport(Transport.STOPPED)).setContentDescription(AppLanguage.text(R.string.stop));
        archiveButton(controls,"back5",AppLanguage.text(R.string.back_five_short),()->skipArchive(-5)).setContentDescription(AppLanguage.text(R.string.back_five));
        archiveButton(controls,"forward5",AppLanguage.text(R.string.forward_five_short),()->skipArchive(5)).setContentDescription(AppLanguage.text(R.string.forward_five));
        updateTransportButtons();
        archiveButton(controls,"prev",AppLanguage.text(R.string.previous_day),()->openDate(day.minusDays(1)));
        String date=day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.SHORT).withLocale(AppLanguage.locale()));
        dateButton=archiveButton(controls,"date",date,()->calendar(day));
        archiveButton(controls,"today",AppLanguage.text(R.string.today),()->openDate(LocalDate.now()));
        TextView next=archiveButton(controls,"next",AppLanguage.text(R.string.next_day),()->openDate(day.plusDays(1)));
        next.setEnabled(day.isBefore(LocalDate.now()));next.setFocusable(next.isEnabled());next.setAlpha(next.isEnabled()?1f:0.4f);
        TextView position=text("",15,TEXT);position.setGravity(Gravity.CENTER);controls.addView(position,new LinearLayout.LayoutParams(0,-1,1));
        archiveButton(controls,"out","−",()->timeline.zoomBy(-1));archiveButton(controls,"in","+",()->timeline.zoomBy(1));
        timeline=new ArchiveTimeline(this,day,archive.toLocalTime().toSecondOfDay(),archiveZoom,new ArchiveTimeline.Control(){
            public void describe(String text){position.setText(text);}
            public void seek(int second){
                if(tiles.size()<2 && index!=null && index.filesComplete && !index.records.get(second)){
                    if(index.records.isEmpty()){Toast.makeText(Wall.this,AppLanguage.text(R.string.empty_day),Toast.LENGTH_SHORT).show();return;}
                    second=index.nearest(second);
                    Toast.makeText(Wall.this,AppLanguage.text(R.string.nearest_recording)+ArchiveTimeline.clock(second),Toast.LENGTH_SHORT).show();
                }
                show(folder,single,day.atStartOfDay().plusSeconds(second));
            }
        });
        bar.addView(timeline,-1,dp(49));
        LinearLayout bottom=box(false,PANEL);bar.addView(bottom,-1,dp(21));
        bottom.addView(text(AppLanguage.text(R.string.legend_recording),11,ArchiveTimeline.RECORD));bottom.addView(text(AppLanguage.text(R.string.legend_motion),11,ArchiveTimeline.MOTION));
        bottom.addView(text(AppLanguage.text(R.string.legend_empty),11,SECONDARY));legend=text("",11,SECONDARY);
        bottom.addView(legend,new LinearLayout.LayoutParams(0,-1,1));
        archiveSource=text("",11,SECONDARY);bottom.addView(archiveSource);
        bottom.addView(text(AppLanguage.text(R.string.timeline_keys),11,SECONDARY));
        List<View> cards=new ArrayList<>(tiles.values());int columns=(int)Math.ceil(Math.sqrt(cards.size()));
        for(int i=0;i<cards.size();i++)if(i+columns>=cards.size())cards.get(i).setNextFocusDownId(dateButton.getId());
        View target=timeline;
        if(restoreControl!=null){
            target=dateButton;
            for(TextView b:archiveButtons)if(b.isEnabled() && restoreControl.equals(b.getTag()))target=b;
            restoreControl=null;
        }
        target.requestFocus();
        bindIndex();
    }
    private void bindIndex(){
        timeline.day=index;timeline.update();
        if(archiveSource!=null)archiveSource.setText(AppLanguage.text(R.string.timeline)+db.label(single));
        if(index==null)legend.setText(AppLanguage.text(R.string.searching_recordings));
        else if(!index.filesComplete)legend.setText(AppLanguage.text(R.string.incomplete_recordings));
        else if(index.records.isEmpty())legend.setText(AppLanguage.text(R.string.empty_day));
        else if(!index.eventsComplete)legend.setText(index.motion.isEmpty()?AppLanguage.text(R.string.motion_unavailable):AppLanguage.text(R.string.recording_type_motion));
        else if(index.motion.isEmpty())legend.setText(AppLanguage.text(R.string.no_motion));
        else legend.setText("");
    }
    private void loadIndex(){
        int version=++searchVersion;searching=true;
        ArchiveDay result=new ArchiveDay(single,archive.toLocalDate());
        io.execute(()->{
            try{
                Integer id=logins.get(Folders.host(result.camera));
                if(id!=null)result.load(id,ipOnlyStart.getOrDefault(Folders.host(result.camera),0),()->version==searchVersion);
            }catch(RuntimeException|LinkageError e){android.util.Log.w("ArchiveDay",AppLanguage.text(R.string.search_unavailable),e);}
            ui.post(()->{
                if(version!=searchVersion || !active || timeline==null)return;
                index=result;searching=false;indexedAt=SystemClock.elapsedRealtime();
                cameraDays.put(single,result);dayLoadedAt.put(single,indexedAt);
                if(group!=null && result.filesComplete){
                    for(ArchiveGroup.Channel ch:group.channels)if(ch.day!=null && ch.day.camera.equals(result.camera))ch.day=result;
                }
                bindIndex();
            });
        });
    }
    private void calendar(LocalDate selectedDay){
        Dialog dialog=new Dialog(this);
        String camera=single;
        Map<LocalDate,Boolean> known=new HashMap<>();
        if(index!=null && index.filesComplete)known.put(index.date,!index.records.isEmpty());
        LinearLayout content=box(true,PANEL);content.setPadding(dp(10),dp(6),dp(10),dp(8));dialog.setContentView(content);
        dialog.setOnDismissListener(d->calendarVersion++);
        class DayCell extends TextView {
            boolean marked;
            final android.graphics.Paint ink=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            DayCell(){super(Wall.this);ink.setColor(ArchiveTimeline.MOTION);setTextSize(15);setTextColor(TEXT);setGravity(Gravity.CENTER);}
            void mark(LocalDate date,boolean has){
                marked=has;setContentDescription(date+(has?AppLanguage.text(R.string.date_has_recording):AppLanguage.text(R.string.date_no_recording)));invalidate();
            }
            @Override protected void onDraw(android.graphics.Canvas canvas){
                super.onDraw(canvas);if(marked)canvas.drawCircle(getWidth()-dp(7),dp(7),dp(3),ink);
            }
        }
        class Month {
            YearMonth month=YearMonth.from(selectedDay);
            void draw(){
                int version=++calendarVersion;
                Map<LocalDate,DayCell> pending=new LinkedHashMap<>();
                content.removeAllViews();LinearLayout head=box(false,PANEL);content.addView(head);
                action(head,"‹",()->{month=month.minusMonths(1);draw();});
                TextView title=text(month.atDay(1).format(java.time.format.DateTimeFormatter.ofPattern("LLLL yyyy",AppLanguage.locale())),17,TEXT);
                title.setGravity(Gravity.CENTER);head.addView(title,new LinearLayout.LayoutParams(0,dp(38),1));
                TextView forward=action(head,"›",()->{month=month.plusMonths(1);draw();});
                forward.setEnabled(month.isBefore(YearMonth.now()));forward.setFocusable(forward.isEnabled());
                LinearLayout week=box(false,PANEL);content.addView(week);
                for(java.time.DayOfWeek weekday : java.time.DayOfWeek.values()){
                    String d=weekday.getDisplayName(java.time.format.TextStyle.SHORT,AppLanguage.locale());
                    TextView name=text(d,12,SECONDARY);name.setGravity(Gravity.CENTER);week.addView(name,dp(42),dp(23));
                }
                int offset=month.atDay(1).getDayOfWeek().getValue()-1;
                for(int i=0;i<month.lengthOfMonth()+offset;i++){
                    if(i%7==0){week=box(false,PANEL);content.addView(week);}
                    if(i<offset){week.addView(new View(Wall.this),dp(42),dp(31));continue;}
                    LocalDate candidate=month.atDay(i-offset+1);
                    DayCell day=new DayCell();day.setText(String.valueOf(candidate.getDayOfMonth()));week.addView(day,dp(42),dp(31));
                    if(candidate.isAfter(LocalDate.now())){day.setAlpha(0.3f);continue;}
                    focusStyle(day,candidate.equals(selectedDay)?0xff525252:PANEL);
                    if(known.containsKey(candidate))day.mark(candidate,known.get(candidate));
                    else pending.put(candidate,day);
                    day.setOnClickListener(v->{dialog.dismiss();openDate(candidate);});
                    if(candidate.equals(selectedDay))day.requestFocus();
                }
                LinearLayout quick=box(false,PANEL);content.addView(quick);
                action(quick,AppLanguage.text(R.string.today),()->{dialog.dismiss();openDate(LocalDate.now());});
                action(quick,AppLanguage.text(R.string.yesterday),()->{dialog.dismiss();openDate(LocalDate.now().minusDays(1));});
                TextView hint=text(AppLanguage.text(R.string.has_recording),12,ArchiveTimeline.MOTION);hint.setGravity(Gravity.CENTER);content.addView(hint,-1,dp(24));
                if(!pending.isEmpty()){
                    hint.setText(AppLanguage.text(R.string.checking_dates));
                    io.execute(()->{
                        Integer id=logins.get(Folders.host(camera));boolean incomplete=false;
                        List<LocalDate> dates=new ArrayList<>(pending.keySet());Collections.reverse(dates);
                        for(LocalDate date:dates){
                            if(calendarVersion!=version)return;
                            Boolean has=id==null || id<0?null:ArchiveDay.hasRecording(id,Folders.number(camera),date,()->calendarVersion==version);
                            if(has==null){incomplete=true;continue;}
                            ui.post(()->{if(calendarVersion==version){known.put(date,has);pending.get(date).mark(date,has);}});
                        }
                        String end=incomplete?AppLanguage.text(R.string.dates_unchecked):AppLanguage.text(R.string.has_recording);
                        ui.post(()->{if(calendarVersion==version)hint.setText(end);});
                    });
                }
            }
        }
        new Month().draw();dialog.show();
    }
}
