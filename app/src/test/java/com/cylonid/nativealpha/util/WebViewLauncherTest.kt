package com.cylonid.nativealpha.util

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.MainActivity
import com.cylonid.nativealpha.ShortcutLauncherActivity
import com.cylonid.nativealpha.WebSandboxActivity0
import com.cylonid.nativealpha.WebSandboxActivity15
import com.cylonid.nativealpha.WebSandboxActivity2
import com.cylonid.nativealpha.WebSandboxActivity7
import com.cylonid.nativealpha.WebViewActivity
import com.cylonid.nativealpha.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

@Implements(ActivityManager.AppTask::class)
class ShadowLauncherTestAppTask {
    var taskInfoValue: ActivityManager.RecentTaskInfo = ActivityManager.RecentTaskInfo()
    var movedToFront: Boolean = false
    var finishedAndRemoved: Boolean = false

    @Implementation
    fun getTaskInfo(): ActivityManager.RecentTaskInfo = taskInfoValue

    @Implementation
    fun moveToFront() {
        movedToFront = true
    }

    @Implementation
    fun finishAndRemoveTask() {
        finishedAndRemoved = true
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowLauncherTestAppTask::class])
class WebViewLauncherTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WebViewLauncher.clearSlotCache()
    }

    @Test
    fun testCreateWebViewIntentRoutesStandardAndSandboxedContainers() {
        val standardApp = WebApp("https://example.com", 4, 0)
        val standardIntent = WebViewLauncher.createWebViewIntent(standardApp, context)
        assertNotNull(standardIntent)
        assertEquals(WebViewActivity::class.java.name, standardIntent!!.component?.className)
        assertEquals(4, standardIntent.getIntExtra(Const.INTENT_WEBAPPID, -1))
        assertEquals(Intent.ACTION_VIEW, standardIntent.action)
        assertEquals("nativealpha://webapp/4", standardIntent.dataString)
        assertTrue((standardIntent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT) != 0)
        assertTrue((standardIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
        assertTrue((standardIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val secondStandardApp = WebApp("https://github.com", 8, 1)
        val secondIntent = WebViewLauncher.createWebViewIntent(secondStandardApp, context)
        assertNotNull(secondIntent)
        assertNotEquals(standardIntent.dataString, secondIntent!!.dataString)
        assertTrue((secondIntent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT) != 0)

        val sandbox0 =
            WebApp("https://s0.example", 5, 1).apply {
                isUseContainer = true
                containerId = 0
            }
        val intent0 = WebViewLauncher.createWebViewIntent(sandbox0, context)
        assertEquals(WebSandboxActivity0::class.java.name, intent0?.component?.className)

        val sandbox7 =
            WebApp("https://s7.example", 6, 2).apply {
                isUseContainer = true
                containerId = 7
                isBiometricProtection = true
            }
        val intent7 = WebViewLauncher.createWebViewIntent(sandbox7, context)
        assertNotNull(intent7)
        assertEquals(WebSandboxActivity7::class.java.name, intent7!!.component?.className)
        assertTrue((intent7.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT) != 0)
        assertTrue((intent7.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
        assertTrue((intent7.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0)

        val sandbox15 =
            WebApp("https://s15.example", 15, 3).apply {
                isUseContainer = true
                containerId = 15
            }
        val intent15 = WebViewLauncher.createWebViewIntent(sandbox15, context)
        assertEquals(WebSandboxActivity15::class.java.name, intent15?.component?.className)
    }

    @Test
    fun testCreateShortcutIntentTargetsTrampolineWithStableUri() {
        val app =
            WebApp("https://gemini.google.com/app", 12, 0).apply {
                isUseContainer = true
                containerId = 3
            }
        val shortcutIntent = WebViewLauncher.createShortcutIntent(app, context)
        assertNotNull(shortcutIntent)
        assertEquals(ShortcutLauncherActivity::class.java.name, shortcutIntent!!.component?.className)
        assertEquals(Intent.ACTION_VIEW, shortcutIntent.action)
        assertEquals("nativealpha://webapp/12", shortcutIntent.dataString)
        assertEquals(12, shortcutIntent.getIntExtra(Const.INTENT_WEBAPPID, -1))
        assertTrue((shortcutIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun testManifestIsolatesWebViewDocumentTasksFromMainActivity() {
        val pm = context.packageManager
        val mainInfo = pm.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        val webViewInfo = pm.getActivityInfo(ComponentName(context, WebViewActivity::class.java), 0)
        assertEquals(ActivityInfo.DOCUMENT_LAUNCH_INTO_EXISTING, webViewInfo.documentLaunchMode)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, webViewInfo.launchMode)
        assertFalse(webViewInfo.taskAffinity.isNullOrEmpty())
        assertNotEquals(mainInfo.taskAffinity, webViewInfo.taskAffinity)

        val sandboxInfo = pm.getActivityInfo(ComponentName(context, WebSandboxActivity0::class.java), 0)
        assertEquals(ActivityInfo.DOCUMENT_LAUNCH_INTO_EXISTING, sandboxInfo.documentLaunchMode)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, sandboxInfo.launchMode)
        assertFalse(sandboxInfo.taskAffinity.isNullOrEmpty())
        assertNotEquals(mainInfo.taskAffinity, sandboxInfo.taskAffinity)
        assertNotEquals(webViewInfo.taskAffinity, sandboxInfo.taskAffinity)

        val sandbox15Info = pm.getActivityInfo(ComponentName(context, WebSandboxActivity15::class.java), 0)
        assertEquals(ActivityInfo.DOCUMENT_LAUNCH_INTO_EXISTING, sandbox15Info.documentLaunchMode)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, sandbox15Info.launchMode)
        assertNotEquals(sandboxInfo.taskAffinity, sandbox15Info.taskAffinity)

        val trampolineInfo = pm.getActivityInfo(ComponentName(context, ShortcutLauncherActivity::class.java), 0)
        assertTrue(trampolineInfo.taskAffinity.isNullOrEmpty())
        assertTrue((trampolineInfo.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS) != 0)
        assertTrue((trampolineInfo.flags and ActivityInfo.FLAG_NO_HISTORY) != 0)
        assertFalse(trampolineInfo.exported)
    }

    @Test
    fun testStartWebViewMovesExistingLiveTaskToFrontAndCleansUpGhostTask() {
        val app =
            WebApp("https://gemini.google.com", 3, 0).apply {
                isUseContainer = true
                containerId = 1
            }
        val liveIntent = WebViewLauncher.createWebViewIntentForSlot(app, 8, context)!!
        val ghostIntent =
            Intent(context, WebViewActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 3)
            }
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)

        val liveTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowLiveTask = Shadow.extract<ShadowLauncherTestAppTask>(liveTask)
        shadowLiveTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 101
                numActivities = 1
                baseIntent = liveIntent
            }

        val ghostTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowGhostTask = Shadow.extract<ShadowLauncherTestAppTask>(ghostTask)
        shadowGhostTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 102
                numActivities = 0
                baseIntent = ghostIntent
            }

        shadowAm.setAppTasks(listOf(ghostTask, liveTask))

        WebViewLauncher.startWebView(app, context)

        assertTrue(shadowLiveTask.movedToFront)
        assertFalse(shadowLiveTask.finishedAndRemoved)
        assertTrue(shadowGhostTask.finishedAndRemoved)
        assertEquals(8, WebViewLauncher.getLastSandboxSlot(3))
        assertNull(Shadows.shadowOf(context as android.app.Application).nextStartedActivity)
    }

    @Test
    fun testStartWebViewDynamicallyAllocatesFreeSlotWhenSameContainerIdCollides() {
        val linkedin =
            WebApp("https://linkedin.com", 3, 0).apply {
                isUseContainer = true
                containerId = 2
            }
        val ifixit =
            WebApp("https://ifixit.com", 9, 1).apply {
                isUseContainer = true
                containerId = 2
            }

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val linkedinTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowLinkedinTask = Shadow.extract<ShadowLauncherTestAppTask>(linkedinTask)
        shadowLinkedinTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 201
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(linkedin, 2, context)!!
            }
        shadowAm.setAppTasks(listOf(linkedinTask))

        WebViewLauncher.startWebView(ifixit, context)

        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertNotEquals(WebSandboxActivity2::class.java.name, started!!.component?.className)
        assertEquals(WebSandboxActivity0::class.java.name, started.component?.className)
        assertEquals(9, started.getIntExtra(Const.INTENT_WEBAPPID, -1))
        assertFalse(shadowLinkedinTask.finishedAndRemoved)
        assertEquals(0, WebViewLauncher.getLastSandboxSlot(9))
    }

    @Test
    fun testStartWebViewExcludingSlotReturnsFalseWhenAllSixteenSlotsAreBusy() {
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val tasks =
            (0 until 16).map { slot ->
                val otherApp =
                    WebApp("https://app$slot.example", 100 + slot, slot).apply {
                        isUseContainer = true
                        containerId = slot
                    }
                val task = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
                val shadowTask = Shadow.extract<ShadowLauncherTestAppTask>(task)
                shadowTask.taskInfoValue =
                    ActivityManager.RecentTaskInfo().apply {
                        taskId = 300 + slot
                        numActivities = 1
                        baseIntent = WebViewLauncher.createWebViewIntentForSlot(otherApp, slot, context)!!
                    }
                task
            }
        shadowAm.setAppTasks(tasks)

        val seventeenth =
            WebApp("https://extra.example", 200, 16).apply {
                isUseContainer = true
                containerId = 2
            }
        assertFalse(WebViewLauncher.startWebViewExcludingSlot(seventeenth, 2, context))
    }
}
