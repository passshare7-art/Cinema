package com.dctcinema.nativebeta

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiaryUiTest {
    @get:Rule val rule=createComposeRule()
    private val december=YearMonth.of(2026,12)
    private fun film(id:String,title:String,date:String,masterpiece:Boolean=false)=Screening(
        id,title,date,"Synthetic Cinema","2D","",masterpiece,150.0,50.0,false,4.5,"Drama","10:00","A1","","","{}","2026-12-13T00:00:00Z")
    private val films=listOf(film("101","Synthetic December Film","2026-12-12",true),film("102","Synthetic November Film","2026-11-10"))
    @Test fun independentAnnualPageAndMonthSelection(){
        rule.setContent{
            var period by remember{mutableStateOf(december)}
            MaterialTheme(colorScheme=dctColorScheme(false),typography=DctTypography){
                Surface(Modifier.fillMaxSize().dctBackdrop(false),color=Color.Transparent,contentColor=DctForeground){
                    Diary(films,period,december,{period=it},{},false,{},{},{})
                }
            }
        }
        rule.onNodeWithText("Monthly diary").assertIsDisplayed()
        rule.onNodeWithText("Movies in December").assertExists()
        rule.waitForIdle()
        VisualEvidence.capture("diary-monthly",rule.onRoot().captureToImage())
        rule.onNodeWithText("Full year overview").performClick()
        rule.waitUntil(10000){rule.onAllNodesWithText("Full year breakdown").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText("2026 · January – December").assertExists()
        rule.waitForIdle()
        VisualEvidence.capture("diary-yearly",rule.onRoot().captureToImage())
        rule.onNodeWithText("Monthly diary").performClick()
        rule.waitUntil(10000){rule.onAllNodesWithText("Movies in December").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithTag("diary-search").assertIsDisplayed()
    }
    @Test fun diarySearchAcrossMonths(){
        var chosen=""
        rule.setContent{
            MaterialTheme(colorScheme=dctColorScheme(false),typography=DctTypography){Surface(Modifier.fillMaxSize().dctBackdrop(false),color=Color.Transparent,contentColor=DctForeground){
                Diary(films,december,december,{}, {},false,{chosen=it.id},{},{})
            }}
        }
        rule.onNodeWithTag("diary-search").performTextInput("Synthetic November")
        rule.waitUntil(10000){rule.onAllNodesWithText("Search results").fetchSemanticsNodes().isNotEmpty()}
        rule.onAllNodesWithText("Search results").onFirst().assertExists()
        // Scroll the list instead of assuming a particular emulator screen height.
        rule.onNode(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText("Search results"))).performScrollToNode(hasText("Synthetic November Film"))
        rule.onNodeWithText("Synthetic November Film").assertIsDisplayed().performClick()
        rule.runOnIdle{assertEquals("102",chosen)}
    }
    @Test fun masterpieceGridOpensCorrectScreening(){
        var chosen=""
        rule.setContent{
            MaterialTheme(colorScheme=dctColorScheme(false),typography=DctTypography){Surface(Modifier.fillMaxSize().dctBackdrop(false),color=Color.Transparent,contentColor=DctForeground){
                Masterpieces(films.filter{it.masterpiece},{chosen=it.id},{})
            }}
        }
        rule.onNodeWithText("Total Masterpieces").assertExists()
        rule.onNodeWithText("Synthetic December Film").performScrollTo().assertIsDisplayed()
        rule.waitForIdle()
        VisualEvidence.capture("masterpiece-grid",rule.onRoot().captureToImage())
        rule.onNodeWithText("Synthetic December Film").performClick()
        rule.runOnIdle{assertEquals("101",chosen)}
        rule.onNodeWithText("Synthetic November Film").assertDoesNotExist()
    }
}
