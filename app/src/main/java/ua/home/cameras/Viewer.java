package ua.home.cameras;
import android.app.*;
import android.os.Bundle;
import android.widget.*;
import com.hikvision.netsdk.*;
import java.util.concurrent.*;

public class Viewer extends Activity {
    private static final class ConnectionFailure extends Exception {
        ConnectionFailure(String message) { super(message); }
    }
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    final HCNetSDK sdk = HCNetSDK.getInstance();
    LinearLayout panel; TextView status;
    int login=-1;
    final java.util.ArrayList<Integer> numbers=new java.util.ArrayList<>();
    void note(String text){runOnUiThread(() -> status.setText(text));}
    EditText field(String hint){EditText e=new EditText(this); e.setSingleLine(); e.setHint(hint); panel.addView(e); return e;}
    final java.util.ArrayList<String> labels = new java.util.ArrayList<>();

    public void onCreate(Bundle state) {
        super.onCreate(state);
        panel = new LinearLayout(this);
        panel.setPadding(32,12,32,12);
        panel.setOrientation(1);
        setContentView(panel);
        status = new TextView(this);
        panel.addView(status);
        String endpoint = getIntent().getStringExtra("host");
        Folders catalog=new Folders(this);
        boolean direct=getIntent().getBooleanExtra("camera",false);
        boolean refresh=getIntent().getBooleanExtra("refresh",false);
        String model=getIntent().getStringExtra("model");
        String deviceName=model==null||model.isEmpty()?(direct?"IP-камера":"Реєстратор"):model;
        boolean adding=!catalog.prefs.contains("members/"+Folders.recorder(endpoint));
        boolean credentialsOnly=!adding && getIntent().getBooleanExtra("credentialsOnly",false);
        status.setText((direct?"Підключення камери":"Підключення реєстратора")+" · "+deviceName+(!direct&&adding?"\n"+endpoint:""));
        EditText user = field("Користувач пристрою"), pass = field("Пароль");
        pass.setInputType(129);
        pass.setSaveEnabled(false);
        CheckBox remember = new CheckBox(this);
        remember.setText("Запам’ятати пароль на цьому ТВ");
        panel.addView(remember);
        remember.setChecked(true);
        android.content.SharedPreferences prefs = getSharedPreferences("recorders", MODE_PRIVATE);
        try {
            org.json.JSONArray pair = Folders.credentials(this,endpoint);
            if(pair!=null){
                user.setText(pair.getString(0));
                pass.setText(pair.getString(1));
                remember.setChecked(prefs.contains(endpoint));
            }
        } catch (Exception e) { note("Введіть пароль повторно"); }
        remember.setOnCheckedChangeListener((b, on) -> {
            if (!on) prefs.edit().remove(endpoint).apply();
        });

        Button enter = new Button(this);
        enter.setText(refresh?"Оновити канали":"Підключити");
        panel.addView(enter);
        enter.setOnClickListener(v -> {
            String u=user.getText().toString(), p=pass.getText().toString();
            boolean save=remember.isChecked();
            enter.setEnabled(false);
            worker.execute(() -> {
                String stage="запуск SDK";
                try {
                    if (!sdk.NET_DVR_Init()) throw new ConnectionFailure("Не вдалося запустити SDK · "+sdk.NET_DVR_GetLastError());
                    NET_DVR_DEVICEINFO_V30 info=new NET_DVR_DEVICEINFO_V30();
                    stage="вхід на пристрій";
                    login=RecorderEndpoint.login(sdk,endpoint,u,p,info);
                    if(login<0){
                        int code=sdk.NET_DVR_GetLastError();
                        android.util.Log.w("HikWallLogin","Login failed, SDK code "+code);
                        throw new ConnectionFailure(loginError(code));
                    }
                    stage="збереження даних входу";
                    String data=new org.json.JSONArray().put(u).put(p).toString();
                    String encrypted=save?Secrets.encrypt(data):null;
                    stage="імпорт каналів";
                    numbers.clear();labels.clear();
                    if(!credentialsOnly && direct){
                        int channel=info.byStartChan&255;
                        if(channel==0)channel=info.byStartDChan&255;
                        if(channel==0)throw new ConnectionFailure("Пристрій не повідомив номер каналу камери.");
                        addChannel(catalog,endpoint,channel,deviceName,true);
                    }else if(!credentialsOnly){
                        for(RecorderChannel channel:RecorderChannel.read(sdk,login,info,catalog.members(Folders.recorder(endpoint))))
                            addChannel(catalog,endpoint,channel.number,channel.prefix,false);
                    }
                    runOnUiThread(()->{
                        if(isFinishing()||isDestroyed())return;
                        android.content.SharedPreferences library=getSharedPreferences("Devices",0);
                        java.util.Set<String> hosts=new java.util.HashSet<>(library.getStringSet("devices",java.util.Collections.emptySet()));
                        if(!adding && !hosts.contains(endpoint)){finish();return;}
                        Folders.session.put(endpoint,data);
                        if(save)prefs.edit().putString(endpoint,encrypted).apply();
                        String changes="";
                        if(!credentialsOnly){
                            changes=catalog.importChannels(endpoint,numbers,labels);
                            android.content.SharedPreferences.Editor metadata=catalog.prefs.edit().putBoolean("direct/"+endpoint,direct);
                            if(direct)metadata.putString("alias/"+Folders.recorder(endpoint),"Камера · "+labels.get(0));
                            metadata.apply();
                        }
                        hosts.add(endpoint);library.edit().putStringSet("devices",hosts).apply();
                        if(refresh){
                            new AlertDialog.Builder(this).setTitle("Канали оновлено").setMessage(changes)
                                .setPositiveButton("Готово",null).setOnDismissListener(d->finish()).show();
                            return;
                        }
                        String id=Folders.recorder(endpoint);
                        java.util.List<String> channels=catalog.members(id);
                        startActivity(new android.content.Intent(this,Wall.class).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                .putExtra("folder",id).putExtra("camera",direct && !channels.isEmpty()?channels.get(0):null));
                        finish();
                    });
                } catch(Exception | LinkageError ex) {
                    if(login>=0) {sdk.NET_DVR_Logout_V30(login);login=-1;}
                    if(ex instanceof java.net.UnknownHostException)note("Не вдалося знайти IPv4-адресу реєстратора. Перевірте доменне ім’я та мережу.");
                    else if(ex instanceof java.io.IOException)note("Не вдалося прочитати повний список каналів. Спробуйте ще раз.");
                    else if(ex instanceof ConnectionFailure)note(ex.getMessage());
                    else if(ex instanceof IllegalArgumentException && stage.equals("вхід на пристрій"))note("Перевірте довжину логіна й пароля та адресу пристрою.");
                    else note("Не вдалося завершити "+stage+" ("+ex.getClass().getSimpleName()+").");
                    runOnUiThread(()->enter.setEnabled(true));
                }
            });
        });
        if(getIntent().getBooleanExtra("automatic",false) && pass.length()>0)enter.performClick();
    }

