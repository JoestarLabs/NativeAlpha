package com.cylonid.nativealpha

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cylonid.nativealpha.helper.AdblockLifecycleHelper
import com.cylonid.nativealpha.helper.AdblockProviderApiHelper
import com.cylonid.nativealpha.model.AdblockConfig
import io.github.edsuns.adfilter.AdFilter
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdblockProviderApiHelperTest {
    private lateinit var adblockProviderApiHelper: AdblockProviderApiHelper
    private lateinit var adFilterProvider: AdFilter

    private fun runOnMainSync(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    @Before
    fun setUp() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        runOnMainSync {
            adFilterProvider = AdblockLifecycleHelper.initAdFilter(appContext)
            adblockProviderApiHelper = AdblockProviderApiHelper(adFilterProvider)
            adblockProviderApiHelper.synchronizeAdblockProviderWithSettings(emptyList())
        }
    }

    @After
    fun tearDown() {
        if (::adblockProviderApiHelper.isInitialized) {
            runOnMainSync {
                adblockProviderApiHelper.synchronizeAdblockProviderWithSettings(emptyList())
            }
        }
    }

    private fun getActiveUrls(): List<String> {
        var urls: List<String> = emptyList()
        runOnMainSync {
            urls =
                adFilterProvider.viewModel.filters.value
                    ?.values
                    ?.map { it.url } ?: emptyList()
        }
        return urls
    }

    @Test
    fun shouldInitEmptyRuntimeConfig() {
        val ourConfig =
            listOf(
                AdblockConfig("Test", "https://someendpoint.xyzabc"),
                AdblockConfig("Test2", "https://someendpoint.xyzdef"),
            )
        var activeUrls: List<String> = emptyList()
        runOnMainSync {
            adblockProviderApiHelper.synchronizeAdblockProviderWithSettings(ourConfig)
            activeUrls =
                adFilterProvider.viewModel.filters.value
                    ?.values
                    ?.map { it.url } ?: emptyList()
        }
        Assert.assertEquals(
            listOf("https://someendpoint.xyzabc", "https://someendpoint.xyzdef"),
            activeUrls,
        )
    }

    @Test
    fun shouldAddToExistingRuntimeConfig() {
        val ourConfig =
            listOf(
                AdblockConfig("Test", "https://someendpoint.xyzabc"),
                AdblockConfig("Test2", "https://someendpoint.xyzdef"),
            )
        var activeUrls: List<String> = emptyList()
        runOnMainSync {
            adFilterProvider.viewModel.addFilter("Test", "https://someendpoint.xyzabc")
            adblockProviderApiHelper.synchronizeAdblockProviderWithSettings(ourConfig)
            activeUrls =
                adFilterProvider.viewModel.filters.value
                    ?.values
                    ?.map { it.url } ?: emptyList()
        }
        Assert.assertEquals(
            listOf("https://someendpoint.xyzabc", "https://someendpoint.xyzdef"),
            activeUrls,
        )
    }

    @Test
    fun shouldRemoveDeletedRuntimeConfig() {
        val ourConfig =
            listOf(
                AdblockConfig("Test", "https://someendpoint.xyzabc"),
                AdblockConfig("Test2", "https://someendpoint.xyzdef"),
            )
        runOnMainSync {
            adblockProviderApiHelper.synchronizeAdblockProviderWithSettings(ourConfig)
            adblockProviderApiHelper.synchronizeAdblockProviderWithSettings(emptyList())
        }
        Assert.assertEquals(
            emptyList<String>(),
            getActiveUrls(),
        )
    }
}
