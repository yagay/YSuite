package com.yagay.ysuite.dynamic;
import android.app.job.*;
import java.util.concurrent.*;
import java.util.*;
/** Android-owned scheduled network work; jobs survive process death, checkpoints survive restart. */
public final class HostTransferJobService extends JobService {
    private final ExecutorService executor=Executors.newFixedThreadPool(2);
    private final Map<Integer,HostTransferJobs.Run> active=new HashMap<>();
    @Override public boolean onStartJob(JobParameters params){
        String id=params.getExtras().getString("id");
        var run=HostTransferJobs.start(id);
        if(run==null){
            if(!HostTransferJobs.isRunning(id))return false;
            new android.os.Handler(getMainLooper()).post(()->jobFinished(params,true));return true;
        }
        synchronized(active){active.put(params.getJobId(),run);}
        executor.execute(()->{
            boolean retry=HostTransferJobs.run(getApplicationContext(),run);
            new android.os.Handler(getMainLooper()).post(()->{
                synchronized(active){if(active.get(params.getJobId())!=run)return;active.remove(params.getJobId());}
                jobFinished(params,retry);
            });
        });return true;
    }
    @Override public boolean onStopJob(JobParameters params){
        synchronized(active){var run=active.remove(params.getJobId());if(run!=null)run.stopped.set(true);}
        return true;
    }
    @Override public void onDestroy(){synchronized(active){for(var run:active.values())run.stopped.set(true);active.clear();}executor.shutdownNow();super.onDestroy();}
}
