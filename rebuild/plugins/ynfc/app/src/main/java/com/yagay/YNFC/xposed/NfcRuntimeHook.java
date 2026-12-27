package com.yagay.YNFC.xposed;
import com.yagay.ysuite.pluginsdk.HookPlugin;
import java.util.*;
/** Independent NFC capabilities; a missing polling method does not prevent RF discovery. */
public final class NfcRuntimeHook implements HookPlugin {
    public AutoCloseable install(Context c)throws Exception{
        if(!"com.android.nfc".equals(c.packageName()))throw new IllegalArgumentException("NFC target");
        List<AutoCloseable> handles=new ArrayList<>();
        ControllerLifecycle lifecycle=new ControllerLifecycle(c);
        int lifecycleHooks=lifecycle.install();
        handles.add(lifecycle);
        for(HookPlugin plugin:List.of(new PollingHook(),new RfUidHook(lifecycle))){
            try{handles.add(plugin.install(c));}catch(Exception|LinkageError e){c.reporter().accept("Optional NFC capability unavailable",e);}
        }
        if(handles.size()==1&&lifecycleHooks==0){lifecycle.close();throw new UnsupportedOperationException("NFC capabilities unavailable");}
        return ()->{Exception failure=null;for(int i=handles.size()-1;i>=0;i--)try{handles.get(i).close();}catch(Exception e){if(failure==null)failure=e;else failure.addSuppressed(e);}if(failure!=null)throw failure;};
    }
}
