package com.yagay.ysuite.dynamic;

import android.content.Context;
import org.json.*;
import java.util.*;

/** Root-only, read-only UID accounting. Based on main NetworkRepository's explicit UID-map and qtaguid probes.
 * No device-total substitution; the consumer resets its baseline whenever the accounting source changes. */
final class UidNetwork {
    private static final String MAP_FILTER="awk '/mAppUidStatsMap/{map=1;next} map && /^[[:space:]]*$/ && seen{exit} map && seen && /^[[:space:]]*[A-Za-z_].*:/{exit} map && $1 ~ /^[0-9]+[:,]?$/ && $2 ~ /^[0-9]+,?$/ && $4 ~ /^[0-9]+,?$/ && NF>=5 {gsub(/[:,]/,\"\",$1);gsub(/,/,\"\",$2);gsub(/,/,\"\",$4); if(++n>512){print \"LIMIT\";exit} print $1 \"|\" $2 \"|\" $4;seen=1}'";
    private static final String QTAG="awk 'NR==1 {if($3!=\"acct_tag_hex\" || $4!=\"uid_tag_int\" || $6!=\"rx_bytes\" || $8!=\"tx_bytes\") exit 2; next} $3==\"0x0\" && $4 ~ /^[0-9]+$/ && $6 ~ /^[0-9]+$/ && $8 ~ /^[0-9]+$/ {if(++n>600){print \"LIMIT\";exit} print $4 \"|\" $6 \"|\" $8}' /proc/net/xt_qtaguid/stats";
    private record Counter(long rx,long tx){}
    static HostOperations.Result read(Context context){
        String[] names={"netstats-eBPF","connectivity-eBPF","netd-eBPF","qtaguid"};
        String[] scripts={"dumpsys netstats 2>/dev/null | "+MAP_FILTER,"dumpsys connectivity trafficcontroller 2>/dev/null | "+MAP_FILTER,"dumpsys netd trafficcontroller 2>/dev/null | "+MAP_FILTER,QTAG};
        for(int i=0;i<scripts.length;i++){
            var r=HostOperations.rootStrict(scripts[i]);if("DENIED".equals(r.status()))return r;if(!"COMPLETED".equals(r.status()))continue;
            try{
                Map<Integer,Counter> counters=new TreeMap<>();boolean limited=false;
                for(String line:r.payload().split("\\R")){
                    if(line.equals("LIMIT")){limited=true;break;}
                    String[] f=line.split("\\|",-1);if(f.length!=3)continue;
                    int uid=Integer.parseInt(f[0]);long rx=Long.parseLong(f[1]),tx=Long.parseLong(f[2]);if(uid<0||rx<0||tx<0)continue;
                    Counter old=counters.get(uid);if(old!=null){if(i!=3)throw new IllegalArgumentException("duplicate UID");rx=Math.addExact(rx,old.rx);tx=Math.addExact(tx,old.tx);}counters.put(uid,new Counter(rx,tx));
                }
                // Partial qtaguid rows can omit interfaces for the same UID; reject rather than undercount.
                if(limited||counters.isEmpty())continue;
                JSONArray rows=new JSONArray();
                for(var e:counters.entrySet()){
                    String[] packages=context.getPackageManager().getPackagesForUid(e.getKey());
                    String identity="";if(packages!=null){Arrays.sort(packages);identity=String.join(",",packages);if(identity.length()>180)identity="shared UID (package list too long)";}
                    rows.put(new JSONObject().put("uid",e.getKey()).put("rx",e.getValue().rx).put("tx",e.getValue().tx).put("packages",identity));
                }
                String payload=new JSONObject().put("backend",names[i]).put("rows",rows).toString();
                if(payload.length()>90000)return new HostOperations.Result("UID_RESULT_LIMIT","");
                return new HostOperations.Result("COMPLETED",payload);
            }catch(Exception ignored){}
        }
        return new HostOperations.Result("UID_COUNTERS_UNAVAILABLE","");
    }
}
