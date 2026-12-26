package com.cylonid.nativealpha.ui.webapp

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.WebViewActivity
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.ScreenOrientation
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.util.Const
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewActivityOrientationTest {
    private val testWebAppId = 0
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.screenOrientation = ScreenOrientation.SYSTEM.id
        val webApp =
            WebApp("https://example.com", testWebAppId, Const.getDefaultAdBlockConfig()).apply {
                title = "Orientation Test App"
                isOverrideGlobalSettings = true
                screenOrientation = ScreenOrientation.SYSTEM.id
            }
        if (dm.websites.isEmpty()) {
            dm.websites.add(webApp)
        } else {
            dm.websites[0] = webApp
        }
        dm.saveWebAppData()
        dm.saveGlobalSettings()
    }

    private fun launchWebViewActivity(): WebViewActivity {
        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, testWebAppId)
            }
        return Robolectric
            .buildActivity(WebViewActivity::class.java, intent)
            .create()
            .start()
            .resume()
            .get()
    }

    @Test
    fun testSystemDefaultOrientationSetsUnspecified() {
        val activity = launchWebViewActivity()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    @Test
    fun testPerAppLandscapeSetsSensorLandscape() {
        val dm = DataManager.getInstance()
        dm.websites[0].screenOrientation = ScreenOrientation.LANDSCAPE.id
        dm.saveWebAppData()

        val activity = launchWebViewActivity()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)
    }

    @Test
    fun testGlobalPortraitAppliesWhenOverrideDisabled() {
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.screenOrientation = ScreenOrientation.PORTRAIT.id
        dm.websites[0].apply {
            isOverrideGlobalSettings = false
            screenOrientation = ScreenOrientation.LANDSCAPE.id
        }
        dm.saveGlobalSettings()
        dm.saveWebAppData()

        val activity = launchWebViewActivity()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, activity.requestedOrientation)
    }

    @Test
    fun testExitingFullscreenCustomViewRestoresConfiguredOrientation() {
        val dm = DataManager.getInstance()
        dm.websites[0].screenOrientation = ScreenOrientation.LANDSCAPE.id
        dm.saveWebAppData()

        val activity = launchWebViewActivity()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)

        val wvField = WebViewActivity::class.java.getDeclaredField("wv")
        wvField.isAccessible = true
        val wv = wvField.get(activity) as WebView
        val chromeClient = wv.webChromeClient
        assertNotNull(chromeClient)

        val customView = View(activity)
        val callback = WebChromeClient.CustomViewCallback {}
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        chromeClient!!.onShowCustomView(customView, callback)
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        chromeClient.onHideCustomView()

        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)
    }
}
