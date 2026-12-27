package com.yagay.ysuite.pluginsdk;

import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.xhongguo.ui.UiTheme;

/** Native plugin form primitives use YCommon theme. Business logic stays in the plugin. */
public final class PluginForm {
    public final Context context;
    public final UiTheme theme;
    public final LinearLayout body;
    private final ScrollView scroll;
    public PluginForm(Context context) {
        this.context=context;
        theme=new UiTheme(context,context.getSharedPreferences("appearance",Context.MODE_PRIVATE),null,false);
        scroll=new ScrollView(context);scroll.setFillViewport(true);
        body=new LinearLayout(context);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(theme.dp(16),theme.dp(12),theme.dp(16),theme.dp(16));
        body.setBackgroundColor(theme.getPage());scroll.addView(body);
    }
    public View view(){return scroll;}
    public TextView text(String value){TextView t=theme.label(value,15,theme.getText(),false);t.setTextIsSelectable(true);body.addView(t);return t;}
    public TextView title(String value){TextView t=theme.label(value,21,theme.getText(),true);body.addView(t);return t;}
    public EditText input(String hint,String value){EditText e=new EditText(context);e.setTextColor(theme.getText());e.setHintTextColor(theme.getSecondary());e.setHint(hint);e.setText(value);body.addView(e);return e;}
    public Button button(String title,Runnable action){Button b=new Button(context);b.setText(title);b.setOnClickListener(v->action.run());body.addView(b);return b;}
    public Switch toggle(String title,boolean checked,java.util.function.Consumer<Boolean> update){Switch s=new Switch(context);s.setTextColor(theme.getText());s.setText(title);s.setChecked(checked);s.setOnCheckedChangeListener((v,c)->update.accept(c));body.addView(s);return s;}
    public String t(EditText e){return e.getText().toString().trim();}
}
