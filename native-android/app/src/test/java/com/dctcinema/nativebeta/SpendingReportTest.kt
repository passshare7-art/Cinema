package com.dctcinema.nativebeta

import org.junit.Assert.*
import org.junit.Test

class SpendingReportTest {
    private fun film(id:String,date:String,legacy:Boolean=false,title:String="A, \"film\"")=Screening(id,title,date,"Cinema","2D","",false,100.25,50.5,legacy,null,"","","","","","{}","")
    @Test fun monthFiltersReleaseEntriesAndCalculatesOriginal() {
        val result=SpendingReport.generate(listOf(film("1","2026-12-01"),film("2","2026-11-01"),film("3","2026-12-02",true)),"2026-12")
        assertEquals(1,result.count)
        assertTrue(result.csv.startsWith("\uFEFF"))
        assertTrue(result.csv.contains("\"A, \"\"film\"\"\""))
        assertTrue(result.csv.contains("\"150.75\",\"50.5\",\"100.25\""))
        assertFalse(result.csv.contains("2026-12-02"))
    }
    @Test fun yearAndInputValidation() {
        assertEquals(2,SpendingReport.generate(listOf(film("1","2026-01-01"),film("2","2026-12-01"),film("3","2025-12-01")),"2026").count)
        assertNull(SpendingReport.period("2026-13",false))
        assertNull(SpendingReport.period("26",true))
    }
    @Test fun spreadsheetFormulaTextIsNeutralized() {
        assertEquals("\"'=1+1\"",SpendingReport.textCell("=1+1"))
        assertEquals("\"' @SUM(A1)\"",SpendingReport.textCell(" @SUM(A1)"))
    }
}
