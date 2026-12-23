package com.yagay.ysuite.pilot;

/** Pure checks shared by already-scoped processes and the host's selective revocation. */
final class ScopedResumeGate {
    static boolean wanted(String target,long now,ScopedDisplayLease font,YDiagResumeLease diag) {
        return font!=null && font.target().equals(target) && now>=font.issued() && now<font.expires()
            || diag!=null && diag.target().equals(target) && now>=diag.issued() && now<diag.expires();
    }

    static boolean cancelOnChange(String changed,String target,String extension,String legacy) {
        return changed==null || changed.equals(target) || changed.equals(extension) || changed.equals(legacy);
    }
    private ScopedResumeGate() {}
}
