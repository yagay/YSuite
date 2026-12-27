package com.yagay.ysuite.dynamic;

import android.content.pm.PackageManager;
import com.yagay.common.services.PrivilegeCoordinator;
import com.yagay.common.services.YAndroidPrivilegeAdapters;
import com.yagay.hook.CommonRootCommand;
import java.io.*;
import java.util.concurrent.*;
import rikka.shizuku.Shizuku;

/** Host-owned Shizuku adapter, using the original project's process backend when exposed. */
final class HostShizuku {
    private HostShizuku(){}
    static PrivilegeCoordinator.State state(){
        return YAndroidPrivilegeAdapters.shizuku(HostShizuku.class.getClassLoader());
    }
    static boolean request(int code){
        try{if(!Shizuku.pingBinder()||Shizuku.isPreV11())return false;
            if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED)Shizuku.requestPermission(code);
            return true;
        }catch(RuntimeException|LinkageError e){return false;}
    }
    static HostOperations.Result execute(String operation,String pkg,int user){
        if(state()!=PrivilegeCoordinator.State.AVAILABLE)return new HostOperations.Result("SHIZUKU_NOT_AUTHORIZED","");
        String[] args;
        if("shizuku_processes".equals(operation))args=new String[]{"/system/bin/ps","-A","-o","PID,UID,NAME"};
        else if("shizuku_force_stop".equals(operation)&&CommonRootCommand.validPackage(pkg)&&user>=0)
            args=new String[]{"/system/bin/am","force-stop","--user",Integer.toString(user),pkg};
        else return new HostOperations.Result("UNSUPPORTED","");
        Process process=null;ExecutorService reads=Executors.newFixedThreadPool(2);
        try{
            java.lang.reflect.Method method=null;
            for(var m:Shizuku.class.getMethods())if(m.getName().equals("newProcess")&&m.getParameterCount()==3){method=m;break;}
            if(method==null)return new HostOperations.Result("SHIZUKU_PROCESS_UNAVAILABLE","");
            process=(Process)method.invoke(null,args,null,null);Process owned=process;
            Future<String> stdout=reads.submit(()->drain(owned.getInputStream(),32768));
            Future<String> stderr=reads.submit(()->drain(owned.getErrorStream(),4096));
            if(!process.waitFor(8,TimeUnit.SECONDS)){process.destroyForcibly();return new HostOperations.Result("TIMEOUT","");}
            String output=stdout.get(1,TimeUnit.SECONDS);stderr.get(1,TimeUnit.SECONDS);
            return new HostOperations.Result(process.exitValue()==0?"COMPLETED":"FAILED",output);
        }catch(Exception|LinkageError e){return new HostOperations.Result("SHIZUKU_EXECUTION_UNCERTAIN","");}
        finally{if(process!=null)try{process.destroy();}catch(RuntimeException ignored){}reads.shutdownNow();}
    }
    private static String drain(InputStream in,int limit)throws IOException{
        try(in;ByteArrayOutputStream output=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1){int keep=Math.min(n,limit-output.size());if(keep>0)output.write(buf,0,keep);}
            return output.toString(java.nio.charset.StandardCharsets.UTF_8.name());
        }
    }
}
