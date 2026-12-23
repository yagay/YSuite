package com.yagay.ysuite.pilot;

/** One user-authorized, time-limited YDiag activity resume observation in the app's main process. */
record YDiagResumeLease(String target, int boot, long issued, long expires) {
    static final String CAPABILITY = "hook:ydiag.activity-resume@1";
    static final String PREFS = "ycommon.hosted.diag";
    static final String KEY = "resume.v1";

    static YDiagResumeLease issue(String target, int boot, long now) {
        if (!ScopedDisplayLease.validTarget(target) || boot < 0 || now < 0 ||
                now > Long.MAX_VALUE - ScopedDisplayLease.TTL) return null;
        return new YDiagResumeLease(target, boot, now, now + ScopedDisplayLease.TTL);
    }
    String encode() { return target + ";" + boot + ";" + issued + ";" + expires; }
    static YDiagResumeLease decode(String value) {
        if (value == null || value.length() > 300) return null;
        String[] parts = value.split(";", -1);
        if (parts.length != 4) return null;
        try {
            var lease = issue(parts[0], Integer.parseInt(parts[1]), Long.parseLong(parts[2]));
            return lease != null && Long.parseLong(parts[3]) == lease.expires ? lease : null;
        } catch (NumberFormatException invalid) { return null; }
    }
    boolean active(String packageName, int bootCount, long now) {
        return target.equals(packageName) && boot == bootCount && now >= issued && now < expires;
    }

    static final class Evidence {
        private YDiagResumeLease lastLease;
        private long last;
        private int count;

        synchronized int mark(YDiagResumeLease lease, long now) {
            if (!lease.equals(lastLease)) {
                lastLease = lease;
                count = 0;
            }
            if (count >= 10 || count > 0 && now - last < 2000) return 0;
            last = now;
            return ++count;
        }
    }
}
