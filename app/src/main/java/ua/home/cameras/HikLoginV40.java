package ua.home.cameras;

import com.hikvision.netsdk.NET_DVR_DEVICEINFO_V30;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Login binding for the V40 entry point in the same HCNetSDK used for playback. */
public final class HikLoginV40 {
    interface Api extends Library {
        Api INSTANCE = Native.load("hcnetsdk", Api.class);
        int NET_DVR_Login_V40(Pointer login, Pointer device);
    }

    @Structure.FieldOrder({"address","useTransport","port","username","password","callback",
            "userData","async","proxyType","utc","mode","https","proxyId","reserved"})
    public static class Login extends Structure {
        public byte[] address = new byte[129];
        public byte useTransport;
        public short port;
        public byte[] username = new byte[64], password = new byte[64];
        public Pointer callback, userData;
        public int async;
        public byte proxyType, utc, mode, https;
        public int proxyId;
        public byte[] reserved = new byte[120];
    }

    // The V40 result begins with NET_DVR_DEVICEINFO_V30. Keep its native alignment.
    @Structure.FieldOrder({"serial","alarmIn","alarmOut","disks","type","analog","startAnalog",
            "audio","ipLow","zero","protocolAndSupport","deviceType","support3","multiStream",
            "startDigital","startDigitalTalk","ipHigh","remainingV30","mirrorStart","lastV30","v40"})
    public static class Device extends Structure {
        public byte[] serial = new byte[48];
        public byte alarmIn, alarmOut, disks, type, analog, startAnalog, audio, ipLow, zero;
        public byte[] protocolAndSupport = new byte[5];
        public short deviceType;
        public byte support3, multiStream, startDigital, startDigitalTalk, ipHigh;
        public byte[] remainingV30 = new byte[7];
        public short mirrorStart;
        public byte[] lastV30 = new byte[2], v40 = new byte[264];
    }

    private static void encode(String value, byte[] target) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try {
            if (value.indexOf('\0') >= 0 || bytes.length >= target.length)
                throw new IllegalArgumentException("Value exceeds the SDK login field");
            System.arraycopy(bytes, 0, target, 0, bytes.length);
        } finally {
            Arrays.fill(bytes, (byte)0);
        }
    }

    static int login(String address, int port, String user, String password, NET_DVR_DEVICEINFO_V30 info) {
        Login request = new Login();
        Device result = new Device();
        try {
            encode(address, request.address);
            encode(user, request.username);
            encode(password, request.password);
            request.port = (short)port;
            request.write();
            int id = Api.INSTANCE.NET_DVR_Login_V40(request.getPointer(), result.getPointer());
            if (id >= 0) {
                result.read();
                info.byChanNum = result.analog;
                info.byStartChan = result.startAnalog;
                info.byIPChanNum = (short)(result.ipLow & 255);
                info.byHighDChanNum = result.ipHigh;
                info.byStartDChan = result.startDigital;
            }
            return id;
        } finally {
            Arrays.fill(request.password, (byte)0);
            request.getPointer().clear(request.size());
        }
    }
}
