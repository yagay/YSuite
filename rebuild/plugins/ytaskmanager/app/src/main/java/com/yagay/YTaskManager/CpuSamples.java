package com.yagay.YTaskManager;
import java.util.*;
/** Java port of main ProcessCpuEstimator and proc stat accounting. Never fabricates 0%. */
final class CpuSamples {
    private record Tick(long start,long total,long time){}
    private final Map<Integer,Tick> baseline=new HashMap<>();
    private long hz,previousTime;
    private record Row(int pid,Double usage){}
    synchronized String compact(String text,long at){
        String[] lines=text.split("\\R");
        long clock=0;
        if(lines.length>0&&lines[0].startsWith("HZ|"))try{clock=Long.parseLong(lines[0].substring(3).trim());}catch(NumberFormatException ignored){}
        if(clock<=0)return "CLK_TCK 不可读取";
        if(clock!=hz||at<previousTime)baseline.clear();hz=clock;previousTime=at;
        List<Row> rows=new ArrayList<>();boolean limited=false;
        for(int i=1;i<lines.length;i++){
            if(lines[i].equals("LIMIT|512")){limited=true;continue;}
            String[] f=lines[i].split("\\|",-1);
            if(f.length!=5||!f[0].equals("P"))continue;
            try{
                int pid=Integer.parseInt(f[1]);long start=Long.parseLong(f[2]),total=Math.addExact(Long.parseLong(f[3]),Long.parseLong(f[4]));
                if(pid<=0||start<0||total<0)continue;
                Tick last=baseline.put(pid,new Tick(start,total,at));long elapsed=last==null?0:at-last.time;
                Double value=last!=null&&start==last.start&&total>=last.total&&elapsed>=100&&elapsed<=60000?(total-last.total)*100000.0/(hz*(double)elapsed):null;
                rows.add(new Row(pid,value));
            }catch(NumberFormatException|ArithmeticException ignored){}
        }
        baseline.entrySet().removeIf(e->at-e.getValue().time>60000||e.getValue().time>at);
        rows.sort(Comparator.comparing(Row::usage,Comparator.nullsLast(Comparator.reverseOrder())).thenComparingInt(Row::pid));
        StringBuilder out=new StringBuilder("已采样 "+rows.size()+" 个进程"+(limited?"（最多512个，结果可能不完整）":"")+"\n");
        for(Row r:rows)out.append(r.pid()).append(" · ").append(r.usage()==null?"等待有效采样":String.format(Locale.ROOT,"%.1f%%",r.usage())).append('\n');
        return out.toString();
    }
    synchronized String sample(String text,long at){
        String[] lines=text.split("\\R");long clock=0;
        if(lines.length>0&&lines[0].startsWith("HZ|"))try{clock=Long.parseLong(lines[0].substring(3).trim());}catch(NumberFormatException ignored){}
        if(clock<=0)return "CLK_TCK 不可读取";
        if(clock!=hz||at<previousTime)baseline.clear();hz=clock;previousTime=at;
        StringBuilder out=new StringBuilder();
        for(int i=1;i<lines.length;i++)try{
            String line=lines[i];int left=line.indexOf('('),right=line.lastIndexOf(')');
            if(left<=0||right<=left)continue;
            int pid=Integer.parseInt(line.substring(0,left).trim());
            String[] fields=line.substring(right+1).trim().split("\\s+");if(fields.length<20)continue;
            long start=Long.parseLong(fields[19]),total=Math.addExact(Long.parseLong(fields[11]),Long.parseLong(fields[12]));
            if(start<0||total<0)continue;
            Tick last=baseline.put(pid,new Tick(start,total,at));long elapsed=last==null?0:at-last.time;
            out.append(pid).append(" · ");
            if(last!=null&&start==last.start&&total>=last.total&&elapsed>=100&&elapsed<=60000)
                out.append(String.format(Locale.ROOT,"%.1f%%",(total-last.total)*100000.0/(hz*(double)elapsed)));
            else out.append("等待有效的第二次采样");
            out.append('\n');
        }catch(NumberFormatException|ArithmeticException ignored){}
        baseline.entrySet().removeIf(e->at-e.getValue().time>60000||e.getValue().time>at);
        return out.length()==0?"没有可读取的进程计数器":out.toString();
    }
}
