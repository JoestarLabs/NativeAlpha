package com.cylonid.nativealpha.util

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowToggleableShortcutManager::class, ShadowToggleableShortcutInfo::class])
class ShortcutIconUtilsTest {
    private lateinit var context: Context

    @Before
    fun setup() {
        ShadowToggleableShortcutManager.reset()
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testSaveGetAndHasIcon() {
        val webAppId = 999
        ShortcutIconUtils.deleteIcon(context, webAppId)
        assertFalse(ShortcutIconUtils.hasIcon(context, webAppId))
        assertNull(ShortcutIconUtils.getIcon(context, webAppId))

        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val saved = ShortcutIconUtils.saveIcon(context, webAppId, bitmap)
        assertTrue("Icon should be saved successfully", saved)

        assertTrue(ShortcutIconUtils.hasIcon(context, webAppId))
        val loaded = ShortcutIconUtils.getIcon(context, webAppId)
        assertNotNull("Loaded bitmap should not be null", loaded)
        assertEquals(64, loaded!!.width)
        assertEquals(64, loaded.height)

        val deleted = ShortcutIconUtils.deleteIcon(context, webAppId)
        assertTrue("Icon should be deleted successfully", deleted)
        assertFalse(ShortcutIconUtils.hasIcon(context, webAppId))
        assertNull(ShortcutIconUtils.getIcon(context, webAppId))
    }

    @Test
    fun testCreateMonogramIcon() {
        val monogram = ShortcutIconUtils.createMonogramIcon("GitHub", 128)
        assertNotNull(monogram)
        assertEquals(128, monogram.width)
        assertEquals(128, monogram.height)

        val emptyMonogram = ShortcutIconUtils.createMonogramIcon("", 96)
        assertNotNull(emptyMonogram)
        assertEquals(96, emptyMonogram.width)
        assertEquals(96, emptyMonogram.height)
    }

    @Test
    fun testGetWidthFromIcon() {
        assertEquals(192, ShortcutIconUtils.getWidthFromIcon("192x192"))
        assertEquals(48, ShortcutIconUtils.getWidthFromIcon("48*48"))
        assertEquals(64, ShortcutIconUtils.getWidthFromIcon("64×64"))
        assertEquals(1, ShortcutIconUtils.getWidthFromIcon("any"))
        assertEquals(1, ShortcutIconUtils.getWidthFromIcon(""))
    }

    @Test
    fun testGetFallbackIconUrls() {
        val urls = ShortcutIconUtils.getFallbackIconUrls("https://www.github.com/login")
        assertEquals(3, urls.size)
        assertTrue(urls.contains("https://github.com/favicon.ico"))
        assertTrue(urls.contains("https://icons.duckduckgo.com/ip3/github.com.ico"))
        assertTrue(urls.contains("https://www.google.com/s2/favicons?domain=github.com&sz=128"))

        val simpleUrls = ShortcutIconUtils.getFallbackIconUrls("example.org")
        assertEquals(3, simpleUrls.size)
        assertTrue(simpleUrls.contains("https://example.org/favicon.ico"))

        val emptyUrls = ShortcutIconUtils.getFallbackIconUrls("")
        assertTrue(emptyUrls.isEmpty())
    }

    @Test
    fun testDownscaleIfNecessary() {
        // Small bitmap should not be downscaled
        val small = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val same = ShortcutIconUtils.downscaleIfNecessary(small, 256)
        assertEquals(128, same.width)
        assertEquals(128, same.height)

        // Large bitmap (1024x512) should be scaled down while preserving aspect ratio
        val large = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
        val downscaled = ShortcutIconUtils.downscaleIfNecessary(large, 256)
        assertTrue(downscaled.width <= 256)
        assertTrue(downscaled.height <= 256)
        assertEquals(256, downscaled.width)
        assertEquals(128, downscaled.height)
    }

    @Test
    fun testCleanupOrphanedIcons() {
        val validId1 = 101
        val validId2 = 102
        val orphanedId = 999

        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        ShortcutIconUtils.saveIcon(context, validId1, bmp)
        ShortcutIconUtils.saveIcon(context, validId2, bmp)
        ShortcutIconUtils.saveIcon(context, orphanedId, bmp)

        assertTrue(ShortcutIconUtils.hasIcon(context, validId1))
        assertTrue(ShortcutIconUtils.hasIcon(context, validId2))
        assertTrue(ShortcutIconUtils.hasIcon(context, orphanedId))

        // Cleanup orphaned icons keeping only validId1 and validId2
        ShortcutIconUtils.cleanupOrphanedIcons(context, listOf(validId1, validId2))

        assertTrue("Valid ID 1 should be preserved", ShortcutIconUtils.hasIcon(context, validId1))
        assertTrue("Valid ID 2 should be preserved", ShortcutIconUtils.hasIcon(context, validId2))
        assertFalse("Orphaned ID should be cleaned up", ShortcutIconUtils.hasIcon(context, orphanedId))

        // Clean up remaining
        ShortcutIconUtils.deleteIcon(context, validId1)
        ShortcutIconUtils.deleteIcon(context, validId2)
    }

    @Test
    fun testInvalidWebAppIdIgnored() {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        assertFalse(ShortcutIconUtils.saveIcon(context, -1, bmp))
        assertNull(ShortcutIconUtils.getIcon(context, -1))
        assertFalse(ShortcutIconUtils.hasIcon(context, -1))
        assertFalse(ShortcutIconUtils.deleteIcon(context, -1))
    }

    @Test
    fun testTmpFileCleanup() {
        val webAppId = 555
        val iconsDir = ShortcutIconUtils.getIconsDir(context)
        val strayTmp = java.io.File(iconsDir, "$webAppId.tmp")
        strayTmp.writeText("corrupt/unfinished tmp data")
        assertTrue(strayTmp.exists())

        ShortcutIconUtils.cleanupOrphanedIcons(context, listOf(webAppId))
        assertFalse("Stray .tmp file must be deleted during cleanup", strayTmp.exists())
    }

    @Test
    fun testCorruptFileCleanedUpOnGet() {
        val webAppId = 777
        ShortcutIconUtils.clearMemoryCache()
        val iconFile = ShortcutIconUtils.getIconFile(context, webAppId)
        iconFile.writeBytes(ByteArray(0)) // 0-byte empty/corrupted file
        assertTrue(iconFile.exists())

        val result = ShortcutIconUtils.getIcon(context, webAppId)
        assertNull(result)
        assertFalse("Corrupt/empty file must be deleted upon get", iconFile.exists())
    }

    @Test
    fun testMemoryCacheEviction() {
        val webAppId = 888
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        ShortcutIconUtils.saveIcon(context, webAppId, bmp)
        assertTrue(ShortcutIconUtils.hasIcon(context, webAppId))

        ShortcutIconUtils.clearMemoryCache()
        // Icon should still be retrievable from disk and repopulate cache
        val reloaded = ShortcutIconUtils.getIcon(context, webAppId)
        assertNotNull(reloaded)
        ShortcutIconUtils.deleteIcon(context, webAppId)
    }

    @Test
    fun testUpdatePinnedShortcutsNoCrash() {
        val webAppId = 42
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        // Should execute smoothly without crashing even if no pinned shortcuts exist in test environment
        ShortcutIconUtils.updatePinnedShortcuts(context, webAppId, bmp)
        ShortcutIconUtils.updatePinnedShortcuts(context, -1, bmp)
    }

    @Test
    fun testFetchBitmapFromNetworkSizeConstraint() {
        // Empty url returns null
        assertNull(ShortcutIconUtils.fetchBitmapFromNetwork(""))
    }

    @Test
    fun testSyncPinnedShortcutIntentsMigratesStaleShortcutToTrampoline() {
        val app =
            com.cylonid.nativealpha.model.WebApp("https://amazon.example", 7, 0).apply {
                isUseContainer = true
                containerId = 1
                isOverrideGlobalSettings = false
            }
        val expected = WebViewLauncher.createShortcutIntent(app, context)!!

        val staleIntent =
            android.content.Intent(WebViewLauncher.createWebViewIntent(app, context)!!).apply {
                setClassName(context, com.cylonid.nativealpha.WebSandboxActivity0::class.java.name)
                flags =
                    android.content.Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            }
        assertFalse(ShortcutIconUtils.intentsMatchForLaunch(staleIntent, expected))

        val scManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)!!
        val staleShortcut =
            android.content.pm.ShortcutInfo
                .Builder(context, "amazon-7")
                .setShortLabel("Amazon")
                .setIntent(staleIntent)
                .build()
        scManager.requestPinShortcut(staleShortcut, null)

        kotlinx.coroutines.runBlocking {
            ShortcutIconUtils.syncPinnedShortcutIntentsJob(context, listOf(app))?.join()
        }

        val updated = scManager.pinnedShortcuts.first { it.id == "amazon-7" }
        assertTrue(ShortcutIconUtils.intentsMatchForLaunch(updated.intent, expected))
    }

