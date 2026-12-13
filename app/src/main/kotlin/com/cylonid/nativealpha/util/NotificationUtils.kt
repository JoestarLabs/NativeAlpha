package com.cylonid.nativealpha.util

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.TextView
import android.widget.Toast
import com.cylonid.nativealpha.R
import com.google.android.material.snackbar.Snackbar
import timber.log.Timber

object NotificationUtils {
    @JvmStatic
    fun showToast(
        a: Activity,
        text: String,
    ) {
        showToast(a, text, Toast.LENGTH_LONG)
    }

    @JvmStatic
    fun showToast(
        a: Activity,
        text: String,
        toastDisplayDuration: Int,
    ) {
        val toast = Toast.makeText(a, text, toastDisplayDuration)
        toast.setGravity(Gravity.TOP, 0, 100)
        toast.show()
    }

    @JvmStatic
    fun showInfoSnackbar(
        activity: Activity,
        msg: String,
        duration: Int,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val contentView = activity.findViewById<View>(android.R.id.content) ?: return
        try {
            val snackbar =
                Snackbar.make(
                    contentView,
                    msg,
                    duration,
                )

            snackbar.setAction(
                activity.getString(R.string.ok),
            ) { snackbar.dismiss() }

            val tv =
                snackbar.view.findViewById<TextView>(
                    com.google.android.material.R.id.snackbar_text,
                )
            tv?.maxLines = 10
            snackbar.show()
        } catch (e: Exception) {
            Timber.w(e, "Failed to show info snackbar")
        }
    }

    @JvmStatic
    fun showActionSnackbar(
        activity: Activity,
        msg: String,
        duration: Int,
        actionLabel: String,
        onAction: Runnable,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val contentView = activity.findViewById<View>(android.R.id.content) ?: return
        try {
            val snackbar =
                Snackbar.make(
                    contentView,
                    msg,
                    duration,
                )

            snackbar.setAction(actionLabel) {
                snackbar.dismiss()
                onAction.run()
            }

            val tv =
                snackbar.view.findViewById<TextView>(
                    com.google.android.material.R.id.snackbar_text,
                )
            tv?.maxLines = 10
            snackbar.show()
        } catch (e: Exception) {
            Timber.w(e, "Failed to show action snackbar")
        }
    }
}
