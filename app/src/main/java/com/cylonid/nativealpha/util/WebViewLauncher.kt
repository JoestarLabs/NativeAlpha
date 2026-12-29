package com.cylonid.nativealpha.util

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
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
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

object WebViewLauncher {
    private const val LEGACY_SANDBOX_ALIAS_PREFIX = ".__WebViewActivity_"
    private const val SLOT_LOCK_FILE = "sandbox_slots.lock"
    private const val SLOT_STATE_FILE = "sandbox_slots.state"
    internal const val PENDING_CLAIM_TTL_MS = 10_000L

    private data class SlotRecord(
        val webappId: Int,
        val pendingUntilElapsedMs: Long = 0L,
        val bootCount: Int = -1,
    ) {
        fun isPending(
            nowElapsedMs: Long,
            currentBootCount: Int,
        ): Boolean =
            pendingUntilElapsedMs > nowElapsedMs &&
                pendingUntilElapsedMs - nowElapsedMs <= PENDING_CLAIM_TTL_MS &&
                (bootCount < 0 || bootCount == currentBootCount)
    }

    private data class SlotSelection(
        val slot: Int,
        val needsProcessReset: Boolean = false,
        val tasksToFinish: List<ActivityManager.AppTask> = emptyList(),
    )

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
    private val slotLock = ReentrantLock()

    @Volatile
    private var lastSlotStateFile: File? = null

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

