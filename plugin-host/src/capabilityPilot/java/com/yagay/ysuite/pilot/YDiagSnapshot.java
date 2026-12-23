package com.yagay.ysuite.pilot;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;

/** Match YDiag's package/main and package:subprocess convention without retaining a process list. */
final class YDiagSnapshot {
    static final String CAPABILITY = "root:ydiag.process-summary@1";
    static final String PKG = "com.yagay.ydiag.hostedtest";
    static final String LEGACY = "com.yagay.ydiag";
    private static final int MAX_OUTPUT = 64 * 1024;
    record Counts(boolean mainRunning, int processes) {}

    static Counts read(InputStream source, String target, int uid) throws IOException {
        var input = new BufferedInputStream(source);
        var line = new StringBuilder();
        var pids = new HashSet<Integer>();
        boolean header = false, main = false;
        for (int n = 0; n <= MAX_OUTPUT; n++) {
            int b = input.read();
            if (b < 0) {
                if (!header || line.length() != 0) throw new IOException("Incomplete process summary");
                return new Counts(main, pids.size());
            }
            if (b != '\n') {
                if (line.length() >= 256) throw new IOException("Process summary line too long");
                line.append((char)b);
                continue;
            }
            var cols = line.toString().trim().split("\\s+", 3);
            line.setLength(0);
            if (!header) {
                if (cols.length != 3 || !cols[0].equals("PID") || !cols[1].equals("UID") || !cols[2].equals("NAME"))
                    throw new IOException("Unexpected process summary format");
                header = true;
                continue;
            }
            if (cols.length != 3) continue;
            try {
                int pid = Integer.parseInt(cols[0]);
                if (pid <= 0 || Integer.parseInt(cols[1]) != uid) continue;
                boolean primary = cols[2].equals(target);
                if (primary || cols[2].startsWith(target + ":") && cols[2].length() > target.length() + 1) {
                    pids.add(pid);
                    main |= primary;
                }
            } catch (NumberFormatException ignored) { /* Do not expose unexpected process lines. */ }
        }
        throw new IOException("Process summary too large");
    }

    private YDiagSnapshot() {}
}
