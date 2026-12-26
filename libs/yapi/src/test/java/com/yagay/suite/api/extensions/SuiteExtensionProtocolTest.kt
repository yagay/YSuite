package com.yagay.suite.api.extensions

import org.junit.Assert.*
import org.junit.Test

class SuiteExtensionProtocolTest {
    @Test fun identifiersAreBoundedAndCanonical() {
        assertTrue(SuiteExtensionProtocol.validId("suite-diagnostics"))
        listOf("", "A-plugin", "../plugin", "a", "a".repeat(65)).forEach {
            assertFalse(SuiteExtensionProtocol.validId(it))
        }
    }

    @Test fun versionsAreExplicitlyNegotiated() {
        assertTrue(SuiteExtensionProtocol.supportsVersion(1))
        assertTrue(SuiteExtensionProtocol.supportsVersion(2))
        assertFalse(SuiteExtensionProtocol.supportsVersion(0))
        assertFalse(SuiteExtensionProtocol.supportsVersion(3))
    }

    @Test fun pageRejectsUnknownActionsAndOversizedContent() {
        val p = SuiteExtensionProtocol
        assertTrue(p.validPage("Diagnostics", "Ready", p.ACTION_EXPORT_DIAGNOSTICS))
        assertTrue(p.validPage("Diagnostics", "", null))
        assertFalse(p.validPage("", "Ready", null))
        assertFalse(p.validPage(null, "Ready", null))
        assertFalse(p.validPage("a".repeat(p.MAX_TITLE + 1), "", null))
        assertFalse(p.validPage("Diagnostics", "a".repeat(p.MAX_BODY + 1), null))
        assertFalse(p.validPage("Diagnostics", "Ready", "root.exec"))
    }
}
