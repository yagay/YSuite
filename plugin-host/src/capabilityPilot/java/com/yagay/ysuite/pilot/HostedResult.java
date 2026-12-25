package com.yagay.ysuite.pilot;

/** One bounded in-memory result, isolated to the exact approved installation revision. */
final class HostedResult<K,V> {
    static final long TTL_MS=60_000;
    record Snapshot<V>(V value,long expires) {}
    private record Entry<K,V>(K revision,V data,long issued) {}
    private Entry<K,V> entry;

    synchronized void publish(K revision,V data,long now) {
        entry=revision!=null&&data!=null&&now>=0&&now<=Long.MAX_VALUE-TTL_MS?
                new Entry<>(revision,data,now):null;
    }
    synchronized Snapshot<V> read(K revision,long now) {
        if(entry==null||now<entry.issued()||!entry.revision().equals(revision))return null;
        if(now-entry.issued()>=TTL_MS) {
            entry=null;
            return null;
        }
        return new Snapshot<>(entry.data(),entry.issued()+TTL_MS);
    }
    synchronized void clear() { entry=null; }
}
