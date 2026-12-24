package com.yagay.ysuite.pilot;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Set;

/** Minimal aggregate subset of the YTaskManager system summary. Never returns raw output. */
final class YTaskMemory {
    static final String CAPABILITY="root:ytaskmanager.system-summary@1";
    static final String PACKAGE="com.yagay.YTaskManager.hostedtest";
    static final String LEGACY="com.yagay.YTaskManager";
    private static final Set<String> KEYS=Set.of("MemTotal","MemAvailable","SwapTotal","SwapFree");
    record Usage(long ramTotalKiB,long ramUsedKiB,long swapTotalKiB,long swapUsedKiB) {}
    private YTaskMemory() {}

    static Usage read(InputStream source) throws IOException {
        var out=new ByteArrayOutputStream();
        var buffer=new byte[1024];
        for(int count; (count=source.read(buffer))!=-1;) {
            if(count>16_384-out.size())throw new IOException("Memory summary too large");
            out.write(buffer,0,count);
        }
        byte[] bytes=out.toByteArray();
        if(bytes.length==0||bytes[bytes.length-1]!='\n')
            throw new IOException("Incomplete memory summary");
        var values=new HashMap<String,Long>();
        for(String row:new String(bytes,StandardCharsets.US_ASCII).split("\n")){
            int at=row.indexOf(':');
            if(at<0)continue;
            String key=row.substring(0,at);
            if(!KEYS.contains(key))continue;
            var fields=row.substring(at+1).trim().split("\\s+");
            if(fields.length!=2||!fields[1].equals("kB")||!fields[0].matches("[0-9]{1,12}"))
                throw new IOException("Invalid memory field");
            if(values.putIfAbsent(key,Long.parseLong(fields[0]))!=null)
                throw new IOException("Duplicate memory field");
        }
        long ram=values.getOrDefault("MemTotal",-1L),available=values.getOrDefault("MemAvailable",-1L);
        long swap=values.getOrDefault("SwapTotal",0L),free=values.getOrDefault("SwapFree",0L);
        if(ram<=0||available<0||available>ram||free>swap||
                values.containsKey("SwapTotal")!=values.containsKey("SwapFree"))
            throw new IOException("Invalid memory totals");
        return new Usage(ram,ram-available,swap,swap-free);
    }
}
