package com.yagay.ysuite.dynamic;
import java.util.*;
/** Balanced contiguous ranges, ported from original YDownloadEngine.splitIntoChunks. Generic host transport. */
final class TransferRanges {
    record Range(long start,long end){long length(){return end-start+1;}}
    static List<Range> split(long total,int count){
        if(total<=0)throw new IllegalArgumentException("total");
        int actual=(int)Math.min(Math.max(1,Math.min(16,count)),total);
        long base=total/actual,remainder=total%actual,start=0;
        var ranges=new ArrayList<Range>();
        for(int i=0;i<actual;i++){long size=base+(i<remainder?1:0);ranges.add(new Range(start,start+size-1));start+=size;}
        return List.copyOf(ranges);
    }
}
