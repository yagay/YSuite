package com.yagay.ysuite.plugins.hub;
import java.util.List;
public final class HubRulesTest {
    private static void eq(Object want, Object actual) {
        if (!java.util.Objects.equals(want, actual)) throw new AssertionError(want + " != " + actual);
    }
    public static void main(String[] args) {
        eq("yagay/ysuite", HubRules.repo("Yagay/YSuite"));
        eq(null, HubRules.repo("yagay/YSuite/actions"));
        eq(null, HubRules.repo("evil.net/yagay/YSuite"));
        var a = new HubRules.Artifact(1L,"alpha-arm64-debug",false);
        var b = new HubRules.Artifact(2L,"beta-arm64-debug",false);
        eq(a,HubRules.exact("alpha-arm64-debug",List.of(b,a)));
        eq(null,HubRules.exact("alpha-arm64-debug",List.of(b)));
        eq(null,HubRules.exact("alpha-arm64-debug",List.of(a,new HubRules.Artifact(3,"alpha-arm64-debug",false))));
        eq(null,HubRules.exact("alpha-arm64-debug",List.of(new HubRules.Artifact(3,"alpha-arm64-debug",true))));
        eq(false,HubRules.mayInstall("com.example.one","com.example.two",5,1,"key","key"));
        eq(false,HubRules.mayInstall("com.example.one","com.example.one",1,5,"key","key"));
        eq(false,HubRules.mayInstall("com.example.one","com.example.one",5,4,"key","different"));
        eq(false,HubRules.mayInstall("com.example.one","com.example.one",5,0,"key",""));
        eq(true,HubRules.mayInstall("com.example.one","com.example.one",5,4,"key","key"));
        eq(false,HubRules.chat("https://chatgpt.com.evil.test/c/123"));
        eq(true,HubRules.chat("https://chatgpt.com/c/6b2982ae-23d4-83eb-8cd9-16d61d2b0707"));
        eq(true,HubRules.trustedRun("yagay/ysuite","Yagay/YSuite","main","main","push","success"));
        eq(false,HubRules.trustedRun("yagay/ysuite","someone/ysuite","main","main","push","success"));
        eq(false,HubRules.trustedRun("yagay/ysuite","Yagay/YSuite","main","main","pull_request_target","success"));
        eq(false,HubRules.trustedRun("yagay/ysuite","Yagay/YSuite","main","test","push","success"));
        eq("https://chatgpt.com/c/6b2982ae-23d4-83eb-8cd9-16d61d2b0707",HubRules.canonicalChat("https://chatgpt.com/c/6b2982ae-23d4-83eb-8cd9-16d61d2b0707/?from=history#section"));
        eq(null,HubRules.canonicalChat("https://chatgpt.com@elsewhere.test/c/6b2982ae-23d4-83eb-8cd9-16d61d2b0707"));
        eq("Iv1.ab1112223334445c",HubRules.clientId(" Iv1.ab1112223334445c "));
        eq("Iv23abcdefghijklmnop",HubRules.clientId("Iv23abcdefghijklmnop"));
        eq(null,HubRules.clientId(""));
        eq(null,HubRules.clientId("ghp_not-an-application-id"));
        eq(null,HubRules.clientId("0123456789abcdef0123456789abcdef01234567"));
        eq(null,HubRules.clientId("Iv1.ab1112223334445c\""));
        var rows = new java.util.ArrayList<HubRules.IndexedArtifact>();
        for (int i = 1; i <= 65; i++)
            rows.add(new HubRules.IndexedArtifact(i, 200+i,"other-arm64-debug",false,"main",3,3,"2026-12-22T21:18:19Z"));
        rows.add(new HubRules.IndexedArtifact(101,301,"alpha-arm64-debug",false,"main",3,4,"2026-12-22T21:42:00Z"));
        rows.add(new HubRules.IndexedArtifact(102,302,"alpha-arm64-debug",true,"main",3,3,"2026-12-22T21:43:00Z"));
        rows.add(new HubRules.IndexedArtifact(103,303,"alpha-arm64-debug",false,"rewrite",3,3,"2026-12-22T21:44:00Z"));
        rows.add(new HubRules.IndexedArtifact(104,304,"alpha-arm64-debug",false,"main",3,3,"2026-12-22T21:18:19Z"));
        rows.add(new HubRules.IndexedArtifact(105,305,"alpha-arm64-debug",false,"main",3,3,"2026-12-22T21:31:15Z"));
        eq(List.of(305L,304L),HubRules.artifactRuns("alpha-arm64-debug","main",rows));
        eq(true,HubRules.downloadableRun(12,12,"yagay/ysuite","Yagay/YSuite","main","main","push","success"));
        eq(false,HubRules.downloadableRun(12,13,"yagay/ysuite","Yagay/YSuite","main","main","push","success"));
        eq(false,HubRules.downloadableRun(12,12,"yagay/ysuite","Yagay/YSuite","main","main","push","queued"));
        String one = HubRules.downloadSlot("a/b","com.app.one","build.yml","main","alpha");
        eq(false,one.equals(HubRules.downloadSlot("a/b","com.app.two","build.yml","main","alpha")));
        eq(false,one.equals(HubRules.downloadSlot("a/b","com.app.one","build.yml","test","alpha")));
        eq(false,one.equals(HubRules.downloadSlot("a/b","com.app.one","other.yml","main","alpha")));
        eq(false,one.equals(HubRules.downloadSlot("a/b","com.app.one","build.yml","main","beta")));
        System.out.println("Hub rules: mixed artifacts, package, downgrade, signer and chat URL checks passed");
    }
}
