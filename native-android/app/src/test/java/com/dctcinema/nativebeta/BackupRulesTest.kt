package com.dctcinema.nativebeta
import org.junit.Test
import org.junit.Assert.*
class BackupRulesTest{
 @Test fun neverRestoreDeletedOrOverwrite(){val p=BackupRules.plan(listOf(1L,2L,3L,4L,4L),setOf(1L,2L),setOf(2L,3L));assertEquals(listOf(4L),p.eligible);assertEquals(1,p.existing);assertEquals(2,p.deleted)}
 @Test fun stableIds(){assertFalse(BackupRules.validId(0));assertFalse(BackupRules.validId(-1));assertFalse(BackupRules.validId(9007199254740992L));assertTrue(BackupRules.validId(1797173100000L))}
 @Test fun repeatedImportAddsNothing(){assertTrue(BackupRules.plan(listOf(7L,8L),setOf(7L,8L),emptySet()).eligible.isEmpty())}
}
