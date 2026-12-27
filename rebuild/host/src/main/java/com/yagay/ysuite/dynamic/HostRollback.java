package com.yagay.ysuite.dynamic;

import android.content.*;
import com.yagay.common.sdk.YCommonAndroid;
import com.yagay.hook.CommonRootCommand;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** One retained verified previous APK per plugin. No uninstall, data wipe or unapproved downgrade. */
final class HostRollback {
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor();
    private static final long MAX_APK=256L*1024*1024,MAX_TOTAL=512L*1024*1024;
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("plugin_rollback_v1",Context.MODE_PRIVATE);}
    private static File dir(Context c)throws IOException{
        File directory=new File(c.getNoBackupFilesDir(),"plugin-rollback");
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("rollback directory");return directory;
    }
    private static JSONObject state(Context c,String pkg)throws Exception{
        String raw=prefs(c).getString(pkg,null);return raw==null?null:new JSONObject(raw);
    }
    private static void save(Context c,String pkg,JSONObject j)throws IOException{
        if(!prefs(c).edit().putString(pkg,j.toString()).commit())throw new IOException("rollback metadata");
    }
    private static boolean matches(JSONObject j,PluginCatalog.Entry e){
        return j!=null&&e.pkg().equals(j.optString("pkg"))&&e.id().equals(j.optString("id"))&&e.version()==j.optLong("candidate")&&e.epoch()==j.optLong("epoch");
    }
    static boolean available(Context c,PluginCatalog.Entry e){
        try{return matches(state(c,e.pkg()),e);}catch(Exception ex){return false;}
    }
    static synchronized void retain(Context c,PluginCatalog.Entry old,PluginCatalog.Entry candidate,boolean auto)throws Exception{
        if(!old.pkg().equals(candidate.pkg())||!old.id().equals(candidate.id())||candidate.version()<=old.version())throw new SecurityException("version or identity mismatch");
        PluginCatalog catalog=new PluginCatalog(c);if(!old.equals(catalog.find(old.pkg())))throw new SecurityException("installed plugin changed");
        File source=new File(old.apkPath());long size=source.length();
        if(size<=0||size>MAX_APK)throw new IOException("APK size");
        File directory=dir(c);long total=0;File[] files=directory.listFiles();if(files!=null)for(File f:files)total+=f.length();
        if(total+size>MAX_TOTAL)throw new IOException("rollback storage limit");
        String name=old.pkg()+"-"+UUID.randomUUID().toString().replace("-","")+".apk";
        File backup=new File(directory,name);JSONObject previous=state(c,old.pkg());
        try{
            try(InputStream in=new FileInputStream(source);FileOutputStream out=new FileOutputStream(backup)){
                byte[] buffer=new byte[65536];long n=0;int read;
                while((read=in.read(buffer))!=-1){n+=read;if(n>MAX_APK)throw new IOException("APK size changed");out.write(buffer,0,read);}
                if(n!=size)throw new IOException("APK size changed");out.getFD().sync();
            }
            String hash=digest(backup);if(!hash.equals(digest(source)))throw new IOException("APK changed");
            var archived=catalog.inspect(backup);if(archived==null||!archived.pkg().equals(old.pkg())||!archived.id().equals(old.id())||archived.version()!=old.version())throw new SecurityException("retained APK validation");
            JSONObject j=new JSONObject().put("pkg",old.pkg()).put("id",old.id()).put("old",old.version()).put("candidate",candidate.version())
                .put("epoch",old.epoch()).put("file",name).put("hash",hash).put("auto",auto).put("attempted",false).put("healthy",false).put("status","AWAITING_INSTALL");
            save(c,old.pkg(),j);
        }catch(Exception e){backup.delete();throw e;}
        if(previous!=null){
            File prior=backup(c,previous);if(prior!=null&&!prior.equals(backup))prior.delete();
        }
    }
    private static File backup(Context c,JSONObject j)throws IOException{
        String name=j.optString("file");
        if(!name.matches("[A-Za-z0-9_.-]+-[0-9a-f]{32}\\.apk"))return null;
        File directory=dir(c),file=new File(directory,name).getCanonicalFile();
        return directory.getCanonicalFile().equals(file.getParentFile())?file:null;
    }
    static void ready(Context c,PluginCatalog.Entry e){
        Context app=c.getApplicationContext();WORKER.execute(()->{
            synchronized(HostRollback.class){try{JSONObject j=state(app,e.pkg());if(matches(j,e)){j.put("healthy",true).put("status","PAGE_READY");save(app,e.pkg(),j);}}catch(Exception ignored){}}
        });
    }
    static boolean hasRetained(Context c,PluginCatalog.Entry e){
        try{JSONObject j=state(c,e.pkg());return j!=null&&j.optString("id").equals(e.id());}catch(Exception ex){return false;}
    }
    static synchronized boolean discard(Context c,PluginCatalog.Entry e){
        try{JSONObject j=state(c,e.pkg());if(j==null||!j.optString("id").equals(e.id()))return false;
            File file=backup(c,j);if(file!=null&&file.exists()&&!file.delete())return false;
            return prefs(c).edit().remove(e.pkg()).commit();
        }catch(Exception ex){return false;}
    }
    static void failed(Context c,PluginCatalog.Entry e){
        Context app=c.getApplicationContext();WORKER.execute(()->{
            synchronized(HostRollback.class){try{
                JSONObject j=state(app,e.pkg());
                if(!matches(j,e)||!j.optBoolean("auto")||j.optBoolean("attempted")||j.optBoolean("healthy"))return;
                j.put("attempted",true).put("status","AUTO_ROLLBACK_REQUESTED");save(app,e.pkg(),j);
            }catch(Exception ignored){return;}}
            String result=rollback(app,e);
            YCommonAndroid.get().log(5,"Automatic per-plugin rollback: "+e.id()+" "+result,null);
        });
    }
    static synchronized String rollback(Context c,PluginCatalog.Entry expected){
        try{
            var catalog=new PluginCatalog(c);var current=catalog.find(expected.pkg());JSONObject j=state(c,expected.pkg());
            if(current==null||!current.equals(expected)||!matches(j,current))return "NO_MATCHING_ROLLBACK";
            File file=backup(c,j);if(file==null||!file.isFile()||file.length()>MAX_APK||!digest(file).equals(j.optString("hash")))return "RETAINED_APK_INVALID";
            var archived=catalog.inspect(file);if(archived==null||!archived.pkg().equals(current.pkg())||!archived.id().equals(current.id())||archived.version()!=j.optLong("old"))return "RETAINED_APK_INVALID";
            if(!CommonRootCommand.authorized())return "ROOT_UNAVAILABLE";
            String path=file.getCanonicalPath();if(!path.matches("[A-Za-z0-9_./-]+"))return "INVALID_PATH";
            catalog.setEnabled(current,false);
            var result=CommonRootCommand.run("/system/bin/pm install -r -d --user current -S "+file.length()+" < '"+path+"'",60,2048,false);
            var restored=catalog.find(current.pkg());
            String status=restored!=null&&restored.id().equals(current.id())&&restored.epoch()==current.epoch()&&restored.version()==j.optLong("old")?"ROLLED_BACK_VERIFY_DATA":"DOWNGRADE_NOT_VERIFIED_"+result.status().name();
            if(status.startsWith("ROLLED_BACK"))catalog.setEnabled(restored,false);
            j.put("status",status).put("attempted",true);save(c,current.pkg(),j);return status;
        }catch(Exception|LinkageError e){return "ROLLBACK_FAILED";}
    }
    private static String digest(File file)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}
        StringBuilder hex=new StringBuilder();for(byte b:md.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
    }
}
