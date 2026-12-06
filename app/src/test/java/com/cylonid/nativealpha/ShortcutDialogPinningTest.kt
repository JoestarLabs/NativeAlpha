package com.cylonid.nativealpha

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.util.Const
import com.cylonid.nativealpha.util.ShadowToggleableShortcutInfo
import com.cylonid.nativealpha.util.ShadowToggleableShortcutManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowToggleableShortcutManager::class, ShadowToggleableShortcutInfo::class])
class ShortcutDialogPinningTest {
    private lateinit var context: Context
    private lateinit var scManager: ShortcutManager

    @Before
    fun setUp() {
        ShadowToggleableShortcutManager.reset()
        context = ApplicationProvider.getApplicationContext()
        scManager = context.getSystemService(ShortcutManager::class.java)!!
    }

    private fun buildCompatShortcut(
        id: String,
        webappId: Int,
        label: String = "Test App",
    ): ShortcutInfoCompat {
        val intent =
            Intent(context, ShortcutLauncherActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(Const.INTENT_WEBAPPID, webappId)
            }
        return ShortcutInfoCompat
            .Builder(context, id)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIntent(intent)
            .build()
    }

    private fun buildPlatformShortcut(
        id: String,
        webappId: Int,
        label: String = "Test App",
    ): ShortcutInfo {
        val intent =
            Intent(context, ShortcutLauncherActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(Const.INTENT_WEBAPPID, webappId)
            }
        return ShortcutInfo
            .Builder(context, id)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIntent(intent)
            .build()
    }

    @Test
    fun testPinsNewShortcutWhenNoneExists() {
        var pinRequested = false
        val compat = buildCompatShortcut("webapp_7", 7, "Amazon")

        val pinned =
            ShortcutDialogFragment.pinOrEnableShortcut(
                context = context,
                scManager = scManager,
                pinShortcutInfo = compat,
                webappId = 7,
                requestPin = { _, _ ->
                    pinRequested = true
                    true
                },
            )

        assertTrue(pinned)
        assertTrue(pinRequested)
    }

    @Test
    fun testDetectsExistingEnabledStableIdShortcut() {
        scManager.requestPinShortcut(buildPlatformShortcut("webapp_7", 7, "Amazon"), null)
        var pinRequested = false
        val compat = buildCompatShortcut("webapp_7", 7, "Amazon")

        val pinned =
            ShortcutDialogFragment.pinOrEnableShortcut(
                context = context,
                scManager = scManager,
                pinShortcutInfo = compat,
                webappId = 7,
                requestPin = { _, _ ->
                    pinRequested = true
                    true
                },
            )

        assertFalse(pinned)
        assertFalse(pinRequested)
    }

    @Test
    fun testDetectsExistingEnabledLegacyTitleBasedShortcutByWebAppId() {
        scManager.requestPinShortcut(buildPlatformShortcut("Amazon", 7, "Amazon"), null)
        var pinRequested = false
        val compat = buildCompatShortcut("webapp_7", 7, "Amazon")

        val pinned =
            ShortcutDialogFragment.pinOrEnableShortcut(
                context = context,
                scManager = scManager,
                pinShortcutInfo = compat,
                webappId = 7,
                requestPin = { _, _ ->
                    pinRequested = true
                    true
                },
            )

        assertFalse(pinned)
        assertFalse(pinRequested)
    }

    @Test
    fun testReEnablesAndUpdatesDisabledSameIdShortcutWithoutCallingRequestPin() {
        scManager.requestPinShortcut(buildPlatformShortcut("webapp_7", 7, "Old Title"), null)
        scManager.disableShortcuts(listOf("webapp_7"))
        assertFalse(scManager.pinnedShortcuts.first { it.id == "webapp_7" }.isEnabled)

        var pinRequested = false
        var updatedLabel: CharSequence? = null
        val compat = buildCompatShortcut("webapp_7", 7, "Restored Title")

        val pinned =
            ShortcutDialogFragment.pinOrEnableShortcut(
                context = context,
                scManager = scManager,
                pinShortcutInfo = compat,
                webappId = 7,
                requestPin = { _, _ ->
                    pinRequested = true
                    true
                },
                updateShortcut = { _, info ->
                    updatedLabel = info.shortLabel
                    true
                },
            )

        assertFalse(pinned)
        assertFalse(pinRequested)
        assertEquals("Restored Title", updatedLabel)
        assertTrue(scManager.pinnedShortcuts.first { it.id == "webapp_7" }.isEnabled)
    }

    @Test
    fun testDisabledLegacyShortcutDoesNotBlockPinningNewStableId() {
        scManager.requestPinShortcut(buildPlatformShortcut("Amazon", 7, "Amazon"), null)
        scManager.disableShortcuts(listOf("Amazon"))
        assertFalse(scManager.pinnedShortcuts.first { it.id == "Amazon" }.isEnabled)

        var pinRequested = false
        val compat = buildCompatShortcut("webapp_7", 7, "Amazon")

        val pinned =
            ShortcutDialogFragment.pinOrEnableShortcut(
                context = context,
                scManager = scManager,
                pinShortcutInfo = compat,
                webappId = 7,
                requestPin = { _, _ ->
                    pinRequested = true
                    true
                },
            )

        assertTrue(pinned)
        assertTrue(pinRequested)
    }

    @Test
    fun testLegacyShortcutNamedWebAppIdForAnotherAppUsesDistinctIdAndDoesNotTakeOverPin() {
        scManager.requestPinShortcut(buildPlatformShortcut("webapp_7", 3, "webapp_7"), null)
        scManager.disableShortcuts(listOf("webapp_7"))

        val resolvedId = ShortcutDialogFragment.resolveShortcutId(7, scManager.pinnedShortcuts)
        assertEquals("webapp_7_1", resolvedId)

        var pinnedId: String? = null
        var updated = false
        val compat = buildCompatShortcut(resolvedId, 7, "App 7")

        val pinned =
            ShortcutDialogFragment.pinOrEnableShortcut(
                context = context,
                scManager = scManager,
                pinShortcutInfo = compat,
                webappId = 7,
                requestPin = { _, info ->
                    pinnedId = info.id
                    true
                },
                updateShortcut = { _, _ ->
                    updated = true
                    true
                },
            )

        assertTrue(pinned)
        assertEquals("webapp_7_1", pinnedId)
        assertFalse(updated)
        assertFalse(
            "App 3's disabled legacy shortcut named webapp_7 must stay disabled",
            scManager.pinnedShortcuts.first { it.id == "webapp_7" }.isEnabled,
        )
    }

    @Test
    fun testEnabledLegacyShortcutNamedWebAppIdForAnotherAppDoesNotSuppressDuplicateCheck() {
        scManager.requestPinShortcut(buildPlatformShortcut("webapp_7", 3, "webapp_7"), null)

        val resolvedId = ShortcutDialogFragment.resolveShortcutId(7, scManager.pinnedShortcuts)
        assertEquals("webapp_7_1", resolvedId)

        var pinnedId: String? = null
        val compat = buildCompatShortcut(resolvedId, 7, "App 7")

        val pinned =
            ShortcutDialogFragment.pinOrEnableShortcut(
                context = context,
                scManager = scManager,
                pinShortcutInfo = compat,
                webappId = 7,
                requestPin = { _, info ->
                    pinnedId = info.id
                    true
                },
            )

        assertTrue(pinned)
        assertEquals("webapp_7_1", pinnedId)
    }
}
