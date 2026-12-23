package com.yagay.ysuite.pilot;

/** First host-owned YParam configuration port, limited to a synthetic display target. */
final class YParamTextScale {
    static final String ALPHA="com.yagay.ysuite.capabilityfixture.alpha";
    static final String RESOURCE="fixture.alpha.configuration.fontScale";
    static final String CAPABILITY="hook:yparam.textscale@1";
    private YParamTextScale(){}
    static int parse(Object input){
        if(!(input instanceof Integer))return -1;
        int pct=(Integer)input;
        return pct==0||(pct>=85&&pct<=160)?pct:-1;
    }
    static float scale(int pct){ return parse(pct)>0? pct/100f:0f; }
}
