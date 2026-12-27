package com.yagay.ysuite.reference;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.yagay.ysuite.pluginsdk.HostedPluginService;
import com.yagay.common.sdk.YCommonAndroid;
import com.yagay.xhongguo.ui.UiTheme;

/** Starting point for the plugin's native business page, not an existing feature implementation. */
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context){
        UiTheme theme=new UiTheme(context,getSharedPreferences("appearance",MODE_PRIVATE),null,false);
        LinearLayout page=new LinearLayout(context);page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(theme.getPage());
        TextView title=theme.label(context.getString(R.string.plugin_name),22,theme.getText(),true);
        page.addView(title);
        TextView sdk=theme.label("SDK: "+YCommonAndroid.get().state().name(),16,theme.getSecondary(),false);
        page.addView(sdk);
        ScrollView scroll=new ScrollView(context);scroll.addView(page);
        return new Page(){public View view(){return scroll;}};
    }
}
