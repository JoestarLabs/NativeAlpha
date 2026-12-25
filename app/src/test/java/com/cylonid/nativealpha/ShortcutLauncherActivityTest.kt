package com.cylonid.nativealpha

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.util.Const
import com.cylonid.nativealpha.util.ShadowLauncherTestAppTask
import com.cylonid.nativealpha.util.WebViewLauncher
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowLauncherTestAppTask::class])
class ShortcutLauncherActivityTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WebViewLauncher.clearSlotCache()
        val dm = DataManager.getInstance()
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://gemini.google.com/app", 0, 0).apply {
                title = "Gemini"
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 3
            },
        )
        dm.saveWebAppData()
    }

    @Test
    fun testColdStartLaunchesSandboxedWebViewAndFinishes() {
        val shortcutIntent = WebViewLauncher.createShortcutIntent(DataManager.getInstance().websites[0], context)!!
        val controller = Robolectric.buildActivity(ShortcutLauncherActivity::class.java, shortcutIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(WebSandboxActivity3::class.java.name, started!!.component?.className)
        assertEquals(0, started.getIntExtra(Const.INTENT_WEBAPPID, -1))
        assertEquals(0, started.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        assertEquals(0, started.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP)
        assertTrue((started.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        controller.destroy()
    }

    @Test
    fun testWarmStartHandsOffToExistingLiveTaskInDynamicSlot() {
        val app = DataManager.getInstance().websites[0]
        val am = context.getSystemService(ActivityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        val liveTask = Shadow.newInstanceOf(ActivityManager.AppTask::class.java)
        val shadowTask = Shadow.extract<ShadowLauncherTestAppTask>(liveTask)
        shadowTask.taskInfoValue =
            ActivityManager.RecentTaskInfo().apply {
                taskId = 501
                numActivities = 1
                baseIntent = WebViewLauncher.createWebViewIntentForSlot(app, 10, context)!!
            }
        shadowAm.setAppTasks(listOf(liveTask))

        val shortcutIntent = WebViewLauncher.createShortcutIntent(app, context)!!
        val controller = Robolectric.buildActivity(ShortcutLauncherActivity::class.java, shortcutIntent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        val handedOff = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(handedOff)
        assertEquals(WebSandboxActivity10::class.java.name, handedOff!!.component?.className)
        assertEquals(0, handedOff.getIntExtra(Const.INTENT_WEBAPPID, -1))
        controller.destroy()
    }

    @Test
    fun testInvalidWebAppIdFinishesWithoutStartingAnyActivity() {
        val intent =
            Intent(context, ShortcutLauncherActivity::class.java).apply {
                putExtra(Const.INTENT_WEBAPPID, 999)
            }
        val controller = Robolectric.buildActivity(ShortcutLauncherActivity::class.java, intent).create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        controller.destroy()
    }
}
