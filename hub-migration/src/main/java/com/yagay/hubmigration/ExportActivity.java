package com.yagay.hubmigration;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Standalone, offline, same-package export bridge. Only the original app signer can deploy it as an update. */
public final class ExportActivity extends Activity {
    private static final int EXPORT = 11;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        var root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32,32,32,32);
        var info = new TextView(this);
        info.setText("导出旧 YagaYHub 的 ChatGPT 绑定和列表偏好，再到 YSuite 导入。不会导出 GitHub 凭据、浏览器数据或下载权限。");
        root.addView(info);
        var button = new Button(this);
        button.setText("导出迁移文件");
        root.addView(button);
        setContentView(root);
        button.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .setType("application/json").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_TITLE, "YagaYHub-transfer.json"), EXPORT));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=EXPORT || result!=RESULT_OK || data==null || data.getData()==null) return;
        try {
            var bytes=exportData().toString().getBytes(StandardCharsets.UTF_8);
            if(bytes.length>1024*1024) throw new IllegalStateException("too large");
            try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null) throw new IllegalStateException("no output");
                out.write(bytes);
            }
            Toast.makeText(this,"已导出，在 YSuite 的「项目与构建 → 导入」选择该文件。",Toast.LENGTH_LONG).show();
        } catch(Exception e) {
            Toast.makeText(this,"导出失败，旧数据未修改。",Toast.LENGTH_LONG).show();
        }
    }
    private JSONObject exportData() throws Exception {
        SharedPreferences bindings=getSharedPreferences("chatgpt_bindings",MODE_PRIVATE);
        var raw=new JSONArray(bindings.getString("bindings_v2","[]"));
        var safe=new JSONArray();
        var seen=new HashSet<String>();
        for (int i=0;i<raw.length()&&safe.length()<500;i++) {
            var item=raw.optJSONObject(i);
            if(item!=null) add(safe,seen,item.optString("repoKey"),item.optString("url"),item.optString("title"),item.optLong("addedAt"));
        }
        for (var entry:bindings.getAll().entrySet()) {
            if (safe.length()>=500) break;
            String key=entry.getKey();
            if(key.endsWith(":url")&&entry.getValue() instanceof String value){
                String repo=key.substring(0,key.length()-4);
                add(safe,seen,repo,value,bindings.getString(repo+":title","ChatGPT"),0);
            }
        }
        // Read only these three allowlisted preference names, never credentials or arbitrary keys.
        var prefs=getSharedPreferences("github_secure",MODE_PRIVATE);
        return new JSONObject().put("format","yagayhub-transfer").put("schema",1).put("bindings",safe)
            .put("layout",prefs.getString("layout_mode","LIST"))
            .put("sort",prefs.getString("sort_mode","DEFAULT"))
            .put("ascending",prefs.getBoolean("sort_ascending",true));
    }
    private static void add(JSONArray out, HashSet<String> seen, String repo, String url, String title, long added) throws Exception {
        repo=repo.trim().toLowerCase(Locale.ROOT); url=url.trim();
        if(!repo.matches("[A-Za-z0-9-]{1,39}/[A-Za-z0-9_.-]{1,100}")||repo.endsWith("/.")||repo.endsWith("/..")||url.length()>2048) return;
        Uri uri=Uri.parse(url);
        if(!"https".equals(uri.getScheme())||uri.getEncodedUserInfo()!=null||uri.getPort()!=-1||
            !("chatgpt.com".equals(uri.getHost())||"chat.openai.com".equals(uri.getHost())) ||
            uri.getPath()==null||!uri.getPath().matches("/(?:g/[A-Za-z0-9_-]+/)?(?:c|share)/[A-Za-z0-9_-]+/?")||
            uri.getEncodedFragment()!=null||url.matches(".*\\s.*")||!seen.add(url))return;
        if(title==null||title.isEmpty())title="ChatGPT";
        out.put(new JSONObject().put("repoKey",repo).put("url",url).put("title",title.substring(0,Math.min(180,title.length()))).put("addedAt",added));
    }
}
