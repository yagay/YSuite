package com.yagay.YTaskManager;
import java.util.*;
import org.json.*;

/** Rates only for stable UIDs and the same accounting backend. Never invent zeros for inaccessible counters. */
final class UidSamples {
    private record Counter(long rx,long tx,String packages){}
    private record Rate(int uid,String packages,double rx,double tx){}
    private Map<Integer,Counter> previous=Map.of();private String backend="";private long time;
    synchronized String sample(String raw,long at){
        try{
            JSONObject message=new JSONObject(raw);String source=message.getString("backend");JSONArray rows=message.getJSONArray("rows");
            long elapsed=at-time;boolean comparable=backend.equals(source)&&elapsed>=100&&elapsed<=60000;
            Map<Integer,Counter> next=new HashMap<>();List<Rate> rates=new ArrayList<>();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);int uid=row.getInt("uid");long rx=row.getLong("rx"),tx=row.getLong("tx");String packages=row.getString("packages");
                if(uid<0||rx<0||tx<0||next.containsKey(uid))throw new IllegalArgumentException();
                next.put(uid,new Counter(rx,tx,packages));Counter old=previous.get(uid);
                if(comparable&&old!=null&&old.packages.equals(packages)&&rx>=old.rx&&tx>=old.tx)rates.add(new Rate(uid,packages,(rx-old.rx)*1000.0/elapsed/1024,(tx-old.tx)*1000.0/elapsed/1024));
            }
            previous=next;time=at;backend=source;
            rates.sort(Comparator.<Rate>comparingDouble(r->Math.max(r.rx(),r.tx())).reversed().thenComparingInt(Rate::uid));
            StringBuilder out=new StringBuilder(source+" · "+next.size()+" UIDs\n共享 UID 流量不可拆分到单个包\n");
            if(rates.isEmpty())return out+"等待下一次有效采样";
            for(Rate rate:rates)out.append(String.format(Locale.ROOT,"UID %d %s · ↓ %.1f ↑ %.1f KiB/s\n",rate.uid(),rate.packages(),rate.rx(),rate.tx()));
            return out.toString();
        }catch(Exception e){previous=Map.of();backend="";time=0;return "UID 计数器不可解析";}
    }
}
