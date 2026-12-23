package com.yagay.ysuite.pilot;

public final class YDiagResumeLeaseTest {
    private static void expect(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        var lease = YDiagResumeLease.issue("org.example.notes", 3, 50);
        expect(lease != null && lease.equals(YDiagResumeLease.decode(lease.encode())));
        expect(lease.active("org.example.notes", 3, 50));
        expect(!lease.active("org.example.notes", 3, 49));
        expect(!lease.active("org.example.notes", 3, 120_050));
        expect(!lease.active("org.example.notes", 4, 50));
        expect(!lease.active("org.example.notes2", 3, 50));
        expect(YDiagResumeLease.issue("com.android.systemui", 3, 50) == null);
        expect(YDiagResumeLease.decode("org.example.notes;3;50;120051") == null);
        expect(YDiagResumeLease.decode("org.example.notes;3;50;120050;extra") == null);
        expect(YDiagResumeLease.issue("org.example.notes", 3, Long.MAX_VALUE) == null);
        var evidence = new YDiagResumeLease.Evidence();
        for (int i=0;i<10;i++) {
            expect(evidence.mark(lease,50+i*2000)==i+1);
            expect(evidence.mark(lease,51+i*2000)==0);
        }
        expect(evidence.mark(lease,20_050)==0);
        expect(evidence.mark(YDiagResumeLease.issue("org.example.notes",3,21_000),21_000)==1);
        System.out.println("YDiag resume observation bounded by target, boot, two minutes and ten samples");
    }
}
