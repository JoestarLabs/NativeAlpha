package com.cylonid.nativealpha.ui.webapp

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.R
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.ScreenOrientation
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.ui.theme.NativeAlphaTheme
import com.cylonid.nativealpha.util.Const
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebAppSettingsOrientationTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val testWebAppId = 0
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.screenOrientation = ScreenOrientation.SYSTEM.id
        val webApp =
            WebApp("https://example.com", testWebAppId, Const.getDefaultAdBlockConfig()).apply {
                title = "Example App"
                isOverrideGlobalSettings = true
                screenOrientation = ScreenOrientation.SYSTEM.id
            }
        if (dm.websites.isEmpty()) {
            dm.websites.add(webApp)
        } else {
            dm.websites[0] = webApp
        }
        dm.saveWebAppData()
        dm.saveGlobalSettings()
    }

    @Test
    fun testSelectingLandscapeUpdatesDraftAndLabel() {
        val viewModel = WebAppSettingsViewModel()
        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {},
                    viewModel = viewModel,
                )
            }
        }

        val orientationTitle = context.getString(R.string.screen_orientation)
        val landscapeLabel = context.getString(R.string.screen_orientation_landscape)

        composeTestRule
            .onNodeWithText(orientationTitle)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        composeTestRule.onNodeWithText(landscapeLabel).assertIsDisplayed().performClick()

        composeTestRule.waitForIdle()
        assertEquals(ScreenOrientation.LANDSCAPE.id, viewModel.draftWebApp?.screenOrientation)
        composeTestRule.onNodeWithText(landscapeLabel).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun testOrientationRowDisabledWhenOverrideIsOff() {
        val dm = DataManager.getInstance()
        dm.websites[0].isOverrideGlobalSettings = false
        dm.saveWebAppData()

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {},
                )
            }
        }

        val orientationTitle = context.getString(R.string.screen_orientation)
        composeTestRule.onNodeWithText(orientationTitle).performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun testGlobalOrientationSettingIsEnabledAndUpdatesDraft() {
        val dm = DataManager.getInstance()
        val globalId = dm.settings.globalWebApp.ID
        val viewModel = WebAppSettingsViewModel()

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = globalId,
                    onNavigateBack = {},
                    viewModel = viewModel,
                )
            }
        }

        val orientationTitle = context.getString(R.string.screen_orientation)
        val portraitLabel = context.getString(R.string.screen_orientation_portrait)

        composeTestRule
            .onNodeWithText(orientationTitle)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        composeTestRule.onNodeWithText(portraitLabel).assertIsDisplayed().performClick()

        composeTestRule.waitForIdle()
        assertEquals(ScreenOrientation.PORTRAIT.id, viewModel.draftWebApp?.screenOrientation)
    }
}
