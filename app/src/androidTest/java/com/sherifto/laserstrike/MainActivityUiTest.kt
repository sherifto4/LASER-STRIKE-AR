package com.sherifto.laserstrike

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun startupScreenShowsMainSections() {
        composeRule.onNodeWithTag("app_title").assertIsDisplayed()
        composeRule.onNodeWithTag("camera_permission_status").assertIsDisplayed()
        composeRule.onNodeWithTag("camera_permission_button").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_title").assertIsDisplayed()
        composeRule.onNodeWithTag("device_information").assertIsDisplayed()
    }

    @Test
    fun diagnosticsActionsAreVisible() {
        composeRule.onNodeWithTag("copy_report_button").assertIsDisplayed()
        composeRule.onNodeWithTag("clear_report_button").assertIsDisplayed()
        composeRule.onNodeWithTag("test_error_button").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_report").assertIsDisplayed()
    }

    @Test
    fun testErrorButtonAddsDiagnosticEntry() {
        composeRule.onNodeWithTag("test_error_button").performClick()
        composeRule.onNodeWithTag("diagnostics_report")
            .assertTextContains("هذا خطأ تجريبي مقصود")
    }

    @Test
    fun clearReportButtonRestoresEmptyReportMessage() {
        composeRule.onNodeWithTag("test_error_button").performClick()
        composeRule.onNodeWithTag("clear_report_button").performClick()
        composeRule.onNodeWithText(
            "لا توجد أخطاء مسجلة حتى الآن.\nيمكنك استخدام زر الاختبار للتأكد من عمل التسجيل."
        ).assertIsDisplayed()
    }
}
