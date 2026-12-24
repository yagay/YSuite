package com.yagay.YTaskManager;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.yagay.common.sdk.window.YWindowInsets;

/** Displays only a short-lived summary already approved and collected inside YSuite. */
public final class MainActivity extends Activity {
    private static final Uri HOST=Uri.parse("content://com.yagay.YSuite.capabilitypilot.extension.pilot");
    private TextView summary;
    private boolean zh;
    private int generation;
    private String t(String cn,String en){return zh?cn:en;}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        zh=getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        var column=new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int padding=(int)(20*getResources().getDisplayMetrics().density);
        column.setPadding(padding,padding,padding,padding);
        var title=new TextView(this);
        title.setText(t("YTaskManager · 系统摘要","YTaskManager · System summary"));
        column.addView(title);
        summary=new TextView(this);
        column.addView(summary);
        var poll=new Button(this);
        poll.setText(t("查看 YSuite 已读取的结果","Show the result collected by YSuite"));
        poll.setOnClickListener(v->refresh());
        column.addView(poll);
        YWindowInsets.install(getWindow(),column);
        setContentView(column);
    }

    @Override protected void onResume(){super.onResume();refresh();}
    @Override protected void onStop(){generation++;summary.setText("");super.onStop();}

    private void refresh(){
        int request=++generation;
        summary.setText(t("正在读取已授权结果…","Reading approved result…"));
        new Thread(()->{
            Bundle row=null;
            try{row=getContentResolver().call(HOST,"system.summary.read.v1",null,null);}
            catch(RuntimeException unavailable){ /* No account or Root prompt from an extension. */ }
            final Bundle snapshot=row;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||request!=generation)return;
                String none=t("暂无有效摘要。请在 YSuite 授权并读取一次后返回。","No recent summary. Grant access and collect it in YSuite, then return.");
                long now=android.os.SystemClock.elapsedRealtime();
                long remaining=snapshot==null?0:snapshot.getLong("expiresElapsed")-now;
                if(snapshot==null||!snapshot.containsKey("ramTotalKiB")||remaining<=0||remaining>60_000){
                    summary.setText(none);return;
                }
                int cpu=snapshot.getInt("cpuPercent",-1);
                summary.setText("CPU: "+(cpu<0?t("不可用","Unavailable"):cpu+"%")+"\n"+
                        "RAM: "+snapshot.getLong("ramUsedKiB")/1024+" / "+snapshot.getLong("ramTotalKiB")/1024+
                        " MiB\n"+t("交换区","Swap")+": "+snapshot.getLong("swapUsedKiB")/1024+
                        " / "+snapshot.getLong("swapTotalKiB")/1024+" MiB");
                summary.postDelayed(()->{if(request==generation)summary.setText(none);},remaining);
            });
        },"ysuite-memory-result").start();
    }
}
