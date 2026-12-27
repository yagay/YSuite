package com.yagay.ysuite.dynamic;

import android.content.*;
import android.net.Uri;
import androidx.core.content.FileProvider;
import com.yagay.common.sdk.YCommonAndroid;
import okhttp3.*;
import org.json.*;
import java.io.*;
import java.net.URI;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Generic HTTPS asset staging. Only a verified signed requester gets temporary read grants. */
final class HostAssetBundle {
    private static final long MAX=256L*1024*1024, CACHE_MAX=512L*1024*1024, TTL=30*60*1000L;
    private static final Set<String> ACTIVE=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static File root(Context c)throws IOException{
        File f=new File(c.getCacheDir(),"plugin-assets");if(!f.isDirectory()&&!f.mkdirs())throw new IOException("assets directory");return f;
    }
    static void clearStale(Context c){
        try{File[] dirs=root(c).listFiles();if(dirs!=null)for(File d:dirs)if(!ACTIVE.contains(d.getName())&&System.currentTimeMillis()-d.lastModified()>TTL)remove(c,d);}
        catch(Exception ignored){}
    }
    private static void remove(Context c,File dir){
        File[] files=dir.listFiles();if(files!=null)for(File f:files){
            try{c.revokeUriPermission(FileProvider.getUriForFile(c,c.getPackageName()+".plugin.install",f),Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            f.delete();
        }dir.delete();
    }
    private static URI checked(String url,Set<String> allowed){
        URI u=URI.create(url);
        if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getFragment()!=null||
            (u.getPort()!=-1&&u.getPort()!=443)||!allowed.stream().anyMatch(h->u.getHost().equalsIgnoreCase(h)||u.getHost().toLowerCase(Locale.ROOT).endsWith("."+h.toLowerCase(Locale.ROOT))))throw new IllegalArgumentException("URL outside HTTPS approval");
        return u;
    }
    static HostOperations.Result fetch(Context c,PluginCatalog.Entry entry,String input)throws Exception{
        JSONObject args=new JSONObject(input);JSONArray domains=args.getJSONArray("domains"),items=args.getJSONArray("items");
        if(domains.length()<1||domains.length()>8||items.length()<1||items.length()>8)return result("INVALID_BUNDLE","");
        Set<String> allowed=new HashSet<>(),slots=new HashSet<>();long declared=0;
        for(int i=0;i<domains.length();i++){
            String h=domains.getString(i).toLowerCase(Locale.ROOT);
            if(!h.matches("[a-z0-9][a-z0-9.-]{1,251}\\.[a-z]{2,24}")||h.contains(".."))return result("INVALID_DOMAIN","");
            allowed.add(h);
        }
        for(int i=0;i<items.length();i++){
            JSONObject item=items.getJSONObject(i);String slot=item.getString("slot");long min=item.getLong("min"),max=item.getLong("max");
            if(!slot.matches("[A-Za-z0-9_-]{1,32}")||!slots.add(slot)||min<1||max<min||max>MAX||declared>MAX-max)return result("INVALID_BUNDLE","");
            String hash=item.optString("sha256");if(!hash.isEmpty()&&!hash.matches("[a-fA-F0-9]{64}"))return result("INVALID_HASH","");
            checked(item.getString("url"),allowed);declared+=max;
        }
        File dir;String id=UUID.randomUUID().toString().replace("-","");
        synchronized(HostAssetBundle.class){
            clearStale(c);long used=0;File[] dirs=root(c).listFiles();
            if(dirs!=null)for(File d:dirs){File[] fs=d.listFiles();if(fs!=null)for(File f:fs)used+=f.length();}
            // Reserve worst-case per request to bound concurrent staging.
            if(!ACTIVE.isEmpty())return result("ASSET_FETCH_BUSY","");
            if(used+declared>CACHE_MAX)return result("ASSET_CACHE_LIMIT","");
            dir=new File(root(c),id);if(!dir.mkdir())throw new IOException("asset staging");ACTIVE.add(id);
        }
        boolean complete=false;JSONArray manifest=new JSONArray();
        OkHttpClient client=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(20,TimeUnit.SECONDS).readTimeout(45,TimeUnit.SECONDS).callTimeout(180,TimeUnit.SECONDS).build();
        try{
            for(int i=0;i<items.length();i++){
                JSONObject spec=items.getJSONObject(i);String slot=spec.getString("slot");
                File file=new File(dir,slot+".asset");String sha=fetchOne(c,entry,client,checked(spec.getString("url"),allowed),allowed,spec,file);
                Uri uri=FileProvider.getUriForFile(c,c.getPackageName()+".plugin.install",file);
                manifest.put(new JSONObject().put("slot",slot).put("uri",uri.toString()).put("sha256",sha).put("bytes",file.length()));
            }
            var catalog=new PluginCatalog(c);var fresh=catalog.find(entry.pkg());
            if(fresh==null||!fresh.equals(entry)||!catalog.enabled(fresh))return result("PLUGIN_NOT_AUTHORIZED","");
            for(int i=0;i<manifest.length();i++)c.grantUriPermission(entry.pkg(),Uri.parse(manifest.getJSONObject(i).getString("uri")),Intent.FLAG_GRANT_READ_URI_PERMISSION);
            dir.setLastModified(System.currentTimeMillis());complete=true;
            return result("COMPLETED",manifest.toString());
        }finally{
            ACTIVE.remove(id);if(!complete)remove(c,dir);client.dispatcher().executorService().shutdown();client.connectionPool().evictAll();
        }
    }
    private static String fetchOne(Context c,PluginCatalog.Entry entry,OkHttpClient client,URI uri,Set<String> allowed,JSONObject spec,File file)throws Exception{
        long max=spec.getLong("max"),min=spec.getLong("min");MessageDigest digest=MessageDigest.getInstance("SHA-256");
        for(int hop=0;hop<=5;hop++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            try(Response response=client.newCall(new Request.Builder().url(uri.toASCIIString()).header("Accept-Encoding","identity").get().build()).execute()){
                if(Set.of(301,302,303,307,308).contains(response.code())){
                    String location=response.header("Location");if(location==null||hop==5)throw new IOException("asset redirect");
                    uri=checked(uri.resolve(location).toASCIIString(),allowed);continue;
                }
                if(response.code()!=200||response.body()==null)throw new IOException("asset HTTP status");
                long expected=response.body().contentLength();if(expected>max||expected>=0&&expected<min)throw new IOException("asset size");
                long total=0;try(InputStream in=response.body().byteStream();FileOutputStream out=new FileOutputStream(file)){
                    byte[] b=new byte[65536];int n;
                    while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();total+=n;if(total>max)throw new IOException("asset limit");digest.update(b,0,n);out.write(b,0,n);}
                    out.getFD().sync();
                }
                if(total<min||expected>=0&&total!=expected)throw new IOException("asset incomplete");
                StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
                String actual=hex.toString(),want=spec.optString("sha256");
                if(!want.isEmpty()&&!want.equalsIgnoreCase(actual))throw new IOException("asset checksum");
                return actual;
            }
        }
        throw new IOException("redirect limit");
    }
    static void discard(Context c,String payload){
        try{JSONArray items=new JSONArray(payload);Set<File> dirs=new HashSet<>();
            for(int i=0;i<items.length();i++){
                Uri uri=Uri.parse(items.getJSONObject(i).getString("uri"));List<String> segments=uri.getPathSegments();
                if(uri.getAuthority()!=null&&uri.getAuthority().equals(c.getPackageName()+".plugin.install")&&segments.size()==3&&"assets".equals(segments.get(0))&&segments.get(1).matches("[0-9a-f]{32}"))
                    dirs.add(new File(root(c),segments.get(1)));
            }for(File d:dirs)if(!ACTIVE.contains(d.getName()))remove(c,d);
        }catch(Exception e){YCommonAndroid.get().log(5,"Asset staging cleanup failed",null);}
    }
    private static HostOperations.Result result(String code,String payload){return new HostOperations.Result(code,payload);}
}
