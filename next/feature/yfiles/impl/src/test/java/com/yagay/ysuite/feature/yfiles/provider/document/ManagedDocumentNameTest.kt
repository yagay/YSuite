package com.yagay.ysuite.feature.yfiles.provider.document

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagedDocumentNameTest {
    @Test fun neverCoerceAPathIntoAName() {
        for (candidate in listOf("", ".", "..", " foo", "foo ", "a/b", "a\\b", "a\u0000b", "a\nb", "a".repeat(129))) {
            assertFalse(candidate, isManagedDocumentName(candidate))
        }
        assertTrue(isManagedDocumentName("旅行 照片.jpg"))
    }
}
