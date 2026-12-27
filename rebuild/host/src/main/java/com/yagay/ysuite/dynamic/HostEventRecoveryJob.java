package com.yagay.ysuite.dynamic;
import android.app.job.*;
import android.content.*;
/** Periodic best-effort recovery independent of UI; exact delivery time is Android-managed. */
public final class HostEventRecoveryJob extends JobService {
    private static final int JOB=761923;
    static void schedule(Context c){
        try{
            JobScheduler scheduler=c.getSystemService(JobScheduler.class);
            if(scheduler.getPendingJob(JOB)==null)scheduler.schedule(new JobInfo.Builder(JOB,new ComponentName(c,HostEventRecoveryJob.class)).setPeriodic(15*60*1000L).setPersisted(true).build());
        }catch(RuntimeException ignored){}
    }
    private JobParameters current;
    @Override public boolean onStartJob(JobParameters params){
        current=params;HostEventBroker.recover(this,()->{if(current==params){current=null;jobFinished(params,false);}});return true;
    }
    @Override public boolean onStopJob(JobParameters params){if(current==params)current=null;return true;}
}
