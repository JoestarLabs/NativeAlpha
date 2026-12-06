package com.cylonid.nativealpha.util

import android.content.IntentSender
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject

@Implements(ShortcutInfo::class)
class ShadowToggleableShortcutInfo {
    @RealObject
    private lateinit var realShortcutInfo: ShortcutInfo

    @Implementation
    fun isEnabled(): Boolean = !ShadowToggleableShortcutManager.disabledIds.contains(realShortcutInfo.id)
}

@Implements(ShortcutManager::class)
class ShadowToggleableShortcutManager {
    private val pinned = LinkedHashMap<String, ShortcutInfo>()

    @Implementation
    fun isRequestPinShortcutSupported(): Boolean = true

    @Implementation
    fun getPinnedShortcuts(): List<ShortcutInfo> = pinned.values.toList()

    @Implementation
    fun requestPinShortcut(
        shortcut: ShortcutInfo,
        resultIntent: IntentSender?,
    ): Boolean {
        if (disabledIds.contains(shortcut.id)) {
            throw IllegalArgumentException("Shortcut ${shortcut.id} is disabled")
        }
        pinned[shortcut.id] = shortcut
        return true
    }

    @Implementation
    fun updateShortcuts(shortcutInfoList: List<ShortcutInfo>): Boolean {
        for (info in shortcutInfoList) {
            if (pinned.containsKey(info.id)) {
                pinned[info.id] = info
            }
        }
        return true
    }

    @Implementation
    fun disableShortcuts(shortcutIds: List<String>) {
        disabledIds.addAll(shortcutIds)
    }

    @Implementation
    fun disableShortcuts(
        shortcutIds: List<String>,
        disabledMessage: CharSequence?,
    ) {
        disabledIds.addAll(shortcutIds)
    }

    @Implementation
    fun enableShortcuts(shortcutIds: List<String>) {
        disabledIds.removeAll(shortcutIds.toSet())
    }

    companion object {
        val disabledIds = HashSet<String>()

        fun reset() {
            disabledIds.clear()
        }
    }
}
