package com.cylonid.nativealpha.util

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.net.toUri
import com.cylonid.nativealpha.R
import com.cylonid.nativealpha.ShortcutLauncherActivity
import com.cylonid.nativealpha.WebSandboxActivity0
import com.cylonid.nativealpha.WebSandboxActivity1
import com.cylonid.nativealpha.WebSandboxActivity10
import com.cylonid.nativealpha.WebSandboxActivity11
import com.cylonid.nativealpha.WebSandboxActivity12
import com.cylonid.nativealpha.WebSandboxActivity13
import com.cylonid.nativealpha.WebSandboxActivity14
import com.cylonid.nativealpha.WebSandboxActivity15
import com.cylonid.nativealpha.WebSandboxActivity2
import com.cylonid.nativealpha.WebSandboxActivity3
import com.cylonid.nativealpha.WebSandboxActivity4
import com.cylonid.nativealpha.WebSandboxActivity5
import com.cylonid.nativealpha.WebSandboxActivity6
import com.cylonid.nativealpha.WebSandboxActivity7
import com.cylonid.nativealpha.WebSandboxActivity8
import com.cylonid.nativealpha.WebSandboxActivity9
import com.cylonid.nativealpha.WebViewActivity
import com.cylonid.nativealpha.model.WebApp
import com.google.android.material.snackbar.Snackbar
import com.jakewharton.processphoenix.ProcessPhoenix
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

object WebViewLauncher {
    private const val LEGACY_SANDBOX_ALIAS_PREFIX = ".__WebViewActivity_"

    private val SANDBOX_ACTIVITIES: Array<Class<out Activity>> =
        arrayOf(
            WebSandboxActivity0::class.java,
            WebSandboxActivity1::class.java,
            WebSandboxActivity2::class.java,
            WebSandboxActivity3::class.java,
            WebSandboxActivity4::class.java,
            WebSandboxActivity5::class.java,
            WebSandboxActivity6::class.java,
            WebSandboxActivity7::class.java,
            WebSandboxActivity8::class.java,
            WebSandboxActivity9::class.java,
            WebSandboxActivity10::class.java,
            WebSandboxActivity11::class.java,
            WebSandboxActivity12::class.java,
            WebSandboxActivity13::class.java,
            WebSandboxActivity14::class.java,
            WebSandboxActivity15::class.java,
        )

    private val SANDBOX_SLOT_BY_CLASS_NAME: Map<String, Int> =
        SANDBOX_ACTIVITIES.withIndex().associate { (index, clazz) -> clazz.name to index }

    private val lastSlotForWebApp = ConcurrentHashMap<Int, Int>()

    private fun documentUriFor(webappId: Int): Uri = "nativealpha://webapp/$webappId".toUri()

