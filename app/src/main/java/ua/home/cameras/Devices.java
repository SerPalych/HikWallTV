package ua.home.cameras;

import android.app.*;
import static ua.home.cameras.Palette.*;
import android.os.Bundle;
import android.widget.*;
import android.view.View;
import android.view.ViewGroup;
import com.hikvision.netsdk.HCNetSDK;
import com.hikvision.netsdk.NET_DVR_DEVICEINFO_V30;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.HashSet;
import java.util.Set;
import java.util.List;

public class Devices extends LocalizedActivity {
    private LinearLayout list;
    private LinearLayout column;
    private Set<String> devices;
    private Folders folders;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!AppLanguage.chosen(this)) {
            chooseLanguage(true);
            return;
        }
        folders=new Folders(this);
        devices = savedDevices();
        if(!getIntent().getBooleanExtra("menu",false)){
            String last=folders.prefs.getString("lastFolder",null);
            boolean valid=last!=null && (folders.list("custom").contains(last) ||
                (last.startsWith("rec/") && devices.contains(last.substring(4))));
            if(!valid)last=devices.isEmpty()?"home":Folders.recorder(devices.iterator().next());
            if(last.startsWith("rec/")&&!folders.prefs.contains("members/"+last))recorder(last.substring(4),true);
            else openWall(last,valid?folders.prefs.getString("lastCamera",null):null);
            finish();return;
        }
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(64,48,64,48);
        scroll.setBackgroundColor(BASE);
        scroll.addView(list);
        setContentView(scroll);
    }
    @Override protected void onResume(){super.onResume();if(list!=null){
        devices=savedDevices();render();}}
    private Set<String> savedDevices(){
        return new TreeSet<>(getSharedPreferences("Devices", MODE_PRIVATE).getStringSet("devices", java.util.Collections.emptySet()));
    }
    private void openWall(String id,String camera){
        startActivity(new android.content.Intent(this,Wall.class).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("folder",id).putExtra("camera",camera).putExtra("liveStart",true)
                .putExtra("resumeSelection",!getIntent().getBooleanExtra("menu",false)));
        finish();
    }
    private void recorder(String host,boolean automatic) {
        startActivity(new android.content.Intent(this,Viewer.class).putExtra("host",host)
                .putExtra("camera",folders.prefs.getBoolean("direct/"+host,false))
                .putExtra("credentialsOnly",folders.prefs.contains("members/"+Folders.recorder(host)))
                .putExtra("automatic",automatic));
    }
    private Button action(String title,Runnable click){
        Button b=new Button(this); b.setAllCaps(false);b.setText(title);column.addView(b);
        b.setBackgroundTintList(null);
        b.setBackgroundResource(R.drawable.camera_menu_button);
        b.setTextColor(TEXT);
        b.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);
        b.setOnClickListener(v->click.run());return b;
    }
    private void editFolder(String id) {
        String key=id==null?"group/"+java.util.UUID.randomUUID():id;
        java.util.List<String> available=new java.util.ArrayList<>();
        for(String host:devices)available.addAll(folders.members(Folders.recorder(host)));
        java.util.List<String> selected=folders.members(key);
        for(String cam:selected)if(!available.contains(cam))available.add(cam);
        if(available.isEmpty()){
            Toast.makeText(this,AppLanguage.text(R.string.connect_first),Toast.LENGTH_LONG).show();return;
        }
        EditText name=new EditText(this);name.setSingleLine();name.setHint(AppLanguage.text(R.string.folder_name));
        if(id!=null)name.setText(folders.name(id));
        String[] labels=new String[available.size()]; boolean[] checks=new boolean[labels.length];
        for(int i=0;i<labels.length;i++){
            String cam=available.get(i);labels[i]=folders.label(cam)+(devices.size()>1?"   ·   "+folders.name(Folders.recorder(Folders.host(cam))):"");
            checks[i]=selected.contains(cam);
        }
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        form.addView(name);
        ListView choices=new ListView(this);choices.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        choices.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_multiple_choice,labels));
        for(int i=0;i<checks.length;i++)choices.setItemChecked(i,checks[i]);
        form.addView(choices,-1,getResources().getDisplayMetrics().heightPixels/2);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.view_folder)).setView(form)
                .setPositiveButton(AppLanguage.text(R.string.save),null).setNegativeButton(AppLanguage.text(R.string.cancel),null).create();
        if(id!=null)dialog.setButton(AlertDialog.BUTTON_NEUTRAL,AppLanguage.text(R.string.delete_folder),(android.content.DialogInterface.OnClickListener)null);
        dialog.show();
        if(id!=null){
            Button remove=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            // Folder removal only drops this view. Recorders and cameras stay available.
            remove.setOnClickListener(v->new AlertDialog.Builder(this).setMessage(getString(R.string.confirm_delete_folder,folders.name(id)))
                    .setNegativeButton(AppLanguage.text(R.string.cancel),null).setPositiveButton(AppLanguage.text(R.string.delete),(d,w)->{
                        java.util.List<String> groups=folders.list("custom");groups.remove(id);
                        folders.prefs.edit().putString("custom",new org.json.JSONArray(groups).toString())
                                .remove("members/"+id).remove("name/"+id).apply();dialog.dismiss();render();
                    }).show());
        }
        dialog.getButton(-1).setOnClickListener(v->{
            String title=name.getText().toString().trim();
            if(title.isEmpty()){name.setError(AppLanguage.text(R.string.enter_name));return;}
            java.util.List<String> chosen=new java.util.ArrayList<>();
            for(int i=0;i<checks.length;i++)if(choices.isItemChecked(i))chosen.add(available.get(i));
            if(chosen.isEmpty()){Toast.makeText(this,AppLanguage.text(R.string.select_cameras),Toast.LENGTH_SHORT).show();return;}
            folders.saveFolder(key,title,chosen);dialog.dismiss();render();openWall(key,null);
        });
    }
    private void chooseLanguage(boolean firstLaunch) {
        String[] labels = AppLanguage.NAMES.clone();
        java.util.Locale tv = AppLanguage.tvLocale(this);
        labels[0] = getString(R.string.follow_tv) + " · " + tv.getDisplayName(tv);
        int index = Math.max(0, java.util.Arrays.asList(AppLanguage.TAGS).indexOf(AppLanguage.selection(this)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.language)
                .setSingleChoiceItems(labels, index, (d, which) -> {
                    AppLanguage.select(this, AppLanguage.TAGS[which]);
                    d.dismiss();
                    recreate();
                }).create();
        if (firstLaunch) dialog.setOnCancelListener(d -> finish());
        dialog.show();
        dialog.getListView().requestFocus();
        dialog.getListView().setSelection(index);
    }
    private void render() {
        list.removeAllViews();
        TextView title = new TextView(this);
        title.setText(AppLanguage.text(R.string.menu));
        title.setTextSize(28);
        title.setTextColor(TEXT);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        ImageView logo=new ImageView(this);
        logo.setImageResource(R.drawable.kts_logo);
        logo.setContentDescription(AppLanguage.text(R.string.brand));
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        float density=getResources().getDisplayMetrics().density;
        int inset=Math.round(5*density);
        logo.setPadding(inset,inset,inset,inset);
        android.graphics.drawable.GradientDrawable plate=new android.graphics.drawable.GradientDrawable();
        plate.setColor(0xfff6f8fa);plate.setCornerRadius(8*density);logo.setBackground(plate);
        header.addView(logo,Math.round(86*density),Math.round(44*density));
        list.addView(header);
        LinearLayout columns=new LinearLayout(this);list.addView(columns);
        column=section(columns,AppLanguage.text(R.string.camera_groups));
        for(String id:folders.list("custom")){
            Button row=action(folders.name(id)+"   ·   "+folders.members(id).size(),()->openWall(id,null));
            row.setOnLongClickListener(v->{editFolder(id);return true;});
        }
        action(AppLanguage.text(R.string.create_folder),()->editFolder(null));
        if(!folders.list("custom").isEmpty())action(AppLanguage.text(R.string.edit_folder),()->{
            java.util.List<String> groups=folders.list("custom");
            String[] names=new String[groups.size()];
            for(int i=0;i<names.length;i++)names[i]=folders.name(groups.get(i));
            new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.edit_folder)).setItems(names,(d,i)->editFolder(groups.get(i))).show();
        });
        TextView settings = new TextView(this);
        settings.setText(R.string.settings);
        settings.setTextColor(SECONDARY);
        column.addView(settings);
        action(getString(R.string.language), () -> chooseLanguage(false));
        column=section(columns,AppLanguage.text(R.string.devices));
        Button inspect=action(AppLanguage.text(R.string.discover_devices),()->{});
        inspect.setOnClickListener(v->discover(inspect));
        action(AppLanguage.text(R.string.add_manually),this::manualRecorder);
        if(!devices.isEmpty())action(AppLanguage.text(R.string.manage_devices),()->{
            String[] hosts=devices.toArray(new String[0]), names=new String[hosts.length];
            for(int i=0;i<hosts.length;i++)names[i]=folders.name(Folders.recorder(hosts[i]));
            new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.manage_devices))
                .setItems(names,(d,i)->manage(hosts[i])).setNegativeButton(AppLanguage.text(R.string.close),null).show();
        });
        for (String host : devices) {
            Button row=action(folders.name(Folders.recorder(host)),()->{
                java.util.List<String> channels=folders.members(Folders.recorder(host));
                try{
                    if(folders.prefs.contains("members/"+Folders.recorder(host)) && Folders.credentials(this,host)!=null){
                        openWall(Folders.recorder(host),folders.prefs.getBoolean("direct/"+host,false) && !channels.isEmpty()?channels.get(0):null);
                        return;
                    }
                }catch(Exception ignored){}
                recorder(host,true);
            });
            row.setOnLongClickListener(v -> {
                manage(host);return true;
            });
        }
    }
    private void manage(String host){
        boolean direct=folders.prefs.getBoolean("direct/"+host,false);
        String remove=direct?AppLanguage.text(R.string.remove_camera):AppLanguage.text(R.string.remove_recorder);
        String[] actions=direct?new String[]{AppLanguage.text(R.string.credentials),remove}:
            new String[]{AppLanguage.text(R.string.refresh_channels),AppLanguage.text(R.string.remove_camera_list),AppLanguage.text(R.string.rename_recorder),AppLanguage.text(R.string.credentials),remove};
        new AlertDialog.Builder(this).setTitle(folders.name(Folders.recorder(host))).setItems(actions,(dialog,i)->{
            if(i==actions.length-1){confirmRemoval(this,folders,host,null,this::reloadMenu);return;}
            if(i==actions.length-2){recorder(host,false);return;}
            if(i==2){renameRecorder(host);return;}
            if(i==0){
                startActivity(new android.content.Intent(this,Viewer.class).putExtra("host",host)
                    .putExtra("automatic",true).putExtra("refresh",true));
            }else chooseCameraToRemove(host);
        }).setNegativeButton(AppLanguage.text(R.string.close),null).show();
    }
    private void chooseCameraToRemove(String host){
        List<String> cams=folders.members(Folders.recorder(host));
        if(cams.isEmpty()){Toast.makeText(this,AppLanguage.text(R.string.no_cameras),Toast.LENGTH_SHORT).show();return;}
        AlertDialog.Builder builder=new AlertDialog.Builder(this);
        class CameraRows extends ArrayAdapter<String>{
            Map<Integer,Boolean> status;
            CameraRows(){super(builder.getContext(),android.R.layout.select_dialog_item,cams);}
            @Override public View getView(int position,View recycled,ViewGroup parent){
                TextView row=(TextView)super.getView(position,recycled,parent);
                String cam=getItem(position);
                int number=Folders.number(cam);
                boolean absent=status!=null && !status.containsKey(number);
                boolean offline=status!=null && Boolean.FALSE.equals(status.get(number));
                String suffix=absent?AppLanguage.text(R.string.missing_channel):offline?AppLanguage.text(R.string.offline):
                    status!=null && status.get(number)==null?AppLanguage.text(R.string.unknown_status):"";
                row.setText(folders.label(cam)+suffix);
                row.setTextColor(offline || absent?SECONDARY:TEXT);
                return row;
            }
        }
        CameraRows rows=new CameraRows();
        AlertDialog dialog=builder.setTitle(AppLanguage.text(R.string.select_checking))
            .setAdapter(rows,(d,i)->confirmRemoval(this,folders,host,cams.get(i),this::reloadMenu))
            .setNegativeButton(AppLanguage.text(R.string.cancel),null).show();
        new Thread(()->{
            HCNetSDK sdk=HCNetSDK.getInstance();
            int login=-1;
            Map<Integer,Boolean> result=null;
            try{
                org.json.JSONArray pair=Folders.credentials(this,host);
                if(pair!=null && sdk.NET_DVR_Init()){
                    NET_DVR_DEVICEINFO_V30 info=new NET_DVR_DEVICEINFO_V30();
                    login=RecorderEndpoint.login(sdk,host,pair.getString(0),pair.getString(1),info);
                    if(login>=0){
                        List<RecorderChannel> channels=RecorderChannel.read(sdk,login,info,cams);
                        result=new HashMap<>();
                        for(RecorderChannel channel:channels)result.put(channel.number,channel.online);
                    }
                }
            }catch(Exception | LinkageError failure){result=null;}
            finally{if(login>=0)sdk.NET_DVR_Logout_V30(login);}
            Map<Integer,Boolean> snapshot=result;
            runOnUiThread(()->{
                if(isFinishing() || isDestroyed() || !dialog.isShowing())return;
                rows.status=snapshot;rows.notifyDataSetChanged();
                dialog.setTitle(snapshot==null?AppLanguage.text(R.string.select_unavailable):AppLanguage.text(R.string.select_camera));
            });
        },"HikWall TV-channel-status").start();
    }
    private void renameRecorder(String host){
        String id=Folders.recorder(host);
        EditText name=new EditText(this);
        name.setSingleLine(true);name.setHint(AppLanguage.text(R.string.recorder_name));
        name.setText(folders.name(id));name.setSelectAllOnFocus(true);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.rename_recorder)).setView(name)
            .setNegativeButton(AppLanguage.text(R.string.cancel),null).setPositiveButton(AppLanguage.text(R.string.save),null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=name.getText().toString().trim();
            if(value.isEmpty()){name.setError(AppLanguage.text(R.string.enter_recorder_name));name.requestFocus();return;}
            folders.prefs.edit().putString("alias/"+id,value).apply();
            dialog.dismiss();reloadMenu();
        });
        name.requestFocus();
    }
    private void reloadMenu(){
        devices=savedDevices();
        render();
    }
    static void confirmRemoval(Activity screen,Folders folders,String host,String camera,Runnable done){
        boolean direct=folders.prefs.getBoolean("direct/"+host,false);
        String name=camera==null?folders.name(Folders.recorder(host)):folders.label(camera);
        String message=camera==null && !direct?AppLanguage.text(R.string.recorder_removal):AppLanguage.text(R.string.camera_removal);
        if(camera!=null && !direct)message+=AppLanguage.text(R.string.refresh_restore);
        AlertDialog dialog=new AlertDialog.Builder(screen).setTitle(screen.getString(R.string.confirm_remove,name))
            .setMessage(message).setNegativeButton(AppLanguage.text(R.string.cancel),null).setPositiveButton(AppLanguage.text(R.string.delete),(d,w)->{
                if(camera==null)folders.removeDevice(host);else folders.removeCamera(camera);
                done.run();
            }).show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }
    private LinearLayout section(LinearLayout columns,String name){
        LinearLayout group=new LinearLayout(this);group.setOrientation(1);group.setPadding(20,20,20,20);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(0,16,16,0);columns.addView(group,lp);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(PANEL);bg.setCornerRadius(18);group.setBackground(bg);
        TextView title=new TextView(this);title.setText(name);title.setTextSize(19);title.setTextColor(TEXT);
        group.addView(title);return group;
    }
    private void manualRecorder(){
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding=Math.round(20*getResources().getDisplayMetrics().density);
        form.setPadding(padding,0,padding,0);
        EditText address=new EditText(this);
        address.setSingleLine(true);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint(AppLanguage.text(R.string.address));
        form.addView(address);
        TextView portLabel=new TextView(this);portLabel.setText(AppLanguage.text(R.string.sdk_port));form.addView(portLabel);
        EditText port=new EditText(this);
        port.setSingleLine(true);port.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        port.setText("8000");port.setSelectAllOnFocus(true);form.addView(port);
        port.setId(android.view.View.generateViewId());portLabel.setLabelFor(port.getId());
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.add_manually)).setView(form)
            .setNegativeButton(AppLanguage.text(R.string.cancel),null).setPositiveButton(AppLanguage.text(R.string.next),null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String name;int number;
            try{name=RecorderEndpoint.host(address.getText().toString());}
            catch(IllegalArgumentException invalid){address.requestFocus();address.setError(AppLanguage.text(R.string.enter_address));return;}
            try{number=RecorderEndpoint.port(port.getText().toString());}
            catch(IllegalArgumentException invalid){port.requestFocus();port.setError(AppLanguage.text(R.string.enter_port));return;}
            dialog.dismiss();
            recorder(name+":"+number,false);
        });
        address.requestFocus();
    }
    private void discover(Button search) {
        search.setEnabled(false);
        search.setText(AppLanguage.text(R.string.searching));
        Set<String> knownRecorders=new HashSet<>(devices);
        knownRecorders.removeIf(host->folders.prefs.getBoolean("direct/"+host,false));
        new Thread(() -> {
            java.util.Map<String,SadpDevice> found=new java.util.TreeMap<>();
            String error = null;
            android.net.wifi.WifiManager wifi = (android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
            android.net.wifi.WifiManager.MulticastLock lock = wifi.createMulticastLock("sadp");
            try (java.net.MulticastSocket socket = new java.net.MulticastSocket(null)) {
                lock.acquire();
                socket.setReuseAddress(true);
                socket.bind(new java.net.InetSocketAddress(37020));
                java.net.InetAddress group = java.net.InetAddress.getByName("239.255.255.250");
                socket.joinGroup(group);
                socket.setTimeToLive(1);
                socket.setSoTimeout(500);
                String probe = "<Probe><Uuid>" + java.util.UUID.randomUUID() + "</Uuid><Types>inquiry</Types></Probe>";
                byte[] bytes = probe.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                socket.send(new java.net.DatagramPacket(bytes, bytes.length, group, 37020));
                long end = android.os.SystemClock.elapsedRealtime() + 3500;
                while (android.os.SystemClock.elapsedRealtime() < end) {
                    java.net.DatagramPacket packet = new java.net.DatagramPacket(new byte[16384],16384);
                    try { socket.receive(packet); } catch (java.net.SocketTimeoutException retry) { continue; }
                    String xml = new String(packet.getData(),0,packet.getLength(),java.nio.charset.StandardCharsets.UTF_8);
                    SadpDevice device=SadpDevice.read(xml,packet.getAddress().getHostAddress(),knownRecorders);
                    if(device!=null)found.put(device.endpoint,device);
                }
            } catch (Exception failure) { error = failure.getLocalizedMessage(); }
            finally { if (lock.isHeld()) lock.release(); }
            final String message = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                render();
                if(found.isEmpty()){
                    AlertDialog.Builder notice=new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.no_devices))
                        .setMessage(message==null?AppLanguage.text(R.string.check_network):message).setNegativeButton(AppLanguage.text(R.string.close),null);
                    notice.show();return;
                }
                java.util.List<SadpDevice> result=new java.util.ArrayList<>(found.values());
                result.sort(java.util.Comparator.comparing(d->!d.recorder));
                String[] labels=new String[result.size()];
                for(int i=0;i<labels.length;i++){
                    SadpDevice item=result.get(i);
                    long same=result.stream().filter(d->item.model.equals(d.model)).count();
                    labels[i]=item.summary()+(same>1&&!item.shortId.isEmpty()?"   ·   № "+item.shortId:"")
                        +(devices.contains(item.endpoint)?AppLanguage.text(R.string.already_added):"");
                }
                new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.discovered)+result.size())
                    .setItems(labels,(d,i)->choose(result.get(i))).setNegativeButton(AppLanguage.text(R.string.close),null).show();
            });
        }).start();
    }
    private void choose(SadpDevice d){
        if(!d.camera && !d.recorder){
            new AlertDialog.Builder(this).setTitle(AppLanguage.text(R.string.device_type)).setItems(new String[]{AppLanguage.text(R.string.camera),AppLanguage.text(R.string.recorder)},
                (dialog,i)->connectFound(d,i==0)).setNegativeButton(AppLanguage.text(R.string.cancel),null).show();return;
        }
        connectFound(d,d.camera);
    }
    private void connectFound(SadpDevice d,boolean direct){
        startActivity(new android.content.Intent(this,Viewer.class).putExtra("host",d.endpoint)
            .putExtra("camera",direct).putExtra("model",d.model).putExtra("automatic",devices.contains(d.endpoint)));
    }
}
