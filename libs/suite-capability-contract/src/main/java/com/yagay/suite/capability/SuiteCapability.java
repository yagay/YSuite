package com.yagay.suite.capability;

/**
 * Versioned, finite wire contract for operations executed by the Suite UID.
 * New operations must be independently reviewed, not requested by class name.
 * The caller string comes from Android, never from an Intent extra.
 */
public enum SuiteCapability {
    NFC_SCAN("com.yagay.ysuite.capability.NFC_SCAN_V1", "com.yagay.ynfc.suitepreview");

    public static final String HOST_PACKAGE = "com.yagay.YSuite.plugins.embeddedpreview";
    public static final String ENTRY_CLASS = "com.yagay.ysuite.plugins.SuiteCapabilityActivity";
    public static final String NFC_TECHNOLOGIES = "com.yagay.ysuite.capability.NFC_TECHNOLOGIES_V1";
    public static final String NFC_NDEF_COUNT = "com.yagay.ysuite.capability.NFC_NDEF_COUNT_V1";

    public final String action;
    private final String allowedPackage;

    SuiteCapability(String action, String allowedPackage) {
        this.action = action;
        this.allowedPackage = allowedPackage;
    }

    public static SuiteCapability parse(String action) {
        for (SuiteCapability capability : values()) {
            if (capability.action.equals(action)) return capability;
        }
        return null;
    }

    public boolean canRequest(String verifiedCallingPackage, boolean matchesHostSignature) {
        return matchesHostSignature && allowedPackage.equals(verifiedCallingPackage);
    }
}
