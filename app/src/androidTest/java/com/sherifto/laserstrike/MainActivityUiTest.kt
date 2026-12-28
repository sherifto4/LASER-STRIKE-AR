package com.sherifto.laserstrike

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeScreenShowsGameEntryPoints() {
        composeRule.onNodeWithTag("app_title").assertIsDisplayed()
        composeRule.onNodeWithTag("home_practice_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_host_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_join_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_weapons_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_guide_button").assertIsDisplayed()
    }

    @Test
    fun practiceScreenFireAndResetWork() {
        composeRule.onNodeWithTag("home_practice_button").performClick()
        composeRule.onNodeWithText("ساحة التدريب").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_fire_button").performClick()
        composeRule.onNodeWithText("الطلقات  1").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_reset_button").performClick()
        composeRule.onNodeWithText("الطلقات  0").assertIsDisplayed()
    }

    @Test
    fun hostFlowOpensRoomScreen() {
        composeRule.onNodeWithTag("home_host_button").performClick()
        composeRule.onNodeWithText("إنشاء مباراة").assertIsDisplayed()
        composeRule.onNodeWithTag("host_create_button").performClick()
        composeRule.onNodeWithText("غرفة المباراة").assertIsDisplayed()
        composeRule.onNodeWithText("4821").assertIsDisplayed()
    }

    @Test
    fun joinFlowAcceptsFourDigitRoomCode() {
        composeRule.onNodeWithTag("home_join_button").performClick()
        composeRule.onNodeWithTag("join_code_input").performTextInput("1357")
        composeRule.onNodeWithTag("join_continue_button").performClick()
        composeRule.onNodeWithText("غرفة المباراة").assertIsDisplayed()
        composeRule.onNodeWithText("1357").assertIsDisplayed()
    }

    @Test
    fun weaponSelectionScreenIsReachable() {
        composeRule.onNodeWithTag("home_weapons_button").performClick()
        composeRule.onNodeWithText("مخزن الأسلحة").assertIsDisplayed()
        composeRule.onNodeWithTag("weapon_القناص").performClick()
        composeRule.onNodeWithText("محدد").assertIsDisplayed()
    }

    @Test
    fun settingsAndGuideScreensAreReachable() {
        composeRule.onNodeWithTag("home_settings_button").performClick()
        composeRule.onNodeWithText("الإعدادات").assertIsDisplayed()
        composeRule.onNodeWithTag("back_home_button").performClick()
        composeRule.onNodeWithTag("home_guide_button").performClick()
        composeRule.onNodeWithText("طريقة اللعب").assertIsDisplayed()
    }

    @Test
    fun diagnosticsActionsRemainAvailable() {
        composeRule.onNodeWithTag("home_diagnostics_button").performClick()
        composeRule.onNodeWithText("تشخيص الجهاز").assertIsDisplayed()
        composeRule.onNodeWithTag("test_error_button").performClick()
        composeRule.onNodeWithTag("diagnostics_report")
            .assertTextContains("هذا خطأ تجريبي مقصود")
    }
}
