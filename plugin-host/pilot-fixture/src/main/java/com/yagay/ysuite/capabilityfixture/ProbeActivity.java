package com.yagay.ysuite.capabilityfixture;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;

public final class ProbeActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var b=new Button(this);
        b.setText("Run fixture sample");
        b.setOnClickListener(v->b.setText(sample()+" · Tap again"));
        setContentView(b);
    }
    @Override protected void onResume() { super.onResume(); }
    public String sample() { return "Read-only fixture result"; }
}
