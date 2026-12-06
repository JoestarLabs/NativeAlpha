package com.cylonid.nativealpha

import android.app.Activity
import android.os.Build
import android.os.Bundle
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.util.Const
import com.cylonid.nativealpha.util.EntryPointUtils
import com.cylonid.nativealpha.util.WebViewLauncher

/**
 * Invisible trampoline activity used as the target of pinned home screen shortcuts.
 * Resolves the latest WebApp configuration at launch time and delegates to [WebViewLauncher.startWebView]
 * so home screen launches reuse existing tasks and allocate free sandbox slots identically to in-app launches.
 */
class ShortcutLauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val webappId = intent?.getIntExtra(Const.INTENT_WEBAPPID, -1) ?: -1
        if (webappId >= 0) {
            EntryPointUtils.entryPointReached()
            val webapp = DataManager.getInstance().getWebApp(webappId)
            if (webapp != null) {
                WebViewLauncher.startWebView(webapp, this)
            }
        }
        finishAndRemoveTask()
        disableTransition()
    }

    private fun disableTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
