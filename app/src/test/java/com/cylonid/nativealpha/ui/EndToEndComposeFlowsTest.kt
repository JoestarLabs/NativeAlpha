package com.cylonid.nativealpha.ui

import android.content.Context
import android.content.Intent
import android.view.View
import android.webkit.WebView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.R
import com.cylonid.nativealpha.WebViewActivity
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.GlobalSettings
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.ui.settings.SettingsScreen
import com.cylonid.nativealpha.ui.theme.NativeAlphaTheme
import com.cylonid.nativealpha.ui.webapp.WebAppSettingsScreen
import com.cylonid.nativealpha.ui.webapp.WebAppSettingsViewModel
import com.cylonid.nativealpha.ui.webapplist.WebAppListScreen
import com.cylonid.nativealpha.ui.webapplist.WebAppListViewModel
import com.cylonid.nativealpha.util.Const
import com.cylonid.nativealpha.util.WebViewLauncher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Automated Robolectric Compose end-to-end UI flow tests that execute in CI unit-test runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EndToEndComposeFlowsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var dataManager: DataManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dataManager = DataManager.getInstance()
        dataManager.websites.clear()
        dataManager.settings = GlobalSettings()
        dataManager.saveGlobalSettings()
        dataManager.saveWebAppData()
    }

    @Test
    fun testAddNewWebAppEndToEnd() {
        val viewModel = WebAppListViewModel(dataManager)
        var shortcutRequested = false

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppListScreen(
                    viewModel = viewModel,
                    onNavigateToSettings = {},
                    onNavigateToAbout = {},
                    onOpenWebApp = {},
                    onOpenWebAppSettings = {},
                    onRequestCreateShortcut = { shortcutRequested = true },
                )
            }
        }

        composeTestRule
            .onNodeWithText(context.getString(R.string.add_webapp))
            .assertIsDisplayed()
            .performClick()

        composeTestRule
            .onNodeWithText(context.getString(R.string.url))
            .performTextInput("github.com")

        composeTestRule
            .onNodeWithText(context.getString(R.string.create_shortcut_on_home_screen))
            .performClick()

        composeTestRule
            .onNodeWithText(context.getString(R.string.ok))
            .performClick()

        composeTestRule.waitForIdle()
        assertFalse(shortcutRequested)
        assertEquals(1, dataManager.activeWebsites.size)
        assertEquals("https://github.com", dataManager.activeWebsites[0].baseUrl)
        composeTestRule.onNodeWithText("github.com").assertIsDisplayed()
    }

    @Test
    fun testReorderWebAppsViaDragAndDropEndToEnd() {
        dataManager.websites.add(WebApp("https://first.example", 0, 0).apply { title = "First App" })
        dataManager.websites.add(WebApp("https://second.example", 1, 1).apply { title = "Second App" })
        dataManager.saveWebAppData()

        val viewModel = WebAppListViewModel(dataManager)

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppListScreen(
                    viewModel = viewModel,
                    onNavigateToSettings = {},
                    onNavigateToAbout = {},
                    onOpenWebApp = {},
                    onOpenWebAppSettings = {},
                    onRequestCreateShortcut = {},
                )
            }
        }

        val dragDistancePx = with(composeTestRule.density) { 120.dp.toPx() }
        val stepY = dragDistancePx / 12f
        composeTestRule
            .onAllNodesWithContentDescription(
                context.getString(R.string.drag_to_reorder),
                useUnmergedTree = true,
            )[0]
            .performTouchInput {
                down(center)
                repeat(12) {
                    moveBy(Offset(0f, stepY), delayMillis = 30L)
                }
                up()
            }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            dataManager.activeWebsites
                .sortedBy { it.order }
                .firstOrNull()
                ?.baseUrl == "https://second.example"
        }

        val orderedUrls = dataManager.activeWebsites.sortedBy { it.order }.map { it.baseUrl }
        assertEquals(listOf("https://second.example", "https://first.example"), orderedUrls)
    }

    @Test
    fun testDeleteAndUndoWebAppEndToEnd() {
        dataManager.websites.add(WebApp("https://example.com", 0, 0).apply { title = "Example" })
        dataManager.saveWebAppData()

        val viewModel = WebAppListViewModel(dataManager)

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppListScreen(
                    viewModel = viewModel,
                    onNavigateToSettings = {},
                    onNavigateToAbout = {},
                    onOpenWebApp = {},
                    onOpenWebAppSettings = {},
                    onRequestCreateShortcut = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.more))
            .performClick()

        composeTestRule
            .onNode(hasText(context.getString(R.string.delete)) and hasClickAction())
            .performClick()

        composeTestRule.waitForIdle()
        assertTrue(dataManager.activeWebsites.isEmpty())
        composeTestRule
            .onNodeWithText(context.getString(R.string.empty_webapps_title))
            .assertIsDisplayed()

        composeTestRule
            .onNodeWithText(context.getString(R.string.undo))
            .performClick()

        composeTestRule.waitForIdle()
        assertEquals(1, dataManager.activeWebsites.size)
        composeTestRule.onNodeWithText("Example").assertIsDisplayed()
    }

    @Test
    fun testUpdatePerAppAndGlobalSettingsEndToEnd() {
        val app =
            WebApp("https://example.com", 0, 0).apply {
                title = "Example"
                isOverrideGlobalSettings = false
                isAllowThirdPartyCookies = false
            }
        dataManager.websites.add(app)
        dataManager.saveWebAppData()

        val screenMode = mutableStateOf("global_app")
        val globalId = dataManager.settings.globalWebApp.ID
        val globalSettingsVm = WebAppSettingsViewModel()
        val perAppSettingsVm = WebAppSettingsViewModel()

        composeTestRule.setContent {
            NativeAlphaTheme {
                when (screenMode.value) {
                    "global_app" ->
                        SettingsScreen(
                            onNavigateBack = {},
                        )
                    "global_webapp" ->
                        WebAppSettingsScreen(
                            webappId = globalId,
                            onNavigateBack = {},
                            viewModel = globalSettingsVm,
                        )
                    "per_app" ->
                        WebAppSettingsScreen(
                            webappId = 0,
                            onNavigateBack = {},
                            viewModel = perAppSettingsVm,
                        )
                }
            }
        }

        // Toggle global app setting
        val clearCacheToggle =
            composeTestRule
                .onNodeWithText(context.getString(R.string.clear_cache_after_usage))
                .performScrollTo()
        clearCacheToggle.assertIsOff()
        clearCacheToggle.performClick()
        clearCacheToggle.assertIsOn()
        assertTrue(dataManager.settings.isClearCache)

        // Switch to Global Web App Settings and enable third-party cookies
        screenMode.value = "global_webapp"
        composeTestRule.waitForIdle()

        val globalThirdPartyToggle =
            composeTestRule
                .onNodeWithText(context.getString(R.string.accept_third_party_cookies))
                .performScrollTo()
        globalThirdPartyToggle.assertIsOff()
        globalThirdPartyToggle.performClick()
        globalThirdPartyToggle.assertIsOn()

        // Dispose global template screen to persist changes
        screenMode.value = "none"
        composeTestRule.waitForIdle()

        assertTrue(dataManager.settings.globalWebApp.isAllowThirdPartyCookies)
        assertTrue(
            "Non-overriding web app should inherit global 3P cookie setting",
            dataManager.getWebApp(0).isAllowThirdPartyCookies,
        )

        // Open per-app settings, enable override, and disable third-party cookies
        screenMode.value = "per_app"
        composeTestRule.waitForIdle()

        val overrideToggle =
            composeTestRule
                .onNodeWithText(context.getString(R.string.override_global_settings))
                .performScrollTo()
        overrideToggle.assertIsOff()
        overrideToggle.performClick()
        overrideToggle.assertIsOn()

        val perAppThirdPartyToggle =
            composeTestRule
                .onNodeWithText(context.getString(R.string.accept_third_party_cookies))
                .performScrollTo()
        perAppThirdPartyToggle.assertIsOff()

        // Dispose per-app screen to persist override (global=true, per-app=false)
        screenMode.value = "none"
        composeTestRule.waitForIdle()

        assertFalse(dataManager.getWebApp(0).isAllowThirdPartyCookies)
    }

    /**
     * Verifies launching [WebViewActivity] from the Compose list and issuing the initial URL load
     * request under Robolectric. Actual rendered DOM content is verified on Android by
     * `UITests.launchWebViewAndVerifyPageLoading`.
     */
    @Test
    fun testLaunchWebViewAndVerifyLoadRequestEndToEnd() {
        val app =
            WebApp("https://example.com", 0, 0).apply {
                title = "Example Site"
            }
        dataManager.websites.add(app)
        dataManager.saveWebAppData()

        val viewModel = WebAppListViewModel(dataManager)
        var launchedApp: WebApp? = null

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppListScreen(
                    viewModel = viewModel,
                    onNavigateToSettings = {},
                    onNavigateToAbout = {},
                    onOpenWebApp = { webApp ->
                        launchedApp = webApp
                        WebViewLauncher.startWebView(webApp, context)
                    },
                    onOpenWebAppSettings = {},
                    onRequestCreateShortcut = {},
                )
            }
        }

        composeTestRule
            .onNodeWithText("Example Site")
            .assertIsDisplayed()
            .performClick()

        assertNotNull(launchedApp)
        val startedIntent: Intent? = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull("Clicking a web app should launch an Activity intent", startedIntent)
        assertEquals(WebViewActivity::class.java.name, startedIntent?.component?.className)
        assertEquals(0, startedIntent?.getIntExtra(Const.INTENT_WEBAPPID, -1))

        val controller =
            Robolectric
                .buildActivity(WebViewActivity::class.java, startedIntent)
                .create()
                .start()
                .resume()
        try {
            val activity = controller.get()
            val wv = activity.findViewById<WebView>(R.id.webview)
            assertNotNull(wv)
            assertEquals(View.VISIBLE, wv.visibility)
            assertEquals("https://example.com", Shadows.shadowOf(wv).lastLoadedUrl)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun testEditWebAppLabelAndReturnUpdatesListEndToEnd() {
        val app =
            WebApp("https://example.com", 0, 0).apply {
                title = "Example"
            }
        dataManager.websites.add(app)
        dataManager.saveWebAppData()

        val listViewModel = WebAppListViewModel(dataManager)
        val settingsViewModel = WebAppSettingsViewModel()
        val screenMode = mutableStateOf("list")

        composeTestRule.setContent {
            NativeAlphaTheme {
                when (screenMode.value) {
                    "list" ->
                        WebAppListScreen(
                            viewModel = listViewModel,
                            onNavigateToSettings = {},
                            onNavigateToAbout = {},
                            onOpenWebApp = {},
                            onOpenWebAppSettings = { screenMode.value = "settings" },
                            onRequestCreateShortcut = {},
                        )
                    "settings" ->
                        WebAppSettingsScreen(
                            webappId = 0,
                            onNavigateBack = {
                                dataManager.loadAppData()
                                listViewModel.loadWebApps()
                                screenMode.value = "list"
                            },
                            viewModel = settingsViewModel,
                        )
                }
            }
        }

        composeTestRule.onNodeWithText("Example").assertIsDisplayed()

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.open_settings))
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule
            .onNode(hasText(context.getString(R.string.label)) and hasSetTextAction())
            .performTextReplacement("My Renamed App")
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText(context.getString(R.string.save))
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("My Renamed App").assertIsDisplayed()
        composeTestRule.onNodeWithText("Example").assertDoesNotExist()
        assertEquals(
            "My Renamed App",
            dataManager.getWebAppIgnoringGlobalOverride(0, true).title,
        )
    }
}
