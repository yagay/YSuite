package com.yagay.ysuite.capabilityfixture;

import android.app.Activity;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class ProbeActivity extends Activity {
    private static final Uri HOST=Uri.parse("content://com.yagay.YSuite.capabilitypilot.extension.pilot");
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        var note=new TextView(this);
        note.setText("Hosted YParam font scale: synthetic Alpha target");
        body.addView(note);
        var observation=new Button(this);
        observation.setText("Run fixture sample");
        observation.setOnClickListener(v->observation.setText(sample()+" · Tap again"));
        body.addView(observation);
        var inspect=new Button(this);
        inspect.setText("Read fixture font scale");
        inspect.setOnClickListener(v->{
            float scale=sampleConfiguration().fontScale;
            note.setText("Observed font scale: "+scale);
            note.setTextSize(TypedValue.COMPLEX_UNIT_DIP,16f*scale);
        });
        body.addView(inspect);
        var submit=new Button(this);
        submit.setText("Request 130% for Alpha");
        submit.setOnClickListener(v->changeTextScale(note,130));
        body.addView(submit);
        var reset=new Button(this);
        reset.setText("Reset requested scale");
        reset.setOnClickListener(v->changeTextScale(note,0));
        body.addView(reset);
        setContentView(body);
    }
    @Override protected void onResume() { super.onResume(); }
    public String sample() { return "Read-only fixture result"; }
    public Configuration sampleConfiguration(){ return getResources().getConfiguration(); }

    private void changeTextScale(TextView note,int percent){
        Bundle input=new Bundle();
        input.putInt("percent",percent);
        try {
            var result=getContentResolver().call(HOST,"font.scale.write",null,input);
            note.setText(result!=null&&result.getBoolean("accepted")?
                    "Request accepted. Read the font scale in Alpha.":
                    "YSuite rejected the request. Check the grant or conflict.");
        }catch(RuntimeException unavailable){
            note.setText("YSuite capability host unavailable.");
        }
    }
}
