package com.dctcinema.nativebeta
import org.junit.Test
import org.junit.Assert.*
class ReleaseRulesTest{
 @Test fun matchesWebsite(){assertTrue(ReleaseRules.include("Small Hindi film","hi",0.0,0,false));assertTrue(ReleaseRules.include("Dune","en",0.0,0,false));assertFalse(ReleaseRules.include("Unknown film","en",19.0,119,false));assertTrue(ReleaseRules.include("Tamil film","ta",8.0,0,false));assertFalse(ReleaseRules.include("Dune","en",99.0,1000,true))}
}
