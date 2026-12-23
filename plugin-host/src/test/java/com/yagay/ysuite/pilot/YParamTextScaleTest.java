package com.yagay.ysuite.pilot;
public final class YParamTextScaleTest {
    private static void test(boolean ok) { if(!ok)throw new AssertionError(); }
    public static void main(String[] args) {
        test(YParamTextScale.parse(130)==130 && YParamTextScale.parse(0)==0);
        test(YParamTextScale.parse("130")==-1 && YParamTextScale.parse(200)==-1 && YParamTextScale.parse(-10)==-1);
        test(YParamTextScale.scale(130)==1.3f && YParamTextScale.scale(0)==0f);
        test(YParamTextScale.ALPHA.equals("com.yagay.ysuite.capabilityfixture.alpha"));
        System.out.println("YParam typed font scale: bounded inputs, reset, and fixed test target");
    }
}
