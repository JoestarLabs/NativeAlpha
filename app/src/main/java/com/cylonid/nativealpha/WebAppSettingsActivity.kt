package com.cylonid.nativealpha

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.cylonid.nativealpha.ui.theme.NativeAlphaTheme
import com.cylonid.nativealpha.ui.webapp.WebAppSettingsScreen
import com.cylonid.nativealpha.ui.webapp.WebAppSettingsViewModel
import com.cylonid.nativealpha.util.Const

class WebAppSettingsActivity : AppCompatActivity() {
    private val viewModel: WebAppSettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val webappId = intent.getIntExtra(Const.INTENT_WEBAPPID, -1)

        supportFragmentManager.setFragmentResultListener(
            ShortcutDialogFragment.RESULT_KEY_SHORTCUT_SAVED,
            this,
        ) { _, bundle ->
            val updatedId = bundle.getInt(Const.INTENT_WEBAPPID, -1)
            val updatedTitle = bundle.getString(ShortcutDialogFragment.RESULT_TITLE)
            if (updatedId == webappId && updatedTitle != null) {
                viewModel.syncSavedTitle(updatedTitle)
            }
        }

        setContent {
            NativeAlphaTheme {
                WebAppSettingsScreen(
                    webappId = webappId,
                    onNavigateBack = { finish() },
                    viewModel = viewModel,
                )
            }
        }
    }
}
