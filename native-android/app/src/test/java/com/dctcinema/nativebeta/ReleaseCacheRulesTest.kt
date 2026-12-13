package com.dctcinema.nativebeta
import org.junit.Test
import org.junit.Assert.*
class ReleaseCacheRulesTest {
    @Test fun freshnessAndExpiry(){
        val now=1800000000000L
        assertTrue(ReleaseCacheStore.fresh(now,now-23*3600000L))
        assertFalse(ReleaseCacheStore.fresh(now,now-24*3600000L))
        assertNotNull(ReleaseCacheStore.age(now,now-6*86400000L))
        assertNull(ReleaseCacheStore.age(now,now-8*86400000L))
        assertNull(ReleaseCacheStore.age(now,now+1))
    }
}
