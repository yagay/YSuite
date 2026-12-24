package com.yagay.ysuite.plugin;

public final class SuiteManagedOverviewConsentProvider extends SuiteManagedOverviewProvider {
    @Override protected boolean userGrantEndpoint() { return true; }
}
