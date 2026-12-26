package com.cylonid.nativealpha

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebViewClient
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.SandboxManager
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.util.Const
import com.cylonid.nativealpha.util.ShadowLauncherTestAppTask
import com.cylonid.nativealpha.util.WebViewLauncher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWebSettings
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowLauncherTestAppTask::class])
class WebViewActivityLifecycleAndUaTest {
    private lateinit var context: Context

    @Before
    fun setup() {
        com.cylonid.nativealpha.util
            .clearFileProviderCache()
        context = ApplicationProvider.getApplicationContext()
        WebViewLauncher.clearSlotCache()
        SandboxManager.getInstance().unregisterCurrentProcessWebApp()
        val dm = DataManager.getInstance()
        val webApp =
            WebApp("https://example.com", 0, Const.getDefaultAdBlockConfig()).apply {
                title = "Lifecycle Test App"
                isOverrideGlobalSettings = true
                isUseCustomUserAgent = false
            }
        dm.websites.clear()
        dm.websites.add(webApp)
        dm.saveWebAppData()
    }

    @After
    fun tearDown() {
        SandboxManager.getInstance().unregisterCurrentProcessWebApp()
        ShadowWebSettings.reset()
        com.cylonid.nativealpha.util
            .clearFileProviderCache()
    }

