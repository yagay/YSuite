package com.yagay.YTaskManager;
import java.util.*;
/** Interval-based aggregate CPU and network accounting adapted from main repositories.
 * Missing or reset counters are unavailable, not fabricated zero usage. */
final class SystemSamples {
    private record Cpu(long total,long idle){}
    private record Net(long rx,long tx){}
    private Cpu cpu;private Map<String,Net> interfaces=Map.of();private long time;
    synchronized String sample(String raw,long at){
        Cpu next=null;Map<String,Net> nets=new TreeMap<>();Map<String,Long> mem=new HashMap<>();
        for(String line:raw.split("\\R"))try{
            if(line.startsWith("cpu ")){
                String[] a=line.trim().split("\\s+");if(a.length<5)continue;long total=0;
                // guest values are already included in user/nice; sum the first eight counters only.
                for(int i=1;i<Math.min(9,a.length);i++)total=Math.addExact(total,Long.parseLong(a[i]));
                long idle=Math.addExact(Long.parseLong(a[4]),a.length>5?Long.parseLong(a[5]):0);
                next=new Cpu(total,idle);
            } else if(line.contains(":")){
                String[] a=line.trim().split(":",2);String[] values=a[1].trim().split("\\s+");
                if(a[0].matches("[A-Za-z0-9_.-]+")&&values.length>=16)
                    nets.put(a[0],new Net(Long.parseLong(values[0]),Long.parseLong(values[8])));
                else if(a[0].matches("MemTotal|MemAvailable|SwapTotal|SwapFree")&&values.length>0)
                    mem.put(a[0],Long.parseLong(values[0]));
            }
        }catch(ArithmeticException|NumberFormatException ignored){}
        StringBuilder result=new StringBuilder();
        if(next!=null&&cpu!=null&&next.total>cpu.total&&next.idle>=cpu.idle&&next.idle-cpu.idle<=next.total-cpu.total)
            result.append(String.format(Locale.ROOT,"CPU %.1f%%\n",100.0*(next.total-cpu.total-next.idle+cpu.idle)/(next.total-cpu.total)));
        else result.append("CPU：等待有效采样\n");cpu=next;
        if(mem.containsKey("MemTotal")&&mem.containsKey("MemAvailable")){
            long total=mem.get("MemTotal"),available=mem.get("MemAvailable");if(total>0&&available>=0&&available<=total)result.append("RAM ").append((total-available)/1024).append(" / ").append(total/1024).append(" MiB\n");
        }
        long delta=at-time;
        for(var e:nets.entrySet()){
            if(e.getKey().equals("lo"))continue;
            Net n=e.getValue(),old=interfaces.get(e.getKey());
            result.append(e.getKey()).append(" · ");
            if(old!=null&&delta>=100&&delta<=60000&&n.rx>=old.rx&&n.tx>=old.tx)
                result.append(String.format(Locale.ROOT,"↓ %.1f KiB/s ↑ %.1f KiB/s", (n.rx-old.rx)*1000.0/delta/1024,(n.tx-old.tx)*1000.0/delta/1024));
            else result.append("等待有效采样");
            result.append('\n');
        }
        interfaces=nets;time=at;return result.toString();
    }
    // Main GpuRepository normalizes common vendor MHz/kHz/Hz conventions. Retain raw evidence.
    static long normalizedHz(long value){return value<10_000L?value*1_000_000L:value<10_000_000L?value*1_000L:value;}
    static String gpu(String raw){
        StringBuilder out=new StringBuilder();
        for(String line:raw.split("\\R"))try{
            int colon=line.indexOf(':');if(colon<0)continue;String path=line.substring(0,colon),value=line.substring(colon+1).trim();
            if(path.endsWith("/gpubusy")){
                String[] a=value.split("\\s+");if(a.length==2){long busy=Long.parseLong(a[0]),total=Long.parseLong(a[1]);if(total>0&&busy>=0&&busy<=total)out.append(String.format(Locale.ROOT,"GPU %.1f%%\n",busy*100.0/total));}
            }else if(path.endsWith("/load")&&value.matches("[0-9]{1,3}%?")){
                int n=Integer.parseInt(value.replace("%",""));if(n<=100)out.append(path).append(" · ").append(n).append("%\n");
            }else if(path.endsWith("_freq")){
                long n=Long.parseLong(value);if(n>0){long hz=normalizedHz(n);out.append(path).append(" · ").append(String.format(Locale.ROOT,"%.1f MHz (estimated unit; raw %d)\n",hz/1_000_000.0,n));}
            }
        }catch(NumberFormatException ignored){}
        return out.length()==0?"GPU 计数器不可用":out.toString();
    }
}
