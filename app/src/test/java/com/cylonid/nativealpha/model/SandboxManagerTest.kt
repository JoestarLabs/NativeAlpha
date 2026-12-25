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
    fun testDeduplicateReassignsBeyondLegacyEightSlotsWhilePreservingDataDirSuffix() {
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

        assertTrue(sandboxManager.deduplicateAssignedContainers(websites))
        assertEquals(8, ninth.containerId)
        assertEquals("2ifixitexample_9", ninth.dataDirSuffix)
        assertEquals("2ifixitexample_9", SandboxManager.getDataDirectorySuffix(ninth))
        // Existing non-colliding apps also have their legacy suffix frozen.
        assertEquals("2app2example_2", websites[2].dataDirSuffix)
        assertEquals("2app2example_2", SandboxManager.getDataDirectorySuffix(websites[2]))
    }

    @Test
    fun testDeduplicateHandlesGlobalSandboxAppsAndPreservesLegacySuffixes() {
        val websites =
            listOf(
                WebApp("https://first.example", 0, 0).apply {
                    isOverrideGlobalSettings = false
                    isUseContainer = false
                    containerId = 3
                },
                WebApp("https://second.example", 1, 1).apply {
                    isOverrideGlobalSettings = false
                    isUseContainer = false
                    containerId = 3
                },
            )

        assertTrue(sandboxManager.deduplicateAssignedContainers(websites, true))
        assertEquals(3, websites[0].containerId)
        assertEquals("3firstexample_0", SandboxManager.getDataDirectorySuffix(websites[0]))
        assertEquals(0, websites[1].containerId)
        assertEquals("3secondexample_1", SandboxManager.getDataDirectorySuffix(websites[1]))
    }

    @Test
    fun testDeepCopyPreservesDataDirSuffixAndCopySettingsDoesNotOverwriteIt() {
        val original =
            WebApp("https://app.example", 4, 0).apply {
                isUseContainer = true
                containerId = 5
                dataDirSuffix = "webapp_4"
            }
        val copied = original.deepCopy()
        assertEquals("webapp_4", copied.dataDirSuffix)

        val globalTemplate =
            WebApp("https://global.example", Int.MAX_VALUE, 0).apply {
                isUseContainer = true
                containerId = Const.NO_CONTAINER
                dataDirSuffix = "should_not_copy"
            }
        copied.copySettings(globalTemplate)
        assertEquals("webapp_4", copied.dataDirSuffix)
    }

    @Test
    fun testCreateNewDataDirectorySuffixIsUniqueAcrossCallsForSameId() {
        val app = WebApp("https://app.example", 7, 0)
        val suffix1 = SandboxManager.createNewDataDirectorySuffix(app)
        val suffix2 = SandboxManager.createNewDataDirectorySuffix(app)
        assertTrue(suffix1.startsWith("webapp_7_"))
        assertTrue(suffix2.startsWith("webapp_7_"))
        assertTrue(suffix1.matches(Regex("[A-Za-z0-9_]+")))
        assertTrue(suffix2.matches(Regex("[A-Za-z0-9_]+")))
        assertTrue(suffix1 != suffix2)
    }

    @Test
    fun testDeduplicateFreezesLegacySuffixForDormantAppsWithoutBlockingSlot() {
        val dormant =
            WebApp("https://dormant.example", 10, 0).apply {
                isOverrideGlobalSettings = true
                isUseContainer = false
                containerId = 3
            }
        val active =
            WebApp("https://active.example", 11, 1).apply {
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 3
            }

        assertTrue(sandboxManager.deduplicateAssignedContainers(listOf(dormant, active), false))
        assertEquals("3dormantexample_10", dormant.dataDirSuffix)
        assertEquals(3, dormant.containerId)
        assertEquals("3activeexample_11", active.dataDirSuffix)
        assertEquals(3, active.containerId)
    }

    @Test
    fun testCreateDeterministicDataDirectorySuffixIsStableAndDistinguishesUrls() {
        val appA = WebApp("https://alpha.example", 5, 0)
        val appB = WebApp("https://beta.example", 5, 0)
        val first = SandboxManager.createDeterministicDataDirectorySuffix(appA)
        val second = SandboxManager.createDeterministicDataDirectorySuffix(appA)
        val other = SandboxManager.createDeterministicDataDirectorySuffix(appB)

        assertEquals(first, second)
        assertTrue(SandboxManager.isValidDataDirectorySuffix(first))
        assertTrue(first != other)
    }

    @Test
    fun testDeduplicateRejectsInvalidSuffixesAndDisambiguatesDuplicateSuffixes() {
        val invalid =
            WebApp("https://invalid.example", 12, 0).apply {
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 4
                dataDirSuffix = "../escape"
            }
        assertEquals("4invalidexample_12", SandboxManager.getDataDirectorySuffix(invalid))

        val first =
            WebApp("https://first.example", 13, 1).apply {
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 5
                dataDirSuffix = "shared_profile"
            }
        val second =
            WebApp("https://second.example", 14, 2).apply {
                isOverrideGlobalSettings = true
                isUseContainer = true
                containerId = 6
                dataDirSuffix = "shared_profile"
            }

        assertTrue(sandboxManager.deduplicateAssignedContainers(listOf(invalid, first, second), false))
        assertEquals("4invalidexample_12", invalid.dataDirSuffix)
        assertEquals("shared_profile", first.dataDirSuffix)
        assertEquals("webapp_secondexample_14", second.dataDirSuffix)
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
}