    private fun buildStartedActivity(): org.robolectric.android.controller.ActivityController<WebViewActivity> {
        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 0)
            }
        return Robolectric
            .buildActivity(WebViewActivity::class.java, intent)
            .create()
            .start()
            .resume()
    }

    @Test
    fun testUserAgentStripsWebViewToken() {
        ShadowWebSettings.setDefaultUserAgent("Mozilla/5.0 (Linux; Android 14; Pixel 8; wv) AppleWebKit/537.36")
        val controller = buildStartedActivity()
        val activity = controller.get()
        val webView = activity.webView
        assertNotNull(webView)

        val currentUa = webView.settings.userAgentString
        assertNotNull(currentUa)
        assertFalse(currentUa.contains("; wv"))
        assertTrue(currentUa.contains("Pixel 8"))
        controller.pause().stop().destroy()
    }

    @Test
    fun testOnDestroyCleansUpWebViewAndPendingFileCallback() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        var callbackInvokedWithNull = false
        activity.filePathCallback =
            ValueCallback { value ->
                callbackInvokedWithNull = value == null
            }

        controller.pause().stop().destroy()

        assertTrue(callbackInvokedWithNull)
        assertNull(activity.filePathCallback)
        assertNull(activity.webView)
    }

    @Test
    fun testShouldOverrideUrlLoadingHandlesMissingTelActivityGracefully() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        val customBrowserClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomBrowser" }
        val ctor = customBrowserClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val client = ctor.newInstance(activity) as WebViewClient

        // Ensure package manager resolves no handler for tel:
        Shadows.shadowOf(context.packageManager)

        val request =
            Proxy.newProxyInstance(
                WebResourceRequest::class.java.classLoader,
                arrayOf(WebResourceRequest::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getUrl" -> Uri.parse("tel:+15551234567")
                    "isForMainFrame" -> true
                    "getMethod" -> "GET"
                    else -> null
                }
            } as WebResourceRequest

        assertTrue(client.shouldOverrideUrlLoading(activity.webView, request))
        controller.pause().stop().destroy()
    }

    @Test
    fun testBiometricProtectedWebAppDoesNotInitializeWebViewBeforeAuth() {
        val dm = DataManager.getInstance()
        dm.websites[0].isBiometricProtection = true
        dm.saveWebAppData()

        val intent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 0)
            }
        val controller =
            Robolectric
                .buildActivity(WebViewActivity::class.java, intent)
                .create()
                .start()
                .resume()
        val activity = controller.get()

        assertNull(activity.webView)
        controller.pause().stop().destroy()
    }

    @Test
    fun testHostMatchingRejectsSuffixAndQueryBypass() {
        assertTrue(WebViewActivity.isSameHostOrSubdomain("example.com", "example.com"))
        assertTrue(WebViewActivity.isSameHostOrSubdomain("SUB.EXAMPLE.COM", "example.com"))
        assertFalse(WebViewActivity.isSameHostOrSubdomain("evilexample.com", "example.com"))
        assertFalse(WebViewActivity.isSameHostOrSubdomain(null, "example.com"))

        val dm = DataManager.getInstance()
        dm.websites[0].apply {
            baseUrl = "https://example.com"
            isOpenUrlExternal = true
        }
        dm.saveWebAppData()

        val controller = buildStartedActivity()
        val activity = controller.get()
        val customBrowserClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomBrowser" }
        val ctor = customBrowserClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val client = ctor.newInstance(activity) as WebViewClient

        val sneakyExternal =
            Proxy.newProxyInstance(
                WebResourceRequest::class.java.classLoader,
                arrayOf(WebResourceRequest::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getUrl" -> Uri.parse("https://evil.com/?q=example.com")
                    "isForMainFrame" -> true
                    "getMethod" -> "GET"
                    else -> null
                }
            } as WebResourceRequest

        assertTrue(client.shouldOverrideUrlLoading(activity.webView, sneakyExternal))
        val startedIntent = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_VIEW, startedIntent.action)
        assertEquals(Uri.parse("https://evil.com/?q=example.com"), startedIntent.data)
        assertEquals("https://example.com", activity.webView.url)
        controller.pause().stop().destroy()
    }

    @Test
    fun testMultipleConcurrentDrmPermissionRequestsShowSingleDialogAndAutoGrantQueue() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        val chromeClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomWebChromeClient" }
        val ctor = chromeClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val chromeClient = ctor.newInstance(activity) as android.webkit.WebChromeClient

        val granted = mutableListOf<List<String>>()

        fun makeDrmRequest(): android.webkit.PermissionRequest =
            object : android.webkit.PermissionRequest() {
                override fun getOrigin(): Uri = Uri.parse("https://example.com")

                override fun getResources(): Array<String> = arrayOf(RESOURCE_PROTECTED_MEDIA_ID)

                override fun grant(resources: Array<String>) {
                    granted.add(resources.toList())
                }

                override fun deny() {}
            }

        chromeClient.onPermissionRequest(makeDrmRequest())
        chromeClient.onPermissionRequest(makeDrmRequest())
        chromeClient.onPermissionRequest(makeDrmRequest())

        val dialogs =
            org.robolectric.shadows.ShadowAlertDialog
                .getShownDialogs()
        assertEquals(1, dialogs.size)

        val alertDialog = dialogs.first() as androidx.appcompat.app.AlertDialog
        alertDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        org.robolectric.shadows.ShadowLooper
            .idleMainLooper()

        assertEquals(3, granted.size)
        assertEquals(
            1,
            org.robolectric.shadows.ShadowAlertDialog
                .getShownDialogs()
                .size,
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun testCancelingDrmDeniesOnlyDrmBurstAndKeepsQueuedCameraRequest() {
        val dm = DataManager.getInstance()
        dm.websites[0].isCameraPermission = true
        dm.saveWebAppData()

        val controller = buildStartedActivity()
        val activity = controller.get()
        Shadows.shadowOf(activity.application).grantPermissions(android.Manifest.permission.CAMERA)

        val chromeClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomWebChromeClient" }
        val ctor = chromeClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val chromeClient = ctor.newInstance(activity) as android.webkit.WebChromeClient

        val granted = mutableListOf<List<String>>()
        var deniedCount = 0

        fun makeRequest(vararg resources: String): android.webkit.PermissionRequest =
            object : android.webkit.PermissionRequest() {
                override fun getOrigin(): Uri = Uri.parse("https://example.com")

                override fun getResources(): Array<String> = arrayOf(*resources)

                override fun grant(grantedResources: Array<String>) {
                    granted.add(grantedResources.toList())
                }

                override fun deny() {
                    deniedCount++
                }
            }

        chromeClient.onPermissionRequest(
            makeRequest(android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID),
        )
        chromeClient.onPermissionRequest(
            makeRequest(android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID),
        )
        chromeClient.onPermissionRequest(
            makeRequest(
                android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID,
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE,
            ),
        )

        val dialogs =
            org.robolectric.shadows.ShadowAlertDialog
                .getShownDialogs()
        assertEquals(1, dialogs.size)

        val alertDialog = dialogs.first() as androidx.appcompat.app.AlertDialog
        alertDialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
        org.robolectric.shadows.ShadowLooper
            .idleMainLooper()

        assertEquals(2, deniedCount)
        assertEquals(listOf(listOf(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE)), granted)
        assertEquals(
            1,
            org.robolectric.shadows.ShadowAlertDialog
                .getShownDialogs()
                .size,
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun testOnPermissionRequestCanceledDismissesActiveDialogAndAdvancesQueue() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        val chromeClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomWebChromeClient" }
        val ctor = chromeClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val chromeClient = ctor.newInstance(activity) as android.webkit.WebChromeClient

        val granted = mutableListOf<String>()

        fun makeTaggedDrmRequest(tag: String): android.webkit.PermissionRequest =
            object : android.webkit.PermissionRequest() {
                override fun getOrigin(): Uri = Uri.parse("https://example.com")

                override fun getResources(): Array<String> = arrayOf(RESOURCE_PROTECTED_MEDIA_ID)

                override fun grant(resources: Array<String>) {
                    granted.add(tag)
                }

                override fun deny() {}
            }

        val first = makeTaggedDrmRequest("first")
        val canceledQueued = makeTaggedDrmRequest("canceledQueued")
        val third = makeTaggedDrmRequest("third")

        chromeClient.onPermissionRequest(first)
        chromeClient.onPermissionRequest(canceledQueued)
        chromeClient.onPermissionRequest(third)

        chromeClient.onPermissionRequestCanceled(canceledQueued)

        val dialogsBeforeCancel =
            org.robolectric.shadows.ShadowAlertDialog
                .getShownDialogs()
        assertEquals(1, dialogsBeforeCancel.size)
        val firstDialog = dialogsBeforeCancel.first() as androidx.appcompat.app.AlertDialog
        assertTrue(firstDialog.isShowing)

        chromeClient.onPermissionRequestCanceled(first)
        org.robolectric.shadows.ShadowLooper
            .idleMainLooper()

        assertFalse(firstDialog.isShowing)
        assertFalse(DataManager.getInstance().websites[0].isDrmAllowed)

        val dialogsAfterCancel =
            org.robolectric.shadows.ShadowAlertDialog
                .getShownDialogs()
        assertEquals(2, dialogsAfterCancel.size)
        val secondDialog = dialogsAfterCancel.last() as androidx.appcompat.app.AlertDialog
        secondDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        org.robolectric.shadows.ShadowLooper
            .idleMainLooper()

        assertEquals(listOf("third"), granted)
        controller.pause().stop().destroy()
    }

    @Test
    fun testOnNewIntentUpdatesIntentAndPreservesWebViewInstance() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        val originalWebView = activity.webView
        assertNotNull(originalWebView)

        val newIntent =
            Intent(activity, WebViewActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(Const.INTENT_WEBAPPID, 0)
            }
        controller.newIntent(newIntent).resume()

        assertEquals(newIntent, activity.intent)
        assertTrue(activity.webView === originalWebView)
        assertFalse(activity.isFinishing)
        controller.pause().stop().destroy()
    }

    @Test
    fun testWrongModeLaunchInWebViewActivityRedirectsSandboxedAppWithoutProcessPhoenix() {
        val dm = DataManager.getInstance()
        val sandboxedApp =
            WebApp("https://gemini.google.com/app", 1, 1).apply {
                title = "Gemini"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 3
            }
        dm.websites.add(sandboxedApp)
        dm.saveWebAppData()

        val staleIntent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 1)
            }
        val controller = Robolectric.buildActivity(WebViewActivity::class.java, staleIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertNull(activity.webView)
        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity3::class.java.name, started!!.component?.className)
        assertEquals(1, started.getIntExtra(Const.INTENT_WEBAPPID, -1))
        controller.destroy()
    }

    @Test
    fun testDuplicateLiveSandboxTaskCollapsesIntoExistingTaskWithoutInitializingWebView() {
        val dm = DataManager.getInstance()
        val sandboxedApp =
            WebApp("https://gemini.google.com/app", 1, 1).apply {
                title = "Gemini"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 1
            }
        dm.websites.add(sandboxedApp)
        dm.saveWebAppData()

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val existingTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowExisting = Shadow.extract<ShadowLauncherTestAppTask>(existingTask)
        shadowExisting.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 777
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(sandboxedApp, 1, context)!!
            }
        shadowAm.setAppTasks(listOf(existingTask))

        val duplicateIntent =
            Intent(context, WebSandboxActivity1::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 1)
            }
        val controller = Robolectric.buildActivity(WebSandboxActivity1::class.java, duplicateIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertNull(activity.webView)
        val handedOff = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(handedOff)
        assertEquals(WebSandboxActivity1::class.java.name, handedOff!!.component?.className)
        assertEquals(1, handedOff.getIntExtra(Const.INTENT_WEBAPPID, -1))
        controller.destroy()
    }

    @Test
    fun testDuplicateLaunchInMismatchedSlotHandsOffToLiveDynamicSlotViaStartActivity() {
        val dm = DataManager.getInstance()
        val linkedin =
            WebApp("https://linkedin.com", 1, 1).apply {
                title = "LinkedIn"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 2
            }
        dm.websites.add(linkedin)
        dm.saveWebAppData()

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val liveDynamicTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowLive = Shadow.extract<ShadowLauncherTestAppTask>(liveDynamicTask)
        shadowLive.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 888
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(linkedin, 8, context)!!
            }
        shadowAm.setAppTasks(listOf(liveDynamicTask))

        val staleSlotIntent =
            Intent(context, WebSandboxActivity2::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 1)
            }
        val controller = Robolectric.buildActivity(WebSandboxActivity2::class.java, staleSlotIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertNull(activity.webView)
        val handedOff = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(handedOff)
        assertEquals(WebSandboxActivity8::class.java.name, handedOff!!.component?.className)
        assertEquals(1, handedOff.getIntExtra(Const.INTENT_WEBAPPID, -1))
        controller.destroy()
    }

    @Test
    fun testDuplicateLaunchUsesMoveToFrontWhenLiveTaskHasChildActivities() {
        val dm = DataManager.getInstance()
        val app =
            WebApp("https://example.org", 1, 1).apply {
                title = "Picker App"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 2
            }
        dm.websites.add(app)
        dm.saveWebAppData()

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val liveTaskWithChild = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowLive = Shadow.extract<ShadowLauncherTestAppTask>(liveTaskWithChild)
        shadowLive.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 889
                numActivities = 2
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app, 8, context)!!
            }
        shadowAm.setAppTasks(listOf(liveTaskWithChild))

        val staleSlotIntent =
            Intent(context, WebSandboxActivity2::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 1)
            }
        val controller = Robolectric.buildActivity(WebSandboxActivity2::class.java, staleSlotIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertNull(activity.webView)
        assertTrue(shadowLive.movedToFront)
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        controller.destroy()
    }

    @Test
    fun testDuplicateLaunchUsesMoveToFrontForLegacyNewDocumentSandboxTask() {
        val dm = DataManager.getInstance()
        val app =
            WebApp("https://legacy.example", 1, 1).apply {
                title = "Legacy Sandbox"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 2
            }
        dm.websites.add(app)
        dm.saveWebAppData()

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val legacyDocTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowLegacy = Shadow.extract<ShadowLauncherTestAppTask>(legacyDocTask)
        shadowLegacy.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 890
                numActivities = 1
                baseIntent =
                    WebViewLauncher.createWebViewIntentForSlot(app, 8, context)!!.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                    }
            }
        shadowAm.setAppTasks(listOf(legacyDocTask))

        val staleSlotIntent =
            Intent(context, WebSandboxActivity2::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 1)
            }
        val controller = Robolectric.buildActivity(WebSandboxActivity2::class.java, staleSlotIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertNull(activity.webView)
        assertTrue(shadowLegacy.movedToFront)
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        controller.destroy()
    }

    @Test
    fun testBusySandboxRelocatesCollidingWebAppToFreeSlotWithoutKillingProcess() {
        val dm = DataManager.getInstance()
        val linkedin =
            WebApp("https://linkedin.com", 1, 1).apply {
                title = "LinkedIn"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 2
            }
        val ifixit =
            WebApp("https://ifixit.com", 2, 2).apply {
                title = "iFixit"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 2
            }
        dm.websites.addAll(listOf(linkedin, ifixit))
        dm.saveWebAppData()

        SandboxManager.getInstance().registerCurrentProcessWebApp(linkedin)

        val collidingIntent =
            Intent(context, WebSandboxActivity2::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 2)
            }
        val controller = Robolectric.buildActivity(WebSandboxActivity2::class.java, collidingIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertNull(activity.webView)
        val relocated = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(relocated)
        assertNotEquals(WebSandboxActivity2::class.java.name, relocated!!.component?.className)
        assertTrue(WebViewLauncher.getSandboxSlotForComponent(relocated.component) != Const.NO_CONTAINER)
        assertEquals(2, relocated.getIntExtra(Const.INTENT_WEBAPPID, -1))
        assertTrue(SandboxManager.getInstance().isCurrentProcessInitializedFor(linkedin))
        controller.destroy()
    }

    @Test
    fun testBiometricProtectedWebViewHidesOnStopAndTriggersGateOnUnresolvedResumeIntent() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        assertNotNull(activity.webView)
        val rootView = activity.findViewById<android.view.View>(R.id.webviewActivity)
        assertNotNull(rootView)
        assertEquals(android.view.View.VISIBLE, rootView.visibility)

        // Enable biometric protection on the active webapp and background the activity.
        DataManager.getInstance().websites[0].isBiometricProtection = true
        controller.pause().stop()
        assertEquals(android.view.View.GONE, rootView.visibility)

        // Deliver an unresolved app ID (-1) while returning to foreground.
        val invalidIntent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, -1)
            }
        controller.newIntent(invalidIntent).start().resume()

        // Must stay hidden, restore the active webapp ID, and run the biometric gate.
        assertEquals(android.view.View.GONE, rootView.visibility)
        assertEquals(0, activity.intent.getIntExtra(Const.INTENT_WEBAPPID, -1))
        val promptShowingField = WebViewActivity::class.java.getDeclaredField("isBiometricPromptShowing")
        promptShowingField.isAccessible = true
        val authField = WebViewActivity::class.java.getDeclaredField("isBiometricAuthenticated")
        authField.isAccessible = true
        assertFalse(authField.getBoolean(activity))
        assertTrue(activity.isFinishing || promptShowingField.getBoolean(activity))
        controller.destroy()
    }

    @Test
    fun testBiometricProtectedWebViewStaysHiddenWhenRedirectingMismatchedValidIntent() {
        val dm = DataManager.getInstance()
        val otherApp =
            WebApp("https://other.example", 1, 1).apply {
                title = "Other"
                isOverrideGlobalSettings = true
                isUseContainer = false
            }
        dm.websites.add(otherApp)
        dm.saveWebAppData()

        val controller = buildStartedActivity()
        val activity = controller.get()
        val rootView = activity.findViewById<android.view.View>(R.id.webviewActivity)
        assertNotNull(rootView)

        dm.websites[0].isBiometricProtection = true
        controller.pause().stop()
        assertEquals(android.view.View.GONE, rootView.visibility)

        val mismatchedIntent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 1)
            }
        controller.newIntent(mismatchedIntent).start().resume()

        assertEquals(android.view.View.GONE, rootView.visibility)
        assertFalse(activity.isFinishing)
        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(1, started!!.getIntExtra(Const.INTENT_WEBAPPID, -1))
        controller.destroy()
    }

    @Test
    fun testSaturatedBusySandboxEvictsLruSlotInsteadOfKillingCallerProcess() {
        val dm = DataManager.getInstance()
        val linkedin =
            WebApp("https://linkedin.com", 1, 1).apply {
                title = "LinkedIn"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 2
            }
        val ifixit =
            WebApp("https://ifixit.com", 2, 2).apply {
                title = "iFixit"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 2
            }
        dm.websites.addAll(listOf(linkedin, ifixit))
        dm.saveWebAppData()

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val liveTasks =
            (0 until 16).map { slot ->
                val occupant =
                    WebApp("https://app$slot.example", 100 + slot, slot).apply {
                        isUseContainer = true
                        containerId = slot
                    }
                val task = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
                val shadowTask = Shadow.extract<ShadowLauncherTestAppTask>(task)
                shadowTask.taskInfoValue =
                    ActivityManager.RecentTaskInfo().apply {
                        taskId = 1200 + slot
                        numActivities = 1
                        baseIntent = WebViewLauncher.createWebViewIntentForSlot(occupant, slot, context)!!
                    }
                task
            }
        shadowAm.setAppTasks(liveTasks)

        SandboxManager.getInstance().registerCurrentProcessWebApp(linkedin)

        val collidingIntent =
            Intent(context, WebSandboxActivity2::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 2)
            }
        val controller = Robolectric.buildActivity(WebSandboxActivity2::class.java, collidingIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertNull(activity.webView)
        val relocated = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(relocated)
        assertEquals(WebSandboxActivity15::class.java.name, relocated!!.component?.className)
        assertEquals(2, relocated.getIntExtra(Const.INTENT_WEBAPPID, -1))
        assertTrue(SandboxManager.getInstance().isCurrentProcessInitializedFor(linkedin))
        controller.destroy()
    }

    @Test
    fun testPersistHttpAllowancePreservesGlobalSandboxAndContainerId() {
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.isUseContainer = true
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://example.com", 0, Const.getDefaultAdBlockConfig()).apply {
                title = "Globally Sandboxed App"
                isOverrideGlobalSettings = false
                isUseContainer = false
                isAllowHttp = false
                containerId = 3
            },
        )
        dm.saveGlobalSettings()
        dm.saveWebAppData()

        val controller = buildStartedActivity()
        val activity = controller.get()
        val effectiveWebApp = dm.getWebApp(0)

        assertTrue(activity.persistHttpAllowance(effectiveWebApp))

        val storedAfter = dm.getWebAppIgnoringGlobalOverride(0, true)
        assertNotNull(storedAfter)
        assertTrue(storedAfter.isAllowHttp)
        assertTrue(storedAfter.isOverrideGlobalSettings)
        assertTrue(storedAfter.isUseContainer)
        assertEquals(3, storedAfter.containerId)

        val cachedEffective = dm.getWebApp(0)
        assertNotNull(cachedEffective)
        assertTrue(cachedEffective.isAllowHttp)
        assertTrue(cachedEffective.isOverrideGlobalSettings)
        assertTrue(cachedEffective.isUseContainer)
        assertEquals(3, cachedEffective.containerId)

        dm.loadAppData()
        val reloaded = dm.getWebApp(0)
        assertNotNull(reloaded)
        assertTrue(reloaded.isAllowHttp)
        assertTrue(reloaded.isOverrideGlobalSettings)
        assertTrue(reloaded.isUseContainer)
        assertEquals(3, reloaded.containerId)

        dm.settings.globalWebApp.isUseContainer = false
        dm.saveGlobalSettings()
        controller.pause().stop().destroy()
    }

    @Test
    fun testPersistHttpAllowanceDoesNotReactivateDeletedApp() {
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.isUseContainer = true
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://example.com", 0, Const.getDefaultAdBlockConfig()).apply {
                title = "Deleted App"
                isOverrideGlobalSettings = false
                isUseContainer = false
                isAllowHttp = false
                containerId = 3
            },
        )
        dm.saveGlobalSettings()
        dm.saveWebAppData()

        val controller = buildStartedActivity()
        val activity = controller.get()
        val snapshotBeforeDelete = dm.getWebApp(0)

        // Simulate deleting the app in the launcher while the HTTP dialog is open
        dm.websites[0].isActiveEntry = false
        dm.saveWebAppData()

        assertFalse(activity.persistHttpAllowance(snapshotBeforeDelete))

        dm.loadAppData()
        val storedAfter = dm.getWebAppIgnoringGlobalOverride(0, true)
        assertNotNull(storedAfter)
        assertFalse(storedAfter.isActiveEntry)

        dm.settings.globalWebApp.isUseContainer = false
        dm.saveGlobalSettings()
        controller.pause().stop().destroy()
    }

    @Test
    fun testWebAppDataProviderEnableAllowHttpUpdatesActiveAppAndSkipsDeletedApp() {
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.isUseContainer = true
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://active.example", 0, Const.getDefaultAdBlockConfig()).apply {
                title = "Active App"
                isOverrideGlobalSettings = false
                isUseContainer = false
                isAllowHttp = false
                containerId = 4
            },
        )
        dm.websites.add(
            WebApp("https://deleted.example", 1, Const.getDefaultAdBlockConfig()).apply {
                title = "Deleted App"
                isOverrideGlobalSettings = false
                isUseContainer = false
                isAllowHttp = false
                isActiveEntry = false
                containerId = 5
            },
        )
        dm.saveGlobalSettings()
        dm.saveWebAppData()

        Robolectric
            .buildContentProvider(com.cylonid.nativealpha.model.WebAppDataProvider::class.java)
            .create("${context.packageName}.dataprovider")

        val activeResult =
            context.contentResolver.call(
                com.cylonid.nativealpha.model.WebAppDataProvider
                    .getContentUri(context),
                com.cylonid.nativealpha.model.WebAppDataProvider.METHOD_ENABLE_ALLOW_HTTP,
                "0",
                null,
            )
        assertNotNull(activeResult)
        assertTrue(
            activeResult!!.getBoolean(
                com.cylonid.nativealpha.model.WebAppDataProvider.KEY_PERSISTED,
                false,
            ),
        )

        val deletedResult =
            context.contentResolver.call(
                com.cylonid.nativealpha.model.WebAppDataProvider
                    .getContentUri(context),
                com.cylonid.nativealpha.model.WebAppDataProvider.METHOD_ENABLE_ALLOW_HTTP,
                "1",
                null,
            )
        assertNotNull(deletedResult)
        assertFalse(
            deletedResult!!.getBoolean(
                com.cylonid.nativealpha.model.WebAppDataProvider.KEY_PERSISTED,
                true,
            ),
        )

        dm.loadAppData()
        val activeStored = dm.getWebAppIgnoringGlobalOverride(0, true)
        assertTrue(activeStored.isAllowHttp)
        assertTrue(activeStored.isOverrideGlobalSettings)
        assertTrue(activeStored.isUseContainer)
        assertEquals(4, activeStored.containerId)

        val deletedStored = dm.getWebAppIgnoringGlobalOverride(1, true)
        assertFalse(deletedStored.isActiveEntry)
        assertFalse(deletedStored.isAllowHttp)

        dm.settings.globalWebApp.isUseContainer = false
        dm.saveGlobalSettings()
    }

    @Test
    fun testWebAppDataProviderEnablePermissionUpdatesTargetWithoutClobberingOtherAppOrientation() {
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.screenOrientation = com.cylonid.nativealpha.model.ScreenOrientation.PORTRAIT.id
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://app-a.example", 0, Const.getDefaultAdBlockConfig()).apply {
                title = "App A"
                isOverrideGlobalSettings = true
                screenOrientation = com.cylonid.nativealpha.model.ScreenOrientation.LANDSCAPE.id
            },
        )
        dm.websites.add(
            WebApp("https://app-b.example", 1, Const.getDefaultAdBlockConfig()).apply {
                title = "App B"
                isOverrideGlobalSettings = false
                isCameraPermission = false
            },
        )
        dm.websites.add(
            WebApp("https://deleted.example", 2, Const.getDefaultAdBlockConfig()).apply {
                title = "Deleted App"
                isActiveEntry = false
                isCameraPermission = false
            },
        )
        dm.saveGlobalSettings()
        dm.saveWebAppData()

        Robolectric
            .buildContentProvider(com.cylonid.nativealpha.model.WebAppDataProvider::class.java)
            .create("${context.packageName}.dataprovider")

        val cameraExtras =
            android.os.Bundle().apply {
                putString(
                    com.cylonid.nativealpha.model.WebAppDataProvider.KEY_PERMISSION,
                    com.cylonid.nativealpha.model.WebAppDataProvider.PERMISSION_CAMERA,
                )
            }
        val activeResult =
            context.contentResolver.call(
                com.cylonid.nativealpha.model.WebAppDataProvider
                    .getContentUri(context),
                com.cylonid.nativealpha.model.WebAppDataProvider.METHOD_ENABLE_PERMISSION,
                "1",
                cameraExtras,
            )
        assertNotNull(activeResult)
        assertTrue(
            activeResult!!.getBoolean(
                com.cylonid.nativealpha.model.WebAppDataProvider.KEY_PERSISTED,
                false,
            ),
        )

        val deletedResult =
            context.contentResolver.call(
                com.cylonid.nativealpha.model.WebAppDataProvider
                    .getContentUri(context),
                com.cylonid.nativealpha.model.WebAppDataProvider.METHOD_ENABLE_PERMISSION,
                "2",
                cameraExtras,
            )
        assertNotNull(deletedResult)
        assertFalse(
            deletedResult!!.getBoolean(
                com.cylonid.nativealpha.model.WebAppDataProvider.KEY_PERSISTED,
                true,
            ),
        )

        val invalidExtras =
            android.os.Bundle().apply {
                putString(
                    com.cylonid.nativealpha.model.WebAppDataProvider.KEY_PERMISSION,
                    "unknown_permission",
                )
            }
        val invalidResult =
            context.contentResolver.call(
                com.cylonid.nativealpha.model.WebAppDataProvider
                    .getContentUri(context),
                com.cylonid.nativealpha.model.WebAppDataProvider.METHOD_ENABLE_PERMISSION,
                "1",
                invalidExtras,
            )
        assertNotNull(invalidResult)
        assertFalse(
            invalidResult!!.getBoolean(
                com.cylonid.nativealpha.model.WebAppDataProvider.KEY_PERSISTED,
                true,
            ),
        )

        dm.loadAppData()
        val appA = dm.getWebAppIgnoringGlobalOverride(0, true)
        assertEquals(
            com.cylonid.nativealpha.model.ScreenOrientation.LANDSCAPE.id,
            appA.screenOrientation,
        )
        val appB = dm.getWebAppIgnoringGlobalOverride(1, true)
        assertTrue(appB.isCameraPermission)
        assertTrue(appB.isOverrideGlobalSettings)
        assertEquals(
            com.cylonid.nativealpha.model.ScreenOrientation.PORTRAIT.id,
            appB.screenOrientation,
        )
        val deletedApp = dm.getWebAppIgnoringGlobalOverride(2, true)
        assertFalse(deletedApp.isCameraPermission)

        dm.settings.globalWebApp.screenOrientation = com.cylonid.nativealpha.model.ScreenOrientation.SYSTEM.id
        dm.saveGlobalSettings()
    }

    @Test
    fun testPersistHttpAllowanceSyncsInMemoryCacheWhenProviderPersistsRemotely() {
        val dm = DataManager.getInstance()
        dm.settings.globalWebApp.isUseContainer = true
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://example.com", 0, Const.getDefaultAdBlockConfig()).apply {
                title = "Remote Persist App"
                isOverrideGlobalSettings = false
                isUseContainer = false
                isAllowHttp = false
                containerId = 3
            },
        )
        dm.saveGlobalSettings()
        dm.saveWebAppData()

        Robolectric
            .buildContentProvider(RemoteOnlyPersistProvider::class.java)
            .create("${context.packageName}.dataprovider")

        val controller = buildStartedActivity()
        val activity = controller.get()
        val effectiveWebApp = dm.getWebApp(0)

        assertTrue(activity.persistHttpAllowance(effectiveWebApp))

        val cachedStored = dm.getWebAppIgnoringGlobalOverride(0, true)
        assertNotNull(cachedStored)
        assertTrue(cachedStored.isAllowHttp)
        assertTrue(cachedStored.isOverrideGlobalSettings)
        assertTrue(cachedStored.isUseContainer)
        assertEquals(3, cachedStored.containerId)

        val cachedEffective = dm.getWebApp(0)
        assertNotNull(cachedEffective)
        assertTrue(cachedEffective.isAllowHttp)
        assertTrue(cachedEffective.isOverrideGlobalSettings)
        assertTrue(cachedEffective.isUseContainer)
        assertEquals(3, cachedEffective.containerId)

        dm.settings.globalWebApp.isUseContainer = false
        dm.saveGlobalSettings()
        controller.pause().stop().destroy()
    }

    class RemoteOnlyPersistProvider : android.content.ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun call(
            method: String,
            arg: String?,
            extras: android.os.Bundle?,
        ): android.os.Bundle =
            android.os.Bundle().apply {
                putBoolean(
                    com.cylonid.nativealpha.model.WebAppDataProvider.KEY_PERSISTED,
                    true,
                )
            }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): android.database.Cursor? = null

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: android.content.ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        override fun update(
            uri: Uri,
            values: android.content.ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0
    }

    @Test
    fun testOnShowFileChooserCancelsPreviousPendingCallback() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        val chromeClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomWebChromeClient" }
        val ctor = chromeClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val chromeClient = ctor.newInstance(activity) as android.webkit.WebChromeClient

        var firstCancelled = false
        val firstCallback =
            ValueCallback<Array<Uri>> { value ->
                firstCancelled = (value == null)
            }
        var secondCalled = false
        val secondCallback =
            ValueCallback<Array<Uri>> {
                secondCalled = true
            }

        val params =
            object : android.webkit.WebChromeClient.FileChooserParams() {
                override fun getMode(): Int = MODE_OPEN_MULTIPLE

                override fun getAcceptTypes(): Array<String> = arrayOf("image/*")

                override fun isCaptureEnabled(): Boolean = false

                override fun getTitle(): CharSequence? = null

                override fun getFilenameHint(): String? = null

                override fun createIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT)
            }

        assertTrue(chromeClient.onShowFileChooser(activity.webView, firstCallback, params))
        assertFalse(firstCancelled)

        assertTrue(chromeClient.onShowFileChooser(activity.webView, secondCallback, params))
        assertTrue(firstCancelled)
        assertFalse(secondCalled)
        assertTrue(activity.filePathCallback === secondCallback)

        controller.pause().stop().destroy()
        assertTrue(secondCalled)
    }

    @Test
    fun testFileChooserLauncherDeliversClipDataSingleAndMultiSelections() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        val chromeClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomWebChromeClient" }
        val ctor = chromeClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val chromeClient = ctor.newInstance(activity) as android.webkit.WebChromeClient

        val params =
            object : android.webkit.WebChromeClient.FileChooserParams() {
                override fun getMode(): Int = MODE_OPEN_MULTIPLE

                override fun getAcceptTypes(): Array<String> = arrayOf("image/png", "image/jpeg")

                override fun isCaptureEnabled(): Boolean = false

                override fun getTitle(): CharSequence? = null

                override fun getFilenameHint(): String? = null

                override fun createIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT)
            }

        // Single photo returned via ClipData (Android Photo Picker behavior)
        var receivedUris: Array<Uri>? = null
        val singleCb = ValueCallback<Array<Uri>> { uris -> receivedUris = uris }
        chromeClient.onShowFileChooser(activity.webView, singleCb, params)

        val shadowActivity = Shadows.shadowOf(activity)
        val startedSingle = shadowActivity.nextStartedActivityForResult
        assertNotNull(startedSingle)
        val singleClipUri = Uri.parse("content://media/picker/0/single_photo")
        val singleResultIntent =
            Intent().apply {
                clipData = android.content.ClipData.newRawUri("photo", singleClipUri)
            }
        shadowActivity.receiveResult(startedSingle.intent, android.app.Activity.RESULT_OK, singleResultIntent)

        assertNotNull(receivedUris)
        assertEquals(listOf(singleClipUri), receivedUris!!.toList())
        assertNull(activity.filePathCallback)

        // Multiple photos returned via ClipData
        var multiReceivedUris: Array<Uri>? = null
        val multiCb = ValueCallback<Array<Uri>> { uris -> multiReceivedUris = uris }
        chromeClient.onShowFileChooser(activity.webView, multiCb, params)

        val startedMulti = shadowActivity.nextStartedActivityForResult
        assertNotNull(startedMulti)
        val uriA = Uri.parse("content://media/picker/0/a")
        val uriB = Uri.parse("content://media/picker/0/b")
        val multiClip =
            android.content.ClipData.newRawUri("photos", uriA).apply {
                addItem(android.content.ClipData.Item(uriB))
            }
        shadowActivity.receiveResult(
            startedMulti.intent,
            android.app.Activity.RESULT_OK,
            Intent().apply { clipData = multiClip },
        )

        assertNotNull(multiReceivedUris)
        assertEquals(listOf(uriA, uriB), multiReceivedUris!!.toList())
        controller.pause().stop().destroy()
    }

    @Test
    fun testCameraCapturePermissionDenialFallsBackToPickerWithoutReloadingWebView() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        Shadows.shadowOf(activity.application).denyPermissions(android.Manifest.permission.CAMERA)

        val chromeClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomWebChromeClient" }
        val ctor = chromeClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val chromeClient = ctor.newInstance(activity) as android.webkit.WebChromeClient

        val captureParams =
            object : android.webkit.WebChromeClient.FileChooserParams() {
                override fun getMode(): Int = MODE_OPEN

                override fun getAcceptTypes(): Array<String> = arrayOf("image/*")

                override fun isCaptureEnabled(): Boolean = true

                override fun getTitle(): CharSequence? = null

                override fun getFilenameHint(): String? = null

                override fun createIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT)
            }

        var cbInvoked = false
        val cb = ValueCallback<Array<Uri>> { cbInvoked = true }
        assertTrue(chromeClient.onShowFileChooser(activity.webView, cb, captureParams))

        val shadowActivity = Shadows.shadowOf(activity)
        val permissionRequest = shadowActivity.lastRequestedPermission
        assertNotNull(permissionRequest)
        assertEquals(Const.PERMISSION_CAMERA_FILE_CHOOSER, permissionRequest.requestCode)
        val permissionIntent = shadowActivity.nextStartedActivityForResult
        assertNotNull(permissionIntent)
        assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", permissionIntent.intent.action)

        // Deny CAMERA permission -> must fall back to content picker without modifying webapp.isCameraPermission or reloading
        activity.onRequestPermissionsResult(
            Const.PERMISSION_CAMERA_FILE_CHOOSER,
            arrayOf(android.Manifest.permission.CAMERA),
            intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED),
        )

        assertFalse(DataManager.getInstance().websites[0].isCameraPermission)
        assertFalse(cbInvoked)
        val fallbackStarted = shadowActivity.nextStartedActivityForResult
        assertNotNull(fallbackStarted)
        assertEquals(Intent.ACTION_GET_CONTENT, fallbackStarted.intent.action)

        controller.pause().stop().destroy()
    }

    @Test
    fun testCameraCapturePermissionGrantLaunchesCameraWithoutMutatingWebAppSetting() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        Shadows.shadowOf(activity.application).denyPermissions(android.Manifest.permission.CAMERA)

        val chromeClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomWebChromeClient" }
        val ctor = chromeClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val chromeClient = ctor.newInstance(activity) as android.webkit.WebChromeClient

        val captureParams =
            object : android.webkit.WebChromeClient.FileChooserParams() {
                override fun getMode(): Int = MODE_OPEN

                override fun getAcceptTypes(): Array<String> = arrayOf("image/*")

                override fun isCaptureEnabled(): Boolean = true

                override fun getTitle(): CharSequence? = null

                override fun getFilenameHint(): String? = null

                override fun createIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT)
            }

        val cb = ValueCallback<Array<Uri>> { }
        assertTrue(chromeClient.onShowFileChooser(activity.webView, cb, captureParams))

        val shadowActivity = Shadows.shadowOf(activity)
        val permissionIntent = shadowActivity.nextStartedActivityForResult
        assertNotNull(permissionIntent)
        assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", permissionIntent.intent.action)

        // Grant CAMERA permission -> must launch ACTION_IMAGE_CAPTURE without mutating webapp.isCameraPermission
        Shadows.shadowOf(activity.application).grantPermissions(android.Manifest.permission.CAMERA)
        activity.onRequestPermissionsResult(
            Const.PERMISSION_CAMERA_FILE_CHOOSER,
            arrayOf(android.Manifest.permission.CAMERA),
            intArrayOf(android.content.pm.PackageManager.PERMISSION_GRANTED),
        )

        assertFalse(DataManager.getInstance().websites[0].isCameraPermission)
        val cameraStarted = shadowActivity.nextStartedActivityForResult
        assertNotNull(cameraStarted)
        assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE, cameraStarted.intent.action)

        controller.pause().stop().destroy()
    }

    @Test
    fun testOnDestroyDisposesDownloadHelperAndDeletesPendingCameraTempFile() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        Shadows.shadowOf(activity.application).grantPermissions(android.Manifest.permission.CAMERA)

        val chromeClass =
            WebViewActivity::class.java.declaredClasses.first { it.simpleName == "CustomWebChromeClient" }
        val ctor = chromeClass.getDeclaredConstructor(WebViewActivity::class.java).apply { isAccessible = true }
        val chromeClient = ctor.newInstance(activity) as android.webkit.WebChromeClient

        val captureParams =
            object : android.webkit.WebChromeClient.FileChooserParams() {
                override fun getMode(): Int = MODE_OPEN

                override fun getAcceptTypes(): Array<String> = arrayOf("image/*")

                override fun isCaptureEnabled(): Boolean = true

                override fun getTitle(): CharSequence? = null

                override fun getFilenameHint(): String? = null

                override fun createIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT)
            }

        var cbCancelled = false
        val cb = ValueCallback<Array<Uri>> { value -> cbCancelled = (value == null) }
        chromeClient.onShowFileChooser(activity.webView, cb, captureParams)

        val tempFileField =
            WebViewActivity::class.java.getDeclaredField("pendingCameraCaptureFile").apply {
                isAccessible = true
            }
        val tempFile = tempFileField.get(activity) as java.io.File?
        assertNotNull(tempFile)
        assertTrue(tempFile!!.exists())

        val downloadHelperField =
            WebViewActivity::class.java.getDeclaredField("downloadHelper").apply {
                isAccessible = true
            }
        assertNotNull(downloadHelperField.get(activity))

        controller.pause().stop().destroy()

        assertTrue(cbCancelled)
        assertFalse(tempFile.exists())
        assertNull(downloadHelperField.get(activity))
    }

    @Test
    fun testLegacyStoragePermissionDefersPromptWhileStateSavedAndDispatchesOnResume() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        val app = Shadows.shadowOf(activity.application)
        app.denyPermissions(
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
        )
        val shadowActivity = Shadows.shadowOf(activity)
        while (shadowActivity.nextStartedActivityForResult != null) {
            // Drain any unrelated prior activity results
        }

        val dispatchedField =
            WebViewActivity::class.java.getDeclaredField("storagePermissionPromptDispatched").apply {
                isAccessible = true
            }

        controller.pause().saveInstanceState(android.os.Bundle()).stop()

        var grantedCount = 0
        var deniedCount = 0
        activity.enqueueLegacyStoragePermissionRequest({ grantedCount++ }, { deniedCount++ })
        activity.enqueueLegacyStoragePermissionRequest({ grantedCount++ }, { deniedCount++ })

        assertNull(shadowActivity.nextStartedActivityForResult)
        assertFalse(dispatchedField.getBoolean(activity))
        assertEquals(0, grantedCount)
        assertEquals(0, deniedCount)

        controller.start().resume().postResume()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val firstPrompt = shadowActivity.nextStartedActivityForResult
        assertNotNull(firstPrompt)
        assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", firstPrompt.intent.action)
        assertNull(shadowActivity.nextStartedActivityForResult)
        assertTrue(dispatchedField.getBoolean(activity))

        app.grantPermissions(
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
        )
        val grantResultIntent =
            Intent().apply {
                putExtra(
                    "android.content.pm.extra.REQUEST_PERMISSIONS_NAMES",
                    arrayOf(
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    ),
                )
                putExtra(
                    "android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS",
                    intArrayOf(
                        android.content.pm.PackageManager.PERMISSION_GRANTED,
                        android.content.pm.PackageManager.PERMISSION_GRANTED,
                    ),
                )
            }
        shadowActivity.receiveResult(firstPrompt.intent, android.app.Activity.RESULT_OK, grantResultIntent)
        assertEquals(2, grantedCount)
        assertEquals(0, deniedCount)
        assertFalse(dispatchedField.getBoolean(activity))

        app.denyPermissions(
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
        )
        activity.enqueueLegacyStoragePermissionRequest({ grantedCount++ }, { deniedCount++ })
        val secondPrompt = shadowActivity.nextStartedActivityForResult
        assertNotNull(secondPrompt)
        assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", secondPrompt.intent.action)
        assertTrue(dispatchedField.getBoolean(activity))

        val denyResultIntent =
            Intent().apply {
                putExtra(
                    "android.content.pm.extra.REQUEST_PERMISSIONS_NAMES",
                    arrayOf(
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    ),
                )
                putExtra(
                    "android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS",
                    intArrayOf(
                        android.content.pm.PackageManager.PERMISSION_DENIED,
                        android.content.pm.PackageManager.PERMISSION_DENIED,
                    ),
                )
            }
        shadowActivity.receiveResult(secondPrompt.intent, android.app.Activity.RESULT_OK, denyResultIntent)
        assertEquals(2, grantedCount)
        assertEquals(1, deniedCount)
        assertFalse(dispatchedField.getBoolean(activity))

        controller.pause().stop().destroy()
    }

    @Test
    fun testLegacyStoragePermissionDispatchExceptionRemovesAndDeniesRequestOnce() {
        val controller = buildStartedActivity()
        val activity = controller.get()
        controller.start().resume().postResume()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val app = Shadows.shadowOf(activity.application)
        app.denyPermissions(
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
        )
        val shadowActivity = Shadows.shadowOf(activity)
        while (shadowActivity.nextStartedActivityForResult != null) {
            // Drain any unrelated prior activity results
        }

        val dispatchedField =
            WebViewActivity::class.java.getDeclaredField("storagePermissionPromptDispatched").apply {
                isAccessible = true
            }
        val queueField =
            WebViewActivity::class.java.getDeclaredField("pendingStoragePermissionRequests").apply {
                isAccessible = true
            }

        var deniedCount = 0
        var grantedCount = 0
        activity.storagePermissionPromptDispatcherForTesting =
            java.util.function.Consumer {
                throw IllegalStateException("Simulated permission dispatch failure")
            }

        activity.enqueueLegacyStoragePermissionRequest({ grantedCount++ }, { deniedCount++ })

        assertEquals(0, grantedCount)
        assertEquals(1, deniedCount)
        assertFalse(dispatchedField.getBoolean(activity))
        assertTrue((queueField.get(activity) as List<*>).isEmpty())

        // Clearing the hook allows subsequent permission requests to dispatch normally.
        activity.storagePermissionPromptDispatcherForTesting = null
        activity.enqueueLegacyStoragePermissionRequest({ grantedCount++ }, { deniedCount++ })

        val prompt = shadowActivity.nextStartedActivityForResult
        assertNotNull(prompt)
        assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", prompt.intent.action)
        assertTrue(dispatchedField.getBoolean(activity))

        app.grantPermissions(
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
        )
        val grantResultIntent =
            Intent().apply {
                putExtra(
                    "android.content.pm.extra.REQUEST_PERMISSIONS_NAMES",
                    arrayOf(
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    ),
                )
                putExtra(
                    "android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS",
                    intArrayOf(
                        android.content.pm.PackageManager.PERMISSION_GRANTED,
                        android.content.pm.PackageManager.PERMISSION_GRANTED,
                    ),
                )
            }
        shadowActivity.receiveResult(prompt.intent, android.app.Activity.RESULT_OK, grantResultIntent)
        assertEquals(1, grantedCount)
        assertEquals(1, deniedCount)
        assertFalse(dispatchedField.getBoolean(activity))

        controller.pause().stop().destroy()
    }
}
