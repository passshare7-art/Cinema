package com.dctcinema.nativebeta

import org.junit.Assert.assertEquals
import org.junit.Test

class VaultTimestampFilterTest {
    @Test fun missingLegacyTimestampUsesNullPredicate() {
        assertEquals("is.null", vaultTimestampFilter(null))
        assertEquals("is.null", vaultTimestampFilter(""))
    }

    @Test fun existingTimestampRetainsExactOptimisticMatch() {
        assertEquals("eq.2026-12-13T12%3A00%3A00%2B00%3A00",
            vaultTimestampFilter("2026-12-13T12:00:00+00:00"))
    }
}
