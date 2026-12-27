package com.yagay.ydownload.xposed;
import android.app.DownloadManager;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import org.json.JSONObject;
import java.util.Set;
/** Original YDownloadModule enqueue patch, now owned by the Common hook dispatcher. */
public final class DownloadPatchHook implements HookPlugin {
    @Override public AutoCloseable install(Context context)throws Exception{
        if(Set.of("android","com.android.systemui","com.android.providers.downloads","com.google.android.gms","com.android.vending").contains(context.packageName()))
            throw new IllegalArgumentException("excluded system target");
        var method=DownloadManager.class.getDeclaredMethod("enqueue",DownloadManager.Request.class);
        var handle=context.hooks().subscribe(method,0,chain->{
            try{
                JSONObject config=new JSONObject(context.configuration().getString("app."+context.packageName(),"{}"));
                if(config.optBoolean("enabled",false)&&chain.getArg(0) instanceof DownloadManager.Request request){
                    if(!config.optBoolean("allowMetered",true))request.setAllowedOverMetered(false);
                    if(!config.optBoolean("allowRoaming",true))request.setAllowedOverRoaming(false);
                    if(config.optBoolean("forceCompletionNotification",false))request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    if(config.optBoolean("requireCharging",false))request.setRequiresCharging(true);
                    if(config.optBoolean("requireDeviceIdle",false))request.setRequiresDeviceIdle(true);
                }
            }catch(Exception|LinkageError e){context.reporter().accept("DownloadManager patch skipped",e);}
            return chain.proceed();
        },()->context.reporter().accept("DownloadManager hook isolated",null));
        return handle::unhook;
    }
}
