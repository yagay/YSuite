package com.yagay.ysuite.pilot;
public final class YParamFontMetricsGuardTest {
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }
    public static void main(String[] args) {
        var original = new YParamFontMetricsGuard.Geometry(1080,2400,440,2.75f,410f,420f);
        check(original.compatible(original));
        check(!original.compatible(new YParamFontMetricsGuard.Geometry(2400,1080,440,2.75f,410f,420f)));
        check(!original.compatible(new YParamFontMetricsGuard.Geometry(1080,2400,440,3f,410f,420f)));
        check(!original.compatible(new YParamFontMetricsGuard.Geometry(1080,2400,440,2.75f,410f,421f)));
        check(!new YParamFontMetricsGuard.Geometry(1080,2400,440,Float.NaN,410f,420f).compatible(original));
        check(!new YParamFontMetricsGuard.Geometry(0,2400,440,2.75f,410f,420f).compatible(original));
        System.out.println("YParam font metrics copies reject changes to geometry or physical density");
    }
}
