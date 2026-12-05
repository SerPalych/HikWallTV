package ua.home.cameras;

import android.app.ActivityManager;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

final class TvStats {
    private final ScheduledExecutorService sampler=Executors.newSingleThreadScheduledExecutor();
    private final ActivityManager manager;
    private final ActivityManager.MemoryInfo memory=new ActivityManager.MemoryInfo();
    private long previousTotal=-1,previousIdle;
    private boolean cpuReadable=true;
    volatile String label="RAM —";

    TvStats(ActivityManager manager){
        this.manager=manager;
        sampler.scheduleWithFixedDelay(this::sample,0,5,TimeUnit.SECONDS);
    }

    void stop(){sampler.shutdownNow();}

    private void sample(){
        String cpu=null;
        if(cpuReadable){
            try(BufferedReader reader=new BufferedReader(new FileReader("/proc/stat"))){
                cpu=cpuPercent(reader.readLine());
            }catch(IOException | SecurityException e){cpuReadable=false;}
        }
        String ram="—";
        try{
            manager.getMemoryInfo(memory);
            if(memory.totalMem>0 && memory.availMem>=0 && memory.availMem<=memory.totalMem)
                ram=Math.round(100d*(memory.totalMem-memory.availMem)/memory.totalMem)+"%";
        }catch(RuntimeException ignored){}
        label=(cpu==null?"":"CPU "+cpu+"   ")+"RAM "+ram;
    }

    private String cpuPercent(String line){
        if(line==null)return null;
        String[] fields=line.trim().split("\\s+");
        if(fields.length<5 || !"cpu".equals(fields[0]))return null;
        long total=0,idle=0;
        try{
            // Guest counters are already included in user and nice time.
            for(int i=1;i<Math.min(fields.length,9);i++){
                long value=Long.parseLong(fields[i]);
                total+=value;
                if(i==4 || i==5)idle+=value;
            }
        }catch(NumberFormatException ignored){return null;}
        long elapsed=total-previousTotal,rest=idle-previousIdle;
        boolean valid=previousTotal>=0 && elapsed>0 && rest>=0 && rest<=elapsed;
        previousTotal=total;previousIdle=idle;
        return valid?Math.round(100d*(elapsed-rest)/elapsed)+"%":null;
    }
}
