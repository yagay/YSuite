package com.yagay.ysuite.pilot;

/** Avoid substituting metrics on rotation or across displays or compatibility modes. */
final class YParamFontMetricsGuard {
    record Geometry(int width,int height,int dpi,float density,float xdpi,float ydpi) {
        boolean compatible(Geometry other) {
            return other!=null&&width>0&&height>0&&dpi>0&&density>0&&Float.isFinite(density)&&
                    xdpi>0&&Float.isFinite(xdpi)&&ydpi>0&&Float.isFinite(ydpi)&&equals(other);
        }
    }
    private YParamFontMetricsGuard() {}
}
