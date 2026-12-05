package ua.home.cameras;

import com.hikvision.netsdk.*;
import java.util.ArrayList;
import java.util.List;

final class RecorderChannel {
    final int number;
    final String prefix;
    final Boolean online;
    private RecorderChannel(int number,String prefix,Boolean online){
        this.number=number;this.prefix=prefix;this.online=online;
    }
    static List<RecorderChannel> read(HCNetSDK sdk,int login,NET_DVR_DEVICEINFO_V30 info,List<String> known) throws java.io.IOException {
        int analog=info.byChanNum&255;
        int ipCount=(info.byIPChanNum&255)+256*(info.byHighDChanNum&255);
        NET_DVR_IPPARACFG_V40 cfg=new NET_DVR_IPPARACFG_V40();
        boolean v40=sdk.NET_DVR_GetDVRConfig(login,HCNetSDK.NET_DVR_GET_IPPARACFG_V40,0,cfg);
        NET_DVR_IPCHANINFO[] slots=cfg.struIPChanInfo;
        byte[] analogEnabled=v40?cfg.byAnalogChanEnable:null;
        int groups=1;
        int first=info.byStartDChan&255;
        if(v40){
            groups=Math.max(1,cfg.dwGroupNum);
            if(cfg.dwStartDChan>0)first=cfg.dwStartDChan;
            ipCount=Math.max(ipCount,cfg.dwDChanNum);
        }else{
            NET_DVR_IPPARACFG_V31 older=new NET_DVR_IPPARACFG_V31();
            boolean legacy=sdk.NET_DVR_GetDVRConfig(login,HCNetSDK.NET_DVR_GET_IPPARACFG_V31,0,older);
            slots=legacy?older.struIPChanInfo:null;
            if(legacy)analogEnabled=older.byAnalogChanEnable;
            if(!legacy && (ipCount>0 || analog==0 || known.stream()
                    .anyMatch(cam->Folders.number(cam)>=(info.byStartChan&255)+analog)))throw new java.io.IOException();
        }
        if((v40 || ipCount>0) && (slots==null || ipCount>64L*groups || (ipCount>0 && first==0)))
            throw new java.io.IOException();
        List<RecorderChannel> channels=new ArrayList<>();
        NET_DVR_WORKSTATE_V30 work=new NET_DVR_WORKSTATE_V30();
        boolean hasSignals=analog>0 && sdk.NET_DVR_GetDVRWorkState_V30(login,work);
        for(int i=0;i<analog;i++){
            if(analogEnabled!=null && i<analogEnabled.length && analogEnabled[i]==0)continue;
            Boolean online=null;
            if(hasSignals && work.struChanStatic!=null && i<work.struChanStatic.length && work.struChanStatic[i]!=null){
                int signal=work.struChanStatic[i].bySignalStatic;
                if(signal==0 || signal==1)online=signal==0;
            }
            channels.add(new RecorderChannel((info.byStartChan&255)+i,"A"+(i+1),online));
        }
        for(int group=0;slots!=null && group<groups;group++){
            if(group>0){
                cfg=new NET_DVR_IPPARACFG_V40();
                if(!sdk.NET_DVR_GetDVRConfig(login,HCNetSDK.NET_DVR_GET_IPPARACFG_V40,group,cfg))throw new java.io.IOException();
                slots=cfg.struIPChanInfo;
            }
            if(slots==null || slots.length<Math.min(64,ipCount-64*group))throw new java.io.IOException();
            for(int i=0;i<slots.length;i++){
                if(slots[i]==null)throw new java.io.IOException();
                if(slots[i].byIPID==0)continue;
                if(first<=0)throw new java.io.IOException();
                int offset=group*64+i;
                channels.add(new RecorderChannel(first+offset,"D"+(offset+1),slots[i].byEnable!=0));
            }
        }
        return channels;
    }
}
