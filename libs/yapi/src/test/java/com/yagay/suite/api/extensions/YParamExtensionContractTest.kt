package com.yagay.suite.api.extensions

import org.junit.Assert.*
import org.junit.Test

class YParamExtensionContractTest {
    private val contract = YParamExtensionContract
    private val empty = contract.keys.associateWith { "" }
    @Test fun typedValuesAndDefault() {
        assertTrue(contract.values(empty).isEmpty())
        val values = contract.values(empty + mapOf("densityDpi" to "380", "fontScale" to "0.95", "keepScreenOn" to "false"))
        assertEquals(380, values["densityDpi"])
        assertEquals(0.95, values["fontScale"])
        assertEquals(false, values["keepScreenOn"])
    }
    @Test fun rejectsUnknownMissingAndInvalidValues() {
        listOf(empty + ("root.exec" to "bad"), empty - "fontScale",
            empty + ("densityDpi" to "0"), empty + ("fontScale" to "NaN"),
            empty + ("locationMode" to "fixed"), empty + ("nightMode" to "invalid"),
            empty + ("latitude" to "1000"), empty + ("timeZoneId" to "fake/timezone")).forEach {
            assertTrue(runCatching { contract.values(it) }.isFailure)
        }
    }
    @Test fun wireSchemaRequiresEveryFieldExactlyOnce() {
        val wire = contract.keys.flatMap { listOf(it, it, "") }
        assertEquals(contract.keys, contract.parseFields(wire).map { it.key }.toSet())
        assertTrue(runCatching { contract.parseFields(wire.dropLast(3)) }.isFailure)
        assertTrue(runCatching { contract.parseFields(wire.toMutableList().apply { this[0] = this[3] }) }.isFailure)
    }
}
