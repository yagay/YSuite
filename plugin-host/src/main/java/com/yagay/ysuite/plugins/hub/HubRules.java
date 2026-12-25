package com.yagay.ysuite.plugins.hub;

import java.net.URI;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.regex.Pattern;

public final class HubRules {
    private static final Pattern REPO = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9-]{0,38}/[a-zA-Z0-9_.-]{1,100}");
    private static final Pattern APK = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final Pattern WORKFLOW = Pattern.compile("(?:[0-9]{1,20}|[A-Za-z0-9_.-]{1,120}\\.ya?ml)");
    private static final Pattern ARTIFACT = Pattern.compile("[A-Za-z0-9_. -]{1,180}");
    private HubRules() {}
    public record Artifact(long id, String name, boolean expired) {}
    public record IndexedArtifact(long id, long runId, String name, boolean expired, String branch,
                                  long repositoryId, long headRepositoryId, String createdAt) {}
    public static List<Long> artifactRuns(String name, String branch, List<IndexedArtifact> index) {
        var eligible = new ArrayList<IndexedArtifact>();
        for (var item : index) {
            if (item.id > 0 && item.runId > 0 && !item.expired && name.equals(item.name)
                    && branch.equals(item.branch) && item.repositoryId > 0
                    && item.repositoryId == item.headRepositoryId) eligible.add(item);
        }
        // Repository artifacts may be ordered by ID rather than by creation time.
        eligible.sort(Comparator.comparing(IndexedArtifact::createdAt)
                .thenComparingLong(IndexedArtifact::id).reversed());
        var distinct = new LinkedHashSet<Long>();
        for (var item : eligible) distinct.add(item.runId);
        return List.copyOf(distinct);
    }
    public static boolean downloadableRun(long expectedWorkflow, long workflow, String expectedRepo, String sourceRepo,
                                          String expectedBranch, String branch, String event, String state) {
        return expectedWorkflow > 0 && expectedWorkflow == workflow
                && trustedRun(expectedRepo, sourceRepo, expectedBranch, branch, event, state);
    }
    public static String downloadSlot(String repo, String pkg, String workflow, String branch, String artifact) {
        var key = new StringBuilder("verified:");
        for (String field : List.of(repo, pkg, workflow, branch, artifact))
            key.append(field.length()).append(':').append(field);
        return key.toString();
    }
    public record StandaloneBuild(String repo, String workflow, String branch, String artifact) {}
    public static StandaloneBuild standaloneBuild(String entryClass, String id, String featureId, String artifact,
                                                  String label, String branch) {
        if (!"com.yagay.ysuite.standalone.StandaloneLauncherActivity".equals(entryClass)
                || id == null || !id.matches("[a-z][a-z0-9-]{0,63}") || !id.equals(featureId)) return null;
        String suffix = "-debug-arm64-v8a";
        if (artifact == null) artifact = label == null ? "" : label + suffix;
        if (!artifact.endsWith(suffix)
                || !artifact.substring(0, artifact.length() - suffix.length()).equalsIgnoreCase(id)
                || !ARTIFACT.matcher(artifact).matches()) return null;
        if (branch == null) branch = "main";
        if (!branch.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,179}") || branch.contains("..")) return null;
        // Routing only; APK identity and signing are still verified at download/install.
        return new StandaloneBuild("yagay/ysuite", "standalone.yml", branch, artifact);
    }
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
    /** Public GitHub App identifiers only; do not mistake a token or client secret for a build identifier. */
    public static String clientId(String raw) {
        if (raw == null) return null;
        String id = raw.trim();
        return id.matches("(?:Iv1[.][0-9a-fA-F]{16}|Iv23[A-Za-z0-9]{16})") ? id : null;
    }
    public static boolean trustedRun(String expectedRepo, String sourceRepo, String expectedBranch,
                                     String branch, String event, String state) {
        return "success".equals(state) && expectedRepo.equals(repo(sourceRepo))
                && expectedBranch.equals(branch) && List.of("push", "workflow_dispatch", "schedule", "release").contains(event);
    }
    public static boolean chat(String raw) { return canonicalChat(raw) != null; }
    public static String canonicalChat(String raw) {
        if (raw == null || raw.length() > 2048) return null;
        try {
            URI uri = URI.create(raw);
            String host = uri.getHost();
            String path = uri.getRawPath();
            if (!"https".equals(uri.getScheme()) ||
                    !("chatgpt.com".equalsIgnoreCase(host) || "chat.openai.com".equalsIgnoreCase(host))
                    || uri.getRawUserInfo() != null || uri.getPort() != -1 || path == null) return null;
            if (path.endsWith("/")) path = path.substring(0, path.length()-1);
            if (!path.matches("/(?:c/[0-9a-fA-F-]{36}|g/g-(?:p-)?[A-Za-z0-9_-]{2,160}(?:/c/[0-9a-fA-F-]{36}|/project)?)")) return null;
            // Drop query/fragment rather than preserving tracking or authorization parameters.
            return "https://chatgpt.com" + path;
        } catch (IllegalArgumentException e) { return null; }
    }
}