    private fun currentBootCount(context: Context): Int =
        runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        }.getOrDefault(0)

    private fun assignSlotOwner(
        slotOwners: MutableMap<Int, SlotRecord>,
        webappId: Int,
        slot: Int,
        pendingUntilElapsedMs: Long = 0L,
        bootCount: Int = -1,
    ) {
        slotOwners.entries.removeIf { it.value.webappId == webappId && it.key != slot }
        slotOwners[slot] =
            SlotRecord(
                webappId = webappId,
                pendingUntilElapsedMs = pendingUntilElapsedMs,
                bootCount = bootCount,
            )
    }

    private fun recordObservedLiveOccupant(
        slotOwners: MutableMap<Int, SlotRecord>,
        webappId: Int,
        slot: Int,
        nowElapsedMs: Long,
        currentBootCount: Int,
    ) {
        if (slot !in SANDBOX_ACTIVITIES.indices || webappId < 0) return
        val existing = slotOwners[slot]
        if (existing != null && existing.isPending(nowElapsedMs, currentBootCount) && existing.webappId != webappId) {
            // Preserve an accepted pending handoff rather than replacing it with the outgoing occupant.
            return
        }
        if (existing != null && existing.webappId == webappId && existing.isPending(nowElapsedMs, currentBootCount)) {
            slotOwners[slot] = SlotRecord(webappId = webappId, pendingUntilElapsedMs = 0L)
            return
        }
        val hasPendingElsewhere =
            slotOwners.any { (otherSlot, record) ->
                otherSlot != slot && record.webappId == webappId && record.isPending(nowElapsedMs, currentBootCount)
            }
        if (!hasPendingElsewhere) {
            assignSlotOwner(slotOwners, webappId, slot, pendingUntilElapsedMs = 0L)
        }
    }

    private fun resolveSlotStorageDir(context: Context): File? =
        runCatching { context.noBackupFilesDir }.getOrNull()
            ?: runCatching { context.filesDir }.getOrNull()

    private fun readPersistedSlotOwnersOrThrow(stateFile: File): MutableMap<Int, SlotRecord> {
        val result = LinkedHashMap<Int, SlotRecord>()
        if (!stateFile.exists()) {
            return result
        }
        stateFile.forEachLine { line ->
            val parts = line.trim().split('=')
            if (parts.size == 2) {
                val slot = parts[0].toIntOrNull()
                val valueParts = parts[1].split(':')
                val webappId = valueParts[0].toIntOrNull()
                val pendingUntil = valueParts.getOrNull(1)?.toLongOrNull() ?: 0L
                val bootCount = valueParts.getOrNull(2)?.toIntOrNull() ?: -1
                if (slot != null && slot in SANDBOX_ACTIVITIES.indices && webappId != null && webappId >= 0) {
                    result[slot] =
                        SlotRecord(
                            webappId = webappId,
                            pendingUntilElapsedMs = pendingUntil,
                            bootCount = bootCount,
                        )
                }
            }
        }
        return result
    }

    private fun writePersistedSlotOwnersOrThrow(
        stateFile: File,
        slotOwners: Map<Int, SlotRecord>,
    ) {
        val content =
            buildString {
                for ((slot, record) in slotOwners.entries.sortedBy { it.key }) {
                    if (slot in SANDBOX_ACTIVITIES.indices && record.webappId >= 0) {
                        append(slot)
                        append('=')
                        append(record.webappId)
                        append(':')
                        append(record.pendingUntilElapsedMs)
                        append(':')
                        append(record.bootCount)
                        append('\n')
                    }
                }
            }
        val tmpFile = File(stateFile.parentFile, "$SLOT_STATE_FILE.tmp")
        FileOutputStream(tmpFile).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.flush()
            runCatching { fos.fd.sync() }
        }
        try {
            try {
                Files.move(
                    tmpFile.toPath(),
                    stateFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmpFile.toPath(),
                    stateFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            if (tmpFile.exists()) {
                runCatching { tmpFile.delete() }
            }
        }
    }

    private fun syncInMemoryCacheFrom(slotOwners: Map<Int, SlotRecord>) {
        lastSlotForWebApp.clear()
        for ((slot, record) in slotOwners) {
            if (slot in SANDBOX_ACTIVITIES.indices && record.webappId >= 0) {
                lastSlotForWebApp[record.webappId] = slot
            }
        }
    }

    private fun <T> withCrossProcessSlotLock(
        context: Context,
        requireSharedLock: Boolean = false,
        defaultOnLockFailure: (() -> T)? = null,
        block: (slotOwners: MutableMap<Int, SlotRecord>, commit: () -> Unit) -> T,
    ): T =
        slotLock.withLock {
            val dir = resolveSlotStorageDir(context)
            val stateFile = dir?.let { File(it, SLOT_STATE_FILE) }
            val lockHandle =
                if (dir != null) {
                    runCatching {
                        if (!dir.exists()) {
                            dir.mkdirs()
                        }
                        val raf = RandomAccessFile(File(dir, SLOT_LOCK_FILE), "rw")
                        val fileLock =
                            try {
                                raf.channel.lock()
                            } catch (t: Throwable) {
                                runCatching { raf.close() }
                                throw t
                            }
                        lastSlotStateFile = stateFile
                        Pair(raf, fileLock)
                    }.onFailure { err ->
                        Timber.w(err, "Failed to acquire cross-process sandbox slot lock")
                    }.getOrNull()
                } else {
                    null
                }

            if (lockHandle != null && stateFile != null) {
                val (raf, fileLock) = lockHandle
                try {
                    var readFailed = false
                    val slotOwners =
                        try {
                            readPersistedSlotOwnersOrThrow(stateFile)
                        } catch (t: Throwable) {
                            Timber.e(t, "Failed to read shared sandbox slot registry")
                            if (requireSharedLock && defaultOnLockFailure != null) {
                                return@withLock defaultOnLockFailure()
                            }
                            readFailed = true
                            LinkedHashMap()
                        }
                    var committed = false
                    val commit: () -> Unit = {
                        if (!readFailed) {
                            writePersistedSlotOwnersOrThrow(stateFile, slotOwners)
                            syncInMemoryCacheFrom(slotOwners)
                            committed = true
                        }
                    }
                    val result = block(slotOwners, commit)
                    if (!committed && !readFailed) {
                        runCatching { commit() }
                            .onFailure { Timber.w(it, "Failed to persist sandbox slot registry") }
                    }
                    return@withLock result
                } finally {
                    runCatching { fileLock.release() }
                    runCatching { raf.close() }
                }
            }

            if (requireSharedLock && defaultOnLockFailure != null) {
                return@withLock defaultOnLockFailure()
            }

            val fallbackOwners = LinkedHashMap<Int, SlotRecord>()
            for ((webappId, slot) in lastSlotForWebApp) {
                if (slot in SANDBOX_ACTIVITIES.indices && webappId >= 0) {
                    fallbackOwners[slot] = SlotRecord(webappId = webappId, pendingUntilElapsedMs = 0L)
                }
            }
            val result = block(fallbackOwners) { syncInMemoryCacheFrom(fallbackOwners) }
            syncInMemoryCacheFrom(fallbackOwners)
            result
        }

    @JvmStatic
    fun recordLiveSandboxSlot(
        context: Context,
        slot: Int,
        webappId: Int,
    ) {
        if (slot !in SANDBOX_ACTIVITIES.indices || webappId < 0) return
        withCrossProcessSlotLock(context) { slotOwners, _ ->
            assignSlotOwner(slotOwners, webappId, slot, pendingUntilElapsedMs = 0L)
        }
    }

    @VisibleForTesting
    internal fun recordPendingSandboxSlot(
        context: Context,
        slot: Int,
        webappId: Int,
        ttlMs: Long = PENDING_CLAIM_TTL_MS,
        bootCount: Int = currentBootCount(context),
    ) {
        if (slot !in SANDBOX_ACTIVITIES.indices || webappId < 0) return
        val untilMs = SystemClock.elapsedRealtime() + ttlMs
        withCrossProcessSlotLock(context) { slotOwners, _ ->
            assignSlotOwner(
                slotOwners = slotOwners,
                webappId = webappId,
                slot = slot,
                pendingUntilElapsedMs = untilMs,
                bootCount = bootCount,
            )
        }
    }

    @JvmStatic
    fun closeAndClearSandboxSlotsForWebApp(
        context: Context,
        webappId: Int,
        candidateSlots: Set<Int>,
        activityManager: ActivityManager,
    ) {
        closeAndClearSandboxSlotsForWebApps(
            context = context,
            webappIds = setOf(webappId),
            candidateSlots = candidateSlots,
            activityManager = activityManager,
        )
    }

    @JvmStatic
    fun closeAndClearSandboxSlotsForWebApps(
        context: Context,
        webappIds: Set<Int>,
        candidateSlots: Set<Int>,
        activityManager: ActivityManager,
    ) {
        if (webappIds.isEmpty() && candidateSlots.isEmpty()) {
            return
        }
        withCrossProcessSlotLock(context) { slotOwners, _ ->
            val nowMs = SystemClock.elapsedRealtime()
            val bootCount = currentBootCount(context)
            val closedSlots = LinkedHashSet<Int>()
            val activeOtherSlots = HashSet<Int>()
            for (task in activityManager.appTasks.orEmpty()) {
                val taskInfo = runCatching { task.taskInfo }.getOrNull() ?: continue
                val baseIntent = taskInfo.baseIntent ?: continue
                val id = baseIntent.getIntExtra(Const.INTENT_WEBAPPID, -1)
                val slot = getSandboxSlotForComponent(baseIntent.component)
                if (id in webappIds) {
                    if (slot != Const.NO_CONTAINER) {
                        closedSlots.add(slot)
                    }
                    runCatching { task.finishAndRemoveTask() }
                } else if (slot != Const.NO_CONTAINER && taskInfo.numActivities > 0) {
                    activeOtherSlots.add(slot)
                    if (id >= 0) {
                        recordObservedLiveOccupant(slotOwners, id, slot, nowMs, bootCount)
                    }
                }
            }
            for ((slot, record) in slotOwners) {
                if (record.webappId in webappIds) {
                    closedSlots.add(slot)
                }
            }
            for (slot in candidateSlots) {
                if (slot in SANDBOX_ACTIVITIES.indices) {
                    closedSlots.add(slot)
                }
            }
            for (slot in closedSlots) {
                val record = slotOwners[slot]
                if (slot !in activeOtherSlots && (record == null || record.webappId in webappIds)) {
                    ProcessUtils.killWebSandbox(slot, activityManager)
                    slotOwners.remove(slot)
                }
            }
        }
    }

    @JvmStatic
    fun clearAllSandboxSlotOwners(context: Context) {
        withCrossProcessSlotLock(context) { slotOwners, _ ->
            slotOwners.clear()
        }
    }

    @VisibleForTesting
    @JvmOverloads
    fun clearSlotCache(clearPersisted: Boolean = true) {
        slotLock.withLock {
            lastSlotForWebApp.clear()
            if (clearPersisted) {
                runCatching { lastSlotStateFile?.delete() }
            }
        }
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

    @JvmStatic
    fun startWebViewEvictingExcludingSlot(
        webapp: WebApp,
        excludedSlot: Int,
        c: Context,
    ): Boolean = startWebViewInternal(webapp, c, excludedSlot = excludedSlot, allowEviction = true)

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

        return withCrossProcessSlotLock(
            context = c,
            requireSharedLock = webapp.isUseContainer,
            defaultOnLockFailure = { false },
        ) { slotOwners, commit ->
            if (activityManager != null &&
                moveExistingLiveTaskToFront(
                    webapp = webapp,
                    activityManager = activityManager,
                    caller = c,
                    excludeTaskId = callerTaskId,
                    excludedSlot = excludedSlot,
                    slotOwners = slotOwners,
                )
            ) {
                runCatching { commit() }
                return@withCrossProcessSlotLock true
            }

            val bootCount = currentBootCount(c)
            val selection =
                if (webapp.isUseContainer) {
                    selectSandboxSlot(
                        webapp = webapp,
                        activityManager = activityManager,
                        excludedSlot = excludedSlot,
                        callerSlot = callerSlot,
                        allowEviction = allowEviction,
                        slotOwners = slotOwners,
                        currentBootCount = bootCount,
                    )
                } else {
                    SlotSelection(Const.NO_CONTAINER)
                }
            val targetSlot = selection.slot
            if (webapp.isUseContainer && targetSlot == Const.NO_CONTAINER) {
                return@withCrossProcessSlotLock false
            }

            val intent = createWebViewIntentForSlot(webapp, targetSlot, c) ?: return@withCrossProcessSlotLock false
            val previousSlotOwners = LinkedHashMap(slotOwners)
            if (webapp.isUseContainer) {
                val pendingUntil = SystemClock.elapsedRealtime() + PENDING_CLAIM_TTL_MS
                assignSlotOwner(
                    slotOwners = slotOwners,
                    webappId = webapp.ID,
                    slot = targetSlot,
                    pendingUntilElapsedMs = pendingUntil,
                    bootCount = bootCount,
                )
                try {
                    commit()
                } catch (t: Throwable) {
                    Timber.e(t, "Failed to commit sandbox slot reservation for webapp %d", webapp.ID)
                    slotOwners.clear()
                    slotOwners.putAll(previousSlotOwners)
                    syncInMemoryCacheFrom(previousSlotOwners)
                    return@withCrossProcessSlotLock false
                }
            } else {
                slotOwners.entries.removeIf { it.value.webappId == webapp.ID }
                runCatching { commit() }
            }

            // Reset any evicted/reclaimed slot only after the reservation has committed durably,
            // so a failed commit never kills a running PWA.
            if (activityManager != null) {
                for (evictedTask in selection.tasksToFinish) {
                    runCatching { evictedTask.finishAndRemoveTask() }
                }
                if (selection.needsProcessReset && targetSlot != Const.NO_CONTAINER && targetSlot != callerSlot) {
                    ProcessUtils.killWebSandbox(targetSlot, activityManager)
                }
                cleanupStaleTasksForWebApp(webapp, intent, activityManager, callerTaskId)
            }
            try {
                c.startActivity(intent)
            } catch (t: Throwable) {
                slotOwners.clear()
                slotOwners.putAll(previousSlotOwners)
                runCatching { commit() }
                throw t
            }
            true
        }
    }

    private fun bringLiveTaskToFront(
        webapp: WebApp,
        liveSlot: Int,
        task: ActivityManager.AppTask,
        taskInfo: ActivityManager.RecentTaskInfo,
        caller: Context,
        preferActivityLaunch: Boolean,
    ): Boolean {
        val hasChildActivities = taskInfo.numActivities > 1
        val isLegacyDocumentSandboxTask =
            webapp.isUseContainer &&
                ((taskInfo.baseIntent?.flags ?: 0) and Intent.FLAG_ACTIVITY_NEW_DOCUMENT) != 0
        if (preferActivityLaunch && caller is Activity && !hasChildActivities && !isLegacyDocumentSandboxTask) {
            val targetIntent = createWebViewIntentForSlot(webapp, liveSlot, caller)
            if (targetIntent != null && runCatching { caller.startActivity(targetIntent) }.isSuccess) {
                return true
            }
        }
        return runCatching { task.moveToFront() }.isSuccess
    }

    private fun moveExistingLiveTaskToFront(
        webapp: WebApp,
        activityManager: ActivityManager,
        caller: Context,
        excludeTaskId: Int,
        excludedSlot: Int,
        slotOwners: MutableMap<Int, SlotRecord>,
    ): Boolean {
        val preferActivityLaunch = caller is ShortcutLauncherActivity || caller is WebViewActivity
        var moved = false
        val emptyMatchingTasks = ArrayList<ActivityManager.AppTask>()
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
                val liveSlot =
                    if (webapp.isUseContainer) {
                        getSandboxSlotForComponent(baseIntent.component)
                    } else {
                        Const.NO_CONTAINER
                    }
                if (bringLiveTaskToFront(webapp, liveSlot, task, taskInfo, caller, preferActivityLaunch)) {
                    moved = true
                    if (webapp.isUseContainer && liveSlot != Const.NO_CONTAINER) {
                        assignSlotOwner(slotOwners, webapp.ID, liveSlot, pendingUntilElapsedMs = 0L)
                    }
                    continue
                }
            }

            if (moved || !matchesMode) {
                runCatching { task.finishAndRemoveTask() }
            } else if (taskInfo.numActivities <= 0) {
                emptyMatchingTasks.add(task)
            }
        }
        if (moved) {
            for (emptyTask in emptyMatchingTasks) {
                runCatching { emptyTask.finishAndRemoveTask() }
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
        slotOwners: MutableMap<Int, SlotRecord>,
        currentBootCount: Int,
    ): SlotSelection {
        val preferredSlot = webapp.containerId
        if (activityManager == null) {
            val slot =
                if (preferredSlot != excludedSlot && preferredSlot in SANDBOX_ACTIVITIES.indices) {
                    preferredSlot
                } else {
                    SANDBOX_ACTIVITIES.indices.firstOrNull { it != excludedSlot } ?: Const.NO_CONTAINER
                }
            return SlotSelection(slot)
        }

        val nowMs = SystemClock.elapsedRealtime()

        // Snapshot running processes BEFORE appTasks so a concurrently launched task cannot be
        // observed in runningProcessSlots while missing from busySlots.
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

        val busySlots = HashSet<Int>()
        val lruLiveSlots = ArrayList<Int>()
        val liveTasksBySlot = HashMap<Int, MutableList<ActivityManager.AppTask>>()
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
                    liveTasksBySlot.getOrPut(slot) { ArrayList() }.add(task)
                    if (baseId >= 0) {
                        recordObservedLiveOccupant(slotOwners, baseId, slot, nowMs, currentBootCount)
                    }
                }
            } else if (baseId == webapp.ID && previousTaskSlot == Const.NO_CONTAINER) {
                previousTaskSlot = slot
            }
        }

        val pendingOtherSlots =
            slotOwners.entries
                .filter { (_, record) -> record.webappId != webapp.ID && record.isPending(nowMs, currentBootCount) }
                .mapTo(HashSet()) { it.key }
        val unavailableSlots = HashSet(busySlots).apply { addAll(pendingOtherSlots) }

        // Priority 1a: Reuse or reclaim the slot persistently recorded as owned by this exact webapp.
        val ownedSlot = slotOwners.entries.firstOrNull { it.value.webappId == webapp.ID }?.key
        val warmInMemory = ownedSlot != null && lastSlotForWebApp[webapp.ID] == ownedSlot
        if (ownedSlot != null && ownedSlot in SANDBOX_ACTIVITIES.indices && ownedSlot !in unavailableSlots) {
            return SlotSelection(
                slot = ownedSlot,
                needsProcessReset = !warmInMemory && ownedSlot in runningProcessSlots && ownedSlot != callerSlot,
            )
        }

        // Priority 1b: Fallback recovery from a surviving zero-activity task in appTasks.
        if (previousTaskSlot != Const.NO_CONTAINER && previousTaskSlot !in unavailableSlots) {
            val record = slotOwners[previousTaskSlot]
            if (record == null || record.webappId == webapp.ID) {
                return SlotSelection(
                    slot = previousTaskSlot,
                    needsProcessReset = previousTaskSlot in runningProcessSlots && previousTaskSlot != callerSlot,
                )
            }
        }

        // Priority 1c: Use preferredSlot when not busy or pending for another app.
        if (preferredSlot in SANDBOX_ACTIVITIES.indices && preferredSlot !in unavailableSlots) {
            val record = slotOwners[preferredSlot]
            if (record == null || record.webappId == webapp.ID) {
                return SlotSelection(
                    slot = preferredSlot,
                    needsProcessReset = preferredSlot in runningProcessSlots && preferredSlot != callerSlot,
                )
            }
        }

        // Priority 2a: Pick any completely idle and unclaimed sandbox slot first.
        for (slot in SANDBOX_ACTIVITIES.indices) {
            if (slot !in unavailableSlots && slot !in runningProcessSlots && !slotOwners.containsKey(slot)) {
                return SlotSelection(slot)
            }
        }

        // Priority 2b: Pick any idle slot whose previous ownership is non-pending (abandoned/closed).
        for (slot in SANDBOX_ACTIVITIES.indices) {
            if (slot !in unavailableSlots && slot !in runningProcessSlots) {
                return SlotSelection(slot)
            }
        }

        // Priority 3: Reclaim a running cached process that has no live task and no active pending claim.
        val reclaimSlot =
            if (preferredSlot in SANDBOX_ACTIVITIES.indices &&
                preferredSlot !in unavailableSlots &&
                preferredSlot != callerSlot
            ) {
                preferredSlot
            } else {
                SANDBOX_ACTIVITIES.indices.firstOrNull { it !in unavailableSlots && it != callerSlot }
                    ?: Const.NO_CONTAINER
            }
        if (reclaimSlot != Const.NO_CONTAINER) {
            return SlotSelection(slot = reclaimSlot, needsProcessReset = true)
        }

        // Priority 4: All 16 sandbox slots are live or actively claimed by pending launches.
        if (!allowEviction) {
            return SlotSelection(Const.NO_CONTAINER)
        }
        val evictSlot =
            lruLiveSlots.lastOrNull { it != excludedSlot && it != callerSlot && it !in pendingOtherSlots }
                ?: lruLiveSlots.lastOrNull { it != excludedSlot && it != callerSlot }
                ?: if (preferredSlot in SANDBOX_ACTIVITIES.indices &&
                    preferredSlot != excludedSlot &&
                    preferredSlot != callerSlot
                ) {
                    preferredSlot
                } else {
                    SANDBOX_ACTIVITIES.indices.firstOrNull { it != excludedSlot && it != callerSlot }
                        ?: Const.NO_CONTAINER
                }
        return if (evictSlot != Const.NO_CONTAINER && evictSlot != callerSlot) {
            SlotSelection(
                slot = evictSlot,
                needsProcessReset = true,
                tasksToFinish = liveTasksBySlot[evictSlot].orEmpty(),
            )
        } else {
            SlotSelection(evictSlot)
        }
    }

    @JvmStatic
    fun moveOtherExistingTaskToFront(
        webapp: WebApp,
        activity: Activity,
    ): Boolean {
        val activityManager = activity.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        val currentTaskId = activity.taskId
        return withCrossProcessSlotLock(activity) { slotOwners, _ ->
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
                    val liveSlot =
                        if (webapp.isUseContainer) {
                            getSandboxSlotForComponent(baseIntent.component)
                        } else {
                            Const.NO_CONTAINER
                        }
                    if (bringLiveTaskToFront(webapp, liveSlot, task, taskInfo, activity, preferActivityLaunch = true)) {
                        moved = true
                        if (webapp.isUseContainer && liveSlot != Const.NO_CONTAINER) {
                            assignSlotOwner(slotOwners, webapp.ID, liveSlot, pendingUntilElapsedMs = 0L)
                        }
                        continue
                    }
                }

                // Clean up any dead duplicate or mismatched-mode task for the same webapp.
                if (moved || !matchesMode || taskInfo.numActivities <= 0) {
                    runCatching { task.finishAndRemoveTask() }
                }
            }
            moved
        }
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

    internal fun resolveShortcutSandboxSlot(
        webapp: WebApp,
        c: Context,
    ): Int {
        if (!webapp.isUseContainer) {
            return Const.NO_CONTAINER
        }
        val liveOtherSlots = HashSet<Int>()
        val activityManager = c.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (activityManager != null) {
            for (task in activityManager.appTasks.orEmpty()) {
                val taskInfo = runCatching { task.taskInfo }.getOrNull() ?: continue
                if (taskInfo.numActivities <= 0) continue
                val baseIntent = taskInfo.baseIntent ?: continue
                if (isTrampolineComponent(baseIntent.component)) continue
                val slot = getSandboxSlotForComponent(baseIntent.component)
                if (slot !in SANDBOX_ACTIVITIES.indices) continue
                val baseId = baseIntent.getIntExtra(Const.INTENT_WEBAPPID, -1)
                if (baseId == webapp.ID) {
                    return slot
                }
                if (baseId >= 0) {
                    liveOtherSlots.add(slot)
                }
            }
        }
        var persistedStateReadable = false
        var cachedContradictedByPersisted = false
        val cachedSlot = lastSlotForWebApp[webapp.ID]?.takeIf { it in SANDBOX_ACTIVITIES.indices }
        slotLock.withLock {
            val stateFile = resolveSlotStorageDir(c)?.let { File(it, SLOT_STATE_FILE) }
            if (stateFile != null && stateFile.exists()) {
                val persistedOwners = runCatching { readPersistedSlotOwnersOrThrow(stateFile) }.getOrNull()
                if (persistedOwners != null) {
                    persistedStateReadable = true
                    val persistedSlot =
                        persistedOwners.entries
                            .firstOrNull { (slot, record) ->
                                slot in SANDBOX_ACTIVITIES.indices &&
                                    record.webappId == webapp.ID &&
                                    slot !in liveOtherSlots
                            }?.key
                    if (persistedSlot != null) {
                        return persistedSlot
                    }
                    if (cachedSlot != null) {
                        val cachedOwner = persistedOwners[cachedSlot]
                        if (cachedOwner != null && cachedOwner.webappId != webapp.ID) {
                            cachedContradictedByPersisted = true
                        }
                    }
                }
            }
        }
        if (cachedSlot != null &&
            cachedSlot !in liveOtherSlots &&
            (!persistedStateReadable || !cachedContradictedByPersisted)
        ) {
            return cachedSlot
        }
        return webapp.containerId
    }

    @JvmStatic
    fun createShortcutIntent(
        webapp: WebApp,
        c: Context?,
    ): Intent? {
        if (c == null) {
            return null
        }
        return if (webapp.isUseContainer) {
            createWebViewIntentForSlot(webapp, resolveShortcutSandboxSlot(webapp, c), c)
        } else {
            createWebViewIntent(webapp, c)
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
        if (webapp.isUseContainer) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NEW_TASK,
            )
        }
        if (webapp.isBiometricProtection) {
            intent.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        }
        intent.putExtra(Const.INTENT_WEBAPPID, webapp.ID)
        intent.data = documentUriFor(webapp.ID)
        intent.action = Intent.ACTION_VIEW
        return intent
    }
}
