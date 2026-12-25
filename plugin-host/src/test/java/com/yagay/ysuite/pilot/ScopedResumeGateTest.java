package com.yagay.ysuite.pilot;
public final class ScopedResumeGateTest {
    private static void expect(boolean ok) { if(!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        var target="org.example.notes";
        var font=ScopedDisplayLease.issue(target,130,8,42);
        var diag=YDiagResumeLease.issue(target,8,42);
        expect(!ScopedResumeGate.wanted(target,42,null,null));
        expect(ScopedResumeGate.wanted(target,42,font,null));
        expect(ScopedResumeGate.wanted(target,42,null,diag));
        expect(ScopedResumeGate.wanted(target,42,font,diag));
        expect(!ScopedResumeGate.wanted(target,41,font,diag));
        expect(!ScopedResumeGate.wanted(target,120_042,font,diag));
        expect(!ScopedResumeGate.wanted("org.example.other",42,font,diag));
        expect(!ScopedResumeGate.wanted(target,43,null,null));
        expect(ScopedResumeGate.cancelOnChange("com.example.extension",target,"com.example.extension","com.example.legacy"));
        expect(ScopedResumeGate.cancelOnChange("com.example.legacy",target,"com.example.extension","com.example.legacy"));
        expect(ScopedResumeGate.cancelOnChange(target,target,"com.example.extension","com.example.legacy"));
        expect(!ScopedResumeGate.cancelOnChange("org.example.other",target,"com.example.extension","com.example.legacy"));
        expect(ScopedResumeGate.cancelOnChange(null,target,"com.example.extension","com.example.legacy"));
        System.out.println("An already-running scoped process can activate from a late valid lease only");
    }
}
