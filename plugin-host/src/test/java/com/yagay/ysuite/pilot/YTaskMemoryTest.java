package com.yagay.ysuite.pilot;
import java.io.*;
import java.nio.charset.StandardCharsets;
public final class YTaskMemoryTest {
    private static YTaskMemory.Usage read(String input) throws IOException {
        return YTaskMemory.read(new ByteArrayInputStream(input.getBytes(StandardCharsets.US_ASCII)));
    }
    public static void main(String[] args) throws Exception {
        var x=read("MemTotal: 8192 kB\nMemAvailable: 4096 kB\nSwapTotal: 2048 kB\nSwapFree: 1024 kB\nIgnored: 123 kB\n");
        if(x.ramTotalKiB()!=8192||x.ramUsedKiB()!=4096||x.swapUsedKiB()!=1024)
            throw new AssertionError(x);
        for(String invalid:new String[]{
            "MemTotal: 4096 kB\nMemAvailable: 5000 kB\n",
            "MemTotal: 4096 kB\nMemAvailable: 500 kB\nMemAvailable: 1000 kB\n",
            "MemTotal: 900 kB\n",
            "MemTotal: 4096 kB\nMemAvailable: 200 kB\nSwapFree: 12 kB\n",
            "MemTotal: 5 bytes\nMemAvailable: 3 kB\n",
            "MemTotal: 5 kB\nMemAvailable: 3 kB\n" + "x".repeat(17000)
        }) {
            try { read(invalid); throw new AssertionError("accepted malformed snapshot"); }
            catch (IOException expected) {}
        }
    }
}
