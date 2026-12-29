package com.cylonid.nativealpha.util

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.MainActivity
import com.cylonid.nativealpha.ShortcutLauncherActivity
import com.cylonid.nativealpha.WebSandboxActivity0
import com.cylonid.nativealpha.WebSandboxActivity15
import com.cylonid.nativealpha.WebSandboxActivity2
import com.cylonid.nativealpha.WebSandboxActivity3
import com.cylonid.nativealpha.WebSandboxActivity7
import com.cylonid.nativealpha.WebSandboxActivity8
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

@Implements(Process::class)
class ShadowLauncherTestProcess {
    companion object {
        val killedPids = mutableListOf<Int>()

        @JvmStatic
        @Implementation
        fun killProcess(pid: Int) {
            killedPids.add(pid)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowLauncherTestAppTask::class, ShadowLauncherTestProcess::class])
class WebViewLauncherTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WebViewLauncher.clearSlotCache()
        ShadowLauncherTestProcess.killedPids.clear()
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
        assertTrue((intent7.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertEquals(0, intent7.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        assertEquals(0, intent7.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP)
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
    fun testCreateShortcutIntentTargetsDirectActivityWithoutDisablingAnimations() {
        val sandboxedApp =
            WebApp("https://gemini.google.com/app", 12, 0).apply {
                isUseContainer = true
                containerId = 3
            }
        val sandboxIntent = WebViewLauncher.createShortcutIntent(sandboxedApp, context)
        assertNotNull(sandboxIntent)
        assertEquals(WebSandboxActivity3::class.java.name, sandboxIntent!!.component?.className)
        assertEquals(Intent.ACTION_VIEW, sandboxIntent.action)
        assertEquals("nativealpha://webapp/12", sandboxIntent.dataString)
        assertEquals(12, sandboxIntent.getIntExtra(Const.INTENT_WEBAPPID, -1))
        assertTrue((sandboxIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertEquals(0, sandboxIntent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        assertEquals(0, sandboxIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP)
        assertEquals(0, sandboxIntent.flags and Intent.FLAG_ACTIVITY_NO_ANIMATION)

        val standardApp =
            WebApp("https://example.com", 13, 0).apply {
                isUseContainer = false
                containerId = Const.NO_CONTAINER
            }
        val standardIntent = WebViewLauncher.createShortcutIntent(standardApp, context)
        assertNotNull(standardIntent)
        assertEquals(WebViewActivity::class.java.name, standardIntent!!.component?.className)
        assertTrue((standardIntent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT) != 0)
        assertTrue((standardIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
        assertEquals(0, standardIntent.flags and Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }

    @Test
    fun testCreateShortcutIntentUsesActiveOrPersistedDynamicSlot() {
        val app =
            WebApp("https://linkedin.com", 21, 0).apply {
                isUseContainer = true
                containerId = 2
            }
        WebViewLauncher.recordLiveSandboxSlot(context, 8, app.ID)
        WebViewLauncher.clearSlotCache(clearPersisted = false)

        val persistedIntent = WebViewLauncher.createShortcutIntent(app, context)
        assertNotNull(persistedIntent)
        assertEquals(WebSandboxActivity8::class.java.name, persistedIntent!!.component?.className)
        assertEquals(0, persistedIntent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)

        // Live task in another dynamic slot takes precedence over persisted file when cache is empty.
        WebViewLauncher.clearSlotCache(clearPersisted = false)
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val liveTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowTask = Shadow.extract<ShadowLauncherTestAppTask>(liveTask)
        shadowTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 808
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app, 15, context)!!
            }
        shadowAm.setAppTasks(listOf(liveTask))

        val liveIntent = WebViewLauncher.createShortcutIntent(app, context)
        assertNotNull(liveIntent)
        assertEquals(WebSandboxActivity15::class.java.name, liveIntent!!.component?.className)
    }

    @Test
    fun testCreateShortcutIntentIgnoresStaleCachedSlotWhenOwnershipMoved() {
        val appA =
            WebApp("https://app-a.example", 31, 0).apply {
                isUseContainer = true
                containerId = 2
            }
        val appB =
            WebApp("https://app-b.example", 32, 1).apply {
                isUseContainer = true
                containerId = 8
            }
        // Populate in-memory cache with appA -> 8, then overwrite persisted ownership with appB -> 8 and appA -> 2.
        WebViewLauncher.recordLiveSandboxSlot(context, 8, appA.ID)
        assertEquals(8, WebViewLauncher.getLastSandboxSlot(appA.ID))

        val stateFile = java.io.File(context.noBackupFilesDir, "sandbox_slots.state")
        stateFile.writeText("2=${appA.ID}:0:-1\n8=${appB.ID}:0:-1\n")

        val resolved = WebViewLauncher.createShortcutIntent(appA, context)
        assertNotNull(resolved)
        assertEquals(WebSandboxActivity2::class.java.name, resolved!!.component?.className)

        // Also ensure a live task owned by appB in slot 8 beats the stale cache even without persisted state.
        WebViewLauncher.recordLiveSandboxSlot(context, 8, appA.ID)
        stateFile.delete()
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val appBTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowAppB = Shadow.extract<ShadowLauncherTestAppTask>(appBTask)
        shadowAppB.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 909
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(appB, 8, context)!!
            }
        shadowAm.setAppTasks(listOf(appBTask))

        val resolvedWithLiveConflict = WebViewLauncher.createShortcutIntent(appA, context)
        assertNotNull(resolvedWithLiveConflict)
        assertEquals(WebSandboxActivity2::class.java.name, resolvedWithLiveConflict!!.component?.className)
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
        assertEquals(ActivityInfo.DOCUMENT_LAUNCH_NONE, sandboxInfo.documentLaunchMode)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, sandboxInfo.launchMode)
        assertFalse(sandboxInfo.taskAffinity.isNullOrEmpty())
        assertNotEquals(mainInfo.taskAffinity, sandboxInfo.taskAffinity)
        assertNotEquals(webViewInfo.taskAffinity, sandboxInfo.taskAffinity)

        val sandbox15Info = pm.getActivityInfo(ComponentName(context, WebSandboxActivity15::class.java), 0)
        assertEquals(ActivityInfo.DOCUMENT_LAUNCH_NONE, sandbox15Info.documentLaunchMode)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, sandbox15Info.launchMode)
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

    @Test
    fun testStartWebViewReclaimsCachedPreferredSlotAfterMainProcessRestart() {
        val app =
            WebApp("https://linkedin.com", 3, 0).apply {
                isUseContainer = true
                containerId = 2
            }
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        shadowAm.setAppTasks(emptyList())
        shadowAm.setProcesses(
            listOf(
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_2", 4202, emptyArray()),
            ),
        )

        WebViewLauncher.startWebView(app, context)

        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity2::class.java.name, started!!.component?.className)
        assertEquals(listOf(4202), ShadowLauncherTestProcess.killedPids)
        assertEquals(2, WebViewLauncher.getLastSandboxSlot(3))
    }

    @Test
    fun testStartWebViewReclaimsPreviousDynamicTaskSlotAfterMainProcessRestart() {
        val app =
            WebApp("https://ifixit.com", 9, 1).apply {
                isUseContainer = true
                containerId = 2
            }
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val deadDynamicTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowDeadTask = Shadow.extract<ShadowLauncherTestAppTask>(deadDynamicTask)
        shadowDeadTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 501
                numActivities = 0
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app, 8, context)!!
            }
        shadowAm.setAppTasks(listOf(deadDynamicTask))
        shadowAm.setProcesses(
            listOf(
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_8", 4208, emptyArray()),
            ),
        )

        WebViewLauncher.startWebView(app, context)

        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity8::class.java.name, started!!.component?.className)
        assertEquals(listOf(4208), ShadowLauncherTestProcess.killedPids)
        assertEquals(8, WebViewLauncher.getLastSandboxSlot(9))
    }

    @Test
    fun testStartWebViewPreservesAnotherKnownAppsCachedPreferredSlotInSameProcess() {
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
        shadowAm.setAppTasks(emptyList())
        shadowAm.setProcesses(emptyList())

        // LinkedIn launches into slot 2, recording ownership of slot 2 in this main process.
        WebViewLauncher.startWebView(linkedin, context)
        assertEquals(2, WebViewLauncher.getLastSandboxSlot(3))
        Shadows.shadowOf(context as android.app.Application).clearNextStartedActivities()

        // LinkedIn is swiped away (no live task) while :web_sandbox_2 remains cached.
        shadowAm.setAppTasks(emptyList())
        shadowAm.setProcesses(
            listOf(
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_2", 4202, emptyArray()),
            ),
        )

        // iFixit (same containerId=2) should pick an idle slot without killing LinkedIn's cached slot.
        WebViewLauncher.startWebView(ifixit, context)

        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity0::class.java.name, started!!.component?.className)
        assertTrue(ShadowLauncherTestProcess.killedPids.isEmpty())
        assertEquals(2, WebViewLauncher.getLastSandboxSlot(3))
        assertEquals(0, WebViewLauncher.getLastSandboxSlot(9))
    }

