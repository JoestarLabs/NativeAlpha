package com.cylonid.nativealpha.ui.webapp

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.R
import com.cylonid.nativealpha.ShortcutDialogFragment
import com.cylonid.nativealpha.WebAppSettingsActivity
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.ui.theme.NativeAlphaTheme
import com.cylonid.nativealpha.util.Const
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebAppSettingsScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val testWebAppId = 0
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val dm = DataManager.getInstance()
        val webApp = WebApp("https://example.com", testWebAppId, Const.getDefaultAdBlockConfig())
        webApp.title = "Example App"
        webApp.isOverrideGlobalSettings = true
        webApp.isAllowJs = true
        webApp.isEnableZooming = false
        if (dm.websites.isEmpty()) {
            dm.websites.add(webApp)
        } else {
            dm.websites[0] = webApp
        }
        dm.saveWebAppData()
    }

    @Test
    fun testOverrideGlobalSettingsToggleChangesVisually() {
        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {},
                )
            }
        }

        val overrideStr = context.getString(R.string.override_global_settings)
        val jsStr = context.getString(R.string.allow_javascript)

        val overrideToggle = composeTestRule.onNodeWithText(overrideStr).performScrollTo()
        overrideToggle.assertIsDisplayed()
        overrideToggle.assertIsOn()

        // Click to toggle off
        overrideToggle.performClick()
        overrideToggle.assertIsOff()

        // When override global settings is off, per-app settings should be disabled
        val jsToggle = composeTestRule.onNodeWithText(jsStr).performScrollTo()
        jsToggle.assertIsNotEnabled()

        // Click to toggle back on
        overrideToggle.performScrollTo().performClick()
        overrideToggle.assertIsOn()
        jsToggle.performScrollTo().assertIsEnabled()
    }

    @Test
    fun testToggleInWebAppSettingsFlipsState() {
        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {},
                )
            }
        }

        val zoomStr = context.getString(R.string.activate_two_finger_zoom)
        val zoomToggle = composeTestRule.onNodeWithText(zoomStr).performScrollTo()
        zoomToggle.assertIsDisplayed()
        zoomToggle.assertIsOff()

        zoomToggle.performClick()
        zoomToggle.assertIsOn()

        zoomToggle.performClick()
        zoomToggle.assertIsOff()
    }

    @Test
    fun testEnablingSandboxAllocatesContainerIdWithoutCrashing() {
        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {},
                )
            }
        }

        val expertSettingsStr = context.getString(R.string.show_expert_settings)
        val sandboxStr = context.getString(R.string.enable_sandbox)

        val expertToggle = composeTestRule.onNodeWithText(expertSettingsStr).performScrollTo()
        expertToggle.assertIsDisplayed()
        expertToggle.assertIsOff()

        expertToggle.performClick()
        expertToggle.assertIsOn()

        val sandboxToggle = composeTestRule.onNodeWithText(sandboxStr).performScrollTo()
        sandboxToggle.assertIsDisplayed()
        sandboxToggle.assertIsOff()

        sandboxToggle.performClick()
        sandboxToggle.assertIsOn()

        sandboxToggle.performClick()
        sandboxToggle.assertIsOff()
    }

    @Test
    fun testBuiltinPdfViewerToggleInWebAppSettings() {
        val dm = DataManager.getInstance()
        val webApp = dm.websites[0]
        webApp.isUseBuiltinPdfViewer = true

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {},
                )
            }
        }

        val pdfViewerStr = context.getString(R.string.pref_pdf_viewer_title)
        val pdfToggle = composeTestRule.onNodeWithText(pdfViewerStr).performScrollTo()
        pdfToggle.assertIsDisplayed()
        pdfToggle.assertIsOn()

        // Toggle off
        pdfToggle.performClick()
        pdfToggle.assertIsOff()

        // Toggle on
        pdfToggle.performClick()
        pdfToggle.assertIsOn()
    }

    @Test
    fun testOnlyWhenSystemDarkSwitchTracksAndResetsWithForceDarkMode() {
        val dm = DataManager.getInstance()
        val webApp = dm.websites[0]
        webApp.isOverrideGlobalSettings = true
        webApp.isForceDarkMode = false
        webApp.isForceDarkOnlyWhenSystemDark = false

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {},
                )
            }
        }

        val forceDarkStr = context.getString(R.string.force_dark_mode)
        val systemDarkOnlyStr = context.getString(R.string.force_dark_mode_only_system_dark)

        val forceDarkToggle = composeTestRule.onNodeWithText(forceDarkStr).performScrollTo()
        val systemDarkOnlyToggle = composeTestRule.onNodeWithText(systemDarkOnlyStr).performScrollTo()

        forceDarkToggle.assertIsOff()
        systemDarkOnlyToggle.assertIsOff()

        // Enable Force Dark Mode, then enable Only when system theme is dark
        forceDarkToggle.performClick()
        forceDarkToggle.assertIsOn()

        systemDarkOnlyToggle.performClick()
        systemDarkOnlyToggle.assertIsOn()

        // Turning Force Dark Mode off resets Only when system theme is dark
        forceDarkToggle.performClick()
        forceDarkToggle.assertIsOff()
        systemDarkOnlyToggle.assertIsOff()
    }

    @Test
    fun testEnablingOverrideAndTogglingSandboxRetainsSharedContainerId() {
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.isUseContainer = true
        val appA =
            dm.websites[0].apply {
                isOverrideGlobalSettings = false
                isUseContainer = false
                isShowExpertSettings = true
                containerId = 8
            }
        dm.websites.add(
            WebApp("https://other.example.com", 1, Const.getDefaultAdBlockConfig()).apply {
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 8
            },
        )
        dm.saveWebAppData()

        val viewModel = WebAppSettingsViewModel()
        val showScreen = androidx.compose.runtime.mutableStateOf(true)
        composeTestRule.setContent {
            NativeAlphaTheme {
                if (showScreen.value) {
                    WebAppSettingsScreen(
                        webappId = testWebAppId,
                        onNavigateBack = {},
                        viewModel = viewModel,
                    )
                }
            }
        }

        val overrideStr = context.getString(R.string.override_global_settings)
        val sandboxStr = context.getString(R.string.enable_sandbox)

        val overrideToggle = composeTestRule.onNodeWithText(overrideStr).performScrollTo()
        overrideToggle.performClick()
        overrideToggle.assertIsOn()

        val sandboxToggle = composeTestRule.onNodeWithText(sandboxStr).performScrollTo()
        sandboxToggle.assertIsOff()
        sandboxToggle.performClick()
        sandboxToggle.assertIsOn()

        composeTestRule.waitForIdle()
        assertEquals(true, viewModel.draftWebApp?.isUseContainer)
        assertEquals(8, viewModel.draftWebApp?.containerId)

        showScreen.value = false
        composeTestRule.waitForIdle()
        assertEquals(8, dm.websites[0].containerId)
        dm.settings.globalWebApp.isUseContainer = false
    }

    @Test
    fun testReEnablingDormantLegacySandboxPreservesLegacyDataDirSuffix() {
        val dm = DataManager.getInstance()
        dm.websites[0].apply {
            baseUrl = "https://linkedin.com"
            isOverrideGlobalSettings = true
            isUseContainer = false
            isShowExpertSettings = true
            containerId = 2
            dataDirSuffix = null
        }
        dm.saveWebAppData()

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

        val sandboxStr = context.getString(R.string.enable_sandbox)
        val sandboxToggle = composeTestRule.onNodeWithText(sandboxStr).performScrollTo()
        sandboxToggle.assertIsOff()
        sandboxToggle.performClick()
        sandboxToggle.assertIsOn()

        composeTestRule.waitForIdle()
        assertEquals(2, viewModel.draftWebApp?.containerId)
        assertEquals("2linkedincom_0", viewModel.draftWebApp?.dataDirSuffix)
    }

    @Test
    fun testFirstTimeSandboxEnableCreatesUniqueNewDataDirSuffix() {
        val dm = DataManager.getInstance()
        dm.websites[0].apply {
            baseUrl = "https://newapp.example"
            isOverrideGlobalSettings = true
            isUseContainer = false
            isShowExpertSettings = true
            containerId = Const.NO_CONTAINER
            dataDirSuffix = null
        }
        dm.saveWebAppData()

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

        val sandboxStr = context.getString(R.string.enable_sandbox)
        val sandboxToggle = composeTestRule.onNodeWithText(sandboxStr).performScrollTo()
        sandboxToggle.performClick()
        sandboxToggle.assertIsOn()

        composeTestRule.waitForIdle()
        val suffix = viewModel.draftWebApp?.dataDirSuffix
        assertEquals(true, suffix?.startsWith("webapp_0_"))
    }

    @Test
    fun testCopyWebAppDebugInfoWorksWithoutOverrideAndOmitsPii() {
        val dm = DataManager.getInstance()
        dm.websites[0].apply {
            baseUrl = "https://private-app.example/secret"
            title = "Secret Title"
            isOverrideGlobalSettings = false
        }
        dm.saveWebAppData()

        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("clear", ""))

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {},
                )
            }
        }

        val copyTitle = context.getString(R.string.copy_web_app_debug_info)
        val node = composeTestRule.onNodeWithText(copyTitle).performScrollTo()
        node.assertIsDisplayed()
        node.assertIsEnabled()
        node.performClick()

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            val text =
                clipboard
                    ?.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString()
                    .orEmpty()
            text.contains("<details>")
        }

        val copied =
            clipboard
                ?.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        org.junit.Assert.assertTrue(copied.contains("Native Alpha Web App Debug Info"))
        org.junit.Assert.assertTrue(copied.contains("Inheriting Global Web App Settings"))
        org.junit.Assert.assertFalse(copied.contains("private-app.example"))
        org.junit.Assert.assertFalse(copied.contains("Secret Title"))
    }

    @Test
    fun testCopyGlobalWebAppDebugInfoCopiesGlobalScopeAndDraftFlags() {
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.isAllowJs = true
        dm.settings.globalWebApp.isUseAdblock = false
        val globalId = dm.settings.globalWebApp.ID

        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("clear", ""))

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = globalId,
                    onNavigateBack = {},
                )
            }
        }

        val adblockTitle = context.getString(R.string.enable_adblock_experimental)
        val adblockToggle = composeTestRule.onNodeWithText(adblockTitle).performScrollTo()
        adblockToggle.assertIsOff()
        adblockToggle.performClick()
        adblockToggle.assertIsOn()

        val copyGlobalTitle = context.getString(R.string.copy_global_web_app_debug_info)
        val copyNode = composeTestRule.onNodeWithText(copyGlobalTitle).performScrollTo()
        copyNode.assertIsDisplayed()
        copyNode.assertIsEnabled()
        copyNode.performClick()

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            val text =
                clipboard
                    ?.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString()
                    .orEmpty()
            text.contains("<details>")
        }

        val copied =
            clipboard
                ?.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        org.junit.Assert.assertTrue(copied.contains("Native Alpha Global Web App Debug Info"))
        org.junit.Assert.assertTrue(copied.contains("Global Web App Template"))
        org.junit.Assert.assertFalse(copied.contains("Inheriting Global Web App Settings"))
        org.junit.Assert.assertTrue(copied.contains("Global Adblock=true"))
    }

    @Test
    fun testSaveButtonPersistsEditedLabelAndNavigatesBack() {
        val viewModel = WebAppSettingsViewModel()
        var navigatedBack = false

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = { navigatedBack = true },
                    viewModel = viewModel,
                )
            }
        }

        val saveBtn = composeTestRule.onNodeWithText(context.getString(R.string.save))
        saveBtn.assertIsDisplayed()
        saveBtn.assertIsNotEnabled()

        val labelField =
            composeTestRule.onNode(
                hasText(context.getString(R.string.label)) and hasSetTextAction(),
            )
        labelField.performTextReplacement("  My Custom Label  ")
        composeTestRule.waitForIdle()

        saveBtn.assertIsEnabled()
        saveBtn.performClick()
        composeTestRule.waitForIdle()

        assertTrue(navigatedBack)
        assertFalse(viewModel.isDirty)

        DataManager.getInstance().loadAppData()
        assertEquals(
            "My Custom Label",
            DataManager.getInstance().getWebAppIgnoringGlobalOverride(testWebAppId, true).title,
        )
    }

    @Test
    fun testBackButtonSavesEditedLabelSynchronouslyBeforeNavigatingBack() {
        val viewModel = WebAppSettingsViewModel()
        var titleAtNavigateBack: String? = null

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = {
                        titleAtNavigateBack =
                            DataManager
                                .getInstance()
                                .getWebAppIgnoringGlobalOverride(testWebAppId, true)
                                ?.title
                    },
                    viewModel = viewModel,
                )
            }
        }

        composeTestRule
            .onNode(hasText(context.getString(R.string.label)) and hasSetTextAction())
            .performTextReplacement("Back Saved Label")
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.back))
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals("Back Saved Label", titleAtNavigateBack)
    }

    @Test
    fun testBlankStartUrlDisablesSaveAndPreservesOriginalUrlOnAutoSave() {
        val viewModel = WebAppSettingsViewModel()
        var navigatedBack = false

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = { navigatedBack = true },
                    viewModel = viewModel,
                )
            }
        }

        val urlField =
            composeTestRule.onNode(
                hasText(context.getString(R.string.start_url)) and hasSetTextAction(),
            )
        urlField.performTextReplacement("   ")
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText(context.getString(R.string.save))
            .assertIsNotEnabled()

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.back))
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(navigatedBack)
        assertEquals(
            "https://example.com",
            DataManager.getInstance().getWebAppIgnoringGlobalOverride(testWebAppId, true).baseUrl,
        )
    }

    @Test
    fun testImeDoneSavesLabelAndShowsConfirmationWithoutExiting() {
        val viewModel = WebAppSettingsViewModel()
        var navigatedBack = false

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = { navigatedBack = true },
                    viewModel = viewModel,
                )
            }
        }

        val labelField =
            composeTestRule.onNode(
                hasText(context.getString(R.string.label)) and hasSetTextAction(),
            )
        labelField.performTextReplacement("IME Saved")
        labelField.performImeAction()
        composeTestRule.waitForIdle()

        assertFalse(navigatedBack)
        assertFalse(viewModel.isDirty)
        assertEquals(
            "IME Saved",
            DataManager.getInstance().getWebAppIgnoringGlobalOverride(testWebAppId, true).title,
        )
        composeTestRule
            .onNodeWithText(context.getString(R.string.settings_saved))
            .assertIsDisplayed()
    }

    @Test
    fun testBlankStartUrlAfterImeDonePreservesMostRecentlySavedUrl() {
        val viewModel = WebAppSettingsViewModel()
        var navigatedBack = false

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = { navigatedBack = true },
                    viewModel = viewModel,
                )
            }
        }

        val urlField =
            composeTestRule.onNode(
                hasText(context.getString(R.string.start_url)) and hasSetTextAction(),
            )
        urlField.performTextReplacement("https://updated.example")
        urlField.performImeAction()
        composeTestRule.waitForIdle()

        assertFalse(viewModel.isDirty)
        assertEquals(
            "https://updated.example",
            DataManager.getInstance().getWebAppIgnoringGlobalOverride(testWebAppId, true).baseUrl,
        )

        urlField.performTextReplacement("   ")
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.back))
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(navigatedBack)
        assertEquals(
            "https://updated.example",
            DataManager.getInstance().getWebAppIgnoringGlobalOverride(testWebAppId, true).baseUrl,
        )
    }

    @Test
    fun testManifestBaseUrlSyncPreservesUrlWhenAnotherSettingIsEditedAndSaved() {
        val viewModel = WebAppSettingsViewModel()
        var navigatedBack = false

        composeTestRule.setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = testWebAppId,
                    onNavigateBack = { navigatedBack = true },
                    viewModel = viewModel,
                )
            }
        }

        val manifestUrl = "https://app.example.com/start"
        val dm = DataManager.getInstance()
        dm.getWebAppIgnoringGlobalOverride(testWebAppId, true).baseUrl = manifestUrl
        dm.saveWebAppData()

        composeTestRule.runOnIdle {
            viewModel.syncSavedBaseUrl(manifestUrl)
        }
        composeTestRule.waitForIdle()

        assertFalse(viewModel.isDirty)
        composeTestRule
            .onNodeWithText(context.getString(R.string.save))
            .assertIsNotEnabled()
        composeTestRule
            .onNode(hasText(manifestUrl) and hasSetTextAction())
            .assertIsDisplayed()

        // Edit another setting and save
        val zoomToggle =
            composeTestRule
                .onNodeWithText(context.getString(R.string.activate_two_finger_zoom))
                .performScrollTo()
        zoomToggle.performClick()
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText(context.getString(R.string.save))
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(navigatedBack)
        assertFalse(viewModel.isDirty)

        dm.loadAppData()
        val saved = dm.getWebAppIgnoringGlobalOverride(testWebAppId, true)
        assertEquals(manifestUrl, saved.baseUrl)
        assertTrue(saved.isEnableZooming)
    }

    @Test
    fun testActivityFragmentResultSyncsManifestBaseUrlWithoutMarkingDirty() {
        val intent =
            Intent(context, WebAppSettingsActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        val controller = Robolectric.buildActivity(WebAppSettingsActivity::class.java, intent).setup()
        val activity = controller.get()
        val viewModel = ViewModelProvider(activity)[WebAppSettingsViewModel::class.java]
        val initial = DataManager.getInstance().getWebAppIgnoringGlobalOverride(testWebAppId, true)
        viewModel.ensureLoaded(testWebAppId, initial)

        // Mismatched webappId should be ignored
        activity.supportFragmentManager.setFragmentResult(
            ShortcutDialogFragment.RESULT_KEY_SHORTCUT_SAVED,
            Bundle().apply {
                putInt(Const.INTENT_WEBAPPID, testWebAppId + 99)
                putString(ShortcutDialogFragment.RESULT_BASE_URL, "https://other.example.com/start")
            },
        )
        assertEquals("https://example.com", viewModel.draftWebApp?.baseUrl)
        assertFalse(viewModel.isDirty)

        // Matching webappId updates baseUrl even without RESULT_TITLE (e.g., dialog canceled after metadata load)
        activity.supportFragmentManager.setFragmentResult(
            ShortcutDialogFragment.RESULT_KEY_SHORTCUT_SAVED,
            Bundle().apply {
                putInt(Const.INTENT_WEBAPPID, testWebAppId)
                putString(ShortcutDialogFragment.RESULT_BASE_URL, "https://manifest.example.com/app")
            },
        )
        assertEquals("https://manifest.example.com/app", viewModel.draftWebApp?.baseUrl)
        assertFalse(viewModel.isDirty)

        controller.destroy()
    }

    @Test
    fun testShortcutDialogConfirmAfterRecreationPreservesStoredManifestBaseUrl() {
        val intent =
            Intent(context, WebAppSettingsActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        val controller = Robolectric.buildActivity(WebAppSettingsActivity::class.java, intent).setup()
        val activity = controller.get()
        val dm = DataManager.getInstance()
        val initial = dm.getWebAppIgnoringGlobalOverride(testWebAppId, true)

        // Original dialog created with initial URL A and attached to FragmentManager
        val originalDialog = ShortcutDialogFragment.newInstance(initial.deepCopy())
        val originalArgs = Bundle(originalDialog.arguments)
        activity.supportFragmentManager
            .beginTransaction()
            .add(originalDialog, "shortcut-dialog")
            .commitNow()

        // Metadata fetch saves manifest URL B to storage and updates dialog baseUrl
        val manifestUrl = "https://manifest.example.com/start"
        dm.getWebAppIgnoringGlobalOverride(testWebAppId, true).baseUrl = manifestUrl
        dm.saveWebAppData()
        originalDialog.baseUrl = manifestUrl

        // Simulate activity + fragment recreation (e.g. device rotation)
        val savedActivityState = Bundle()
        controller
            .pause()
            .saveInstanceState(savedActivityState)
            .stop()
            .destroy()

        val recreatedController =
            Robolectric
                .buildActivity(WebAppSettingsActivity::class.java, intent)
                .create(savedActivityState)
                .start()
                .resume()
        val recreatedActivity = recreatedController.get()
        val recreatedViewModel = ViewModelProvider(recreatedActivity)[WebAppSettingsViewModel::class.java]
        recreatedViewModel.ensureLoaded(
            testWebAppId,
            dm.getWebAppIgnoringGlobalOverride(testWebAppId, true),
        )

        val restoredDialog =
            recreatedActivity.supportFragmentManager.findFragmentByTag("shortcut-dialog") as ShortcutDialogFragment
        assertEquals(manifestUrl, restoredDialog.baseUrl)

        // Even if recreated with only original stale arguments before a second fetch completes,
        // confirming must publish the stored manifest URL B rather than overwriting with A
        val recreatedWithStaleArgs =
            ShortcutDialogFragment().apply {
                arguments = Bundle(originalArgs)
            }
        recreatedActivity.supportFragmentManager
            .beginTransaction()
            .add(recreatedWithStaleArgs, "recreated-shortcut-dialog")
            .commitNow()

        recreatedWithStaleArgs.addShortcutToHomeScreen("Renamed App", null)

        assertEquals("Renamed App", recreatedViewModel.draftWebApp?.title)
        assertEquals(manifestUrl, recreatedViewModel.draftWebApp?.baseUrl)
        assertEquals(
            manifestUrl,
            dm.getWebAppIgnoringGlobalOverride(testWebAppId, true).baseUrl,
        )

        recreatedController.destroy()
    }
}
