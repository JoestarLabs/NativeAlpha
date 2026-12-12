package com.cylonid.nativealpha

import android.app.Activity
import android.os.Bundle
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.util.Const
import com.cylonid.nativealpha.util.EntryPointUtils
import com.cylonid.nativealpha.util.ShortcutIconUtils
import com.cylonid.nativealpha.util.WebViewLauncher

/**
 * Legacy trampoline activity kept for backwards compatibility with shortcuts pinned in v1.6.9.
 * Forwards launches via [WebViewLauncher.startWebView] and migrates pinned shortcuts to direct targets.
 */
class ShortcutLauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val webappId = intent?.getIntExtra(Const.INTENT_WEBAPPID, -1) ?: -1
        if (webappId >= 0) {
            EntryPointUtils.entryPointReached()
            val dataManager = DataManager.getInstance()
            val webapp = dataManager.getWebApp(webappId)
            if (webapp != null) {
                ShortcutIconUtils.syncPinnedShortcutIntents(this, dataManager.activeWebsites)
                WebViewLauncher.startWebView(webapp, this)
            }
        }
        finishAndRemoveTask()
    }
}
