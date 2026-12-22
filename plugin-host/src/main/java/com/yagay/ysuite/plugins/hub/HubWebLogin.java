package com.yagay.ysuite.plugins.hub;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** RFC 8252 loopback receiver. Only the browser can see its fixed page; no credential is echoed. */
public final class HubWebLogin implements AutoCloseable {
    private static final String PATH = "/oauth/callback";
    private static final String LOCAL = "127.0.0.1";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final ServerSocket server;
    private final int port;
    private final String state = randomToken();
    private final String verifier = randomToken();
    private final String returnNonce = randomToken();
    private final AtomicBoolean waiting = new AtomicBoolean(false);

    public record Result(String code, String error) {}

    private HubWebLogin(ServerSocket server) { this.server = server; this.port = server.getLocalPort(); }

    public static HubWebLogin open(int requestedPort) throws IOException {
        ServerSocket server = new ServerSocket();
        try {
            server.bind(new InetSocketAddress(InetAddress.getByName(LOCAL),requestedPort),4);
            return new HubWebLogin(server);
        } catch (IOException | RuntimeException e) {
            try { server.close(); } catch (IOException ignored) {}
            throw e;
        }
    }
    public int port() { return port; }
    public String redirect() { return "http://" + LOCAL + ":" + port + PATH; }
    public String state() { return state; }
    public String verifier() { return verifier; }
    public String returnNonce() { return returnNonce; }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    public String challenge() {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable",e); }
    }

    public Result await(long limitMs) throws IOException { return await(limitMs,null); }
    public Result await(long limitMs,Runnable armReturn) throws IOException {
        if (!waiting.compareAndSet(false,true)) throw new IllegalStateException("Authorization already waiting");
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(limitMs);
        try {
            while (!server.isClosed() && !Thread.currentThread().isInterrupted()) {
                long left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
                if (left <= 0) return new Result(null,"timeout");
                server.setSoTimeout((int) Math.min(500,left));
                try (Socket conn = server.accept()) {
                    conn.setSoTimeout((int) Math.min(650,Math.max(1,left)));
                    Result parsed;
                    try {
                        parsed = parse(conn.getInputStream(),end);
                    } catch (RuntimeException | IOException invalid) { parsed = null; }
                    String route = null;
                    if (parsed != null && armReturn != null) {
                        armReturn.run();
                        route = "ysuite-private-github://oauth/complete?return_key=" + returnNonce;
                    }
                    try { page(conn,parsed,route); } catch (IOException ignored) {}
                    if (parsed != null) return parsed;
                } catch (SocketTimeoutException ignored) { /* check deadline */ }
            }
            return new Result(null,"cancelled");
        } catch (SocketException ex) {
            if (server.isClosed()) return new Result(null,"cancelled");
            throw ex;
        } finally { close(); }
    }

    private Result parse(InputStream input,long end) throws IOException {
        String first = line(input,4096,end);
        if (first == null) return null;
        String[] request = first.split(" ",-1);
        if (request.length != 3 || !"GET".equals(request[0]) || !"HTTP/1.1".equals(request[2])) return null;
        URI target = URI.create(request[1]);
        if (target.isAbsolute() || target.getRawAuthority() != null || target.getRawFragment() != null ||
            !PATH.equals(target.getRawPath()) || target.getRawQuery() == null) return null;
        String host = null;
        boolean ended = false;
        for (int i = 0; i < 32; i++) {
            String h = line(input,2048,end);
            if (h == null) return null;
            if (h.isEmpty()) { ended = true; break; }
            int separator = h.indexOf(':');
            if (separator < 1) return null;
            String key = h.substring(0,separator).toLowerCase(Locale.ROOT);
            if ("host".equals(key)) {
                if (host != null) return null;
                host = h.substring(separator+1).trim();
            }
        }
        if (!ended || !(LOCAL + ":" + port).equals(host)) return null;

        Map<String,String> query = new HashMap<>();
        for (String pair : target.getRawQuery().split("&",-1)) {
            int sep = pair.indexOf('=');
            if (sep < 1) return null;
            String k = URLDecoder.decode(pair.substring(0,sep),"UTF-8");
            String v = URLDecoder.decode(pair.substring(sep+1),"UTF-8");
            if (query.putIfAbsent(k,v) != null) return null;
        }
        String got = query.get("state");
        if (got == null || !MessageDigest.isEqual(got.getBytes(StandardCharsets.UTF_8),state.getBytes(StandardCharsets.US_ASCII))) return null;
        String error = query.get("error");
        String code = query.get("code");
        if (error != null) return code == null ? new Result(null,"denied") : null;
        if (code == null || !code.matches("[A-Za-z0-9_-]{1,512}")) return null;
        return new Result(code,null);
    }

    private static String line(InputStream input,int max,long end) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i=0; i < max && System.nanoTime() < end; i++) {
            int b = input.read();
            if (b == -1) return null;
            if (b == '\n') {
                byte[] bytes = out.toByteArray();
                int n = bytes.length;
                if (n == 0 || bytes[n-1]!='\r') return null;
                return new String(bytes,0,n-1,StandardCharsets.US_ASCII);
            }
            if (b > 127 || (b < 32 && b != '\r' && b != '\t')) return null;
            out.write(b);
        }
        return null;
    }
    private static void page(Socket conn,Result parsed,String route) throws IOException {
        String msg = parsed == null ? "Invalid login callback." : parsed.code == null
                ? "Authorization was not granted. Return to YSuite." : "Browser step finished. Return to YSuite to check the result.";
        byte[] body = ("<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                + "<title>YSuite</title><p>" + msg + "</p>"
                + (route == null ? "" : "<a href='" + route + "'>Return to YSuite</a>") + "</html>").getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + (parsed==null?"400 Bad Request":route==null?"200 OK":"303 See Other")
                + (route==null ? "" : "\r\nLocation: "+route)
                + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length
                + "\r\nConnection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer"
                + "\r\nContent-Security-Policy: default-src 'none'; frame-ancestors 'none'\r\n\r\n";
        conn.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
        conn.getOutputStream().write(body);
        conn.getOutputStream().flush();
    }
    @Override public void close() throws IOException { server.close(); }
}
