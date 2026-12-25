package com.yagay.ysuite.pilot;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
public final class YTaskSystemSummaryTest {
    private static YTaskSystemSummary.Result read(String first,String second) throws Exception {
        return YTaskSystemSummary.read(new ByteArrayInputStream((
                "CPU_BEFORE\n"+first+"\nCPU_AFTER\n"+second+"\nMEMORY\nMemTotal: 8192 kB\nMemAvailable: 4096 kB\n"
        ).getBytes(StandardCharsets.US_ASCII)));
    }
    private static void expect(boolean ok){ if(!ok)throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        String first="cpu 10 2 12 40 6 1 2 0 1000 2000";
        var sample=read(first,"cpu 12 3 14 48 7 1 3 0 2000 4000");
        expect(sample.cpuPercent()==40);
        expect(sample.memory().ramUsedKiB()==4096);
        expect(read(first,first).cpuPercent()==-1);
        expect(read(first,"cpu 12 3 14 48 5 1 3 0 2000 4000").cpuPercent()==-1);
        expect(read(first,"cpu0 12 3 14 48 7 1 3 0 2000 4000").cpuPercent()==-1);
        expect(read("",first).cpuPercent()==-1);
        expect(read(first,"x".repeat(600)).cpuPercent()==-1);
        expect(read(first,"cpu 10 2 12 41 6").cpuPercent()==-1);
        System.out.println("System summary rejects stale CPU counters and ignores guest counts already included");
    }
}
