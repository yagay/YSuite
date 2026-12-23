package com.yagay.ysuite.pilot;

import java.util.regex.Pattern;

/** Kernel boot-bound immutable rule; serialized as one bounded preference value. */
record ScopedDisplayLease(String target,int percent,int boot,long issued,long expires){
    static final String PREFS="ycommon.hosted.display";
    static final String KEY="fontScale.v1";
    static final long TTL=120_000;
    private static final Pattern PKG=Pattern.compile("[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z][a-zA-Z0-9_]*)+");
    static boolean validTarget(String pkg){
        return pkg!=null&&pkg.length()<=200&&PKG.matcher(pkg).matches()
                &&!pkg.startsWith("android.")&&!pkg.startsWith("com.android.")&&!pkg.startsWith("com.google.android.")
                &&!pkg.toLowerCase(java.util.Locale.ROOT).startsWith("com.yagay.");
    }
    static ScopedDisplayLease issue(String target,int percent,int boot,long now) {
        if(!validTarget(target)||YParamTextScale.parse(percent)<=0||boot<0||now<0||now>Long.MAX_VALUE-TTL)return null;
        return new ScopedDisplayLease(target,percent,boot,now,now+TTL);
    }
    String encode(){return target+";"+percent+";"+boot+";"+issued+";"+expires;}
    static ScopedDisplayLease decode(String value){
        if(value==null||value.length()>300)return null;
        var p=value.split(";",-1);
        if(p.length!=5)return null;
        try{
            var d=issue(p[0],Integer.parseInt(p[1]),Integer.parseInt(p[2]),Long.parseLong(p[3]));
            return d!=null&&Long.parseLong(p[4])==d.expires?d:null;
        }catch(NumberFormatException invalid){return null;}
    }
    int percentFor(String pkg,int bootCount,long now) {
        return target.equals(pkg)&&boot==bootCount&&now>=issued&&now<expires?percent:0;
    }
}