    @Test
    fun testStartWebViewReclaimsPersistedDynamicSlotAfterTaskRemovedAndMainProcessRestart() {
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
        // Record iFixit's dynamic slot 8 ownership, then wipe only in-memory state to simulate
        // a main-process restart after iFixit's task was removed.
        WebViewLauncher.recordLiveSandboxSlot(context, 8, ifixit.ID)
        WebViewLauncher.clearSlotCache(clearPersisted = false)

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val linkedinTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowLinkedin = Shadow.extract<ShadowLauncherTestAppTask>(linkedinTask)
        shadowLinkedin.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 601
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(linkedin, 2, context)!!
            }
        shadowAm.setAppTasks(listOf(linkedinTask))
        shadowAm.setProcesses(
            listOf(
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_2", 4202, emptyArray()),
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_8", 4208, emptyArray()),
            ),
        )

        WebViewLauncher.startWebView(ifixit, context)

        assertEquals(listOf(4208), ShadowLauncherTestProcess.killedPids)
        assertFalse(ShadowLauncherTestProcess.killedPids.contains(4202))
        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity8::class.java.name, started!!.component?.className)
        assertEquals(8, WebViewLauncher.getLastSandboxSlot(9))
    }

    @Test
    fun testStartWebViewNeverKillsAnotherProcessClaimedOrUnrelatedSlot() {
        // Another sandbox process just launched webapp 12 into slot 8 and recorded ownership in the
        // shared persisted store; appTasks has not yet reflected its task in this process's snapshot.
        WebViewLauncher.recordLiveSandboxSlot(context, 8, 12)
        WebViewLauncher.clearSlotCache(clearPersisted = false)

        val app =
            WebApp("https://ifixit.com", 9, 1).apply {
                isUseContainer = true
                containerId = 2
            }
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        shadowAm.setAppTasks(emptyList())
        shadowAm.setProcesses(
            listOf(
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_8", 4208, emptyArray()),
            ),
        )

        WebViewLauncher.startWebView(app, context)

        assertTrue("Must not kill another process's sandbox slot", ShadowLauncherTestProcess.killedPids.isEmpty())
        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity2::class.java.name, started!!.component?.className)
        assertEquals(2, WebViewLauncher.getLastSandboxSlot(9))
    }

    @Test
    fun testStartWebViewSkipsCrossProcessInFlightClaimedIdleSlot() {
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
        // Another process just claimed slot 0 for webapp 12 (startActivity in flight, process not yet spawned).
        WebViewLauncher.recordLiveSandboxSlot(context, 0, 12)
        WebViewLauncher.clearSlotCache(clearPersisted = false)

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val linkedinTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowLinkedin = Shadow.extract<ShadowLauncherTestAppTask>(linkedinTask)
        shadowLinkedin.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 602
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(linkedin, 2, context)!!
            }
        shadowAm.setAppTasks(listOf(linkedinTask))
        shadowAm.setProcesses(emptyList())

        WebViewLauncher.startWebView(ifixit, context)

        assertTrue(ShadowLauncherTestProcess.killedPids.isEmpty())
        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertNotEquals(WebSandboxActivity0::class.java.name, started!!.component?.className)
        assertNotEquals(WebSandboxActivity2::class.java.name, started.component?.className)
        assertEquals(1, WebViewLauncher.getLastSandboxSlot(9))
    }

    @Test
    fun testStartWebViewFromSandboxActivityNeverKillsCallerOwnSlot() {
        val app =
            WebApp("https://linkedin.com", 0, 0).apply {
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 2
            }
        val dm =
            com.cylonid.nativealpha.model.DataManager
                .getInstance()
        dm.websites.clear()
        dm.websites.add(app)
        dm.saveWebAppData()

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        shadowAm.setAppTasks(emptyList())
        shadowAm.setProcesses(
            listOf(
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_2", 4202, emptyArray()),
            ),
        )

        val callerIntent =
            Intent(context, WebSandboxActivity2::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 0)
            }
        val controller =
            org.robolectric.Robolectric
                .buildActivity(WebSandboxActivity2::class.java, callerIntent)
                .create()
        val callerActivity = controller.get()

        WebViewLauncher.clearSlotCache()
        WebViewLauncher.startWebView(app, callerActivity)

        assertTrue(ShadowLauncherTestProcess.killedPids.isEmpty())
        controller.destroy()
    }

    @Test
    fun testExcludingSlotDoesNotStealActivePendingClaimWhenOtherSlotsAreLive() {
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val liveTasks =
            (0 until 15).map { slot ->
                val otherApp =
                    WebApp("https://app$slot.example", 100 + slot, slot).apply {
                        isUseContainer = true
                        containerId = slot
                    }
                val task = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
                val shadowTask = Shadow.extract<ShadowLauncherTestAppTask>(task)
                shadowTask.taskInfoValue =
                    ActivityManager.RecentTaskInfo().apply {
                        taskId = 700 + slot
                        numActivities = 1
                        baseIntent = WebViewLauncher.createWebViewIntentForSlot(otherApp, slot, context)!!
                    }
                task
            }
        shadowAm.setAppTasks(liveTasks)
        shadowAm.setProcesses(emptyList())

        // Slot 15 has an active pending claim from another process (no task or process visible yet).
        WebViewLauncher.recordPendingSandboxSlot(context, 15, 250)
        WebViewLauncher.clearSlotCache(clearPersisted = false)

        val candidate =
            WebApp("https://candidate.example", 251, 16).apply {
                isUseContainer = true
                containerId = 2
            }
        assertFalse(WebViewLauncher.startWebViewExcludingSlot(candidate, 2, context))
        assertNull(Shadows.shadowOf(context as android.app.Application).nextStartedActivity)
    }

    @Test
    fun testTaskDiscoveryDoesNotOverwritePendingHandoffWithPreviousOccupant() {
        val oldApp =
            WebApp("https://old.example", 100, 0).apply {
                isUseContainer = true
                containerId = 5
            }
        val otherLaunch =
            WebApp("https://other.example", 300, 1).apply {
                isUseContainer = true
                containerId = 1
            }

        // Slot 5 has an accepted pending handoff to webapp 200 while oldApp's live task is still visible.
        WebViewLauncher.recordPendingSandboxSlot(context, 5, 200)
        WebViewLauncher.clearSlotCache(clearPersisted = false)

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val oldTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowOldTask = Shadow.extract<ShadowLauncherTestAppTask>(oldTask)
        shadowOldTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 801
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(oldApp, 5, context)!!
            }
        shadowAm.setAppTasks(listOf(oldTask))
        shadowAm.setProcesses(emptyList())

        WebViewLauncher.startWebView(otherLaunch, context)

        assertEquals(5, WebViewLauncher.getLastSandboxSlot(200))
        assertEquals(Const.NO_CONTAINER, WebViewLauncher.getLastSandboxSlot(100))
    }

    @Test
    fun testMoveExistingLiveTaskToFrontRemovesEarlierEmptyMatchingTask() {
        val app =
            WebApp("https://gemini.google.com", 3, 0).apply {
                isUseContainer = true
                containerId = 1
            }
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)

        val emptySameModeTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowEmptyTask = Shadow.extract<ShadowLauncherTestAppTask>(emptySameModeTask)
        shadowEmptyTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 901
                numActivities = 0
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app, 1, context)!!
            }

        val liveTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowLiveTask = Shadow.extract<ShadowLauncherTestAppTask>(liveTask)
        shadowLiveTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 902
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app, 8, context)!!
            }

        // Empty same-mode task appears BEFORE the live task in appTasks.
        shadowAm.setAppTasks(listOf(emptySameModeTask, liveTask))

        WebViewLauncher.startWebView(app, context)

        assertTrue(shadowLiveTask.movedToFront)
        assertFalse(shadowLiveTask.finishedAndRemoved)
        assertTrue(shadowEmptyTask.finishedAndRemoved)
    }

    @Test
    fun testSandboxLaunchFailsWhenSharedSlotStorageCannotBeLocked() {
        val app =
            WebApp("https://example.com", 4, 0).apply {
                isUseContainer = true
                containerId = 2
            }
        val unbackedContext =
            object : android.content.ContextWrapper(context) {
                override fun getNoBackupFilesDir(): java.io.File? = null

                override fun getFilesDir(): java.io.File? = null
            }

        assertFalse(WebViewLauncher.tryStartWebView(app, unbackedContext))
        assertNull(Shadows.shadowOf(context as android.app.Application).nextStartedActivity)
    }

    @Test
    fun testStartWebViewEvictingExcludingSlotEvictsLruAndResetsItsTaskAndProcess() {
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val shadowTasks = mutableListOf<ShadowLauncherTestAppTask>()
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
                        taskId = 1000 + slot
                        numActivities = 1
                        baseIntent = WebViewLauncher.createWebViewIntentForSlot(otherApp, slot, context)!!
                    }
                shadowTasks.add(shadowTask)
                task
            }
        shadowAm.setAppTasks(tasks)
        shadowAm.setProcesses(
            (0 until 16).map { slot ->
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_$slot", 4200 + slot, emptyArray())
            },
        )

        val seventeenth =
            WebApp("https://extra.example", 200, 16).apply {
                isUseContainer = true
                containerId = 2
            }
        assertTrue(WebViewLauncher.startWebViewEvictingExcludingSlot(seventeenth, 2, context))
        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity15::class.java.name, started!!.component?.className)
        assertEquals(15, WebViewLauncher.getLastSandboxSlot(200))
        assertTrue("Evicted LRU slot task must be finished", shadowTasks[15].finishedAndRemoved)
        assertFalse("Excluded caller slot task must stay alive", shadowTasks[2].finishedAndRemoved)
        assertEquals(listOf(4215), ShadowLauncherTestProcess.killedPids)
    }

    @Test
    fun testFailedRegistryReadDuringNonContainerLaunchDoesNotEraseExistingRegistry() {
        WebViewLauncher.recordLiveSandboxSlot(context, 8, 99)
        val stateFile = java.io.File(context.noBackupFilesDir, "sandbox_slots.state")
        assertTrue(stateFile.exists())
        val originalContent = stateFile.readText()
        assertTrue(originalContent.contains("8=99"))

        // Make stateFile unreadable so readPersistedSlotOwnersOrThrow fails.
        assertTrue(stateFile.setReadable(false))
        try {
            val nonSandboxedApp =
                WebApp("https://plain.example", 50, 0).apply {
                    isUseContainer = false
                }
            assertTrue(WebViewLauncher.tryStartWebView(nonSandboxedApp, context))
        } finally {
            stateFile.setReadable(true)
        }

        assertEquals(
            "Existing sandbox slot registry must not be erased after a failed read",
            originalContent,
            stateFile.readText(),
        )
    }

    @Test
    fun testPendingClaimFromPriorBootOrFutureUptimeDoesNotBlockSlotSelection() {
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val liveTasks =
            (0 until 15).map { slot ->
                val otherApp =
                    WebApp("https://app$slot.example", 100 + slot, slot).apply {
                        isUseContainer = true
                        containerId = slot
                    }
                val task = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
                val shadowTask = Shadow.extract<ShadowLauncherTestAppTask>(task)
                shadowTask.taskInfoValue =
                    ActivityManager.RecentTaskInfo().apply {
                        taskId = 1300 + slot
                        numActivities = 1
                        baseIntent = WebViewLauncher.createWebViewIntentForSlot(otherApp, slot, context)!!
                    }
                task
            }
        shadowAm.setAppTasks(liveTasks)
        shadowAm.setProcesses(emptyList())

        // Simulate a pending claim written under an earlier boot count before device reboot.
        android.provider.Settings.Global
            .putInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 5)
        WebViewLauncher.recordPendingSandboxSlot(context, 15, 250, ttlMs = WebViewLauncher.PENDING_CLAIM_TTL_MS, bootCount = 4)
        WebViewLauncher.clearSlotCache(clearPersisted = false)

        val candidate =
            WebApp("https://candidate.example", 251, 16).apply {
                isUseContainer = true
                containerId = 2
            }
        assertTrue(WebViewLauncher.startWebViewExcludingSlot(candidate, 2, context))
        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity15::class.java.name, started!!.component?.className)
        assertEquals(15, WebViewLauncher.getLastSandboxSlot(251))

        // Also verify a pending claim far beyond PENDING_CLAIM_TTL_MS (e.g., pre-reboot high uptime) expires.
        Shadows.shadowOf(context as android.app.Application).clearNextStartedActivities()
        WebViewLauncher.recordPendingSandboxSlot(context, 15, 252, ttlMs = 3_600_000L, bootCount = 5)
        WebViewLauncher.clearSlotCache(clearPersisted = false)
        assertTrue(WebViewLauncher.startWebViewExcludingSlot(candidate, 2, context))
        val startedAfterUptimeReset = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(startedAfterUptimeReset)
        assertEquals(WebSandboxActivity15::class.java.name, startedAfterUptimeReset!!.component?.className)
    }

    @Test
    fun testFailedCommitDuringEvictionLeavesEvictedTaskAndProcessAlive() {
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val shadowTasks = mutableListOf<ShadowLauncherTestAppTask>()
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
                        taskId = 1400 + slot
                        numActivities = 1
                        baseIntent = WebViewLauncher.createWebViewIntentForSlot(otherApp, slot, context)!!
                    }
                shadowTasks.add(shadowTask)
                task
            }
        shadowAm.setAppTasks(tasks)
        shadowAm.setProcesses(
            (0 until 16).map { slot ->
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_$slot", 4200 + slot, emptyArray())
            },
        )

        // Force commit() to fail by occupying sandbox_slots.state.tmp as a directory.
        val blockingTmpDir = java.io.File(context.noBackupFilesDir, "sandbox_slots.state.tmp")
        assertTrue(blockingTmpDir.mkdirs())
        try {
            val seventeenth =
                WebApp("https://extra.example", 200, 16).apply {
                    isUseContainer = true
                    containerId = 2
                }
            assertFalse(WebViewLauncher.startWebViewEvictingExcludingSlot(seventeenth, 2, context))
            assertFalse("Evicted LRU task must stay alive when commit fails", shadowTasks[15].finishedAndRemoved)
            assertTrue("Evicted process must not be killed when commit fails", ShadowLauncherTestProcess.killedPids.isEmpty())
            assertNull(Shadows.shadowOf(context as android.app.Application).nextStartedActivity)
        } finally {
            blockingTmpDir.deleteRecursively()
        }
    }

    @Test
    fun testCloseAndClearSandboxSlotsForWebAppsBatchesMultipleAppsWhileProtectingOthers() {
        val app10 =
            WebApp("https://app10.example", 10, 0).apply {
                isUseContainer = true
                containerId = 0
            }
        val app11 =
            WebApp("https://app11.example", 11, 1).apply {
                isUseContainer = true
                containerId = 1
            }
        val app12 =
            WebApp("https://app12.example", 12, 2).apply {
                isUseContainer = true
                containerId = 2
            }

        WebViewLauncher.recordLiveSandboxSlot(context, 0, app10.ID)
        WebViewLauncher.recordLiveSandboxSlot(context, 1, app11.ID)
        WebViewLauncher.recordLiveSandboxSlot(context, 2, app12.ID)

        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)

        val task10 = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowTask10 = Shadow.extract<ShadowLauncherTestAppTask>(task10)
        shadowTask10.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 1500
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app10, 0, context)!!
            }

        val task11 = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowTask11 = Shadow.extract<ShadowLauncherTestAppTask>(task11)
        shadowTask11.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 1501
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app11, 1, context)!!
            }

        val task12 = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowTask12 = Shadow.extract<ShadowLauncherTestAppTask>(task12)
        shadowTask12.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 1502
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app12, 2, context)!!
            }

        shadowAm.setAppTasks(listOf(task10, task11, task12))
        shadowAm.setProcesses(
            listOf(
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_0", 4300, emptyArray()),
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_1", 4301, emptyArray()),
                ActivityManager.RunningAppProcessInfo("${context.packageName}:web_sandbox_2", 4302, emptyArray()),
            ),
        )

        WebViewLauncher.closeAndClearSandboxSlotsForWebApps(
            context = context,
            webappIds = setOf(app10.ID, app11.ID),
            candidateSlots = setOf(0, 1),
            activityManager = am,
        )

        assertTrue("app10 task should be finished", shadowTask10.finishedAndRemoved)
        assertTrue("app11 task should be finished", shadowTask11.finishedAndRemoved)
        assertFalse("overriding app12 task must stay alive", shadowTask12.finishedAndRemoved)
        assertEquals(setOf(4300, 4301), ShadowLauncherTestProcess.killedPids.toSet())
        assertEquals(Const.NO_CONTAINER, WebViewLauncher.getLastSandboxSlot(app10.ID))
        assertEquals(Const.NO_CONTAINER, WebViewLauncher.getLastSandboxSlot(app11.ID))
        assertEquals(2, WebViewLauncher.getLastSandboxSlot(app12.ID))
    }
}
