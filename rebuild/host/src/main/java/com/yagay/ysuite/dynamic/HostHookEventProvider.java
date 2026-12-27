package com.yagay.ysuite.dynamic;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import org.json.JSONObject;
import java.util.*;
/** Ingress only: calling UID, per-scope token, current plugin identity and event opt-in required. */
public final class HostHookEventProvider extends ContentProvider {
    private final Map<Integer,long[]> limits=new HashMap<>();
    @Override public boolean onCreate(){return true;}
    @Override public Bundle call(String method,String arg,Bundle extras){
        Bundle result=new Bundle();result.putBoolean("accepted",false);
        if(!"event".equals(method)||extras==null||getContext()==null)return result;
        int uid=Binder.getCallingUid();long identity=Binder.clearCallingIdentity();
        try{
            String id=extras.getString("plugin",""),target=extras.getString("target",""),type=extras.getString("type",""),token=extras.getString("token","");
            String raw=extras.getString("payload","");
            if(raw.length()>4096||target.length()>255||id.length()>64||!Set.of("hook_ui","hook_surface","hook_status").contains(type)||!rate(uid))return result;
            var entry=HookBroker.authorizeEvent(id,target,token,uid,type);if(entry==null)return result;
            JSONObject input=new JSONObject(raw);String kind=input.optString("kind");
            JSONObject clean=new JSONObject().put("time",System.currentTimeMillis()).put("kind",kind);
            if("hook_status".equals(type)){
                String code=input.optString("code"),generation=input.optString("generation");
                if(!code.matches("[A-Z][A-Z0-9_]{1,63}")||!generation.matches("[0-9a-f]{32}"))return result;
                clean.put("package",target).put("code",code).put("generation",generation);
                // Optional monotonic hook evidence fields; never accept a caller-claimed PID.
                if(input.has("runtime")||input.has("epoch")||input.has("sequence")){
                    String runtime=input.optString("runtime");long epoch=input.optLong("epoch",-1),sequence=input.optLong("sequence",-1);
                    if(!runtime.matches("[0-9a-f]{32}")||epoch<=0||sequence<=0)return result;
                    clean.put("runtime",runtime).put("epoch",epoch).put("sequence",sequence);
                }
            }else if("hook_ui".equals(type)){
                if(!Set.of("toast","snackbar","dialog","popup","system_toast").contains(kind))return result;
                String subject=target;
                if("system_toast".equals(kind)){
                    subject=input.optString("package");
                    if(!"android".equals(target)||uid!=1000||!subject.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")||!HookBroker.eventSubjectAllowed(entry,target,subject))return result;
                }else if("android".equals(target))return result;
                String text=input.optString("text");if(text.isBlank()||text.length()>2048)return result;
                clean.put("package",subject).put("text",text).put("class",kind);
            }else{
                // Surface signals are only accepted from a declared and authorized system-app scope.
                var app=getContext().getPackageManager().getApplicationInfo(target,0);
                if((app.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)==0||!entry.systemTargets().contains(target)||!Set.of("heads_up","bubble","full_screen").contains(kind))return result;
                String key=input.optString("key"),pkg=input.optString("package");
                String[] fields=key.split("\\|",-1);
                if(key.length()>1024||fields.length<5||!pkg.equals(fields[1])||!pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))return result;
                clean.put("package",pkg).put("key",key);
            }
            result.putBoolean("accepted",HostEventBroker.publishTo(getContext(),entry,type,clean.toString()));
        }catch(Exception|LinkageError ignored){}finally{Binder.restoreCallingIdentity(identity);}
        return result;
    }
    private synchronized boolean rate(int uid){
        long now=SystemClock.elapsedRealtime();
        if(limits.size()>512)limits.entrySet().removeIf(e->now-e.getValue()[0]>60000);
        if(limits.size()>1024&&!limits.containsKey(uid))return false;
        long[] limit=limits.computeIfAbsent(uid,k->new long[]{now,0});
        if(now-limit[0]>60000){limit[0]=now;limit[1]=0;}
        return ++limit[1]<=120;
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
