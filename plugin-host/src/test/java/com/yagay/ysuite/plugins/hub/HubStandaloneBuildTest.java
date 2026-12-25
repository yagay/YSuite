package com.yagay.ysuite.plugins.hub;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Objects;

public final class HubStandaloneBuildTest {
    private static final String LAUNCHER = "com.yagay.ysuite.standalone.StandaloneLauncherActivity";
    private static void eq(Object want, Object actual) {
        if (!Objects.equals(want, actual)) throw new AssertionError(want + " != " + actual);
    }
    public static void main(String[] args) throws Exception {
        var packages = new HashSet<String>();
        var artifacts = new HashSet<String>();
        for (String row : Files.readAllLines(Path.of(args[0]))) {
            if (row.isBlank() || row.startsWith("#")) continue;
            String[] fields = row.split("\t", -1);
            String id = fields[0], label = fields[1], pkg = fields[3];
            String artifact = label + "-debug-arm64-v8a";
            var old = HubRules.standaloneBuild(LAUNCHER,id,id,null,label,null);
            eq("yagay/ysuite",old.repo());
            eq("standalone.yml",old.workflow());
            eq("main",old.branch());
            eq(artifact,old.artifact());
            var fresh = HubRules.standaloneBuild(LAUNCHER,id,id,artifact,"Translated label","hardening/native-project-manager");
            eq(artifact,fresh.artifact());
            eq("hardening/native-project-manager",fresh.branch());
            eq(true,HubRules.target(pkg,fresh.workflow(),fresh.branch(),fresh.artifact()));
            eq(true,packages.add(pkg));
            eq(true,artifacts.add(fresh.artifact()));
        }
        eq(11,packages.size());
        eq(null,HubRules.standaloneBuild("com.example.Main", "ydiag","ydiag",null,"YDiag",null));
        eq(null,HubRules.standaloneBuild(LAUNCHER,"ydiag","yfloat",null,"YDiag",null));
        eq(null,HubRules.standaloneBuild(LAUNCHER,"ydiag","ydiag","YFloat-debug-arm64-v8a","YDiag",null));
        eq(null,HubRules.standaloneBuild(LAUNCHER,"ydiag","ydiag",null,"Diagnostic label",null));
        eq(null,HubRules.standaloneBuild(LAUNCHER,"ydiag","ydiag",null,"YDiag","bad branch"));
        System.out.println("All 11 legacy catalog entries have distinct package and artifact routes");
    }
}
