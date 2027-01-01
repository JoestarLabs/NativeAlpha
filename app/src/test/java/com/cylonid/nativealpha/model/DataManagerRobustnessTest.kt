package com.cylonid.nativealpha.model

import android.content.Context
import android.util.Base64
import android.util.Base64OutputStream
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.util.Const
import com.himanshurawat.hasher.HashType
import com.himanshurawat.hasher.Hasher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream
import java.util.Date
import java.util.TreeMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataManagerRobustnessTest {
    private lateinit var context: Context
    private lateinit var dataManager: DataManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dataManager = DataManager.getInstance()
        dataManager.websites.clear()
        dataManager.saveWebAppData()
    }

    @After
    fun tearDown() {
        dataManager.websites.clear()
        dataManager.saveWebAppData()
    }

    @Test
    fun testGetSuccessorAndPredecessorSkipInactiveEntriesAndWrap() {
        val app0 = WebApp("https://zero.example", 0, 0).apply { isActiveEntry = true }
        val app1 = WebApp("https://one.example", 1, 1).apply { isActiveEntry = false }
        val app2 = WebApp("https://two.example", 2, 2).apply { isActiveEntry = true }
        dataManager.websites.addAll(listOf(app0, app1, app2))

        assertEquals(2, dataManager.getSuccessor(0).ID)
        assertEquals(0, dataManager.getSuccessor(2).ID)
        assertEquals(0, dataManager.getPredecessor(2).ID)
        assertEquals(2, dataManager.getPredecessor(0).ID)
    }

    @Test
    fun testReplaceWebAppUpdatesEntryAndPersists() {
        val app0 = WebApp("https://initial.example", 0, 0).apply { title = "Initial" }
        dataManager.websites.add(app0)
        dataManager.saveWebAppData()

        val updated =
            WebApp("https://initial.example", 0, 0).apply {
                title = "Updated"
                isAllowJs = false
            }
        dataManager.replaceWebApp(updated)
        dataManager.loadAppData()

        val loaded = dataManager.getWebAppIgnoringGlobalOverride(0, true)
        assertEquals("Updated", loaded.title)
        assertEquals(false, loaded.isAllowJs)
    }

    @Test
    fun testGlobalWebAppOverridesNonOverridingWebAppSettings() {
        dataManager.settings.globalWebApp.apply {
            isAllowJs = false
            isForceDarkMode = true
        }
        val app0 =
            WebApp("https://example.com", 0, 0).apply {
                isOverrideGlobalSettings = false
                isAllowJs = true
                isForceDarkMode = false
            }
        dataManager.websites.add(app0)

        val effective = dataManager.getWebApp(0)
        assertNotSame(app0, effective)
        assertEquals(false, effective.isAllowJs)
        assertTrue(effective.isForceDarkMode)
        val extraConfig = AdblockConfig("extra", "extra-list")
        effective.adBlockSettings.add(extraConfig)
        assertFalse(
            dataManager.settings.globalWebApp.adBlockSettings
                .contains(extraConfig),
        )
    }

    @Test
    fun testGetSuccessorAndPredecessorReturnNullWhenEmptyOrAllInactive() {
        assertNull(dataManager.getSuccessor(0))
        assertNull(dataManager.getPredecessor(0))

        dataManager.websites.add(WebApp("https://inactive.example", 0, 0).apply { isActiveEntry = false })
        assertNull(dataManager.getSuccessor(0))
        assertNull(dataManager.getPredecessor(0))
    }

    @Test
    fun testReplaceWebAppIgnoresOutOfBoundsId() {
        val outOfBounds = WebApp("https://oob.example", 99, 99)
        dataManager.replaceWebApp(outOfBounds)
        assertTrue(dataManager.websites.isEmpty())
    }

    @Test
    fun testLoadAppDataHandlesCorruptOrNullJsonGracefully() {
        val iconFile =
            com.cylonid.nativealpha.util.ShortcutIconUtils
                .getIconFile(context, 7)
        iconFile.writeText("keep-me")
        dataManager.settings.apply {
            themeId = 2
            isClearCache = true
            globalWebApp.containerId = 4
        }

        val prefs = context.getSharedPreferences("WEBSITEDATA", Context.MODE_PRIVATE)
        prefs
            .edit()
            .putString("WEBSITEDATA", "{not-valid-json")
            .putString("GLOBALSETTINGS", "null")
            .commit()

        dataManager.loadAppData()
        assertNotNull(dataManager.websites)
        assertNotNull(dataManager.settings)
        assertEquals(0, dataManager.settings.themeId)
        assertFalse(dataManager.settings.isClearCache)
        assertEquals(Const.NO_CONTAINER, dataManager.settings.globalWebApp.containerId)
        assertTrue(iconFile.exists())
        iconFile.delete()
    }

    @Test
    fun testLoadSharedPreferencesRejectsUnauthorizedSerializedClass() {
        val mapWithDisallowedClass = TreeMap<String, Any>().apply { put("evil", Date(0)) }
        val baos = ByteArrayOutputStream()
        Base64OutputStream(baos, Base64.DEFAULT).use { b64 ->
            ObjectOutputStream(b64).use { oos ->
                oos.writeObject(Hasher.hash(mapWithDisallowedClass.toString(), HashType.SHA_256))
                oos.writeObject(mapWithDisallowedClass)
            }
        }
        assertFalse(dataManager.loadSharedPreferences(ByteArrayInputStream(baos.toByteArray())))
    }

    @Test
    fun testLoadAppDataDoesNotRunLegacyMigrationWhenGlobalSettingsStoredAsJson() {
        dataManager.settings.apply {
            isClearCache = false
            themeId = 1
        }
        dataManager.saveGlobalSettings()

        // Seed stale legacy boolean key; should be ignored when globalSettingsStoredAsJson=true
        val prefs = context.getSharedPreferences("WEBSITEDATA", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("Cache", true).commit()

        dataManager.loadAppData()
        assertFalse(dataManager.settings.isClearCache)
        assertEquals(1, dataManager.settings.themeId)
    }

    @Test
    fun testLoadAppDataImportsLegacyGlobalSettingsWhenJsonFlagAndBlobAbsent() {
        dataManager.settings.apply {
            isClearCache = false
            themeId = 0
        }
        val prefs = context.getSharedPreferences("WEBSITEDATA", Context.MODE_PRIVATE)
        prefs
            .edit()
            .remove("GLOBALSETTINGS")
            .remove("globalSettingsStoredAsJson")
            .putBoolean("Cache", true)
            .putInt("UITheme", 1)
            .commit()

        dataManager.loadAppData()
        assertTrue(dataManager.settings.isClearCache)
        assertEquals(1, dataManager.settings.themeId)
    }

    @Test
    fun testGlobalSandboxResolvesContainerIdsAndPreservesPerAppOverrideAndCookies() {
        dataManager.websites.clear()
        val inheritingA =
            WebApp("https://alpha.example", 0, 0).apply {
                isOverrideGlobalSettings = false
                isUseContainer = false
                containerId = Const.NO_CONTAINER
            }
        val inheritingB =
            WebApp("https://beta.example", 1, 1).apply {
                isOverrideGlobalSettings = false
                isUseContainer = false
                containerId = Const.NO_CONTAINER
            }
        val overridingPlain =
            WebApp("https://plain.example", 2, 2).apply {
                isOverrideGlobalSettings = true
                isUseContainer = false
                containerId = Const.NO_CONTAINER
            }
        dataManager.websites.addAll(listOf(inheritingA, inheritingB, overridingPlain))

        dataManager.settings.globalWebApp.isUseContainer = true
        dataManager.settings.globalWebApp.containerId = Const.NO_CONTAINER
        assertTrue(dataManager.ensureContainerIdsForGlobalSandbox())

        val resolvedA = dataManager.getWebApp(0)!!
        val resolvedB = dataManager.getWebApp(1)!!
        val resolvedPlain = dataManager.getWebApp(2)!!

        assertTrue(resolvedA.isUseContainer)
        assertTrue(resolvedB.isUseContainer)
        assertTrue(SandboxManager.isValidSandboxId(resolvedA.containerId))
        assertTrue(SandboxManager.isValidSandboxId(resolvedB.containerId))
        assertTrue(resolvedA.containerId != resolvedB.containerId)
        assertFalse(resolvedPlain.isUseContainer)
        assertEquals(Const.NO_CONTAINER, resolvedPlain.containerId)
        assertEquals(Const.NO_CONTAINER, dataManager.settings.globalWebApp.containerId)

        // Toggling global sandbox off and back on must preserve each app's original containerId.
        val originalContainerA = resolvedA.containerId
        dataManager.settings.globalWebApp.isUseContainer = false
        assertFalse(dataManager.getWebApp(0)!!.isUseContainer)

        dataManager.settings.globalWebApp.isUseContainer = true
        val reenabledA = dataManager.getWebApp(0)!!
        assertTrue(reenabledA.isUseContainer)
        assertEquals(originalContainerA, reenabledA.containerId)
    }

    @Test
    fun testGetWebAppLazilyAssignsContainerIdWhenGlobalSandboxEnabledForUnassignedApp() {
        dataManager.websites.clear()
        val unassigned =
            WebApp("https://lazy.example", 0, 0).apply {
                isOverrideGlobalSettings = false
                isUseContainer = false
                containerId = Const.NO_CONTAINER
            }
        dataManager.websites.add(unassigned)
        dataManager.settings.globalWebApp.isUseContainer = true

        val resolved = dataManager.getWebApp(0)!!
        assertTrue(resolved.isUseContainer)
        assertTrue(SandboxManager.isValidSandboxId(resolved.containerId))
        assertEquals(resolved.containerId, dataManager.websites[0].containerId)
    }

    @Test
    fun testGetWebAppDoesNotOverwriteUnrelatedPersistedEditsOnLazyContainerResolution() {
        dataManager.websites.clear()
        val appA =
            WebApp("https://a.example", 0, 0).apply {
                title = "Old A"
                isOverrideGlobalSettings = false
                containerId = Const.NO_CONTAINER
            }
        val appC =
            WebApp("https://c.example", 1, 1).apply {
                title = "Edited C"
                isOverrideGlobalSettings = true
                isUseAdblock = true
            }
        dataManager.websites.addAll(listOf(appA, appC))
        dataManager.saveWebAppData()

        // Simulate stale in-memory list in another process where C still has old title/adblock=false.
        dataManager.websites[1].title = "Stale C"
        dataManager.websites[1].isUseAdblock = false
        dataManager.settings.globalWebApp.isUseContainer = true

        val resolvedA = dataManager.getWebApp(0)!!
        assertTrue(resolvedA.isUseContainer)
        assertTrue(SandboxManager.isValidSandboxId(resolvedA.containerId))

        // Reloading from SharedPreferences must still retain "Edited C" (never overwritten by stale save).
        dataManager.loadAppData()
        assertEquals("Edited C", dataManager.websites[1].title)
        assertTrue(dataManager.websites[1].isUseAdblock)
        dataManager.settings.globalWebApp.isUseContainer = false
    }

    @Test
    fun testReplaceWebAppPreservesPermissionApprovedAfterDraftCopyAndRetainsGlobalSettingsCopy() {
        dataManager.settings.globalWebApp.apply {
            isForceDarkMode = true
            isAllowCookies = false
        }
        val stored =
            WebApp("https://perm.example", 0, 0).apply {
                title = "Initial"
                isOverrideGlobalSettings = false
                isForceDarkMode = false
                isAllowCookies = true
                isCameraPermission = false
            }
        dataManager.addWebsite(stored)

        // Settings screen copies draft before permission approval arrives
        val draft = WebApp(dataManager.getWebAppIgnoringGlobalOverride(0, true))
        draft.title = "Renamed"

        // Sandbox approves camera permission while settings screen is open
        assertTrue(dataManager.enablePermissionAndPersist(0, WebAppDataProvider.PERMISSION_CAMERA))

        // Settings screen saves its stale draft
        dataManager.replaceWebApp(draft)
        dataManager.loadAppData()

        val loaded = dataManager.getWebAppIgnoringGlobalOverride(0, true)
        assertEquals("Renamed", loaded.title)
        assertTrue(loaded.isCameraPermission)
        assertTrue(loaded.isOverrideGlobalSettings)
        assertTrue(loaded.isForceDarkMode)
        assertFalse(loaded.isAllowCookies)
    }

    @Test
    fun testReplaceWebAppPreservesPermissionApprovedAfterDraftCopyWithoutClobberingOverridingEdits() {
        dataManager.settings.globalWebApp.apply {
            isForceDarkMode = true
        }
        val stored =
            WebApp("https://override.example", 0, 0).apply {
                title = "Initial"
                isOverrideGlobalSettings = true
                isForceDarkMode = false
                isAllowLocationAccess = false
            }
        dataManager.addWebsite(stored)

        val draft = WebApp(dataManager.getWebAppIgnoringGlobalOverride(0, true))
        draft.screenOrientation = ScreenOrientation.LANDSCAPE.id

        assertTrue(dataManager.enablePermissionAndPersist(0, WebAppDataProvider.PERMISSION_LOCATION))

        dataManager.replaceWebApp(draft)
        dataManager.loadAppData()

        val loaded = dataManager.getWebAppIgnoringGlobalOverride(0, true)
        assertEquals(ScreenOrientation.LANDSCAPE.id, loaded.screenOrientation)
        assertTrue(loaded.isAllowLocationAccess)
        assertTrue(loaded.isOverrideGlobalSettings)
        assertFalse(loaded.isForceDarkMode)
    }

    @Test
    fun testReplaceWebAppAllowsDisablingPermissionApprovedBeforeDraftCopy() {
        val stored =
            WebApp("https://disable.example", 0, 0).apply {
                isOverrideGlobalSettings = true
                isMicrophonePermission = false
            }
        dataManager.addWebsite(stored)

        // Permission approved BEFORE settings screen opens
        assertTrue(dataManager.enablePermissionAndPersist(0, WebAppDataProvider.PERMISSION_MICROPHONE))

        // User opens settings, sees microphone enabled, and explicitly turns it off
        val draft = WebApp(dataManager.getWebAppIgnoringGlobalOverride(0, true))
        assertTrue(draft.isMicrophonePermission)
        draft.isMicrophonePermission = false

        dataManager.replaceWebApp(draft)
        dataManager.loadAppData()

        val loaded = dataManager.getWebAppIgnoringGlobalOverride(0, true)
        assertFalse(loaded.isMicrophonePermission)
    }
}
