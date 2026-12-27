package com.yagay.ysuite.dynamic;
import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;
import org.json.JSONObject;
public final class HostAccessibility extends AccessibilityService {
    private static volatile HostAccessibility connected;
    @Override protected void onServiceConnected(){super.onServiceConnected();connected=this;HostCaptureOverlay.restore(this);}
    @Override public boolean onUnbind(android.content.Intent intent){if(connected==this)connected=null;HostCaptureOverlay.accessibilityLost();return super.onUnbind(intent);}
    @Override public void onDestroy(){if(connected==this)connected=null;HostCaptureOverlay.accessibilityLost();super.onDestroy();}
    static HostAccessibility current(){return connected;}

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        // Only an explicitly identified Toast event; never harvest arbitrary screen text.
        if(e==null||e.getEventType()!=AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED||
            !"android.widget.Toast".contentEquals(e.getClassName()==null?"":e.getClassName())||e.getPackageName()==null)return;
        StringBuilder text=new StringBuilder();
        for(CharSequence t:e.getText()){if(t==null)continue;if(text.length()>256)break;text.append(t.subSequence(0,Math.min(256,t.length()))).append(' ');}
        if(text.toString().isBlank())return;
        try{HostEventBroker.publish(this,"toast_observed",new JSONObject().put("package",e.getPackageName().toString())
            .put("text",text.toString().trim()).put("time",System.currentTimeMillis()).toString());}catch(Exception ignored){}
    }
    @Override public void onInterrupt() {}
}
