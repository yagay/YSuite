package com.yagay.ysuite.dynamic;

import android.app.job.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import com.yagay.common.services.YHttpClient;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

/** Generic HTTPS range transport with owner-scoped durable jobs and verified checkpoints. */
final class HostTransferJobs {
    private static final String STORE="range_transfers_v1";
    private static final long BLOCK=4L*1024*1024,MAX_FILE=20L*1024*1024*1024;
    private static final Object LOCK=new Object();
    private static final Map<String,Run> RUNNING=new ConcurrentHashMap<>();
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    private static boolean validId(String id){return id!=null&&id.matches("[0-9a-f]{32}");}
    private static String owner(PluginCatalog.Entry e){return e.pkg()+":"+e.id()+":"+e.epoch();}
    static HostOperations.Result operation(Context c,PluginCatalog.Entry e,String op,String input)throws Exception{
        if(op.equals("range_enqueue")){
            JSONObject args=new JSONObject(input);String url=args.getString("url");
            URI endpoint=URI.create(url);if(!"https".equalsIgnoreCase(endpoint.getScheme())||endpoint.getHost()==null||endpoint.getUserInfo()!=null||endpoint.getFragment()!=null||(endpoint.getPort()!=-1&&endpoint.getPort()!=443))return result("HTTPS_REQUIRED","");
            String auth=args.optString("authorization"),digest=args.optString("sha256").toLowerCase(Locale.ROOT);
            if(auth.length()>2048||!auth.isEmpty()&&(!auth.matches("(Basic|Bearer) [\\x21-\\x7e]+")||auth.contains("\r")||auth.contains("\n"))||!digest.isEmpty()&&!digest.matches("[0-9a-f]{64}"))return result("INVALID_AUTH_OR_DIGEST","");
            JSONArray mirrors=args.optJSONArray("mirrors");if(mirrors==null)mirrors=new JSONArray();
            if(mirrors.length()>3||mirrors.length()>0&&(digest.isEmpty()||!auth.isEmpty()))return result("MIRRORS_REQUIRE_DIGEST_AND_NO_SHARED_CREDENTIAL","");
            for(int i=0;i<mirrors.length();i++){URI m=URI.create(mirrors.getString(i));if(!"https".equalsIgnoreCase(m.getScheme())||m.getHost()==null||m.getUserInfo()!=null||m.getFragment()!=null||(m.getPort()!=-1&&m.getPort()!=443))return result("INVALID_MIRROR","");}
            int maxRetries=args.optInt("maxRetries",2);if(maxRetries<0||maxRetries>10)return result("INVALID_RETRY_LIMIT","");
            long when=args.optLong("when",0);
            if(when<0||when>System.currentTimeMillis()+365L*86400000)return result("INVALID_SCHEDULE","");
            synchronized(LOCK){
                if(prefs(c).getAll().size()>=256)return result("QUEUE_FULL","");
                String id=UUID.randomUUID().toString().replace("-","");
                JSONObject item=new JSONObject().put("id",id).put("owner",owner(e)).put("pkg",e.pkg()).put("url",url)
                    .put("when",when).put("wifiOnly",args.optBoolean("wifiOnly",false)).put("unmetered",args.optBoolean("unmetered",false)).put("charging",args.optBoolean("charging",false)).put("maxRetries",maxRetries).put("autoRetry",args.optBoolean("autoRetry",true)).put("fallback",args.optBoolean("fallback",false)).put("sha256",digest).put("mirrors",mirrors).put("auth",TransferSecret.seal(id,auth)).put("status","QUEUED").put("threads",Math.max(1,Math.min(8,args.optInt("threads",4)))).put("bytes",0).put("total",-1);
                int jobId=allocateJob(c);item.put("job",jobId);save(c,item);
                if(!schedule(c,item)){item.put("status","SCHEDULE_FAILED");save(c,item);return result("SCHEDULE_FAILED",id);}
                return result("COMPLETED",id);
            }
        }
        if(op.equals("range_list")){
            JSONArray list=new JSONArray();
            synchronized(LOCK){for(Object raw:prefs(c).getAll().values())try{
                JSONObject item=new JSONObject((String)raw);
                if(owner(e).equals(item.optString("owner")))list.put(new JSONObject().put("id",item.optString("id")).put("status",item.optString("status"))
                    .put("bytes",item.optLong("bytes")).put("total",item.optLong("total")).put("when",item.optLong("when")).put("attempt",item.optInt("attempt")).put("maxRetries",item.optInt("maxRetries",3)));
            }catch(Exception ignored){}}
            return result("COMPLETED",list.toString());
        }
        if(!validId(input))return result("INVALID_ID","");
        synchronized(LOCK){
            JSONObject item=load(c,input);
            if(item==null||!owner(e).equals(item.optString("owner")))return result("NOT_OWNED","");
            String state=item.optString("status");Run current=RUNNING.get(input);
            if(op.equals("range_pause")){
                if("COMPLETED".equals(state))return result("ALREADY_COMPLETE","");
                item.put("status","PAUSED");save(c,item);if(current!=null)current.stopped.set(true);
                c.getSystemService(JobScheduler.class).cancel(item.getInt("job"));return result("COMPLETED","");
            }
            if(op.equals("range_resume")){
                if(current!=null)return result("STOPPING","");
                if("COMPLETED".equals(state))return result("ALREADY_COMPLETE","");
                item.put("when",0).put("status","QUEUED").put("attempt",0);save(c,item);
                if(!schedule(c,item)){item.put("status","SCHEDULE_FAILED");save(c,item);return result("SCHEDULE_FAILED","");}return result("COMPLETED","");
            }
            if(op.equals("range_remove")){
                if(current!=null)return result("STOP_FIRST","");
                c.getSystemService(JobScheduler.class).cancel(item.getInt("job"));deletePrivate(c,input);prefs(c).edit().remove(input).commit();return result("COMPLETED","");
            }
            return result("UNSUPPORTED","");
        }
    }
    private static int allocateJob(Context c){
        Set<Integer> used=new HashSet<>();for(JobInfo info:c.getSystemService(JobScheduler.class).getAllPendingJobs())used.add(info.getId());
        for(Object raw:prefs(c).getAll().values())try{used.add(new JSONObject((String)raw).getInt("job"));}catch(Exception ignored){}
        int value;do{value=10000+new Random().nextInt(Integer.MAX_VALUE-10000);}while(used.contains(value));return value;
    }
    private static boolean schedule(Context c,JSONObject item)throws Exception{
        PersistableBundle b=new PersistableBundle();b.putString("id",item.getString("id"));
        var network=new android.net.NetworkRequest.Builder().addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        if(item.optBoolean("wifiOnly"))network.addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI);
        if(item.optBoolean("unmetered"))network.addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        JobInfo info=new JobInfo.Builder(item.getInt("job"),new ComponentName(c,HostTransferJobService.class))
            .setExtras(b).setRequiredNetwork(network.build()).setRequiresCharging(item.optBoolean("charging"))
            .setMinimumLatency(Math.max(0,item.optLong("when")-System.currentTimeMillis()))
            .setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).setPersisted(true).build();
        return c.getSystemService(JobScheduler.class).schedule(info)==JobScheduler.RESULT_SUCCESS;
    }
    private static JSONObject load(Context c,String id)throws JSONException{
        String raw=prefs(c).getString(id,null);return raw==null?null:new JSONObject(raw);
    }
    private static void save(Context c,JSONObject item)throws IOException,JSONException{
        if(!prefs(c).edit().putString(item.getString("id"),item.toString()).commit())throw new IOException("checkpoint");
    }
    private static HostOperations.Result result(String code,String payload){return new HostOperations.Result(code,payload);}
    private static File partial(Context c,String id)throws IOException{
        if(!validId(id))throw new IOException("id");File dir=new File(c.getFilesDir(),"range-transfers");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("directory");return new File(dir,id+".part");
    }
    private static void deletePrivate(Context c,String id)throws IOException{partial(c,id).delete();}
    static final class Run {
        final AtomicBoolean stopped=new AtomicBoolean();final String id;
        Run(String id){this.id=id;}
    }
    static void revoke(Context c,PluginCatalog.Entry e){
        synchronized(LOCK){for(Object raw:prefs(c).getAll().values())try{
            JSONObject item=new JSONObject((String)raw);
            if(!owner(e).equals(item.optString("owner"))||"COMPLETED".equals(item.optString("status")))continue;
            Run run=RUNNING.get(item.getString("id"));if(run!=null)run.stopped.set(true);
            item.put("status","AUTHORIZATION_REQUIRED");save(c,item);
            c.getSystemService(JobScheduler.class).cancel(item.getInt("job"));
        }catch(Exception ignored){}}
    }
    static boolean isRunning(String id){return validId(id)&&RUNNING.containsKey(id);}
    static Run start(String id){
        if(!validId(id))return null;Run run=new Run(id);return RUNNING.putIfAbsent(id,run)==null?run:null;
    }
    static boolean run(Context c,Run run){
        try{
            JSONObject item;
            synchronized(LOCK){item=load(c,run.id);if(item==null||Set.of("PAUSED","COMPLETED","AUTHORIZATION_REQUIRED").contains(item.optString("status")))return false;}
            PluginCatalog catalog=new PluginCatalog(c);var entry=catalog.find(item.getString("pkg"));
            if(entry==null||!owner(entry).equals(item.getString("owner"))||!catalog.enabled(entry)){status(c,run,"AUTHORIZATION_REQUIRED");return false;}
            if(run.stopped.get())return false;
            if(!networkAllowed(c,item)){status(c,run,"WAIT_NETWORK_POLICY");return true;}
            if(recoverPublication(c,run,item))return false;
            status(c,run,"RUNNING");String primary=item.getString("url"),address=primary;
            JSONArray mirrors=item.optJSONArray("mirrors");int count=mirrors==null?0:mirrors.length(),choice=item.optInt("attempt")%(count+1);
            if(choice>0)address=mirrors.getString(choice-1);
            final String selectedAddress=address;final JSONObject policy=item;
            final String auth=choice==0?TransferSecret.open(run.id,item.optString("auth")):"";
            String digest=item.optString("sha256");

            URI endpoint=URI.create(address);
            var http=new YHttpClient(Set.of(endpoint.getHost()),15000,30000,(int)BLOCK);
            YHttpClient.Response probe=null;
            try{probe=http.execute(address,"GET",headers(auth,"bytes=0-0",null),null);}catch(IOException error){if(!item.optBoolean("fallback"))throw error;}
            String range=probe==null?null:header(probe,"Content-Range"),etag=probe==null?null:header(probe,"ETag");
            if(probe==null||probe.status()!=206||range==null||!range.matches("bytes 0-0/[0-9]+")||probe.body().length!=1||
                etag==null||etag.startsWith("W/")||!etag.startsWith("\"")||!etag.endsWith("\"")){
                if(!item.optBoolean("fallback")){if(count>0)throw new IOException("Range unavailable; alternate source eligible");status(c,run,"RANGE_OR_STRONG_ETAG_UNAVAILABLE");return false;}
                if(probe!=null&&probe.status()!=200&&probe.status()!=206){throw new IOException("Unexpected status");}
                File streamed=stream(c,run,selectedAddress,auth,item);
                validateDigest(streamed,digest);
                var current=catalog.find(entry.pkg());if(current==null||!current.equals(entry)||!catalog.enabled(current)||run.stopped.get()){status(c,run,"AUTHORIZATION_REQUIRED");return false;}
                publish(c,run,streamed,URI.create(primary));return false;
            }
            long total=Long.parseLong(range.substring(range.lastIndexOf('/')+1));
            if(total<=0||total>MAX_FILE){status(c,run,"SIZE_LIMIT");return false;}
            int threads=item.getInt("threads");var segments=TransferRanges.split(total,threads);
            File part=partial(c,run.id);long[] done=new long[segments.size()];
            synchronized(LOCK){
                item=load(c,run.id);if(item==null||run.stopped.get())return false;
                JSONArray old=item.optJSONArray("completed");
                if(selectedAddress.equals(item.optString("source"))&&etag.equals(item.optString("etag"))&&item.optLong("total")==total&&part.isFile()&&part.length()==total&&old!=null&&old.length()==done.length){
                    for(int i=0;i<done.length;i++){long n=old.optLong(i,-1);if(n<0||n>segments.get(i).length())throw new IOException("checkpoint");done[i]=n;}
                }else{
                    try(RandomAccessFile f=new RandomAccessFile(part,"rw")){f.setLength(0);f.setLength(total);f.getFD().sync();}
                    item.put("source",selectedAddress).put("etag",etag).put("total",total).put("completed",new JSONArray()).put("bytes",0);save(c,item);
                }
            }
            ExecutorService workers=Executors.newFixedThreadPool(segments.size());
            AtomicBoolean failed=new AtomicBoolean();
            try{
                List<Future<?>> jobs=new ArrayList<>();
                for(int i=0;i<segments.size();i++){
                    final int index=i;final long already=done[i];TransferRanges.Range segment=segments.get(i);
                    jobs.add(workers.submit(()->{
                        try(RandomAccessFile output=new RandomAccessFile(part,"rw")){
                            long cursor=segment.start()+already;
                            while(cursor<=segment.end()){
                                if(run.stopped.get()||failed.get()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                                if(!networkAllowed(c,policy))throw new NetworkPolicyException();
                                long end=Math.min(segment.end(),cursor+BLOCK-1);
                                var response=http.execute(selectedAddress,"GET",headers(auth,"bytes="+cursor+"-"+end,etag),null);
                                byte[] bytes=response.body();
                                if(response.status()!=206||!("bytes "+cursor+"-"+end+"/"+total).equals(header(response,"Content-Range"))||
                                    !etag.equals(header(response,"ETag"))||bytes.length!=end-cursor+1)throw new IOException("range identity changed");
                                if(run.stopped.get()||failed.get())throw new InterruptedIOException();
                                output.seek(cursor);output.write(bytes);output.getFD().sync();cursor=end+1;
                                synchronized(LOCK){
                                    if(run.stopped.get())throw new InterruptedIOException();
                                    done[index]=cursor-segment.start();JSONObject latest=load(c,run.id);
                                    if(latest==null)throw new IOException("removed");
                                    JSONArray checkpoint=new JSONArray();long bytesDone=0;
                                    for(long n:done){checkpoint.put(n);bytesDone+=n;}
                                    latest.put("completed",checkpoint).put("bytes",bytesDone);save(c,latest);
                                }
                            }
                        }catch(Exception error){failed.set(true);throw new CompletionException(error);}
                    }));
                }
                for(Future<?> job:jobs)job.get();
            }finally{workers.shutdownNow();if(!workers.awaitTermination(45,TimeUnit.SECONDS))run.stopped.set(true);}
            if(run.stopped.get())return false;
            if(failed.get())throw new IOException("transfer failed");
            for(int i=0;i<done.length;i++)if(done[i]!=segments.get(i).length())throw new IOException("incomplete");
            // Recheck installed identity before publishing a completed file.
            var current=catalog.find(entry.pkg());
            if(current==null||!current.equals(entry)||!catalog.enabled(current)){status(c,run,"AUTHORIZATION_REQUIRED");return false;}
            validateDigest(part,digest);
            publish(c,run,part,URI.create(primary));return false;
        }catch(Exception e){
            if(run.stopped.get())return false;
            boolean networkWait=false;for(Throwable cause=e;cause!=null;cause=cause.getCause()){if(cause instanceof NetworkPolicyException){networkWait=true;break;}}
            try{synchronized(LOCK){
                JSONObject item=load(c,run.id);if(item==null||"PAUSED".equals(item.optString("status")))return false;
                if(networkWait){item.put("status","WAIT_NETWORK_POLICY");save(c,item);return true;}
                int attempts=item.optInt("attempt")+1;boolean retry=item.optBoolean("autoRetry",true)&&attempts<=item.optInt("maxRetries",3);item.put("attempt",attempts).put("status",retry?"RETRY_PENDING":"FAILED");save(c,item);return retry;
            }}catch(Exception ignored){return false;}
        }finally{RUNNING.remove(run.id,run);}
    }
    private static Map<String,String> headers(String auth,String range,String etag){
        Map<String,String> headers=new HashMap<>();if(!auth.isEmpty())headers.put("Authorization",auth);
        if(range!=null)headers.put("Range",range);if(etag!=null)headers.put("If-Range",etag);return headers;
    }
    private static final class NetworkPolicyException extends IOException{}
    private static boolean networkAllowed(Context context,JSONObject item){
        var cm=context.getSystemService(android.net.ConnectivityManager.class);var current=cm.getActiveNetwork();var caps=current==null?null:cm.getNetworkCapabilities(current);
        return caps!=null&&caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            &&(!item.optBoolean("wifiOnly")||caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI))
            &&(!item.optBoolean("unmetered")||caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
    }
    private static File stream(Context c,Run run,String address,String auth,JSONObject policy)throws Exception{
        File part=partial(c,run.id);
        javax.net.ssl.HttpsURLConnection conn=(javax.net.ssl.HttpsURLConnection)URI.create(address).toURL().openConnection();
        conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(15000);conn.setReadTimeout(30000);conn.setUseCaches(false);conn.setRequestProperty("Accept-Encoding","identity");
        if(!auth.isEmpty())conn.setRequestProperty("Authorization",auth);
        boolean success=false;
        try{
            if(conn.getResponseCode()!=200)throw new IOException("Stream HTTP status");
            long expected=conn.getContentLengthLong();if(expected>MAX_FILE)throw new IOException("Size limit");
            synchronized(LOCK){JSONObject latest=load(c,run.id);if(latest==null||run.stopped.get())throw new InterruptedIOException();latest.remove("etag");latest.remove("completed");latest.remove("source");latest.put("total",expected).put("bytes",0);save(c,latest);}
            try(InputStream in=conn.getInputStream();FileOutputStream out=new FileOutputStream(part,false)){
                byte[] buffer=new byte[65536];long written=0,last=0;int n;
                while((n=in.read(buffer))!=-1){
                    if(run.stopped.get()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if(!networkAllowed(c,policy))throw new NetworkPolicyException();
                    written+=n;if(written>MAX_FILE||(expected>=0&&written>expected))throw new IOException("Size mismatch");
                    out.write(buffer,0,n);
                    if(written-last>=BLOCK){synchronized(LOCK){JSONObject latest=load(c,run.id);if(latest==null||run.stopped.get())throw new InterruptedIOException();latest.put("bytes",written);save(c,latest);}last=written;}
                }
                if(expected>=0&&written!=expected)throw new IOException("Incomplete stream");
                out.getFD().sync();synchronized(LOCK){JSONObject latest=load(c,run.id);if(latest==null||run.stopped.get())throw new InterruptedIOException();latest.put("bytes",written).put("total",written);save(c,latest);}
            }
            success=true;return part;
        }finally{conn.disconnect();if(!success)part.delete();}
    }
    private static void validateDigest(File file,String expected)throws Exception{
        if(expected.isEmpty())return;
        var md=java.security.MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}
        StringBuilder out=new StringBuilder();for(byte b:md.digest())out.append(String.format(Locale.ROOT,"%02x",b&255));
        if(!java.security.MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII),out.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII))){file.delete();throw new IOException("Digest mismatch");}
    }
    private static void status(Context c,Run run,String state)throws Exception{
        synchronized(LOCK){if(run.stopped.get())return;JSONObject item=load(c,run.id);if(item!=null){item.put("status",state);save(c,item);}}
    }
    private static String header(YHttpClient.Response response,String key){
        for(var e:response.headers().entrySet())if(key.equalsIgnoreCase(e.getKey())&&!e.getValue().isEmpty())return e.getValue().get(0);
        return null;
    }
    private static boolean recoverPublication(Context c,Run run,JSONObject item)throws Exception{
        String pending=item.optString("pendingOutput");
        if(pending.isEmpty())return false;
        Uri output=Uri.parse(pending);var resolver=c.getContentResolver();
        synchronized(LOCK){
            if(run.stopped.get())return true;
            try(var cursor=resolver.query(output,new String[]{MediaStore.Downloads.IS_PENDING,MediaStore.Downloads.SIZE},null,null,null)){
                if(cursor!=null&&cursor.moveToFirst()){
                    if(cursor.getInt(0)==0&&cursor.getLong(1)==item.optLong("total")){
                        JSONObject latest=load(c,run.id);latest.remove("pendingOutput");latest.put("status","COMPLETED").put("output",pending).put("bytes",item.optLong("total"));save(c,latest);
                        deletePrivate(c,run.id);return true;
                    }
                    if(cursor.getInt(0)==0)throw new IOException("unexpected published size");
                    resolver.delete(output,null,null);
                }
            }
            JSONObject latest=load(c,run.id);latest.remove("pendingOutput");save(c,latest);return false;
        }
    }
    private static void publish(Context c,Run run,File part,URI endpoint)throws Exception{
        String path=endpoint.getPath();String name=path==null?"download":path.substring(path.lastIndexOf('/')+1).replaceAll("[^A-Za-z0-9._-]","_");
        if(name.isBlank()||name.equals(".")||name.equals(".."))name="download";if(name.length()>80)name=name.substring(0,80);
        ContentValues v=new ContentValues();v.put(MediaStore.Downloads.DISPLAY_NAME,run.id.substring(0,8)+"-"+name);
        v.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/YSuite");v.put(MediaStore.Downloads.IS_PENDING,1);
        var resolver=c.getContentResolver();Uri output=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
        if(output==null)throw new IOException("output");boolean published=false;
        try{synchronized(LOCK){
            if(run.stopped.get())throw new InterruptedIOException();
            JSONObject latest=load(c,run.id);latest.put("pendingOutput",output.toString());save(c,latest);
        }}catch(Exception error){resolver.delete(output,null,null);throw error;}
        try{
            try(InputStream in=new FileInputStream(part);OutputStream out=resolver.openOutputStream(output,"w")){
                if(out==null)throw new IOException("output");byte[] bytes=new byte[65536];int n;
                while((n=in.read(bytes))!=-1){if(run.stopped.get())throw new InterruptedIOException();out.write(bytes,0,n);}
            }
            synchronized(LOCK){
                if(run.stopped.get())throw new InterruptedIOException();
                ContentValues ready=new ContentValues();ready.put(MediaStore.Downloads.IS_PENDING,0);
                if(resolver.update(output,ready,null,null)!=1)throw new IOException("publish");
                published=true;
                JSONObject latest=load(c,run.id);latest.remove("pendingOutput");latest.put("status","COMPLETED").put("bytes",part.length()).put("output",output.toString());save(c,latest);
            }
        }finally{if(!published)resolver.delete(output,null,null);}
        part.delete();
    }
}