    @Test
    fun testSupersededSyncPinnedShortcutIntentsJobDoesNotOverwriteLatestConfig() {
        val staleApp =
            com.cylonid.nativealpha.model.WebApp("https://amazon.example", 8, 0).apply {
                isUseContainer = true
                containerId = 0
            }
        val latestApp =
            com.cylonid.nativealpha.model.WebApp("https://amazon.example", 8, 0).apply {
                isUseContainer = true
                containerId = 2
            }
        val initialIntent =
            android.content.Intent(WebViewLauncher.createWebViewIntent(staleApp, context)!!).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_NEW_DOCUMENT or android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            }
        val scManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)!!
        scManager.requestPinShortcut(
            android.content.pm.ShortcutInfo
                .Builder(context, "amazon-8")
                .setShortLabel("Amazon")
                .setIntent(initialIntent)
                .build(),
            null,
        )

        val job1 = ShortcutIconUtils.syncPinnedShortcutIntentsJob(context, listOf(staleApp))
        val job2 = ShortcutIconUtils.syncPinnedShortcutIntentsJob(context, listOf(latestApp))
        kotlinx.coroutines.runBlocking {
            job1?.join()
            job2?.join()
        }

        val updated = scManager.pinnedShortcuts.first { it.id == "amazon-8" }
        val expectedLatest = WebViewLauncher.createShortcutIntent(latestApp, context)!!
        assertTrue(ShortcutIconUtils.intentsMatchForLaunch(updated.intent, expectedLatest))
    }

    @Test
    fun testEnableShortcutsReEnablesDisabledStableAndLegacyShortcuts() {
        val scManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)!!
        val intent =
            android.content.Intent(context, com.cylonid.nativealpha.ShortcutLauncherActivity::class.java).apply {
                action = android.content.Intent.ACTION_VIEW
                putExtra(Const.INTENT_WEBAPPID, 15)
            }
        scManager.requestPinShortcut(
            android.content.pm.ShortcutInfo
                .Builder(context, "webapp_15")
                .setShortLabel("Stable")
                .setIntent(intent)
                .build(),
            null,
        )
        scManager.requestPinShortcut(
            android.content.pm.ShortcutInfo
                .Builder(context, "LegacyTitle")
                .setShortLabel("Legacy")
                .setIntent(intent)
                .build(),
            null,
        )
        scManager.disableShortcuts(listOf("webapp_15", "LegacyTitle"))
        assertTrue(scManager.pinnedShortcuts.filter { it.id == "webapp_15" || it.id == "LegacyTitle" }.none { it.isEnabled })

        kotlinx.coroutines.runBlocking {
            ShortcutIconUtils.enableShortcutsJob(listOf(15), context)?.join()
        }

        val stable = scManager.pinnedShortcuts.first { it.id == "webapp_15" }
        val legacy = scManager.pinnedShortcuts.first { it.id == "LegacyTitle" }
        assertTrue(stable.isEnabled)
        assertTrue(legacy.isEnabled)
    }

    @Test
    fun testRapidDeleteThenEnableLeavesShortcutEnabledRegardlessOfWorkerOrder() {
        val scManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)!!
        val intent =
            android.content.Intent(context, com.cylonid.nativealpha.ShortcutLauncherActivity::class.java).apply {
                action = android.content.Intent.ACTION_VIEW
                putExtra(Const.INTENT_WEBAPPID, 16)
            }
        scManager.requestPinShortcut(
            android.content.pm.ShortcutInfo
                .Builder(context, "webapp_16")
                .setShortLabel("App 16")
                .setIntent(intent)
                .build(),
            null,
        )

        val deleteJob = ShortcutIconUtils.deleteShortcutsJob(listOf(16), context)
        val enableJob = ShortcutIconUtils.enableShortcutsJob(listOf(16), context)
        kotlinx.coroutines.runBlocking {
            deleteJob?.join()
            enableJob?.join()
        }

        val shortcut = scManager.pinnedShortcuts.first { it.id == "webapp_16" }
        assertTrue("Restored shortcut must stay enabled after rapid delete -> undo", shortcut.isEnabled)
    }

    @Test
    fun testLegacyShortcutNamedWebAppIdDoesNotMatchOtherAppOnDeleteOrEnable() {
        val scManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)!!
        val app3Intent =
            android.content.Intent(context, com.cylonid.nativealpha.ShortcutLauncherActivity::class.java).apply {
                action = android.content.Intent.ACTION_VIEW
                putExtra(Const.INTENT_WEBAPPID, 3)
            }
        scManager.requestPinShortcut(
            android.content.pm.ShortcutInfo
                .Builder(context, "webapp_7")
                .setShortLabel("webapp_7")
                .setIntent(app3Intent)
                .build(),
            null,
        )

        kotlinx.coroutines.runBlocking {
            ShortcutIconUtils.deleteShortcutsJob(listOf(7), context)?.join()
        }
        assertTrue(
            "Deleting app 7 must not disable app 3's legacy shortcut titled webapp_7",
            scManager.pinnedShortcuts.first { it.id == "webapp_7" }.isEnabled,
        )

        scManager.disableShortcuts(listOf("webapp_7"))
        kotlinx.coroutines.runBlocking {
            ShortcutIconUtils.enableShortcutsJob(listOf(7), context)?.join()
        }
        assertFalse(
            "Enabling app 7 must not re-enable app 3's disabled legacy shortcut titled webapp_7",
            scManager.pinnedShortcuts.first { it.id == "webapp_7" }.isEnabled,
        )
    }

    @Test
    fun testSyncPinnedShortcutIntentsMigratesLegacyTrampolineToDirectTargetAndRespectsGlobalSandbox() {
        val dm = DataManager.getInstance()
        dm.websites.clear()
        dm.settings.globalWebApp.isUseContainer = true
        val app =
            WebApp("https://example.com", 0, 0).apply {
                title = "Migrated App"
                isOverrideGlobalSettings = false
                isUseContainer = false
                containerId = 6
            }
        dm.websites.add(app)

        val scManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)!!
        val legacyTrampolineIntent =
            android.content.Intent(context, com.cylonid.nativealpha.ShortcutLauncherActivity::class.java).apply {
                action = android.content.Intent.ACTION_VIEW
                data = android.net.Uri.parse("nativealpha://webapp/0")
                putExtra(Const.INTENT_WEBAPPID, 0)
                addFlags(
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                        android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
            }
        scManager.requestPinShortcut(
            android.content.pm.ShortcutInfo
                .Builder(context, "webapp_0")
                .setShortLabel("Migrated App")
                .setIntent(legacyTrampolineIntent)
                .build(),
            null,
        )

        kotlinx.coroutines.runBlocking {
            ShortcutIconUtils.syncPinnedShortcutIntentsJob(context, dm.activeWebsites)?.join()
        }

        val updated = scManager.pinnedShortcuts.first { it.id == "webapp_0" }
        assertEquals(
            com.cylonid.nativealpha.WebSandboxActivity6::class.java.name,
            updated.intent?.component?.className,
        )
        assertEquals(0, updated.intent!!.flags and android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION)
        dm.settings.globalWebApp.isUseContainer = false
    }

    @Test
    fun testIntentsMatchForLaunchIgnoresOsManagedFlagsAndDetectsRelevantChanges() {
        val sandboxedApp =
            WebApp("https://example.com", 42, 0).apply {
                isUseContainer = true
                containerId = 4
            }
        val expected = WebViewLauncher.createShortcutIntent(sandboxedApp, context)!!

        // OS-added/stripped flags must not trigger redundant updateShortcuts calls.
        val osNormalized =
            android.content.Intent(expected).apply {
                flags =
                    android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        assertTrue(ShortcutIconUtils.intentsMatchForLaunch(osNormalized, expected))

        val withNewDocument =
            android.content.Intent(expected).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            }
        assertFalse(ShortcutIconUtils.intentsMatchForLaunch(withNewDocument, expected))

        val withNoAnimation =
            android.content.Intent(expected).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
        assertFalse(ShortcutIconUtils.intentsMatchForLaunch(withNoAnimation, expected))

        val withExcludeFromRecents =
            android.content.Intent(expected).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            }
        assertFalse(ShortcutIconUtils.intentsMatchForLaunch(withExcludeFromRecents, expected))

        val withDifferentWebAppId =
            android.content.Intent(expected).apply {
                putExtra(Const.INTENT_WEBAPPID, 99)
            }
        assertFalse(ShortcutIconUtils.intentsMatchForLaunch(withDifferentWebAppId, expected))
    }
}
