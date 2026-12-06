package ua.home.cameras;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;

final class Folders {
    final SharedPreferences prefs;
    private final SharedPreferences devices, credentials;
    // Unsaved credentials expire with the process.
    static final Map<String,String> session = new java.util.concurrent.ConcurrentHashMap<>();
    Folders(Context c) {
        prefs=c.getSharedPreferences("views",0);
        devices=c.getSharedPreferences("Devices",0);
        credentials=c.getSharedPreferences("recorders",0);
    }
    static String recorder(String host) { return "rec/"+host; }
    static String host(String camera) { return camera.substring(0,camera.lastIndexOf('#')); }
    static int number(String camera) { return Integer.parseInt(camera.substring(camera.lastIndexOf('#')+1)); }
    List<String> list(String key) {
        List<String> items=new ArrayList<>();
        try {
            JSONArray a=new JSONArray(prefs.getString(key,"[]"));
            for(int i=0;i<a.length();i++) items.add(a.getString(i));
        } catch(JSONException ignored) {}
        return items;
    }
    List<String> members(String folder) { return list("members/"+folder); }
    String name(String folder) {
        if(folder.startsWith("rec/")){
            String existing=prefs.getString("alias/"+folder,null);
            if(existing!=null)return existing;
            int sequence = prefs.getInt("number/" + folder, 0);
            if (sequence == 0) {
                sequence = prefs.getInt("recorderSequence", 0) + 1;
                prefs.edit().putInt("recorderSequence", sequence).putInt("number/" + folder, sequence).apply();
            }
            return AppLanguage.text(R.string.numbered_recorder) + sequence;
        }
        return prefs.getString("name/"+folder,AppLanguage.text(R.string.cameras));
    }
    String label(String camera) {
        String label=prefs.getString("label/"+camera,AppLanguage.text(R.string.numbered_camera)+number(camera));
        return label.replaceAll("(?:\\s*·\\s*)?\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?::[0-9]+)?\\b","").trim();
    }
    String importChannels(String host,List<Integer> numbers,List<String> labels) {
        List<String> ids=new ArrayList<>();
        Set<String> old=new HashSet<>(members(recorder(host)));
        int added=0,renamed=0;
        SharedPreferences.Editor edit=prefs.edit();
        for(int i=0;i<numbers.size();i++) {
            String id=host+"#"+numbers.get(i);
            ids.add(id);
            if(!old.contains(id))added++;
            else if(!Objects.equals(prefs.getString("label/"+id,null),labels.get(i)))renamed++;
            edit.putString("label/"+id,labels.get(i));
        }
        old.removeAll(ids);
        pruneChannels(edit,host,new HashSet<>(ids));
        edit.putString("members/"+recorder(host),new JSONArray(ids).toString()).apply();
        return AppLanguage.text(R.string.added_count)+added+AppLanguage.text(R.string.removed_count)+old.size()+AppLanguage.text(R.string.renamed_count)+renamed;
    }
    private void pruneChannels(SharedPreferences.Editor edit,String host,Set<String> keep){
        String prefix=host+"#";
        java.util.function.Predicate<String> removed=cam->cam!=null && cam.startsWith(prefix) && !keep.contains(cam);
        for(String id:list("custom")){
            List<String> cams=members(id);
            if(cams.removeIf(removed))edit.putString("members/"+id,new JSONArray(cams).toString());
        }
        for(String key:prefs.getAll().keySet()){
            if((key.startsWith("label/") || key.startsWith("stream/")) && removed.test(key.substring(key.indexOf('/')+1)))edit.remove(key);
        }
        Set<String> hidden=new HashSet<>(prefs.getStringSet("hiddenCameras",Collections.emptySet()));
        if(hidden.removeIf(removed))edit.putStringSet("hiddenCameras",hidden);
        if(removed.test(prefs.getString("lastCamera",null)))edit.remove("lastCamera");
        if(removed.test(prefs.getString("archiveCamera",null)))edit.remove("archiveCamera").remove("archiveTime");
    }
    void removeCamera(String camera){
        String endpoint=host(camera);
        if(prefs.getBoolean("direct/"+endpoint,false)){removeDevice(endpoint);return;}
        String folder=recorder(endpoint);
        List<String> remaining=members(folder);
        remaining.remove(camera);
        SharedPreferences.Editor edit=prefs.edit();
        pruneChannels(edit,endpoint,new HashSet<>(remaining));
        edit.putString("members/"+folder,new JSONArray(remaining).toString()).apply();
    }
    void removeDevice(String endpoint){
        String folder=recorder(endpoint);
        Set<String> hosts=new HashSet<>(devices.getStringSet("devices",Collections.emptySet()));
        hosts.remove(endpoint);
        devices.edit().putStringSet("devices",hosts).apply();
        SharedPreferences.Editor edit=prefs.edit();
        pruneChannels(edit,endpoint,Collections.emptySet());
        edit.remove("members/"+folder).remove("alias/"+folder).remove("number/"+folder).remove("direct/"+endpoint);
        if(folder.equals(prefs.getString("lastFolder",null)))edit.remove("lastFolder").remove("lastCamera");
        if(folder.equals(prefs.getString("selectionFolder",null)))edit.remove("selectionFolder").remove("hiddenCameras");
        edit.apply();
        session.remove(endpoint);
        credentials.edit().remove(endpoint).apply();
    }
    void saveFolder(String id,String name,List<String> members) {
        List<String> folders=list("custom");
        if(!folders.contains(id))folders.add(id);
        prefs.edit().putString("custom",new JSONArray(folders).toString())
            .putString("name/"+id,name).putString("members/"+id,new JSONArray(members).toString()).apply();
    }
    void remember(String folder,String camera) {
        prefs.edit().putString("lastFolder",folder).putString("lastCamera",camera).apply();
    }
    int stream(String camera,boolean single) {
        return prefs.getInt("stream/"+camera,single?0:1);
    }
    void streamChoice(String camera,int choice) {
        SharedPreferences.Editor edit=prefs.edit();
        if(choice<0)edit.remove("stream/"+camera);else edit.putInt("stream/"+camera,choice);
        edit.apply();
    }
    static JSONArray credentials(Context c,String host) throws Exception {
        String value=session.get(host);
        if(value==null){
            String encrypted=c.getSharedPreferences("recorders",0).getString(host,null);
            if(encrypted==null)return null;
            value=Secrets.decrypt(encrypted);
        }
        return new JSONArray(value);
    }
}

