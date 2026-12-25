package com.yagay.ysuite.pilot;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Aggregate system card only; no per-app process information. */
final class YTaskSystemSummary {
    record Result(YTaskMemory.Usage memory,int cpuPercent) {}
    private YTaskSystemSummary() {}

    static Result read(InputStream source) throws IOException {
        var input=new BufferedInputStream(source);
        require(input,"CPU_BEFORE");
        var before=sample(input,"CPU_AFTER");
        var after=sample(input,"MEMORY");
        return new Result(YTaskMemory.read(input),percent(before,after));
    }

    // Empty or malformed CPU text is unavailable; section markers must still be valid.
    private static String sample(InputStream in,String next) throws IOException {
        String line=line(in);
        if(next.equals(line))return "";
        require(in,next);
        return line;
    }

    private static void require(InputStream in,String expected) throws IOException {
        if(!expected.equals(line(in)))throw new IOException("Unexpected system summary section");
    }

    private static String line(InputStream in) throws IOException {
        byte[] bytes=new byte[512];
        int count=0;
        for(int b;(b=in.read())>=0;){
            if(b=='\n')return count<=bytes.length?new String(bytes,0,count,StandardCharsets.US_ASCII):"";
            if(count<bytes.length)bytes[count]=(byte)b;
            if(++count>2048)throw new IOException("Unexpectedly large system summary header");
        }
        throw new IOException("Incomplete system summary");
    }

    private static int percent(String first,String second){
        var before=counters(first);
        var after=counters(second);
        if(before==null||after==null)return -1;
        long total=0,busy=0;
        for(int i=0;i<8;i++){
            long delta=after[i]-before[i];
            if(delta<0)return -1; // Includes iowait regressions and reset counters.
            total+=delta;
            if(i!=3&&i!=4)busy+=delta;
        }
        return total>0?(int)(100*busy/total):-1;
    }

    private static long[] counters(String row){
        String[] fields=row.trim().split("\\s+");
        if(fields.length<9||!fields[0].equals("cpu"))return null;
        var counters=new long[8];
        for(int i=0;i<8;i++){
            if(!fields[i+1].matches("[0-9]{1,16}"))return null;
            counters[i]=Long.parseLong(fields[i+1]);
        }
        return counters;
    }
}
