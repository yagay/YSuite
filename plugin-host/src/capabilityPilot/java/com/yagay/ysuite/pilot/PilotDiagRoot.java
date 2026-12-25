package com.yagay.ysuite.pilot;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Called only by the private, confirmed host UI. No extension controls the shell operation. */
final class PilotDiagRoot {
    static YDiagSnapshot.Counts read(String target, int targetUid) throws IOException, InterruptedException {
        if (targetUid < 10000) throw new IllegalArgumentException("Application UID required");
        // Numeric UID is resolved by the host PackageManager; package labels never enter this command.
        return readFixed("/system/bin/ps -u " + targetUid + " -o PID,UID,NAME",
                output -> YDiagSnapshot.read(output,target,targetUid));
    }

    static YTaskSystemSummary.Result systemSummary() throws IOException, InterruptedException {
        return readFixed("/system/bin/sh -c 'printf \"CPU_BEFORE\\n\"; /system/bin/head -n 1 /proc/stat; "+
                "/system/bin/sleep 1 || exit 1; printf \"CPU_AFTER\\n\"; /system/bin/head -n 1 /proc/stat; "+
                "printf \"MEMORY\\n\"; exec /system/bin/cat /proc/meminfo'",YTaskSystemSummary::read);
    }

    private interface Read<T> { T parse(InputStream output) throws IOException; }
    private static <T> T readFixed(String operation,Read<T> parser) throws IOException, InterruptedException {
        var child = new ProcessBuilder("su", "-c",
                "[ \"$(/system/bin/id -u)\" = 0 ] && exec " + operation).redirectErrorStream(true).start();
        try (InputStream output = child.getInputStream()) {
            var task = new FutureTask<>(() -> parser.parse(output));
            var reader = new Thread(task, "ysuite-root-summary-read");
            reader.setDaemon(true);
            reader.start();
            long end = android.os.SystemClock.elapsedRealtime() + 12000;
            try {
                var counts = task.get(12, TimeUnit.SECONDS);
                long remaining = end - android.os.SystemClock.elapsedRealtime();
                if (remaining <= 0 || !child.waitFor(remaining, TimeUnit.MILLISECONDS) || child.exitValue() != 0)
                    throw new IOException("Root summary unavailable");
                return counts;
            } catch (TimeoutException | ExecutionException ex) {
                throw new IOException("Root summary unavailable", ex);
            } finally {
                task.cancel(true);
                if (child.isAlive()) child.destroyForcibly();
            }
        }
    }

    private PilotDiagRoot() {}
}
