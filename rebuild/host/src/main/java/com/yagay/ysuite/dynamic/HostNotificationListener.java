package com.yagay.ysuite.dynamic;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import org.json.JSONArray;
import org.json.JSONObject;

/** Host-owned listener; background events require per-plugin consent. */
public final class HostNotificationListener extends NotificationListenerService {
    private static volatile HostNotificationListener connected;
    @Override public void onListenerConnected(){connected=this;HostMediaMirror.connected(this);}
    @Override public void onListenerDisconnected(){if(connected==this)connected=null;HostMediaMirror.disconnected(this);}
    @Override public void onDestroy(){if(connected==this)connected=null;HostMediaMirror.disconnected(this);super.onDestroy();}
    static HostOperations.Result snapshot(){
        HostNotificationListener svc=connected;
        if(svc==null)return new HostOperations.Result("DENIED","");
        try{
            JSONArray list=new JSONArray();
            StatusBarNotification[] active=svc.getActiveNotifications();
            if(active!=null)for(StatusBarNotification n:active){
                if(list.length()>=100)break;
                list.put(record(n));

            }
            return new HostOperations.Result("COMPLETED",list.toString());
        }catch(Exception e){return new HostOperations.Result("UNAVAILABLE","");}
    }
    @Override public void onNotificationPosted(StatusBarNotification n){
        if(n==null)return;
        try{HostEventBroker.publish(this,"notification_posted",record(n).toString());}catch(Exception ignored){}
    }
    @Override public void onNotificationRemoved(StatusBarNotification n,RankingMap ranks,int reason){
        if(n==null)return;
        try{HostEventBroker.publish(this,"notification_removed",new JSONObject().put("package",n.getPackageName())
            .put("key",n.getKey()).put("time",System.currentTimeMillis()).put("reason",reason).toString());}catch(Exception ignored){}
    }
    private static JSONObject record(StatusBarNotification n)throws Exception{
        var notification=n.getNotification();var extras=notification.extras;
        CharSequence title=extras==null?null:extras.getCharSequence(android.app.Notification.EXTRA_TITLE);
        CharSequence text=extras==null?null:extras.getCharSequence(android.app.Notification.EXTRA_TEXT);
        CharSequence expanded=extras==null?null:extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT);
        // Secret notifications never send their content across the plugin boundary.
        boolean secret=notification.visibility==android.app.Notification.VISIBILITY_SECRET;
        return new JSONObject().put("package",n.getPackageName()).put("time",n.getPostTime())
            .put("title",secret?"":bounded(title)).put("text",secret?"":bounded(text))
            .put("fullText",secret?"":bounded(expanded==null?text:expanded)).put("key",n.getKey()).put("id",n.getId())
            .put("channel",notification.getChannelId()).put("flags",notification.flags)
            .put("ongoing",n.isOngoing()).put("clearable",n.isClearable()).put("category",notification.category)
            .put("progress",extras==null?0:extras.getInt(android.app.Notification.EXTRA_PROGRESS))
            .put("progressMax",extras==null?0:extras.getInt(android.app.Notification.EXTRA_PROGRESS_MAX));
    }
    private static String bounded(CharSequence input){
        if(input==null)return "";String s=input.toString();return s.substring(0,Math.min(256,s.length()));
    }
}