    private String loginError(int code) {
        switch(code){
            case 1: case 152: return "Перевірте логін і пароль пристрою (SDK "+code+").";
            case 153: return "Обліковий запис тимчасово заблоковано (SDK 153).";
            case 155: return "Реєстратор вимагає новішої версії протоколу входу (SDK 155).";
            case 7: case 8: case 9: case 10: return "Перевірте адресу, порт SDK та мережеве з’єднання (SDK "+code+").";
            default: return "Не вдалося увійти на пристрій (SDK "+code+").";
        }
    }

    String text(byte[] bytes) {
        if(bytes==null)return "";
        int n=0;
        while(n<bytes.length && bytes[n]!=0)n++;
        return new String(bytes,0,n,java.nio.charset.StandardCharsets.UTF_8).trim();
    }
    private void addChannel(Folders catalog,String host,int ch,String prefix,boolean direct){
        NET_DVR_PICCFG_V30 pic=new NET_DVR_PICCFG_V30();
        String label;
        if(sdk.NET_DVR_GetDVRConfig(login,HCNetSDK.NET_DVR_GET_PICCFG_V30,ch,pic)){
            String name=text(pic.sChanName);
            label=name.isEmpty()?prefix:direct?name:prefix+" · "+name;
        }else label=catalog.prefs.getString("label/"+host+"#"+ch,prefix);
        numbers.add(ch);labels.add(label);
    }
    @Override protected void onDestroy(){
        worker.execute(()->{if(login>=0)sdk.NET_DVR_Logout_V30(login);});
        worker.shutdown();
        super.onDestroy();
    }
}
