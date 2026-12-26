package com.cylonid.nativealpha.ui.webapp

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.cylonid.nativealpha.util.ShadowTestAppTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowTestAppTask::class])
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

    @Test
    fun testSavingGlobalOrientationOnlyClosesInheritingWebApps() {
        val dm = DataManager.getInstance()
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://overriding.example", 0, Const.getDefaultAdBlockConfig()).apply {
                title = "Overriding App"
                isOverrideGlobalSettings = true
                screenOrientation = ScreenOrientation.LANDSCAPE.id
            },
        )
        dm.websites.add(
            WebApp("https://inheriting.example", 1, Const.getDefaultAdBlockConfig()).apply {
                title = "Inheriting App"
                isOverrideGlobalSettings = false
                screenOrientation = ScreenOrientation.SYSTEM.id
            },
        )
        dm.saveWebAppData()
        dm.saveGlobalSettings()

        val overridingTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val overridingShadow = Shadow.extract<ShadowTestAppTask>(overridingTask)
        overridingShadow.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                baseIntent = Intent().putExtra(Const.INTENT_WEBAPPID, 0)
            }

        val inheritingTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val inheritingShadow = Shadow.extract<ShadowTestAppTask>(inheritingTask)
        inheritingShadow.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                baseIntent = Intent().putExtra(Const.INTENT_WEBAPPID, 1)
            }

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(am).setAppTasks(listOf(overridingTask, inheritingTask))

        val globalId = dm.settings.globalWebApp.ID
        val viewModel = WebAppSettingsViewModel()
        var showScreen by mutableStateOf(true)

        composeTestRule.setContent {
            NativeAlphaTheme {
                if (showScreen) {
                    WebAppSettingsScreen(
                        webappId = globalId,
                        onNavigateBack = {},
                        viewModel = viewModel,
                    )
                }
            }
        }

        val orientationTitle = context.getString(R.string.screen_orientation)
        val portraitLabel = context.getString(R.string.screen_orientation_portrait)

        composeTestRule
            .onNodeWithText(orientationTitle)
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithText(portraitLabel).performClick()
        composeTestRule.waitForIdle()

        showScreen = false
        composeTestRule.waitForIdle()

        assertTrue(inheritingShadow.finished)
        assertFalse(overridingShadow.finished)
        assertEquals(ScreenOrientation.PORTRAIT.id, dm.settings.globalWebApp.screenOrientation)
    }
}
