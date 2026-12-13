package com.cylonid.nativealpha.util

import androidx.core.content.FileProvider

internal fun clearFileProviderCache() {
    val field = FileProvider::class.java.getDeclaredField("sCache")
    field.isAccessible = true
    val cache = field.get(null) as? MutableMap<*, *>
    cache?.clear()
}
