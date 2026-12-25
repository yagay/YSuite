package com.yagay.ysuite.pilot;
public final class ScopedDisplayLeaseTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        var lease=ScopedDisplayLease.issue("org.example.reader",130,22,1000);
        check(lease!=null && ScopedDisplayLease.decode(lease.encode()).equals(lease));
        check(lease.percentFor("org.example.reader",22,1200)==130);
        check(lease.percentFor("org.example.other",22,1200)==0);
        check(lease.percentFor("org.example.reader",23,1200)==0);
        check(lease.percentFor("org.example.reader",22,999)==0);
        check(lease.percentFor("org.example.reader",22,lease.expires())==0);
        check(ScopedDisplayLease.issue("android",130,22,1000)==null);
        check(ScopedDisplayLease.issue("com.android.systemui",130,22,1000)==null);
        check(ScopedDisplayLease.issue("org.example.reader",130,-1,1000)==null);
        check(ScopedDisplayLease.decode("org.example.reader;130;22;1000;999999999")==null);
        check(ScopedDisplayLease.decode("org.example.reader;NaN;22;1000;1500")==null);
        System.out.println("Scoped display setting: only selected package, same boot, bounded expiry, no system targets");
    }
}
