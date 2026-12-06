package ua.home.cameras;

import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.StringReader;
import java.util.*;

final class SadpDevice {
    final String endpoint,model,firmware,shortId;
    final boolean recorder,camera;
    private SadpDevice(String endpoint,String model,String firmware,String serial,boolean recorder,boolean camera){
        this.endpoint=endpoint;this.model=model;this.firmware=firmware;this.recorder=recorder;this.camera=camera;
        shortId=serial.substring(Math.max(0,serial.length()-6));
    }
    static SadpDevice read(String xml,String sender,Set<String> known){
        try{
            XmlPullParser x=Xml.newPullParser();x.setInput(new StringReader(xml.trim()));
            Map<String,String> fields=new HashMap<>();
            x.nextTag();if(!"ProbeMatch".equalsIgnoreCase(x.getName()))return null;
            for(int event=x.next();event!=XmlPullParser.END_DOCUMENT;event=x.next()){
                if(event!=XmlPullParser.START_TAG || x.getDepth()!=2)continue;
                String key=x.getName();
                switch(key){
                    case "IPv4Address":case "CommandPort":case "DeviceDescription":case "DeviceModel":
                    case "SoftwareVersion":case "DigitalChannelNum":case "DeviceSN":
                        fields.put(key,x.nextText().trim());break;
                    default:break;
                }
            }
            String ip=fields.getOrDefault("IPv4Address",sender),port=fields.getOrDefault("CommandPort","8000");
            if(!android.util.Patterns.IP_ADDRESS.matcher(ip).matches())ip=sender;
            if(!port.matches("[0-9]{1,5}") || Integer.parseInt(port)==0 || Integer.parseInt(port)>65535)port="8000";
            String endpoint=ip+":"+port;
            String model=fields.get("DeviceDescription");
            if(model==null||model.isEmpty())model=fields.getOrDefault("DeviceModel","");
            String upper=model.toUpperCase(Locale.ROOT);
            String count=fields.getOrDefault("DigitalChannelNum","0");
            boolean recorder=known.contains(endpoint)||(count.matches("[0-9]{1,4}")&&Integer.parseInt(count)>1)
                    ||upper.matches(".*(?:NVR|DVR|(?:DS|IDS)-[789][0-9]{3}).*");
            boolean camera=!recorder && (upper.contains("IPC")||upper.contains("2C")||upper.contains("2D")||upper.contains("CAMERA"));
            return new SadpDevice(endpoint,model,fields.getOrDefault("SoftwareVersion",""),fields.getOrDefault("DeviceSN",""),recorder,camera);
        }catch(Exception invalid){return null;}
    }
    String summary(){
        String kind=recorder?AppLanguage.text(R.string.recorder):camera?AppLanguage.text(R.string.camera):AppLanguage.text(R.string.device);
        String title=kind+"   ·   "+(model.isEmpty()?AppLanguage.text(R.string.unknown_model):model);
        if(!firmware.isEmpty())title+="\n"+firmwareLabel(firmware);
        return title;
    }
    static String firmwareLabel(String raw){
        java.util.regex.Matcher build=java.util.regex.Pattern.compile("(?i)^(.*?)\\s*build\\s*[:.-]?\\s*([0-9]{8}|[0-9]{6})(?![0-9])(.*)$").matcher(raw.trim());
        if(!build.matches())return raw;
        String stamp=build.group(2);
        try{
            java.time.LocalDate day=java.time.LocalDate.parse(stamp.length()==6?"20"+stamp:stamp,
                    java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
            return build.group(1).trim()+AppLanguage.text(R.string.build_number)+day.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))+build.group(3);
        }catch(java.time.DateTimeException invalid){return raw;}
    }
}
