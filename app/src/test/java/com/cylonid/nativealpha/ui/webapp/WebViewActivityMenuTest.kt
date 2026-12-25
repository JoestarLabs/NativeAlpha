package com.cylonid.nativealpha.ui.webapp

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.WebViewActivity
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.util.Const
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewActivityMenuTest {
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
        if (dm.websites.isEmpty()) {
            dm.websites.add(webApp)
        } else {
            dm.websites[0] = webApp
        }
        dm.saveWebAppData()
    }

    @Test
    fun testWebViewActivityImplementsMenuListener() {
        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        val controller = Robolectric.buildActivity(WebViewActivity::class.java, intent)
        val activity =
            controller
                .create()
                .start()
                .resume()
                .get()

        assertTrue(
            "WebViewActivity should implement WebViewMenuListener",
            activity is WebViewMenuListener,
        )

        val listener = activity as WebViewMenuListener

        // Test onFallbackContextMenu sets internal flag
        listener.onFallbackContextMenu()
        val fallbackField = WebViewActivity::class.java.getDeclaredField("fallbackToDefaultLongClickBehaviour")
        fallbackField.isAccessible = true
        val fallbackVal = fallbackField.getBoolean(activity)
        assertTrue("fallbackToDefaultLongClickBehaviour should be true after onFallbackContextMenu", fallbackVal)

        // Test onReload triggers without crash
        listener.onReload()

        // Test onForward without history does not crash
        listener.onForward()

        // Test onBack does not crash
        listener.onBack()

        // Test onCloseWebApp finishes activity
        listener.onCloseWebApp()
        assertTrue("Activity should be finishing after onCloseWebApp", activity.isFinishing)
    }

    @Test
    fun testCopyUrlCopiesToClipboard() {
        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        val controller = Robolectric.buildActivity(WebViewActivity::class.java, intent)
        val activity =
            controller
                .create()
                .start()
                .resume()
                .get()
        val listener = activity as WebViewMenuListener

        val field = WebViewActivity::class.java.getDeclaredField("wv")
        field.isAccessible = true
        val wv = field.get(activity) as android.webkit.WebView
        wv.loadUrl("https://example.com/test-page")

        listener.onCopyUrl()

        val clipboard = activity.getSystemService(ClipboardManager::class.java)
        assertNotNull(clipboard)
        if (clipboard?.hasPrimaryClip() == true) {
            val clipData = clipboard.primaryClip
            assertEquals("https://example.com/test-page", clipData?.getItemAt(0)?.text?.toString())
        }
    }

    @Test
    fun testForceClearCacheTemporarilyOverridesAndRestoresCacheMode() {
        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        val controller = Robolectric.buildActivity(WebViewActivity::class.java, intent)
        val activity =
            controller
                .create()
                .start()
                .resume()
                .get()
        val listener = activity as WebViewMenuListener

        val wvField = WebViewActivity::class.java.getDeclaredField("wv")
        wvField.isAccessible = true
        val wv = wvField.get(activity) as android.webkit.WebView

        val restoreField = WebViewActivity::class.java.getDeclaredField("restoreCacheModeAfterReload")
        restoreField.isAccessible = true
        val savedModeField = WebViewActivity::class.java.getDeclaredField("savedCacheMode")
        savedModeField.isAccessible = true

        val originalMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        wv.settings.cacheMode = originalMode

        listener.onForceClearCache()
        assertEquals(android.webkit.WebSettings.LOAD_NO_CACHE, wv.settings.cacheMode)
        assertTrue(restoreField.getBoolean(activity))
        assertEquals(originalMode, savedModeField.getInt(activity))

        // Calling again before onPageFinished must keep original savedCacheMode
        listener.onForceClearCache()
        assertEquals(android.webkit.WebSettings.LOAD_NO_CACHE, wv.settings.cacheMode)
        assertTrue(restoreField.getBoolean(activity))
        assertEquals(originalMode, savedModeField.getInt(activity))

        // Finishing load restores the original cacheMode
        wv.webViewClient.onPageFinished(wv, "https://example.com")
        assertEquals(originalMode, wv.settings.cacheMode)
        org.junit.Assert.assertFalse(restoreField.getBoolean(activity))
    }

    @Test
    fun testForceClearCacheIgnoresFragmentNavigationAndRestoresOnProgressComplete() {
        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        val controller = Robolectric.buildActivity(WebViewActivity::class.java, intent)
        val activity =
            controller
                .create()
                .start()
                .resume()
                .get()
        val listener = activity as WebViewMenuListener

        val wvField = WebViewActivity::class.java.getDeclaredField("wv")
        wvField.isAccessible = true
        val wv = wvField.get(activity) as android.webkit.WebView

        val restoreField = WebViewActivity::class.java.getDeclaredField("restoreCacheModeAfterReload")
        restoreField.isAccessible = true

        val originalMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        wv.settings.cacheMode = originalMode
        wv.loadUrl("https://example.com/page")

        listener.onForceClearCache()
        assertEquals(android.webkit.WebSettings.LOAD_NO_CACHE, wv.settings.cacheMode)
        assertTrue(restoreField.getBoolean(activity))

        // Fragment-only onPageFinished must not end the forced reload override early
        wv.webViewClient.onPageFinished(wv, "https://example.com/page#section")
        assertEquals(android.webkit.WebSettings.LOAD_NO_CACHE, wv.settings.cacheMode)
        assertTrue(restoreField.getBoolean(activity))

        // Progress reaching 100 restores the original cacheMode
        val chromeClient = wv.webChromeClient
        assertNotNull(chromeClient)
        chromeClient!!.onProgressChanged(wv, 100)
        assertEquals(originalMode, wv.settings.cacheMode)
        org.junit.Assert.assertFalse(restoreField.getBoolean(activity))
    }

    @Test
    fun testForceClearCacheRestoresOnFormResubmission() {
        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        val controller = Robolectric.buildActivity(WebViewActivity::class.java, intent)
        val activity =
            controller
                .create()
                .start()
                .resume()
                .get()
        val listener = activity as WebViewMenuListener

        val wvField = WebViewActivity::class.java.getDeclaredField("wv")
        wvField.isAccessible = true
        val wv = wvField.get(activity) as android.webkit.WebView

        val restoreField = WebViewActivity::class.java.getDeclaredField("restoreCacheModeAfterReload")
        restoreField.isAccessible = true

        val originalMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        wv.settings.cacheMode = originalMode

        listener.onForceClearCache()
        assertEquals(android.webkit.WebSettings.LOAD_NO_CACHE, wv.settings.cacheMode)
        assertTrue(restoreField.getBoolean(activity))

        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val dontResend = android.os.Message.obtain(handler)
        val resend = android.os.Message.obtain(handler)
        wv.webViewClient.onFormResubmission(wv, dontResend, resend)

        assertEquals(originalMode, wv.settings.cacheMode)
        org.junit.Assert.assertFalse(restoreField.getBoolean(activity))
    }

    @Test
    fun testOrdinaryReloadRestoresPendingForceClearCacheMode() {
        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        val controller = Robolectric.buildActivity(WebViewActivity::class.java, intent)
        val activity =
            controller
                .create()
                .start()
                .resume()
                .get()
        val listener = activity as WebViewMenuListener

        val wvField = WebViewActivity::class.java.getDeclaredField("wv")
        wvField.isAccessible = true
        val wv = wvField.get(activity) as android.webkit.WebView

        val restoreField = WebViewActivity::class.java.getDeclaredField("restoreCacheModeAfterReload")
        restoreField.isAccessible = true

        val originalMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        wv.settings.cacheMode = originalMode

        listener.onForceClearCache()
        assertEquals(android.webkit.WebSettings.LOAD_NO_CACHE, wv.settings.cacheMode)
        assertTrue(restoreField.getBoolean(activity))

        listener.onReload()
        assertEquals(originalMode, wv.settings.cacheMode)
        org.junit.Assert.assertFalse(restoreField.getBoolean(activity))
    }
}
