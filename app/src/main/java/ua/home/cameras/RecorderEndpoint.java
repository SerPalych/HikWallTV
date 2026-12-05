package ua.home.cameras;

import com.hikvision.netsdk.HCNetSDK;
import com.hikvision.netsdk.NET_DVR_DEVICEINFO_V30;
import java.net.IDN;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;

final class RecorderEndpoint {
    static String host(String input){
        String value=IDN.toASCII(input.trim(),IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        if(value.endsWith("."))value=value.substring(0,value.length()-1);
        if(value.isEmpty() || value.length()>253)throw new IllegalArgumentException();
        if(value.matches("[0-9.]+")){
            String[] parts=value.split("\\.",-1);
            if(parts.length!=4)throw new IllegalArgumentException();
            for(String part:parts){
                if(!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part)>255)throw new IllegalArgumentException();
            }
        }
        return value;
    }

    static int port(String input){
        String value=input.trim();
        if(!value.matches("[0-9]{1,5}"))throw new IllegalArgumentException();
        int port=Integer.parseInt(value);
        if(port<1 || port>65535)throw new IllegalArgumentException();
        return port;
    }

    static int login(HCNetSDK sdk,String endpoint,String user,String password,NET_DVR_DEVICEINFO_V30 info)
            throws UnknownHostException {
        int separator=endpoint.lastIndexOf(':');
        String name=endpoint.substring(0,separator);
        int port=port(endpoint.substring(separator+1));
        // Keep the hostname as the device identity. DDNS can change between sessions.
        for(InetAddress address:InetAddress.getAllByName(name)){
            if(!(address instanceof Inet4Address))continue;
            String ipv4=address.getHostAddress();
            int id=HikLoginV40.login(ipv4,port,user,password,info);
            if(id>=0)return id;
            int error=sdk.NET_DVR_GetLastError();
            // Only older devices reporting version mismatch or unsupported command need V30.
            if(error==6 || error==23)return sdk.NET_DVR_Login_V30(ipv4,port,user,password,info);
            return id;
        }
        throw new UnknownHostException(name);
    }
}
