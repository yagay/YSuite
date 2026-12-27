package com.yagay.ysuite.dynamic;

import android.app.*;
import android.content.*;
import android.media.MediaMetadata;
import android.media.session.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import com.yagay.hook.CommonRootCommand;
import java.util.*;

/** Generic, explicitly authorized media-session mirror. Uses source state, or opt-in verified selected UID media audio.
 * Never creates a playing state from unrelated device audio or invents duration/position. */
final class HostMediaMirror {
    private static final String CHANNEL="suite_media_mirror";
    private static final int NOTIFICATION=870021;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static HostNotificationListener listener;
    private static MediaController source;
    private static MediaSession mirror;
    private static String owner="",target="",status="DISABLED";
    private static boolean audioFallback,probePending,fallbackCard;
    private static long proofAt,generation;
    private static final java.util.concurrent.ExecutorService AUDIO=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final long ACTIONS=PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SEEK_TO;
    private static final Runnable REFRESH=new Runnable(){public void run(){refresh();if(listener!=null&&!owner.isEmpty())MAIN.postDelayed(this,3500);}};
    private static String owner(PluginCatalog.Entry e){return e.pkg()+":"+e.id()+":"+e.version()+":"+e.epoch();}
    static void connected(HostNotificationListener l){MAIN.post(()->{listener=l;restore(l);schedule();});}
    static void disconnected(HostNotificationListener l){MAIN.post(()->{if(listener==l){MAIN.removeCallbacks(REFRESH);clearCard();listener=null;}});}
    static void revoke(Context c,PluginCatalog.Entry e){MAIN.post(()->{if(owner.equals(owner(e))){reset(c);}});}
    static HostOperations.Result operation(Context c,PluginCatalog.Entry e,String op,String pkg){
        if(("media_mirror_start".equals(op)||"media_mirror_audio_start".equals(op))&&(!CommonRootCommand.validPackage(pkg)||pkg.equals(c.getPackageName())||pkg.equals(e.pkg())))return new HostOperations.Result("INVALID_TARGET","");
        final java.util.concurrent.FutureTask<HostOperations.Result> task=new java.util.concurrent.FutureTask<>(()->{
            var catalog=new PluginCatalog(c);if(!e.equals(catalog.find(e.pkg()))||!catalog.enabled(e))return new HostOperations.Result("PLUGIN_NOT_AUTHORIZED","");
            String key=owner(e);
            if("media_mirror_status".equals(op))return new HostOperations.Result("COMPLETED",key.equals(owner)?status:"DISABLED");
            if("media_mirror_stop".equals(op)){
                if(key.equals(owner))reset(c);return new HostOperations.Result("COMPLETED","");
            }
            if(listener==null||!c.getSystemService(NotificationManager.class).areNotificationsEnabled())return new HostOperations.Result("GRANT_NOTIFICATION_ACCESS_AND_NOTIFICATIONS","");
            if(!owner.isEmpty()&&!key.equals(owner))return new HostOperations.Result("MIRROR_IN_USE","");
            try{c.getPackageManager().getApplicationInfo(pkg,0);}catch(Exception ex){return new HostOperations.Result("PACKAGE_NOT_VISIBLE","");}
            boolean fallback="media_mirror_audio_start".equals(op);
            if(fallback&&!e.capabilities().contains("ROOT"))return new HostOperations.Result("ROOT_CAPABILITY_REQUIRED","");
            clearCard();owner=key;target=pkg;audioFallback=fallback;generation++;proofAt=0;
            c.getSharedPreferences("media_mirror",Context.MODE_PRIVATE).edit().putString("owner",owner).putString("target",target).putBoolean("audioFallback",audioFallback).apply();
            schedule();return new HostOperations.Result("COMPLETED",status);
        });
        MAIN.post(task);try{return task.get(4,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception ex){task.cancel(false);return new HostOperations.Result("TIMEOUT","");}
    }
    private static void restore(Context c){
        var prefs=c.getSharedPreferences("media_mirror",Context.MODE_PRIVATE);
        owner=prefs.getString("owner","");target=prefs.getString("target","");audioFallback=prefs.getBoolean("audioFallback",false);generation++;proofAt=0;
        if(!authorized(c))reset(c);
    }
    private static boolean authorized(Context c){
        if(owner.isEmpty())return false;
        var catalog=new PluginCatalog(c);
        for(var e:catalog.scan())if(owner(e).equals(owner)&&catalog.enabled(e)&&e.capabilities().contains("NOTIFICATION_LISTENER")&&(!audioFallback||e.capabilities().contains("ROOT")))return true;
        return false;
    }
    private static void schedule(){MAIN.removeCallbacks(REFRESH);if(listener!=null&&!owner.isEmpty())MAIN.post(REFRESH);}
    private static void reset(Context c){MAIN.removeCallbacks(REFRESH);clearCard();owner="";target="";status="DISABLED";audioFallback=false;generation++;proofAt=0;c.getSharedPreferences("media_mirror",Context.MODE_PRIVATE).edit().clear().apply();}
    private static void refresh(){
        HostNotificationListener host=listener;if(host==null||owner.isEmpty())return;
        try{
            if(!authorized(host)){reset(host);return;}
            if(!host.getSystemService(NotificationManager.class).areNotificationsEnabled()){clearCard();status="NOTIFICATIONS_DENIED";return;}
            StatusBarNotification[] notifications=host.getActiveNotifications();
            if(notifications!=null)for(var n:notifications)if(target.equals(n.getPackageName())&&n.getNotification().extras!=null&&n.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION)){
                clearCard();status="SOURCE_HAS_NATIVE_CARD";return;
            }
            var manager=host.getSystemService(MediaSessionManager.class);
            List<MediaController> active=manager.getActiveSessions(new ComponentName(host,HostNotificationListener.class));
            ArrayList<MediaController> playing=new ArrayList<>();MediaController retained=null;
            for(var c:active)if(target.equals(c.getPackageName())){
                PlaybackState state=c.getPlaybackState();if(state==null)continue;
                if(state.getState()==PlaybackState.STATE_PLAYING||state.getState()==PlaybackState.STATE_BUFFERING)playing.add(c);
                if(source!=null&&source.getSessionToken().equals(c.getSessionToken())&&state.getState()==PlaybackState.STATE_PAUSED)retained=c;
            }
            MediaController selected=playing.size()==1?playing.get(0):playing.isEmpty()?retained:null;
            if(selected==null){
                if(playing.isEmpty()&&audioFallback){if(!fallbackCard||SystemClock.elapsedRealtime()-proofAt>10000){clearCard();status="WAITING_UID_AUDIO_EVIDENCE";}probeAudio(host);return;}
                clearCard();status=playing.size()>1?"AMBIGUOUS_SESSIONS":"NO_REPORTED_PLAYBACK";return;
            }
            proofAt=0;if(fallbackCard)clearCard();
            if(source==null||!source.getSessionToken().equals(selected.getSessionToken())){clearCard();source=selected;openCard(host);}
            source=selected;publish(host,selected);status="MIRROR_ACTIVE";
        }catch(Exception|LinkageError e){clearCard();status="UNAVAILABLE";}
    }
    /** Fallback only for exact currently playing media UID, no transport actions or fabricated progress. */
    private static void probeAudio(Context host){
        if(probePending)return;probePending=true;long token=generation;String pkg=target;
        AUDIO.execute(()->{
            boolean active=false;
            try{
                int uid=host.getPackageManager().getApplicationInfo(pkg,0).uid;String[] packages=host.getPackageManager().getPackagesForUid(uid);
                if(uid>=10000&&packages!=null&&packages.length==1&&pkg.equals(packages[0])){
                    var observed=HostOperations.rootStrict("dumpsys audio | grep -E 'piid:.*u/pid:.*state:.*usage=' | head -n 200");
                    if("COMPLETED".equals(observed.status())){
                        // Exact AOSP media playback row. Unknown vendor formats and anonymized/shared UIDs are not evidence.
                        java.util.regex.Pattern row=java.util.regex.Pattern.compile(".*\\bu/pid:\\s*"+uid+"/[0-9]+\\s+.*\\bstate:\\s*started\\b.*\\busage=USAGE_MEDIA\\b.*");
                        for(String line:observed.payload().split("\\R"))if(row.matcher(line).matches()){active=true;break;}
                    }
                }
            }catch(Exception|LinkageError ignored){}
            boolean evidence=active;MAIN.post(()->{probePending=false;if(token!=generation||listener==null||!pkg.equals(target)||!audioFallback||!authorized(listener))return;
                try{
                    // Re-evaluate the native source before publishing fallback; do not replace a native session or card.
                    if(source!=null||!listener.getSystemService(NotificationManager.class).areNotificationsEnabled())return;var all=listener.getActiveNotifications();if(all!=null)for(var n:all)if(pkg.equals(n.getPackageName())&&n.getNotification().extras!=null&&n.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION))return;
                    for(var c:listener.getSystemService(MediaSessionManager.class).getActiveSessions(new ComponentName(listener,HostNotificationListener.class))){var state=c.getPlaybackState();if(pkg.equals(c.getPackageName())&&state!=null&&(state.getState()==PlaybackState.STATE_PLAYING||state.getState()==PlaybackState.STATE_BUFFERING))return;}
                    if(!evidence){clearCard();status="NO_VERIFIED_UID_AUDIO";return;}
                    proofAt=SystemClock.elapsedRealtime();publishAudioFallback(listener);status="UID_AUDIO_ONLY_NO_CONTROLS";
                }catch(Exception|LinkageError e){clearCard();status="UNAVAILABLE";}
            });
        });
    }
    private static void publishAudioFallback(Context host)throws Exception{
        if(!fallbackCard){clearCard();mirror=new MediaSession(host,"YSuite verified audio");mirror.setActive(true);fallbackCard=true;}
        String app=host.getPackageManager().getApplicationLabel(host.getPackageManager().getApplicationInfo(target,0)).toString();
        mirror.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,app).build());
        mirror.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING,PlaybackState.PLAYBACK_POSITION_UNKNOWN,1f).setActions(0).build());
        Intent intent=host.getPackageManager().getLaunchIntentForPackage(target);PendingIntent launch=intent==null?null:PendingIntent.getActivity(host,target.hashCode(),intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        if(launch!=null)mirror.setSessionActivity(launch);
        NotificationManager nm=host.getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"YSuite media",NotificationManager.IMPORTANCE_LOW));
        Notification.Builder b=new Notification.Builder(host,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(app).setContentText("Audio detected · no media session controls").setCategory(Notification.CATEGORY_TRANSPORT).setOnlyAlertOnce(true).setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE).setStyle(new Notification.MediaStyle().setMediaSession(mirror.getSessionToken()));
        if(launch!=null)b.setContentIntent(launch);nm.notify(NOTIFICATION,b.build());
    }
    private static void openCard(Context host){
        mirror=new MediaSession(host,"YSuite media relay");
        mirror.setCallback(new MediaSession.Callback(){
            @Override public void onPlay(){forward(PlaybackState.ACTION_PLAY,t->t.play());}
            @Override public void onPause(){forward(PlaybackState.ACTION_PAUSE,t->t.pause());}
            @Override public void onSkipToNext(){forward(PlaybackState.ACTION_SKIP_TO_NEXT,t->t.skipToNext());}
            @Override public void onSkipToPrevious(){forward(PlaybackState.ACTION_SKIP_TO_PREVIOUS,t->t.skipToPrevious());}
            @Override public void onSeekTo(long pos){if(pos>=0)forward(PlaybackState.ACTION_SEEK_TO,t->t.seekTo(pos));}
        },MAIN);
        mirror.setActive(true);
    }
    private static void forward(long action,java.util.function.Consumer<MediaController.TransportControls> operation){
        if(listener==null||source==null||!authorized(listener))return;
        try{PlaybackState state=source.getPlaybackState();if(state!=null&&(state.getActions()&action)!=0)operation.accept(source.getTransportControls());}catch(Exception ignored){}
    }
    private static void publish(Context host,MediaController selected)throws Exception{
        PlaybackState state=selected.getPlaybackState();if(state==null){clearCard();return;}
        MediaMetadata meta=selected.getMetadata();String app=host.getPackageManager().getApplicationLabel(host.getPackageManager().getApplicationInfo(target,0)).toString();
        MediaMetadata.Builder filtered=new MediaMetadata.Builder();
        String title=meta==null?null:meta.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist=meta==null?null:meta.getString(MediaMetadata.METADATA_KEY_ARTIST);
        filtered.putString(MediaMetadata.METADATA_KEY_TITLE,title==null||title.isBlank()?app:title);
        if(artist!=null)filtered.putString(MediaMetadata.METADATA_KEY_ARTIST,artist);
        if(meta!=null&&meta.containsKey(MediaMetadata.METADATA_KEY_DURATION))filtered.putLong(MediaMetadata.METADATA_KEY_DURATION,meta.getLong(MediaMetadata.METADATA_KEY_DURATION));
        mirror.setMetadata(filtered.build());
        mirror.setPlaybackState(new PlaybackState.Builder().setState(state.getState(),state.getPosition(),state.getPlaybackSpeed(),state.getLastPositionUpdateTime())
            .setBufferedPosition(state.getBufferedPosition()).setActions(state.getActions()&ACTIONS).build());
        PendingIntent launch=selected.getSessionActivity();
        if(launch!=null&&!target.equals(launch.getCreatorPackage()))launch=null;
        if(launch==null){Intent i=host.getPackageManager().getLaunchIntentForPackage(target);if(i!=null)launch=PendingIntent.getActivity(host,target.hashCode(),i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);}
        if(launch!=null)mirror.setSessionActivity(launch);
        NotificationManager nm=host.getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"YSuite media",NotificationManager.IMPORTANCE_LOW));
        Notification.Builder b=new Notification.Builder(host,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title==null||title.isBlank()?app:title)
            .setContentText(artist==null?app:artist).setCategory(Notification.CATEGORY_TRANSPORT).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(state.getState()==PlaybackState.STATE_PLAYING).setStyle(new Notification.MediaStyle().setMediaSession(mirror.getSessionToken()));
        if(launch!=null)b.setContentIntent(launch);nm.notify(NOTIFICATION,b.build());
    }
    private static void clearCard(){
        source=null;fallbackCard=false;if(mirror!=null){mirror.setActive(false);mirror.release();mirror=null;}
        if(listener!=null)listener.getSystemService(NotificationManager.class).cancel(NOTIFICATION);
    }
}
