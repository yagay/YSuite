package com.yagay.suite.capability;

public final class SuiteCapabilityTest {
    public static void main(String[] args) {
        SuiteCapability reader = SuiteCapability.parse(SuiteCapability.NFC_SCAN.action);
        verify(reader == SuiteCapability.NFC_SCAN, "typed operation");
        verify(SuiteCapability.parse(null) == null, "empty operation rejected");
        verify(SuiteCapability.parse("com.yagay.ysuite.capability.NFC_SCAN_V2") == null,
               "unsupported protocol version rejected");
        verify(!reader.canRequest(null, true), "unidentified package rejected");
        verify(!reader.canRequest("com.yagay.ynfc.suitepreview", false), "same package without signature rejected");
        verify(!reader.canRequest("com.yagay.ydownload.suitepreview", true), "other valid signed plugin rejected");
        verify(reader.canRequest("com.yagay.ynfc.suitepreview", true), "allowed plugin and verified signer");
    }

    private static void verify(boolean accepted, String caseName) {
        if (!accepted) throw new AssertionError(caseName);
    }
}
