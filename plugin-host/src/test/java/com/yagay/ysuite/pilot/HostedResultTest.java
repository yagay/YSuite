package com.yagay.ysuite.pilot;

public final class HostedResultTest {
    private static void yes(boolean ok){ if(!ok) throw new AssertionError(); }
    public static void main(String[] args){
        var cache=new HostedResult<String,Integer>();
        yes(cache.read("same",10)==null);
        cache.publish("same",42,20);
        yes(cache.read("same",19)==null);
        yes(cache.read("other-installation",20)==null);
        yes(cache.read("same",20).value()==42&&cache.read("same",20).expires()==60020);
        yes(cache.read("same",60019).value()==42);
        yes(cache.read("same",60020)==null);
        cache.publish("same",43,60021);
        yes(cache.read("same",60022).value()==43);
        cache.clear();
        yes(cache.read("same",60022)==null);
        cache.publish("same",42,Long.MAX_VALUE);
        yes(cache.read("same",Long.MAX_VALUE)==null);
        System.out.println("Hosted result is revision-bound, cancellable and expires in 60 seconds");
    }
}
