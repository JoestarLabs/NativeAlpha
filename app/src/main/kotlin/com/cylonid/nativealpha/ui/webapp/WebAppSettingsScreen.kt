package com.cylonid.nativealpha.ui.webapp

import android.app.Activity
import android.app.ActivityManager
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AppShortcut
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Javascript
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cylonid.nativealpha.R
import com.cylonid.nativealpha.ShortcutDialogFragment
import com.cylonid.nativealpha.helper.BiometricPromptHelper
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.SandboxManager
import com.cylonid.nativealpha.model.ScreenOrientation
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.ui.components.RoundedCardContainer
import com.cylonid.nativealpha.ui.components.SettingsActionItem
import com.cylonid.nativealpha.ui.components.SettingsSectionHeader
import com.cylonid.nativealpha.ui.components.SettingsSwitchItem
import com.cylonid.nativealpha.util.Const
import com.cylonid.nativealpha.util.DateUtils
import com.cylonid.nativealpha.util.DebugInfoFormatter
import com.cylonid.nativealpha.util.ShortcutIconUtils
import com.cylonid.nativealpha.util.WebViewLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WebAppSettingsScreen(
    webappId: Int,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WebAppSettingsViewModel? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val settingsSavedMsg = stringResource(R.string.settings_saved)
    val dataManager = remember { DataManager.getInstance() }
    val isGlobalWebApp = webappId == dataManager.settings.globalWebApp.ID

    val initialWebApp =
        remember {
            if (isGlobalWebApp) {
                dataManager.settings.globalWebApp
            } else {
                dataManager.getWebAppIgnoringGlobalOverride(webappId, true)
            }
        }

    if (initialWebApp == null) {
        LaunchedEffect(Unit) {
            onNavigateBack()
        }
        return
    }

    val stateViewModel = viewModel ?: remember { WebAppSettingsViewModel() }
    val webapp = stateViewModel.ensureLoaded(webappId, initialWebApp)
    val canSave = stateViewModel.isDirty && (isGlobalWebApp || webapp.baseUrl.isNotBlank())

    fun updateWebApp(modify: WebApp.() -> Unit) {
        stateViewModel.updateDraft(modify)
    }

    fun saveSettings() {
        val currentDraft = stateViewModel.draftWebApp ?: return
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (isGlobalWebApp) {
            if (activityManager != null) {
                val affectedIds = LinkedHashSet<Int>()
                val candidateSlots = LinkedHashSet<Int>()
                for (site in dataManager.websites) {
                    if (site != null && !site.isOverrideGlobalSettings) {
                        affectedIds.add(site.ID)
                        if (site.containerId != Const.NO_CONTAINER) {
                            candidateSlots.add(site.containerId)
                        }
                    }
                }
                if (affectedIds.isNotEmpty() || candidateSlots.isNotEmpty()) {
                    WebViewLauncher.closeAndClearSandboxSlotsForWebApps(
                        context = context,
                        webappIds = affectedIds,
                        candidateSlots = candidateSlots,
                        activityManager = activityManager,
                    )
                }
            }
            val draftToSave = currentDraft.deepCopy().apply { containerId = Const.NO_CONTAINER }
            currentDraft.containerId = Const.NO_CONTAINER
            dataManager.settings.globalWebApp = draftToSave
            dataManager.settings.isUseBuiltinPdfViewer = draftToSave.isUseBuiltinPdfViewer
            if (draftToSave.isUseContainer) {
                dataManager.ensureContainerIdsForGlobalSandbox()
            }
            dataManager.saveGlobalSettings()
            ShortcutIconUtils.syncPinnedShortcutIntents(context, dataManager.activeWebsites)
        } else {
            val storedWebApp = dataManager.getWebAppIgnoringGlobalOverride(webappId, true)
            val fallbackUrl = storedWebApp?.baseUrl?.takeIf { it.isNotBlank() } ?: initialWebApp.baseUrl
            val trimmedTitle = currentDraft.title.trim()
            val sanitizedUrl = currentDraft.baseUrl.trim().ifEmpty { fallbackUrl }
            if (trimmedTitle != currentDraft.title || sanitizedUrl != currentDraft.baseUrl) {
                stateViewModel.updateDraft {
                    title = trimmedTitle
                    baseUrl = sanitizedUrl
                }
            }
            val draftToSave = stateViewModel.draftWebApp ?: return
            if (activityManager != null) {
                val candidateSlots = mutableSetOf<Int>()
                if (initialWebApp.containerId != Const.NO_CONTAINER) {
                    candidateSlots.add(initialWebApp.containerId)
                }
                if (storedWebApp != null && storedWebApp.containerId != Const.NO_CONTAINER) {
                    candidateSlots.add(storedWebApp.containerId)
                }
                if (draftToSave.containerId != Const.NO_CONTAINER) {
                    candidateSlots.add(draftToSave.containerId)
                }
                WebViewLauncher.closeAndClearSandboxSlotsForWebApp(
                    context = context,
                    webappId = webappId,
                    candidateSlots = candidateSlots,
                    activityManager = activityManager,
                )
            }
            dataManager.replaceWebApp(draftToSave.deepCopy())
            ShortcutIconUtils.syncPinnedShortcutIntents(context, dataManager.activeWebsites)
        }
        stateViewModel.markSaved()
    }

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) {
                    val isConfigChange = activity?.isChangingConfigurations == true
                    if (stateViewModel.isDirty && !isConfigChange) {
                        saveSettings()
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val isConfigChange = activity?.isChangingConfigurations == true
            if (stateViewModel.isDirty && !isConfigChange) {
                saveSettings()
            }
        }
    }

    BackHandler(enabled = stateViewModel.isDirty) {
        focusManager.clearFocus()
        saveSettings()
        onNavigateBack()
    }

    fun showTimePicker(
        initialTime: String?,
        onSelected: (String) -> Unit,
    ) {
        val cal = DateUtils.convertStringToCalendar(initialTime) ?: Calendar.getInstance()
        TimePickerDialog(
            context,
            { _, hourOfDay, minute ->
                val dt =
                    Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, hourOfDay)
                        set(Calendar.MINUTE, minute)
                    }
                onSelected(DateUtils.getHourMinFormat().format(dt.time))
            },
            cal[Calendar.HOUR_OF_DAY],
            cal[Calendar.MINUTE],
            true,
        ).show()
    }

    val enableBioPromptTitle = stringResource(R.string.bioprompt_enable_restriction)
    val disableBioPromptTitle = stringResource(R.string.bioprompt_disable_restricition)

    fun onBiometricToggle(enable: Boolean) {
        val fragmentActivity = activity as? FragmentActivity
        if (fragmentActivity != null) {
            val helper = BiometricPromptHelper(fragmentActivity)
            val promptTitle = if (enable) enableBioPromptTitle else disableBioPromptTitle
            helper.showPrompt(
                { updateWebApp { isBiometricProtection = enable } },
                {},
                promptTitle,
            )
        } else {
            updateWebApp { isBiometricProtection = enable }
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val copiedMessage = stringResource(R.string.about_debug_info_copied)
    var showOrientationDialog by remember { mutableStateOf(false) }

    val screenTitle =
        if (isGlobalWebApp) {
            stringResource(R.string.global_web_app_settings)
        } else {
            webapp.title.ifBlank { stringResource(R.string.web_app_settings) }
        }

    val screenSubtitle =
        if (isGlobalWebApp) {
            null
        } else {
            webapp.baseUrl
        }

    val isSettingsEnabled = isGlobalWebApp || webapp.isOverrideGlobalSettings

    val imeDoneActions =
        KeyboardActions(
            onDone = {
                focusManager.clearFocus()
                if (canSave) {
                    saveSettings()
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(settingsSavedMsg)
                    }
                }
            },
        )

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(
                        text = screenTitle,
                        fontWeight = FontWeight.Bold,
                    )
                },
                subtitle = {
                    screenSubtitle?.let { sub ->
                        Text(
                            text = sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            if (stateViewModel.isDirty) {
                                saveSettings()
                            }
                            onNavigateBack()
                        },
                        shapes =
                            IconButtonDefaults.shapes(
                                shape = CircleShape,
                                pressedShape = RoundedCornerShape(percent = 18),
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = {
                            focusManager.clearFocus()
                            saveSettings()
                            onNavigateBack()
                        },
                        enabled = canSave,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(text = stringResource(R.string.save))
                    }
                },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(8.dp))

            // ── Global Info Banner ──
            if (isGlobalWebApp) {
                Card(
                    colors =
                        CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceBright,
                        ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text =
                                stringResource(
                                    R.string.these_settings_are_applied_globally_and_override_app_specific_settings,
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            } else {
                // ── Web App Identity (Per-App Only) ──
                SettingsSectionHeader(stringResource(R.string.web_app_settings))

                RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                    ) {
                        OutlinedTextField(
                            value = webapp.title,
                            onValueChange = { newTitle ->
                                updateWebApp { title = newTitle }
                            },
                            label = { Text(stringResource(R.string.label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = imeDoneActions,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Spacer(Modifier.height(12.dp))

                        OutlinedTextField(
                            value = webapp.baseUrl,
                            onValueChange = { newUrl ->
                                updateWebApp { baseUrl = newUrl }
                            },
                            label = { Text(stringResource(R.string.start_url)) },
                            isError = webapp.baseUrl.isBlank(),
                            singleLine = true,
                            keyboardOptions =
                                KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Done,
                                ),
                            keyboardActions = imeDoneActions,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    SettingsActionItem(
                        title = stringResource(R.string.re_create_shortcut),
                        description = stringResource(R.string.create_shortcut_on_home_screen),
                        icon = Icons.Rounded.AppShortcut,
                        onClick = {
                            val appCompatActivity = activity as? AppCompatActivity
                            if (appCompatActivity != null) {
                                if (stateViewModel.isDirty) {
                                    saveSettings()
                                }
                                val frag = ShortcutDialogFragment.newInstance((stateViewModel.draftWebApp ?: webapp).deepCopy())
                                frag.show(appCompatActivity.supportFragmentManager, "SCFetcher-${webapp.ID}")
                            }
                        },
                    )
                }

                Spacer(Modifier.height(16.dp))

                RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                    SettingsSwitchItem(
                        title = stringResource(R.string.override_global_settings),
                        checked = webapp.isOverrideGlobalSettings,
                        icon = Icons.Rounded.Tune,
                        onCheckedChange = { isChecked ->
                            updateWebApp { isOverrideGlobalSettings = isChecked }
                        },
                    )
                }

                Spacer(Modifier.height(16.dp))
            }

            // ── Section 1: Browsing & Behavior ──
            SettingsSectionHeader(stringResource(R.string.webapp_section_misc))

            RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchItem(
                    title = stringResource(R.string.allow_javascript),
                    checked = webapp.isAllowJs,
                    icon = Icons.Rounded.Javascript,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp {
                            isAllowJs = isChecked
                            if (!isChecked) {
                                isRequestDesktop = false
                                isUseAdblock = false
                            }
                        }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.request_website_in_desktop_version),
                    checked = webapp.isRequestDesktop,
                    icon = Icons.Rounded.DesktopWindows,
                    enabled = isSettingsEnabled && webapp.isAllowJs,
                    onCheckedChange = { isChecked ->
                        updateWebApp {
                            isRequestDesktop = isChecked
                            if (isChecked) {
                                isUseCustomUserAgent = false
                            }
                        }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.activate_two_finger_zoom),
                    checked = webapp.isEnableZooming,
                    icon = Icons.Rounded.ZoomIn,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isEnableZooming = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.open_external_links_in_browser_app),
                    checked = webapp.isOpenUrlExternal,
                    icon = Icons.Rounded.OpenInBrowser,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isOpenUrlExternal = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.pref_pdf_viewer_title),
                    description = stringResource(R.string.pref_pdf_viewer_summary),
                    checked = webapp.isUseBuiltinPdfViewer,
                    icon = Icons.Rounded.PictureAsPdf,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isUseBuiltinPdfViewer = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.use_standard_context_menu_permanently),
                    checked = webapp.alwaysUseFallbackContextMenu,
                    icon = Icons.Rounded.Menu,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { alwaysUseFallbackContextMenu = isChecked }
                    },
                )
            }

            Spacer(Modifier.height(16.dp))

            // ── Section 2: Privacy & Security ──
            SettingsSectionHeader(stringResource(R.string.webapp_section_cookies))

            RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchItem(
                    title = stringResource(R.string.accept_cookies),
                    checked = webapp.isAllowCookies,
                    icon = Icons.Rounded.Cookie,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp {
                            isAllowCookies = isChecked
                            if (!isChecked) {
                                isAllowThirdPartyCookies = false
                            }
                        }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.accept_third_party_cookies),
                    checked = webapp.isAllowThirdPartyCookies,
                    icon = Icons.Rounded.Cookie,
                    enabled = isSettingsEnabled && webapp.isAllowCookies,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isAllowThirdPartyCookies = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.enable_adblock_experimental),
                    checked = webapp.isUseAdblock,
                    icon = Icons.Rounded.Block,
                    enabled = isSettingsEnabled && webapp.isAllowJs,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isUseAdblock = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.block_all_third_party_requests),
                    checked = webapp.isBlockThirdPartyRequests,
                    icon = Icons.Rounded.Shield,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isBlockThirdPartyRequests = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.allow_http),
                    checked = webapp.isAllowHttp,
                    icon = Icons.Rounded.LockOpen,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isAllowHttp = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.allow_drm_content),
                    checked = webapp.isDrmAllowed,
                    icon = Icons.Rounded.Key,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isDrmAllowed = isChecked }
                    },
                )
            }

            Spacer(Modifier.height(16.dp))

            // ── Section 3: Device Permissions & Security ──
            SettingsSectionHeader(stringResource(R.string.webapp_section_security))

            RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchItem(
                    title = stringResource(R.string.allow_location_access),
                    checked = webapp.isAllowLocationAccess,
                    icon = Icons.Rounded.Place,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isAllowLocationAccess = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.allow_camera_access),
                    checked = webapp.isCameraPermission,
                    icon = Icons.Rounded.CameraAlt,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isCameraPermission = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.allow_microphone_access),
                    checked = webapp.isMicrophonePermission,
                    icon = Icons.Rounded.Mic,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isMicrophonePermission = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.enable_access_restriction),
                    checked = webapp.isBiometricProtection,
                    icon = Icons.Rounded.Fingerprint,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        onBiometricToggle(isChecked)
                    },
                )
            }

            Spacer(Modifier.height(16.dp))

            // ── Section 4: Display, Dark Mode & Kiosk ──
            SettingsSectionHeader(stringResource(R.string.dark_mode))

            RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchItem(
                    title = stringResource(R.string.force_dark_mode),
                    checked = webapp.isForceDarkMode,
                    icon = Icons.Rounded.DarkMode,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp {
                            isForceDarkMode = isChecked
                            if (!isChecked) {
                                isForceDarkOnlyWhenSystemDark = false
                                isUseTimespanDarkMode = false
                            }
                        }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.force_dark_mode_only_system_dark),
                    checked = webapp.isForceDarkOnlyWhenSystemDark,
                    icon = Icons.Rounded.BrightnessAuto,
                    enabled = isSettingsEnabled && webapp.isForceDarkMode,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isForceDarkOnlyWhenSystemDark = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.limit_dark_mode_to_time_span),
                    checked = webapp.isUseTimespanDarkMode,
                    icon = Icons.Rounded.Schedule,
                    enabled = isSettingsEnabled && webapp.isForceDarkMode,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isUseTimespanDarkMode = isChecked }
                    },
                )

                if (webapp.isUseTimespanDarkMode && webapp.isForceDarkMode) {
                    SettingsActionItem(
                        title = stringResource(R.string.begin),
                        description = webapp.timespanDarkModeBegin ?: "22:00",
                        icon = Icons.Rounded.Schedule,
                        enabled = isSettingsEnabled,
                        trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = {
                            showTimePicker(webapp.timespanDarkModeBegin) { selected ->
                                updateWebApp { timespanDarkModeBegin = selected }
                            }
                        },
                    )

                    SettingsActionItem(
                        title = stringResource(R.string.end),
                        description = webapp.timespanDarkModeEnd ?: "06:00",
                        icon = Icons.Rounded.Schedule,
                        enabled = isSettingsEnabled,
                        trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = {
                            showTimePicker(webapp.timespanDarkModeEnd) { selected ->
                                updateWebApp { timespanDarkModeEnd = selected }
                            }
                        },
                    )
                }

                SettingsSwitchItem(
                    title = stringResource(R.string.show_fullscreen),
                    checked = webapp.isShowFullscreen,
                    icon = Icons.Rounded.Fullscreen,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isShowFullscreen = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.keep_screen_awake),
                    checked = webapp.isKeepAwake,
                    icon = Icons.Rounded.Lightbulb,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isKeepAwake = isChecked }
                    },
                )

                val currentOrientation = ScreenOrientation.fromId(webapp.screenOrientation)
                val currentOrientationLabel =
                    when (currentOrientation) {
                        ScreenOrientation.SYSTEM -> stringResource(R.string.screen_orientation_system)
                        ScreenOrientation.PORTRAIT -> stringResource(R.string.screen_orientation_portrait)
                        ScreenOrientation.LANDSCAPE -> stringResource(R.string.screen_orientation_landscape)
                    }

                SettingsActionItem(
                    title = stringResource(R.string.screen_orientation),
                    description = currentOrientationLabel,
                    icon = Icons.Rounded.ScreenRotation,
                    enabled = isSettingsEnabled,
                    onClick = { showOrientationDialog = true },
                )
            }

            Spacer(Modifier.height(16.dp))

            // ── Section 5: Media Playback ──
            SettingsSectionHeader(stringResource(R.string.allow_media_playback_in_background))

            RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchItem(
                    title = stringResource(R.string.allow_media_playback_in_background),
                    checked = webapp.isAllowMediaPlaybackInBackground,
                    icon = Icons.Rounded.MusicNote,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp {
                            isAllowMediaPlaybackInBackground = isChecked
                        }
                    },
                )
            }

            Spacer(Modifier.height(16.dp))

            // ── Section 6: Data Saving & Auto-Reload ──
            SettingsSectionHeader(stringResource(R.string.webapp_section_datasaving))

            RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchItem(
                    title = stringResource(R.string.request_data_saving_page),
                    checked = webapp.isSendSavedataRequest,
                    icon = Icons.Rounded.DataSaverOn,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isSendSavedataRequest = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.do_not_load_images),
                    checked = webapp.isBlockImages,
                    icon = Icons.Rounded.HideImage,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isBlockImages = isChecked }
                    },
                )

                SettingsSwitchItem(
                    title = stringResource(R.string.webapp_autoreload_switch),
                    checked = webapp.isAutoreload,
                    icon = Icons.Rounded.Autorenew,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp {
                            isAutoreload = isChecked
                            if (isChecked && timeAutoreload <= 0) {
                                timeAutoreload = 30
                            }
                        }
                    },
                )

                if (webapp.isAutoreload) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                    ) {
                        OutlinedTextField(
                            value = if (webapp.timeAutoreload > 0) webapp.timeAutoreload.toString() else "",
                            onValueChange = { str ->
                                val intVal = str.filter { it.isDigit() }.toIntOrNull() ?: 0
                                updateWebApp { timeAutoreload = intVal }
                            },
                            label = { Text(stringResource(R.string.webapp_interval_for_reload)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = isSettingsEnabled,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ── Section 7: Expert & Container Settings ──
            SettingsSectionHeader(stringResource(R.string.expert_settings))

            RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchItem(
                    title = stringResource(R.string.show_expert_settings),
                    checked = webapp.isShowExpertSettings,
                    icon = Icons.Rounded.Psychology,
                    enabled = isSettingsEnabled,
                    onCheckedChange = { isChecked ->
                        updateWebApp { isShowExpertSettings = isChecked }
                    },
                )

                if (webapp.isShowExpertSettings) {
                    SettingsSwitchItem(
                        title = stringResource(R.string.enable_sandbox),
                        checked = webapp.isUseContainer,
                        icon = Icons.Rounded.Layers,
                        enabled = isSettingsEnabled,
                        onCheckedChange = { isChecked ->
                            updateWebApp {
                                isUseContainer = isChecked
                                if (isGlobalWebApp) {
                                    containerId = Const.NO_CONTAINER
                                } else if (isChecked) {
                                    val hadValidContainer = SandboxManager.isValidSandboxId(containerId)
                                    if (!hadValidContainer) {
                                        containerId = SandboxManager.getInstance().calculateNextFreeContainerId()
                                    }
                                    if (dataDirSuffix.isNullOrBlank()) {
                                        dataDirSuffix =
                                            if (hadValidContainer) {
                                                SandboxManager.getDataDirectorySuffix(this)
                                            } else {
                                                SandboxManager.createNewDataDirectorySuffix(this)
                                            }
                                    }
                                }
                            }
                        },
                    )

                    SettingsSwitchItem(
                        title = stringResource(R.string.use_custom_user_agent),
                        checked = webapp.isUseCustomUserAgent,
                        icon = Icons.Rounded.Badge,
                        enabled = isSettingsEnabled && !webapp.isRequestDesktop,
                        onCheckedChange = { isChecked ->
                            updateWebApp { isUseCustomUserAgent = isChecked }
                        },
                    )

                    if (webapp.isUseCustomUserAgent && !webapp.isRequestDesktop) {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                        ) {
                            OutlinedTextField(
                                value = webapp.userAgent ?: "",
                                onValueChange = { ua ->
                                    updateWebApp { userAgent = ua }
                                },
                                label = { Text(stringResource(R.string.user_agent)) },
                                singleLine = false,
                                maxLines = 3,
                                enabled = isSettingsEnabled,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    if (!isGlobalWebApp) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.ignore_ssl_errors),
                            description = stringResource(R.string.ssl_permanent_warning),
                            checked = webapp.isIgnoreSslErrors,
                            icon = Icons.Rounded.Warning,
                            enabled = isSettingsEnabled,
                            onCheckedChange = { isChecked ->
                                updateWebApp { isIgnoreSslErrors = isChecked }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // ── Section 8: Diagnostics ──
            SettingsSectionHeader(stringResource(R.string.diagnostics))

            RoundedCardContainer(modifier = Modifier.fillMaxWidth()) {
                SettingsActionItem(
                    title =
                        stringResource(
                            if (isGlobalWebApp) {
                                R.string.copy_global_web_app_debug_info
                            } else {
                                R.string.copy_web_app_debug_info
                            },
                        ),
                    description =
                        stringResource(
                            if (isGlobalWebApp) {
                                R.string.copy_global_web_app_debug_info_desc
                            } else {
                                R.string.copy_web_app_debug_info_desc
                            },
                        ),
                    icon = Icons.Rounded.BugReport,
                    trailingIcon = Icons.Rounded.ContentCopy,
                    onClick = {
                        val webAppSnapshot = webapp.deepCopy()
                        val globalSnapshot = dataManager.settings.globalWebApp.deepCopy()
                        val appWideClearCache = dataManager.settings.isClearCache
                        coroutineScope.launch {
                            val debugText =
                                withContext(Dispatchers.IO) {
                                    val collectedEnv = DebugInfoFormatter.collect(context)
                                    val envInfo =
                                        if (isGlobalWebApp) {
                                            collectedEnv.copy(
                                                globalAdblockEnabled = webAppSnapshot.isUseAdblock,
                                                globalBiometricEnabled = webAppSnapshot.isBiometricProtection,
                                            )
                                        } else {
                                            collectedEnv
                                        }
                                    val webAppInfo =
                                        DebugInfoFormatter.collectWebApp(
                                            webApp = webAppSnapshot,
                                            isGlobalTemplate = isGlobalWebApp,
                                            globalTemplate = globalSnapshot,
                                            appWideClearCache = appWideClearCache,
                                        )
                                    DebugInfoFormatter.formatWebApp(envInfo, webAppInfo)
                                }
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Native Alpha Debug Info", debugText))
                            snackbarHostState.showSnackbar(copiedMessage)
                        }
                    },
                )
            }

            Spacer(Modifier.height(32.dp))
        }
    }

    if (showOrientationDialog && isSettingsEnabled) {
        val currentOrientation = ScreenOrientation.fromId(webapp.screenOrientation)
        AlertDialog(
            onDismissRequest = { showOrientationDialog = false },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.screen_orientation),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.screen_orientation_summary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ScreenOrientation.entries.forEach { option ->
                        val isSelected = option == currentOrientation
                        val label =
                            when (option) {
                                ScreenOrientation.SYSTEM -> stringResource(R.string.screen_orientation_system)
                                ScreenOrientation.PORTRAIT -> stringResource(R.string.screen_orientation_portrait)
                                ScreenOrientation.LANDSCAPE -> stringResource(R.string.screen_orientation_landscape)
                            }
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        updateWebApp { screenOrientation = option.id }
                                        showOrientationDialog = false
                                    }.padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    updateWebApp { screenOrientation = option.id }
                                    showOrientationDialog = false
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showOrientationDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
