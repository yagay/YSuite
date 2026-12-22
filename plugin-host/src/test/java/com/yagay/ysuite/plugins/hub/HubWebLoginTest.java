package com.yagay.ysuite.plugins.hub;

import java.net.InetAddress;
import java.net.Socket;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class HubWebLoginTest {
    private static void check(boolean ok,String detail) {
        if (!ok) throw new AssertionError(detail);
    }
    private static int callback(HubWebLogin login,String path) throws Exception {
        var conn=(HttpURLConnection) URI.create("http://127.0.0.1:"+login.port()+path).toURL().openConnection();
        conn.setConnectTimeout(1500); conn.setReadTimeout(2500);
        try { return conn.getResponseCode(); } finally { conn.disconnect(); }
    }
    public static void main(String[] args) throws Exception {
        var worker=Executors.newSingleThreadExecutor();
        try (var login=HubWebLogin.open(0)) {
            check(login.redirect().equals("http://127.0.0.1:"+login.port()+"/oauth/callback"),"loopback redirect");
            check(login.verifier().matches("[A-Za-z0-9_-]{43}"),"RFC 7636 verifier");
            check(login.challenge().matches("[A-Za-z0-9_-]{43}"),"S256 challenge");
            check(!login.state().equals(login.verifier()),"state has its own entropy");
            var result=worker.submit(() -> login.await(4000));
            check(callback(login,"/oauth/callback?state=bad&code=first")==400,"unmatched state");
            check(callback(login,"/other?state="+login.state()+"&code=first")==400,"unexpected path");
            check(callback(login,"/oauth/callback?state="+login.state()+"&code=a&code=b")==400,"duplicate parameters");
            try (var socket=new Socket(InetAddress.getByName("127.0.0.1"),login.port())) {
                socket.setSoTimeout(2000);
                socket.getOutputStream().write(("GET /oauth/callback?state="+login.state()+"&code=first HTTP/1.1\r\nHost: bad.example\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                var r=new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(),StandardCharsets.US_ASCII));
                check(r.readLine().contains("400"),"wrong host");
            }
            check(!result.isDone(),"invalid callbacks must not consume the session");
            check(callback(login,"/oauth/callback?state="+login.state()+"&code=valid-code")==200,"valid callback");
            check("valid-code".equals(result.get(2,TimeUnit.SECONDS).code()),"return code to app");
        } finally { worker.shutdownNow(); }
        var redirectWorker=Executors.newSingleThreadExecutor();
        try(var login=HubWebLogin.open(0)) {
            var armed=new java.util.concurrent.atomic.AtomicBoolean();
            var result=redirectWorker.submit(() -> login.await(4000,() -> armed.set(true)));
            var conn=(HttpURLConnection) URI.create(login.redirect()+"?state="+login.state()+"&code=private-code").toURL().openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setReadTimeout(2000);
            check(conn.getResponseCode()==303 && armed.get(),"private return armed before redirect");
            String route=conn.getHeaderField("Location");
            check(("ysuite-private-github://oauth/complete?return_key="+login.returnNonce()).equals(route),"return nonce only");
            check(!route.contains(login.state()) && !route.contains("private-code"),"redirect must not expose OAuth code");
            conn.disconnect();
            check("private-code".equals(result.get(2,TimeUnit.SECONDS).code()),"result stays in app");
        } finally { redirectWorker.shutdownNow(); }
        var cancelled=Executors.newSingleThreadExecutor();
        try (var login=HubWebLogin.open(0)) {
            var result=cancelled.submit(() -> login.await(5000));
            login.close();
            check(result.get(2,TimeUnit.SECONDS).code()==null,"close unblocks wait");
        } finally { cancelled.shutdownNow(); }
        try (var login=HubWebLogin.open(0)) {
            check("timeout".equals(login.await(25).error()),"timeout");
        }
        System.out.println("GitHub web login: loopback, PKCE, state, host, duplicate callback and cancellation checks passed");
    }
}
