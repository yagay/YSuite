package com.yagay.ysuite.plugins.hub;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class HubRules {
    private static final Pattern REPO = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9-]{0,38}/[a-zA-Z0-9_.-]{1,100}");
    private static final Pattern APK = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final Pattern WORKFLOW = Pattern.compile("(?:[0-9]{1,20}|[A-Za-z0-9_.-]{1,120}\\.ya?ml)");
    private static final Pattern ARTIFACT = Pattern.compile("[A-Za-z0-9_. -]{1,180}");
    private HubRules() {}
    public record Artifact(long id, String name, boolean expired) {}
    public static String repo(String raw) {
        if (raw == null || !REPO.matcher(raw).matches()) return null;
        String name = raw.substring(raw.indexOf('/') + 1);
        return name.equals(".") || name.equals("..") ? null : raw.toLowerCase(Locale.ROOT);
    }
    public static boolean target(String pkg, String workflow, String branch, String artifact) {
        return APK.matcher(pkg).matches() && WORKFLOW.matcher(workflow).matches()
                && branch.length() <= 180 && !branch.isBlank()
                && ARTIFACT.matcher(artifact).matches() && !artifact.isBlank();
    }
    public static Artifact exact(String name, List<Artifact> artifacts) {
        Artifact found = null;
        for (Artifact item : artifacts) {
            if (!item.expired && item.id > 0 && name.equals(item.name)) {
                if (found != null) return null;
                found = item;
            }
        }
        return found;
    }
    public static boolean mayInstall(String expected, String actual, long version, long minimum,
                                     String signer, String trusted) {
        return expected.equals(actual) && version > 0 && version >= minimum
                && !signer.isEmpty() && signer.equals(trusted);
    }
    public static boolean chat(String raw) {
        if (raw == null || raw.length() > 2048) return false;
        try {
            URI uri = URI.create(raw);
            String path = uri.getRawPath();
            return "https".equals(uri.getScheme()) && "chatgpt.com".equalsIgnoreCase(uri.getHost())
                    && uri.getRawUserInfo() == null && uri.getPort() == -1 && uri.getRawQuery() == null
                    && uri.getRawFragment() == null && path != null
                    && path.matches("/(?:c/[0-9a-fA-F-]{36}|g/g-p-[A-Za-z0-9_-]{2,160}(?:/c/[0-9a-fA-F-]{36}|/project)?)");
        } catch (IllegalArgumentException e) { return false; }
    }
}
