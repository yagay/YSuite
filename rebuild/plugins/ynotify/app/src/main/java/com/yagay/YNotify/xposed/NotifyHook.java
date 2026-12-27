package com.yagay.YNotify.xposed;

import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.Toast;
import com.yagay.ysuite.pluginsdk.*;
import com.yagay.hook.SharedHookDispatch;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.*;
import java.util.*;
import org.json.JSONObject;

/** Adapted main Toast/Snackbar/SystemUI surface observation. Optional standard AlertDialog message capture; never collect editable inputs. */
public final class NotifyHook implements HookPlugin {
    private record Pending(android.content.Context app,String text,String kind){}
    @Override public AutoCloseable install(HookPlugin.Context c)throws Exception{
        List<SharedHookDispatch.Handle> all=new ArrayList<>();
        Map<Object,Pending> pending=Collections.synchronizedMap(new WeakHashMap<>());
        HookEvents events=new HookEvents(c,"ynotify");
        try{
            if("android".equals(c.packageName())){
                systemToast(c,all,events);
            }else if("com.android.systemui".equals(c.packageName())){
                for(String name:List.of("com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl","com.android.systemui.statusbar.policy.HeadsUpManager","com.android.systemui.statusbar.phone.HeadsUpManagerPhone"))
                    surface(c,all,events,name,"heads_up",List.of("showNotification","addAlertingNotification"));
                for(String name:List.of("com.android.systemui.bubbles.BubbleController","com.android.wm.shell.bubbles.BubbleController","com.android.wm.shell.bubbles.BubbleData"))
                    surface(c,all,events,name,"bubble",List.of("expandStackAndSelectBubble","expandStackAndSelectBubbleFromLauncher","setSelectedBubble"));
                for(String name:List.of("com.android.systemui.statusbar.phone.StatusBarNotificationActivityStarter","com.android.systemui.statusbar.notification.NotificationActivityStarter"))
                    surface(c,all,events,name,"full_screen",List.of("launchFullScreenIntent"));
            }else{
                attach(c,all,Toast.class,"makeText",chain->{
                    Object result=chain.proceed();
                    try{if(result instanceof Toast&&enabled(c)){
                        android.content.Context app=null;String text=null;
                        if(chain.getArgs().size()>=2&&chain.getArg(0) instanceof android.content.Context a){
                            app=a.getApplicationContext();
                            Object arg=chain.getArg(1);
                            if(arg instanceof CharSequence t)text=t.toString();
                            else if(arg instanceof Integer n)text=a.getText(n).toString();
                        }
                        remember(pending,result,app,text,"toast");
                    }}catch(Exception|LinkageError ignored){}
                    return result;
                });
                attach(c,all,Toast.class,"show",chain->{
                    Object result=chain.proceed();emit(c,events,pending.remove(chain.getThisObject()));return result;
                });
                try{
                    Class<?> bar=Class.forName("com.google.android.material.snackbar.Snackbar",false,c.targetLoader());
                    attach(c,all,bar,"make",chain->{
                        Object result=chain.proceed();
                        try{if(enabled(c)&&result!=null){
                            android.content.Context app=null;String text=null;
                            for(Object arg:chain.getArgs()){if(arg instanceof View v)app=v.getContext().getApplicationContext();else if(arg instanceof CharSequence t)text=t.toString();}
                            remember(pending,result,app,text,"snackbar");
                        }}catch(Exception|LinkageError ignored){}
                        return result;
                    });
                    Class<?> owner=bar;
                    while(owner!=null){boolean found=false;for(Method m:owner.getDeclaredMethods())if(m.getName().equals("show")&&m.getParameterCount()==0){found=true;break;}
                        if(found){attach(c,all,owner,"show",chain->{Object result=chain.proceed();emit(c,events,pending.remove(chain.getThisObject()));return result;});break;}owner=owner.getSuperclass();}
                }catch(ClassNotFoundException|LinkageError ignored){}
                attach(c,all,android.app.Dialog.class,"show",chain->{
                    Object result=chain.proceed();
                    try{if(uiEnabled(c)&&chain.getThisObject() instanceof android.app.Dialog d&&d.getWindow()!=null&&
                        (d.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)==0)
                        emitDialog(c,events,d);}catch(Exception|LinkageError ignored){}
                    return result;
                });
                XposedInterface.Hooker popup=chain->{
                    Object result=chain.proceed();
                    try{if(uiEnabled(c)&&chain.getThisObject() instanceof android.widget.PopupWindow p&&p.isShowing())emitView(c,events,p.getContentView(),"popup");}catch(Exception|LinkageError ignored){}
                    return result;
                };
                attach(c,all,android.widget.PopupWindow.class,"showAsDropDown",popup);
                attach(c,all,android.widget.PopupWindow.class,"showAtLocation",popup);
            }
            if(all.isEmpty())throw new UnsupportedOperationException("No verified notification hook installed");
        }catch(Exception|LinkageError e){events.close();for(var handle:all)try{handle.unhook();}catch(Exception ignored){}throw e;}
        c.reporter().accept("Scoped notification observation installed; event delivery and OEM surfaces require verification",null);
        return ()->{events.close();pending.clear();Exception failure=null;for(var handle:all)try{handle.unhook();}catch(Exception e){if(failure==null)failure=e;else failure.addSuppressed(e);}if(failure!=null)throw failure;};
    }
    private static boolean uiEnabled(HookPlugin.Context c){
        try{return enabled(c)&&new JSONObject(c.configuration().getString("app."+c.packageName(),"{}")).optBoolean("observeDialogs",false);}catch(Exception e){return false;}
    }
    private static void emitDialog(HookPlugin.Context c,HookEvents events,android.app.Dialog dialog)throws Exception{
        View root=dialog.getWindow().getDecorView();if(root==null||!root.isShown())return;
        JSONObject cfg=new JSONObject(c.configuration().getString("app."+c.packageName(),"{}"));
        if(cfg.optBoolean("observeDialogMessages",false)&&dialog instanceof android.app.AlertDialog&&nonEditableTree(root)){
            View message=root.findViewById(android.R.id.message);
            if(message instanceof android.widget.TextView text&&!(message instanceof android.widget.EditText)&&message.isShown()&&text.getTransformationMethod()==null){
                CharSequence raw=text.getText();if(raw!=null&&!raw.toString().isBlank()){
                    String value=raw.toString();events.send(root.getContext(),"hook_ui",new JSONObject().put("kind","dialog").put("text",value.substring(0,Math.min(value.length(),1024))).toString());return;
                }
            }
        }
        emitView(c,events,root,"dialog");
    }
    private static boolean nonEditableTree(View root){
        ArrayDeque<View> pending=new ArrayDeque<>();pending.add(root);int seen=0;
        while(!pending.isEmpty()){
            View v=pending.removeFirst();if(++seen>128||v instanceof android.widget.EditText||v.onCheckIsTextEditor())return false;
            if(v instanceof android.view.ViewGroup group){if(group.getChildCount()>128||pending.size()+group.getChildCount()>128)return false;for(int i=0;i<group.getChildCount();i++)pending.add(group.getChildAt(i));}
        }return true;
    }
    private static void emitView(HookPlugin.Context c,HookEvents events,View root,String kind)throws Exception{
        if(root==null||!root.isShown())return;
        // Metadata only: never collect dialog text, form fields, passwords or arbitrary screen content.
        events.send(root.getContext(),"hook_ui",new JSONObject().put("kind",kind).put("text",kind+" displayed").toString());
    }
    private static void systemToast(HookPlugin.Context c,List<SharedHookDispatch.Handle> all,HookEvents events)throws Exception{
        Class<?> nms=Class.forName("com.android.server.notification.NotificationManagerService",false,c.targetLoader());
        for(Method m:nms.getDeclaredMethods()){
            Class<?>[] p=m.getParameterTypes();
            boolean text=m.getName().equals("enqueueTextToast"),custom=m.getName().equals("enqueueToast");
            if((!text&&!custom)||p.length<4||p[0]!=String.class||p[1]!=android.os.IBinder.class||
                (text?p[2]!=CharSequence.class:!p[2].getName().equals("android.app.ITransientNotification")))continue;
            all.add(c.hooks().subscribe(m,0,chain->{
                int uid=android.os.Binder.getCallingUid();String pkg=null,msg=null;android.content.Context app=null;
                try{
                    JSONObject cfg=new JSONObject(c.configuration().getString("app.android","{}"));
                    if(cfg.optBoolean("enabled",false)&&chain.getArg(0) instanceof String name&&Arrays.asList(cfg.optString("eventPackages").split("[,\\s]+")).contains(name)){
                        Object receiver=chain.getThisObject();for(Class<?> cl=receiver.getClass();cl!=null;cl=cl.getSuperclass())try{Field field=cl.getDeclaredField("mContext");field.setAccessible(true);Object value=field.get(receiver);if(value instanceof android.content.Context a)app=a;break;}catch(NoSuchFieldException ignored){}
                        if(app!=null){
                            String[] calling=app.getPackageManager().getPackagesForUid(uid);
                            if(calling!=null&&Arrays.asList(calling).contains(name)){pkg=name;msg=text&&chain.getArg(2) instanceof CharSequence cs?cs.toString():"__YNOTIFY_CUSTOM_TOAST__";}
                        }
                    }
                }catch(Exception|LinkageError ignored){}
                Object result=chain.proceed();
                if(pkg!=null&&msg!=null&&!msg.isBlank())try{events.send(app,"hook_ui",new JSONObject().put("kind","system_toast").put("package",pkg).put("text",msg.substring(0,Math.min(2048,msg.length()))).toString());}catch(Exception ignored){}
                return result;
            },()->c.reporter().accept("System Toast hook isolated",null)));
        }
    }
    private static boolean enabled(HookPlugin.Context c){
        try{return new JSONObject(c.configuration().getString("app."+c.packageName(),"{}")).optBoolean("enabled",false);}catch(Exception e){return false;}
    }
    private static void remember(Map<Object,Pending> pending,Object object,android.content.Context app,String text,String kind){
        if(app==null||text==null||text.isBlank())return;
        synchronized(pending){if(pending.size()>=128)pending.clear();pending.put(object,new Pending(app,text.substring(0,Math.min(text.length(),2048)),kind));}
    }
    private static void emit(HookPlugin.Context c,HookEvents events,Pending value){
        if(value==null||!enabled(c))return;
        try{events.send(value.app,"hook_ui",new JSONObject().put("kind",value.kind).put("text",value.text).toString());}catch(Exception ignored){}
    }
    private static void attach(HookPlugin.Context c,List<SharedHookDispatch.Handle> all,Class<?> type,String name,XposedInterface.Hooker hook){
        for(Method m:type.getDeclaredMethods())if(m.getName().equals(name)&&!Modifier.isAbstract(m.getModifiers())){
            try{all.add(c.hooks().subscribe(m,0,hook,()->c.reporter().accept("Notification hook isolated",null)));}
            catch(Exception|LinkageError e){c.reporter().accept("Optional notification hook unavailable",e);}
        }
    }
    private static void surface(HookPlugin.Context c,List<SharedHookDispatch.Handle> all,HookEvents events,String name,String kind,List<String> methods){
        try{
            Class<?> type=Class.forName(name,false,c.targetLoader());
            for(String method:methods)attach(c,all,type,method,chain->{
                Object result=chain.proceed();
                if(enabled(c))try{
                    for(Object arg:chain.getArgs()){
                        StatusBarNotification sbn=notification(arg);if(sbn==null)continue;
                        android.content.Context app=currentApp(c.targetLoader());if(app!=null)events.send(app,"hook_surface",new JSONObject().put("kind",kind).put("package",sbn.getPackageName()).put("key",sbn.getKey()).toString());
                        break;
                    }
                }catch(Exception|LinkageError ignored){}
                return result;
            });
        }catch(ClassNotFoundException|LinkageError ignored){}
    }
    private static StatusBarNotification notification(Object arg){
        if(arg instanceof StatusBarNotification s)return s;if(arg==null)return null;
        for(String name:List.of("getSbn","getStatusBarNotification"))try{
            Method m=arg.getClass().getMethod(name);if(!StatusBarNotification.class.isAssignableFrom(m.getReturnType()))continue;
            Object result=m.invoke(arg);if(result instanceof StatusBarNotification s)return s;
        }catch(Exception|LinkageError ignored){}
        return null;
    }
    private static android.content.Context currentApp(ClassLoader loader)throws Exception{
        Class<?> at=Class.forName("android.app.ActivityThread",false,loader);Object app=at.getDeclaredMethod("currentApplication").invoke(null);
        return app instanceof android.content.Context c?c:null;
    }
}
