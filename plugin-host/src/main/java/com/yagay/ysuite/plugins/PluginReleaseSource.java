package com.yagay.ysuite.plugins;

import android.content.Context;
import android.content.pm.PackageManager;
import com.yagay.common.sdk.plugin.YPluginRegistry;
import com.yagay.common.services.YGitHubUpdates;
import com.yagay.common.services.YHttpClient;
import com.yagay.common.services.YUpdatePolicy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Repository-local release routing, not an installed-plugin catalog. */
final class PluginReleaseSource {
    private PluginReleaseSource() {}
    static String prefix(Context context, YPluginRegistry.Plugin plugin, YPluginRegistry.Repository repo) {
        if (!repo.owner().equalsIgnoreCase("yagay") || !repo.name().equalsIgnoreCase("YSuite")) return null;
        String id=plugin.candidate().id();
        if (!id.matches("[a-z][a-z0-9-]{0,63}")) return null;
        try {
            var app=context.getPackageManager().getApplicationInfo(plugin.candidate().packageName(),PackageManager.GET_META_DATA);
            String value=app.metaData==null?null:app.metaData.getString("com.yagay.ysuite.RELEASE_TAG_PREFIX");
            return ("plugin/"+id+"/v").equals(value)?value:null;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { return null; }
    }
    static List<YUpdatePolicy.Release> fetch(YPluginRegistry.Repository repo,String prefix) throws IOException, JSONException {
        if(prefix==null) {
            // A shared repository without an explicit namespace is ambiguous.
            if(repo.owner().equalsIgnoreCase("yagay")&&repo.name().equalsIgnoreCase("YSuite")) throw new IOException("Missing release namespace");
            return YGitHubUpdates.fetch(repo.owner(),repo.name());
        }
        if (!prefix.matches("plugin/[a-z][a-z0-9-]{0,63}/v")) throw new IllegalArgumentException("release prefix");
        var http=new YHttpClient(Set.of("api.github.com"),10000,15000,4*1024*1024);
        YUpdatePolicy.Release newest=null;
        // Bounded scan: never report CURRENT from a truncated namespace search.
        for(int page=1;page<=10;page++){
            String base="https://api.github.com/repos/"+repo.owner()+"/"+repo.name();
            var response=http.execute(base+"/releases?per_page=30&page="+page,"GET",Map.of("Accept","application/vnd.github+json"),null);
            if(!response.successful())throw new IOException("release HTTP "+response.status());
            JSONArray rows=new JSONArray(new String(response.body(),StandardCharsets.UTF_8));
            if(rows.length()>30)throw new IOException("release page limit");
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                String tag=row.optString("tag_name","");
                if(row.optBoolean("draft")||row.optBoolean("prerelease")||!tag.startsWith(prefix))continue;
                YUpdatePolicy.Version version;
                try{version=YUpdatePolicy.Version.parse(tag.substring(prefix.length()));}catch(IllegalArgumentException ignored){continue;}
                if(newest!=null&&version.compareTo(newest.version())<=0)continue;
                String notes=row.optString("body","");
                if(notes.length()>32768)notes=notes.substring(0,32768);
                newest=new YUpdatePolicy.Release(version,false,null,null,notes,"https://github.com/"+repo.owner()+"/"+repo.name()+"/releases/tag/"+tag);
            }
            if(rows.length()<30 || response.headers().getOrDefault("Link",List.of()).stream().noneMatch(s->s.contains("rel=\"next\"")))return newest==null?List.of():List.of(newest);
        }
        throw new IOException("Release namespace scan limit");
    }
}
