package com.yagay.YNFC.xposed;

/** Adapted from the original lifecycle eligibility policy. Epoch changes invalidate
 * earlier RF evidence. This port only permits subsequent natural OEM writes and
 * does not synthesize native controller commands. */
final class OwnNciLifecyclePolicy {
    private OwnNciLifecyclePolicy() {}
    static final long OEM_INIT_SETTLE_MS=1800L;
    static long remainingSettleMs(long readyAt,long now){
        if(readyAt<=0)return 0;return Math.max(0L,OEM_INIT_SETTLE_MS-Math.max(0L,now-readyAt));
    }
    static boolean sameDesiredCommand(String expectedGeneration,String currentGeneration,String expectedUid,String currentUid,long expectedEpoch,long currentEpoch){
        return expectedGeneration!=null&&expectedGeneration.equals(currentGeneration)&&expectedUid!=null&&expectedUid.equalsIgnoreCase(currentUid)&&expectedEpoch==currentEpoch;
    }
    static boolean fresh(long writeEpoch,long currentEpoch){return writeEpoch>0&&writeEpoch==currentEpoch;}
}
