package com.cylonid.nativealpha.model

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenOrientationTest {
    @Test
    fun testFromIdMapsKnownValues() {
        assertEquals(ScreenOrientation.SYSTEM, ScreenOrientation.fromId(0))
        assertEquals(ScreenOrientation.PORTRAIT, ScreenOrientation.fromId(1))
        assertEquals(ScreenOrientation.LANDSCAPE, ScreenOrientation.fromId(2))
    }

    @Test
    fun testFromIdFallsBackToSystemForUnknownValues() {
        assertEquals(ScreenOrientation.SYSTEM, ScreenOrientation.fromId(-1))
        assertEquals(ScreenOrientation.SYSTEM, ScreenOrientation.fromId(99))
    }

    @Test
    fun testActivityInfoMappings() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            ScreenOrientation.SYSTEM.activityInfoOrientation,
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            ScreenOrientation.PORTRAIT.activityInfoOrientation,
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            ScreenOrientation.LANDSCAPE.activityInfoOrientation,
        )
    }
}
