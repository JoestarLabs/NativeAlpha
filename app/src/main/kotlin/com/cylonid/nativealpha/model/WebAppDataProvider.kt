package com.cylonid.nativealpha.model

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

class WebAppDataProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle {
        if (method == METHOD_ENABLE_ALLOW_HTTP) {
            val webappId = arg?.toIntOrNull() ?: -1
            val persisted =
                if (webappId >= 0) {
                    DataManager.getInstance().enableAllowHttpAndPersist(webappId)
                } else {
                    false
                }
            return Bundle().apply { putBoolean(KEY_PERSISTED, persisted) }
        }
        return super.call(method, arg, extras) ?: Bundle.EMPTY
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val METHOD_ENABLE_ALLOW_HTTP = "enable_allow_http"
        const val KEY_PERSISTED = "persisted"

        @JvmStatic
        fun getContentUri(context: Context): Uri = Uri.parse("content://${context.packageName}.dataprovider")
    }
}
