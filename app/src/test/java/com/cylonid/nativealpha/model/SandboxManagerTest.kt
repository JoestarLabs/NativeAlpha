package com.cylonid.nativealpha.model

import com.cylonid.nativealpha.util.Const
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SandboxManagerTest {
    private lateinit var sandboxManager: SandboxManager

    @Before
    fun setUp() {
        sandboxManager = SandboxManager.getInstance()
        sandboxManager.nextContainer = 0
        sandboxManager.unregisterCurrentProcessWebApp()
        DataManager.getInstance().websites.clear()
        for (i in 0 until SandboxManager.NUM_OF_SANDBOXES) {
            sandboxManager.unregisterWebAppFromSandbox(i)
        }
    }

    @Test
    fun testRegisterAndUnregisterSandboxTracksOwnership() {
        val appA =
            WebApp("https://a.example", 0, 0).apply {
                isUseContainer = true
                containerId = 2
            }
        val appB =
            WebApp("https://b.example", 1, 1).apply {
                isUseContainer = true
                containerId = 2
            }

        assertFalse(sandboxManager.isSandboxUsedByAnotherApp(appA))
        sandboxManager.registerWebAppToSandbox(appA)
        assertFalse(sandboxManager.isSandboxUsedByAnotherApp(appA))
        assertTrue(sandboxManager.isSandboxUsedByAnotherApp(appB))

        // Unregistering needs DataManager.websites populated for logging
        DataManager.getInstance().websites.clear()
        DataManager.getInstance().websites.addAll(listOf(appA, appB))
        sandboxManager.unregisterWebAppFromSandbox(2)
        assertFalse(sandboxManager.isSandboxUsedByAnotherApp(appB))
        DataManager.getInstance().websites.clear()
    }

    @Test
    fun testCurrentProcessOwnershipDetectsOtherAppAndAllowsSameApp() {
        val linkedin =
            WebApp("https://linkedin.example", 3, 0).apply {
                isUseContainer = true
                containerId = 2
            }
        val ifixit =
            WebApp("https://ifixit.example", 9, 1).apply {
                isUseContainer = true
                containerId = 5
            }

        assertFalse(sandboxManager.isCurrentProcessInitializedFor(linkedin))
        assertFalse(sandboxManager.isCurrentProcessUsedByAnotherApp(linkedin))

        sandboxManager.registerCurrentProcessWebApp(linkedin)

        assertTrue(sandboxManager.isCurrentProcessInitializedFor(linkedin))
        assertFalse(sandboxManager.isCurrentProcessUsedByAnotherApp(linkedin))
        assertFalse(sandboxManager.isCurrentProcessInitializedFor(ifixit))
        assertTrue(sandboxManager.isCurrentProcessUsedByAnotherApp(ifixit))

        sandboxManager.unregisterCurrentProcessWebApp()
        assertFalse(sandboxManager.isCurrentProcessUsedByAnotherApp(ifixit))
    }

    @Test
    fun testContainerIdAllocationCyclesAcrossAllSixteenSlots() {
        val allocated = (0 until 18).map { sandboxManager.calculateNextFreeContainerId() }
        assertEquals((0 until 16).toList() + listOf(0, 1), allocated)
    }

    @Test
    fun testOutOfBoundsContainerIdsAreHandledSafely() {
        sandboxManager.nextContainer = 99
        assertEquals(0, sandboxManager.calculateNextFreeContainerId())

        val invalidApp =
            WebApp("https://invalid.example", 0, 0).apply {
                containerId = -1
            }
        sandboxManager.registerWebAppToSandbox(invalidApp)
        assertFalse(sandboxManager.isSandboxUsedByAnotherApp(invalidApp))
        sandboxManager.unregisterWebAppFromSandbox(99)
    }

    @Test
    fun testUnregisterHandlesMissingWebAppWithoutNpe() {
        val orphan =
            WebApp("https://orphan.example", 42, 42).apply {
                isUseContainer = true
                containerId = 3
            }
        sandboxManager.registerWebAppToSandbox(orphan)
        DataManager.getInstance().websites.clear()
        sandboxManager.unregisterWebAppFromSandbox(3)
        assertFalse(sandboxManager.isSandboxUsedByAnotherApp(orphan))
    }

    @Test
    fun testCalculateNextFreeContainerIdSkipsAlreadyAssignedContainersEvenIfCounterResets() {
        val appA =
            WebApp("https://amazon.example", 0, 0).apply {
                isUseContainer = true
                containerId = 0
            }
        val appB =
            WebApp("https://github.example", 1, 1).apply {
                isUseContainer = true
                containerId = 2
            }
        DataManager.getInstance().websites.addAll(listOf(appA, appB))

        sandboxManager.nextContainer = 0
        assertEquals(1, sandboxManager.calculateNextFreeContainerId())
        assertEquals(3, sandboxManager.calculateNextFreeContainerId())
    }

    @Test
    fun testLoadAppDataDeduplicatesCollidingSandboxContainers() {
        val dm = DataManager.getInstance()
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://amazon.example", 0, 0).apply {
                isUseContainer = true
                containerId = 0
            },
        )
        dm.websites.add(
            WebApp("https://github.example", 1, 1).apply {
                isUseContainer = true
                containerId = 0
            },
        )
        dm.saveWebAppData()

        dm.loadAppData()

        assertEquals(0, dm.websites[0].containerId)
        assertEquals(1, dm.websites[1].containerId)
    }

    @Test
    fun testDeduplicatePreservesContainerIdsWhenLegacyEightSlotsAreFull() {
        val websites =
            (0 until 8)
                .map { i ->
                    WebApp("https://app$i.example", i, i).apply {
                        isUseContainer = true
                        containerId = i
                    }
                }.toMutableList()
        val ninth =
            WebApp("https://ifixit.example", 9, 8).apply {
                isUseContainer = true
                containerId = 2
            }
        websites.add(ninth)

        assertFalse(sandboxManager.deduplicateAssignedContainers(websites))
        assertEquals(2, ninth.containerId)
    }

    @Test
    fun testCalculateNextFreeContainerIdSkipsGloballySandboxedApps() {
        val dm = DataManager.getInstance()
        dm.websites.clear()
        dm.settings.globalWebApp.isUseContainer = true
        dm.websites.add(
            WebApp("https://global-app.example", 0, 0).apply {
                isOverrideGlobalSettings = false
                isUseContainer = false
                containerId = 0
            },
        )

        sandboxManager.nextContainer = 0
        assertEquals(1, sandboxManager.calculateNextFreeContainerId())
        dm.settings.globalWebApp.isUseContainer = false
    }

    @Test
    fun testIsContainerIdInUseByOtherAppDetectsCollisionsAndAllowsOwnId() {
        val dm = DataManager.getInstance()
        dm.websites.clear()
        dm.websites.add(
            WebApp("https://app-a.example", 0, 0).apply {
                isOverrideGlobalSettings = true
                isUseContainer = false
                containerId = 0
            },
        )
        dm.websites.add(
            WebApp("https://app-b.example", 1, 1).apply {
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 0
            },
        )

        assertTrue(sandboxManager.isContainerIdInUseByOtherApp(0, 0))
        assertFalse(sandboxManager.isContainerIdInUseByOtherApp(0, 1))
        assertFalse(sandboxManager.isContainerIdInUseByOtherApp(2, 0))
        assertFalse(sandboxManager.isContainerIdInUseByOtherApp(Const.NO_CONTAINER, 0))
    }
}
