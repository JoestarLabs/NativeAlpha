package com.cylonid.nativealpha

import android.content.Context
import android.os.SystemClock
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.NoMatchingRootException
import androidx.test.espresso.NoMatchingViewException
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.espresso.web.assertion.WebViewAssertions.webMatches
import androidx.test.espresso.web.model.Atoms.getCurrentUrl
import androidx.test.espresso.web.model.Atoms.getTitle
import androidx.test.espresso.web.sugar.Web.onWebView
import androidx.test.espresso.web.webdriver.DriverAtoms.findElement
import androidx.test.espresso.web.webdriver.DriverAtoms.getText
import androidx.test.espresso.web.webdriver.Locator
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.GlobalSettings
import com.cylonid.nativealpha.model.WebApp
import junit.framework.AssertionFailedError
import org.hamcrest.Matcher
import org.hamcrest.core.StringContains.containsString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * Instrumented UI tests for the Jetpack Compose UI flows and WebView integration.
 */
@RunWith(AndroidJUnit4::class)
class UITests {
    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun waitForView(
        matcher: Matcher<View>,
        timeoutMs: Long = 10_000L,
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                onView(matcher).check(matches(isDisplayed()))
                return
            } catch (_: NoMatchingViewException) {
                // Retry until timeout.
            } catch (_: NoMatchingRootException) {
                // Retry until timeout.
            } catch (_: AssertionError) {
                // Retry until timeout.
            } catch (_: AssertionFailedError) {
                // Retry until timeout.
            }
            SystemClock.sleep(250L)
        }
        onView(matcher).check(matches(isDisplayed()))
    }

    private fun resetAppState(initialApps: List<WebApp> = emptyList()) {
        val dm = DataManager.getInstance()
        dm.loadAppData()
        dm.websites.clear()
        dm.settings = GlobalSettings()
        dm.lastShownUpdate = BuildConfig.VERSION_CODE
        initialApps.forEachIndexed { index, app ->
            app.order = index
            dm.websites.add(app)
        }
        dm.saveGlobalSettings()
        dm.saveWebAppData()
    }

    @Test
    fun addWebsite() {
        resetAppState()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeTestRule
                .onNodeWithText(context.getString(R.string.add_webapp))
                .assertIsDisplayed()
                .performClick()

            composeTestRule
                .onNodeWithText(context.getString(R.string.url))
                .performTextInput("example.com")

            Espresso.closeSoftKeyboard()

            composeTestRule
                .onNodeWithText(context.getString(R.string.create_shortcut_on_home_screen))
                .performClick()

            composeTestRule
                .onNodeWithText(context.getString(R.string.ok))
                .performClick()

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                DataManager.getInstance().activeWebsites.size == 1
            }
            val active = DataManager.getInstance().activeWebsites
            assertEquals(1, active.size)
            assertEquals("https://example.com", active[0].baseUrl)
            composeTestRule.onNodeWithText("example.com").assertIsDisplayed()
        }
    }

    @Test
    fun deleteWebsiteAndUndo() {
        val app =
            WebApp("https://example.com", 0, 0).apply {
                title = "Example"
            }
        resetAppState(listOf(app))

        ActivityScenario.launch(MainActivity::class.java).use {
            composeTestRule
                .onNodeWithContentDescription(context.getString(R.string.more))
                .performClick()

            composeTestRule
                .onNode(hasText(context.getString(R.string.delete)) and hasClickAction())
                .performClick()

            composeTestRule.waitForIdle()
            assertTrue(DataManager.getInstance().activeWebsites.isEmpty())
            composeTestRule
                .onNodeWithText(context.getString(R.string.empty_webapps_title))
                .assertIsDisplayed()

            composeTestRule
                .onNodeWithText(context.getString(R.string.undo))
                .performClick()

            composeTestRule.waitForIdle()
            assertEquals(1, DataManager.getInstance().activeWebsites.size)
            composeTestRule.onNodeWithText("Example").assertIsDisplayed()
        }
    }

    @Test
    fun reorderWebAppsViaDragAndDrop() {
        val first = WebApp("https://first.example", 0, 0).apply { title = "First App" }
        val second = WebApp("https://second.example", 1, 1).apply { title = "Second App" }
        resetAppState(listOf(first, second))

        ActivityScenario.launch(MainActivity::class.java).use {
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
                val sorted = DataManager.getInstance().activeWebsites.sortedBy { it.order }
                sorted.firstOrNull()?.baseUrl == "https://second.example"
            }

            val sorted = DataManager.getInstance().activeWebsites.sortedBy { it.order }
            assertEquals("https://second.example", sorted[0].baseUrl)
            assertEquals(0, sorted[0].order)
            assertEquals("https://first.example", sorted[1].baseUrl)
            assertEquals(1, sorted[1].order)
        }
    }

    @Test
    fun updatePerWebAppSettings() {
        val app =
            WebApp("https://example.com", 0, 0).apply {
                title = "Example"
                isOverrideGlobalSettings = false
                isAllowThirdPartyCookies = false
            }
        resetAppState(listOf(app))

        ActivityScenario.launch(MainActivity::class.java).use {
            composeTestRule
                .onNodeWithContentDescription(context.getString(R.string.open_settings))
                .performClick()

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithText(context.getString(R.string.override_global_settings))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            val overrideToggle =
                composeTestRule
                    .onNodeWithText(context.getString(R.string.override_global_settings))
                    .performScrollTo()
            overrideToggle.performClick()
            overrideToggle.assertIsOn()

            val thirdPartyToggle =
                composeTestRule
                    .onNodeWithText(context.getString(R.string.accept_third_party_cookies))
                    .performScrollTo()
            thirdPartyToggle.performClick()
            thirdPartyToggle.assertIsOn()

            Espresso.pressBack()

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                DataManager
                    .getInstance()
                    .getWebAppIgnoringGlobalOverride(0, false)
                    ?.isAllowThirdPartyCookies == true
            }
        }
    }

    @Test
    fun updateGlobalSettings() {
        resetAppState()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeTestRule
                .onNodeWithContentDescription(context.getString(R.string.action_settings))
                .performClick()

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithText(context.getString(R.string.clear_cache_after_usage))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            val clearCacheToggle =
                composeTestRule
                    .onNodeWithText(context.getString(R.string.clear_cache_after_usage))
                    .performScrollTo()
            clearCacheToggle.performClick()
            clearCacheToggle.assertIsOn()
            assertTrue(DataManager.getInstance().settings.isClearCache)

            composeTestRule
                .onNodeWithText(context.getString(R.string.global_web_app_settings))
                .performScrollTo()
                .performClick()

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithText(context.getString(R.string.accept_third_party_cookies))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            val thirdPartyToggle =
                composeTestRule
                    .onNodeWithText(context.getString(R.string.accept_third_party_cookies))
                    .performScrollTo()
            thirdPartyToggle.performClick()
            thirdPartyToggle.assertIsOn()

            Espresso.pressBack()

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                DataManager
                    .getInstance()
                    .settings.globalWebApp.isAllowThirdPartyCookies
            }
        }
    }

    @Test
    fun launchWebViewAndVerifyPageLoading() {
        val localApp =
            WebApp("file:///android_asset/ui_test_page.html", 0, 0).apply {
                title = "Local Test Page"
                isOverrideGlobalSettings = true
                isAllowJs = true
            }
        resetAppState(listOf(localApp))

        ActivityScenario.launch(MainActivity::class.java).use {
            composeTestRule
                .onNodeWithText("Local Test Page")
                .assertIsDisplayed()
                .performClick()

            waitForView(withId(R.id.webview), timeoutMs = 15_000L)
            onWebView(withId(R.id.webview))
                .withTimeout(15, TimeUnit.SECONDS)
                .forceJavascriptEnabled()
                .check(webMatches(getCurrentUrl(), containsString("ui_test_page.html")))
                .check(webMatches(getTitle(), containsString("NativeAlpha UI Test Page")))
                .withElement(findElement(Locator.ID, "test-heading"))
                .check(webMatches(getText(), containsString("NativeAlpha Instrumented Test Fixture")))
        }
    }

    @Test
    fun openHttpSiteShowsHttpsWarningDialog() {
        val httpApp =
            WebApp("http://example.com", 0, 0).apply {
                title = "HTTP Site"
                isOverrideGlobalSettings = true
                isAllowHttp = false
            }
        resetAppState(listOf(httpApp))

        ActivityScenario.launch(MainActivity::class.java).use {
            composeTestRule
                .onNodeWithText("HTTP Site")
                .assertIsDisplayed()
                .performClick()

            waitForView(withText(R.string.no_https_dialog_title), timeoutMs = 15_000L)
            onView(withText(android.R.string.cancel)).perform(click())
        }
    }

    @Test
    fun editWebAppLabelAndVerifySavedInList() {
        val app =
            WebApp("https://example.com", 0, 0).apply {
                title = "Example"
            }
        resetAppState(listOf(app))

        ActivityScenario.launch(MainActivity::class.java).use {
            composeTestRule
                .onNodeWithText("Example")
                .assertIsDisplayed()

            composeTestRule
                .onNodeWithContentDescription(context.getString(R.string.open_settings))
                .performClick()

            composeTestRule
                .onNode(hasText(context.getString(R.string.label)) and hasSetTextAction())
                .performScrollTo()
                .performTextReplacement("My Renamed App")

            composeTestRule
                .onNodeWithText(context.getString(R.string.save))
                .performClick()

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                DataManager
                    .getInstance()
                    .getWebAppIgnoringGlobalOverride(0, true)
                    ?.title == "My Renamed App"
            }

            composeTestRule
                .onNodeWithText("My Renamed App")
                .assertIsDisplayed()
        }
    }
}