    private fun showLaunchFailed(context: Context) {
        val msg = context.getString(R.string.webview_activity_launch_failed)
        if (context is Activity) {
            NotificationUtils.showInfoSnackbar(context, msg, Snackbar.LENGTH_LONG)
        } else {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    @JvmStatic
    fun isSandboxActivity(clazz: Class<*>): Boolean = SANDBOX_SLOT_BY_CLASS_NAME.containsKey(clazz.name)

    @JvmStatic
    fun getSandboxSlotForClass(clazz: Class<*>): Int = SANDBOX_SLOT_BY_CLASS_NAME[clazz.name] ?: Const.NO_CONTAINER

    @JvmStatic
    fun getSandboxSlotForComponent(component: ComponentName?): Int {
        val className = component?.className ?: return Const.NO_CONTAINER
        SANDBOX_SLOT_BY_CLASS_NAME[className]?.let { return it }
        val aliasIdx = className.lastIndexOf(LEGACY_SANDBOX_ALIAS_PREFIX)
        if (aliasIdx >= 0) {
            val suffix = className.substring(aliasIdx + LEGACY_SANDBOX_ALIAS_PREFIX.length)
            val parsed = suffix.toIntOrNull()
            if (parsed != null && parsed in SANDBOX_ACTIVITIES.indices) {
                return parsed
            }
        }
        return Const.NO_CONTAINER
    }

    @JvmStatic
    fun getLastSandboxSlot(webappId: Int): Int = lastSlotForWebApp[webappId] ?: Const.NO_CONTAINER

    private fun recordSlotAssignment(
        webappId: Int,
        slot: Int,
    ) {
        lastSlotForWebApp.entries.removeIf { it.key != webappId && it.value == slot }
        lastSlotForWebApp[webappId] = slot
    }

    private fun clearSlotOwner(slot: Int) {
        lastSlotForWebApp.entries.removeIf { it.value == slot }
    }

    @VisibleForTesting
    fun clearSlotCache() {
        lastSlotForWebApp.clear()
    }

    private fun getTaskId(taskInfo: ActivityManager.RecentTaskInfo): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            taskInfo.taskId
        } else {
            @Suppress("DEPRECATION")
            taskInfo.id
        }

    private fun isTrampolineComponent(component: ComponentName?): Boolean =
        component?.className == ShortcutLauncherActivity::class.java.name

    private fun isMatchingModeComponent(
        webapp: WebApp,
        component: ComponentName?,
        excludedSlot: Int = Const.NO_CONTAINER,
    ): Boolean {
        if (component == null || isTrampolineComponent(component)) {
            return false
        }
        return if (webapp.isUseContainer) {
            val slot = getSandboxSlotForComponent(component)
            slot != Const.NO_CONTAINER && slot != excludedSlot
        } else {
            component.className == WebViewActivity::class.java.name
        }
    }

    @JvmStatic
    fun startWebView(
        webapp: WebApp,
        c: Context,
    ) {
        tryStartWebView(webapp, c)
    }

    @JvmStatic
    fun tryStartWebView(
        webapp: WebApp,
        c: Context,
    ): Boolean {
        if (!startWebViewInternal(webapp, c, excludedSlot = Const.NO_CONTAINER, allowEviction = true)) {
            showLaunchFailed(c)
            Timber.e("Failed to start WebView activity for container %d", webapp.containerId)
            return false
        }
        return true
    }

    @JvmStatic
    fun startWebViewExcludingSlot(
        webapp: WebApp,
        excludedSlot: Int,
        c: Context,
    ): Boolean = startWebViewInternal(webapp, c, excludedSlot = excludedSlot, allowEviction = false)

    private fun startWebViewInternal(
        webapp: WebApp,
        c: Context,
        excludedSlot: Int,
        allowEviction: Boolean,
    ): Boolean {
        if (webapp.isUseContainer && webapp.containerId !in SANDBOX_ACTIVITIES.indices) {
            return false
        }
        val callerTaskId = if (c is Activity) c.taskId else -1
        val callerSlot = if (c is Activity) getSandboxSlotForClass(c.javaClass) else Const.NO_CONTAINER
        val activityManager = c.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

        if (activityManager != null &&
            moveExistingLiveTaskToFront(webapp, activityManager, callerTaskId, excludedSlot)
        ) {
            return true
        }

        val targetSlot =
            if (webapp.isUseContainer) {
                selectSandboxSlot(webapp, activityManager, excludedSlot, callerSlot, allowEviction)
            } else {
                Const.NO_CONTAINER
            }
        if (webapp.isUseContainer && targetSlot == Const.NO_CONTAINER) {
            return false
        }

        val intent = createWebViewIntentForSlot(webapp, targetSlot, c) ?: return false
        if (activityManager != null) {
            cleanupStaleTasksForWebApp(webapp, intent, activityManager, callerTaskId)
        }
        if (webapp.isUseContainer) {
            recordSlotAssignment(webapp.ID, targetSlot)
        } else {
            lastSlotForWebApp.remove(webapp.ID)
        }
        c.startActivity(intent)
        return true
    }

    private fun moveExistingLiveTaskToFront(
        webapp: WebApp,
        activityManager: ActivityManager,
        excludeTaskId: Int,
        excludedSlot: Int,
    ): Boolean {
        var moved = false
        for (task in activityManager.appTasks.orEmpty()) {
            val taskInfo = runCatching { task.taskInfo }.getOrNull() ?: continue
            val taskId = getTaskId(taskInfo)
            if (excludeTaskId >= 0 && taskId == excludeTaskId) continue
            val baseIntent = taskInfo.baseIntent ?: continue
            if (isTrampolineComponent(baseIntent.component)) continue
            val baseId = baseIntent.getIntExtra(Const.INTENT_WEBAPPID, -1)
            if (baseId != webapp.ID) continue

            val matchesMode = isMatchingModeComponent(webapp, baseIntent.component, excludedSlot)
            if (matchesMode && taskInfo.numActivities > 0 && !moved) {
                if (runCatching { task.moveToFront() }.isSuccess) {
                    moved = true
                    if (webapp.isUseContainer) {
                        val slot = getSandboxSlotForComponent(baseIntent.component)
                        if (slot != Const.NO_CONTAINER) {
                            recordSlotAssignment(webapp.ID, slot)
                        }
                    }
                    continue
                }
            }

            if (moved || !matchesMode) {
                runCatching { task.finishAndRemoveTask() }
            }
        }
        return moved
    }

    private fun cleanupStaleTasksForWebApp(
        webapp: WebApp,
        targetIntent: Intent,
        activityManager: ActivityManager,
        excludeTaskId: Int,
    ) {
        val targetComponent = targetIntent.component
        val targetData = targetIntent.data
        for (task in activityManager.appTasks.orEmpty()) {
            val taskInfo = runCatching { task.taskInfo }.getOrNull() ?: continue
            val taskId = getTaskId(taskInfo)
            if (excludeTaskId >= 0 && taskId == excludeTaskId) continue
            val baseIntent = taskInfo.baseIntent ?: continue
            if (isTrampolineComponent(baseIntent.component)) continue
            val baseId = baseIntent.getIntExtra(Const.INTENT_WEBAPPID, -1)
            if (baseId != webapp.ID) continue

            if (taskInfo.numActivities <= 0 &&
                (baseIntent.component != targetComponent || baseIntent.data != targetData)
            ) {
                runCatching { task.finishAndRemoveTask() }
            }
        }
    }

    private fun selectSandboxSlot(
        webapp: WebApp,
        activityManager: ActivityManager?,
        excludedSlot: Int,
        callerSlot: Int,
        allowEviction: Boolean,
    ): Int {
        val preferredSlot = webapp.containerId
        if (activityManager == null) {
            return if (preferredSlot != excludedSlot && preferredSlot in SANDBOX_ACTIVITIES.indices) {
                preferredSlot
            } else {
                SANDBOX_ACTIVITIES.indices.firstOrNull { it != excludedSlot } ?: Const.NO_CONTAINER
            }
        }

        val busySlots = HashSet<Int>()
        val lruLiveSlots = ArrayList<Int>()
        var previousTaskSlot = Const.NO_CONTAINER
        if (excludedSlot != Const.NO_CONTAINER) {
            busySlots.add(excludedSlot)
        }
        for (task in activityManager.appTasks.orEmpty()) {
            val taskInfo = runCatching { task.taskInfo }.getOrNull() ?: continue
            val baseIntent = taskInfo.baseIntent ?: continue
            val baseId = baseIntent.getIntExtra(Const.INTENT_WEBAPPID, -1)
            val slot = getSandboxSlotForComponent(baseIntent.component)
            if (slot == Const.NO_CONTAINER) continue
            if (taskInfo.numActivities > 0) {
                if (baseId != webapp.ID) {
                    busySlots.add(slot)
                    lruLiveSlots.add(slot)
                }
            } else if (baseId == webapp.ID && previousTaskSlot == Const.NO_CONTAINER) {
                previousTaskSlot = slot
            }
        }

        val runningProcessSlots = HashSet<Int>()
        for (processInfo in activityManager.runningAppProcesses.orEmpty()) {
            val processName = processInfo.processName ?: continue
            val idx = processName.lastIndexOf(":web_sandbox_")
            if (idx >= 0) {
                val parsed = processName.substring(idx + ":web_sandbox_".length).toIntOrNull()
                if (parsed != null && parsed in SANDBOX_ACTIVITIES.indices) {
                    runningProcessSlots.add(parsed)
                }
            }
        }

        // Priority 1a: Reuse the warm/last slot owned by this exact webapp.
        val lastSlot = lastSlotForWebApp[webapp.ID]
        if (lastSlot != null && lastSlot in SANDBOX_ACTIVITIES.indices && lastSlot !in busySlots) {
            return lastSlot
        }

        // When this process has no cached slot record for webapp (e.g., after a main-process restart),
        // any running sandbox process with no live task and no known owner in lastSlotForWebApp could
        // still hold webapp's WebView data directory lock from an earlier dynamic slot whose task was
        // removed. Reclaim those untracked orphan cached processes before allocating a slot.
        if (lastSlot == null) {
            val knownOwnedSlots = lastSlotForWebApp.values.toHashSet()
            val orphanSlots =
                runningProcessSlots.filter { slot ->
                    slot !in busySlots && slot != callerSlot && slot !in knownOwnedSlots
                }
            for (orphanSlot in orphanSlots) {
                ProcessUtils.killWebSandbox(orphanSlot, activityManager)
                clearSlotOwner(orphanSlot)
                runningProcessSlots.remove(orphanSlot)
            }
        }

        // Priority 1b: After a main-process restart, recover this webapp's last dynamic slot
        // recorded in appTasks.
        if (lastSlot == null && previousTaskSlot != Const.NO_CONTAINER && previousTaskSlot !in busySlots) {
            if (previousTaskSlot in runningProcessSlots && previousTaskSlot != callerSlot) {
                ProcessUtils.killWebSandbox(previousTaskSlot, activityManager)
                clearSlotOwner(previousTaskSlot)
            }
            return previousTaskSlot
        }

        // Priority 1c: Use preferredSlot when not busy. Never kill the caller's own slot, and
        // preserve another known app's warm cache in the same process when idle slots are available.
        if (preferredSlot in SANDBOX_ACTIVITIES.indices && preferredSlot !in busySlots) {
            if (preferredSlot !in runningProcessSlots || preferredSlot == callerSlot) {
                return preferredSlot
            }
            val ownedByAnotherKnownApp =
                lastSlotForWebApp.entries.any { it.key != webapp.ID && it.value == preferredSlot }
            if (!ownedByAnotherKnownApp) {
                ProcessUtils.killWebSandbox(preferredSlot, activityManager)
                clearSlotOwner(preferredSlot)
                return preferredSlot
            }
        }

        // Priority 2: Pick any completely idle (not running) sandbox slot.
        for (slot in SANDBOX_ACTIVITIES.indices) {
            if (slot !in busySlots && slot !in runningProcessSlots) {
                return slot
            }
        }

        // Priority 3: Reclaim a running cached process that has no live task, killing it first for a clean start.
        val reclaimSlot =
            if (preferredSlot in SANDBOX_ACTIVITIES.indices &&
                preferredSlot !in busySlots &&
                preferredSlot != callerSlot
            ) {
                preferredSlot
            } else {
                SANDBOX_ACTIVITIES.indices.firstOrNull { it !in busySlots && it != callerSlot }
                    ?: Const.NO_CONTAINER
            }
        if (reclaimSlot != Const.NO_CONTAINER) {
            ProcessUtils.killWebSandbox(reclaimSlot, activityManager)
            clearSlotOwner(reclaimSlot)
            return reclaimSlot
        }

        // Priority 4: All 16 sandbox slots are simultaneously hosting live PWAs.
        if (!allowEviction) {
            return Const.NO_CONTAINER
        }
        val lruSlot = lruLiveSlots.lastOrNull { it != excludedSlot && it != callerSlot }
        return lruSlot
            ?: if (preferredSlot in SANDBOX_ACTIVITIES.indices) preferredSlot else 0
    }

    @JvmStatic
    fun moveOtherExistingTaskToFront(
        webapp: WebApp,
        activity: Activity,
    ): Boolean {
        val activityManager = activity.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        val currentTaskId = activity.taskId
        var moved = false
        for (task in activityManager.appTasks.orEmpty()) {
            val taskInfo = runCatching { task.taskInfo }.getOrNull() ?: continue
            val taskId = getTaskId(taskInfo)
            if (currentTaskId >= 0 && taskId == currentTaskId) continue
            val baseIntent = taskInfo.baseIntent ?: continue
            if (isTrampolineComponent(baseIntent.component)) continue
            val baseId = baseIntent.getIntExtra(Const.INTENT_WEBAPPID, -1)
            if (baseId != webapp.ID) continue

            val matchesMode = isMatchingModeComponent(webapp, baseIntent.component)
            if (matchesMode && taskInfo.numActivities > 0 && !moved) {
                if (runCatching { task.moveToFront() }.isSuccess) {
                    moved = true
                    if (webapp.isUseContainer) {
                        val slot = getSandboxSlotForComponent(baseIntent.component)
                        if (slot != Const.NO_CONTAINER) {
                            recordSlotAssignment(webapp.ID, slot)
                        }
                    }
                    continue
                }
            }

            // Clean up any dead duplicate or mismatched-mode task for the same webapp.
            if (moved || !matchesMode || taskInfo.numActivities <= 0) {
                runCatching { task.finishAndRemoveTask() }
            }
        }
        return moved
    }

    @JvmStatic
    fun startWebViewInNewProcess(
        webapp: WebApp,
        a: Activity,
    ): Boolean {
        val currentSlot = getSandboxSlotForClass(a.javaClass)
        val slot =
            if (webapp.isUseContainer) {
                if (currentSlot != Const.NO_CONTAINER) currentSlot else webapp.containerId
            } else {
                Const.NO_CONTAINER
            }
        val intent = createWebViewIntentForSlot(webapp, slot, a)
        if (intent == null) {
            showLaunchFailed(a)
            Timber.e("Failed to start WebView activity in new process for container %d", webapp.containerId)
            return false
        }
        a.finishAndRemoveTask()
        ProcessPhoenix.triggerRebirth(a.applicationContext, intent)
        return true
    }

    @JvmStatic
    fun createShortcutIntent(
        webapp: WebApp,
        c: Context?,
    ): Intent? {
        if (c == null) {
            return null
        }
        return Intent(c, ShortcutLauncherActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = documentUriFor(webapp.ID)
            putExtra(Const.INTENT_WEBAPPID, webapp.ID)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
    }

    @JvmStatic
    fun createWebViewIntent(
        webapp: WebApp,
        c: Context?,
    ): Intent? {
        val slot =
            if (webapp.isUseContainer) {
                webapp.containerId
            } else {
                Const.NO_CONTAINER
            }
        return createWebViewIntentForSlot(webapp, slot, c)
    }

    internal fun createWebViewIntentForSlot(
        webapp: WebApp,
        sandboxSlot: Int,
        c: Context?,
    ): Intent? {
        if (c == null) {
            return null
        }
        val webViewClass: Class<out Activity> =
            if (webapp.isUseContainer) {
                val sandboxClass = SANDBOX_ACTIVITIES.getOrNull(sandboxSlot)
                if (sandboxClass == null) {
                    Timber.e("WebView activity class not found for container %d", sandboxSlot)
                    return null
                }
                sandboxClass
            } else {
                WebViewActivity::class.java
            }
        val intent = Intent(c, webViewClass)
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_NEW_TASK,
        )
        if (webapp.isBiometricProtection) {
            intent.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        }
        intent.putExtra(Const.INTENT_WEBAPPID, webapp.ID)
        intent.data = documentUriFor(webapp.ID)
        intent.action = Intent.ACTION_VIEW
        return intent
    }
}
