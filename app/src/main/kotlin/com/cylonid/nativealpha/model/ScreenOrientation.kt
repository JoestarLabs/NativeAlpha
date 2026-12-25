package com.cylonid.nativealpha.model

import android.content.pm.ActivityInfo

enum class ScreenOrientation(
    val id: Int,
    val activityInfoOrientation: Int,
) {
    SYSTEM(0, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED),
    PORTRAIT(1, ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT),
    LANDSCAPE(2, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
    ;

    companion object {
        @JvmStatic
        fun fromId(id: Int): ScreenOrientation = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}
