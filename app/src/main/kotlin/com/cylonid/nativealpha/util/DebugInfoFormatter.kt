package com.cylonid.nativealpha.util

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.webkit.WebViewCompat
import com.cylonid.nativealpha.BuildConfig
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.SandboxManager
import com.cylonid.nativealpha.model.WebApp
import java.io.IOException

/**
 * Sanitized diagnostic snapshot of the app, device, OS, WebView, and aggregate settings for bug reports.
 */
data class DebugInfo(
    val appVersionName: String,
    val appVersionCode: Int,
    val buildFlavor: String,
    val buildType: String,
    val androidRelease: String,
    val sdkInt: Int,
    val securityPatch: String,
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val buildDisplay: String,
    val romVersion: String?,
    val webViewPackage: String?,
    val webViewVersion: String?,
    val appLocale: String,
    val themeMode: String,
    val dynamicColor: Boolean,
    val ignoringBatteryOptimizations: Boolean?,
    val activeWebAppCount: Int,
    val sandboxedWebAppCount: Int,
    val globalAdblockEnabled: Boolean,
    val globalBiometricEnabled: Boolean,
)

/**
 * Sanitized diagnostic snapshot of a single web app's effective settings (or the global template).
 * Explicitly omits PII and free-text values such as URL, title, custom user-agent string, and adblock source URLs.
 */
data class WebAppDebugInfo(
    val isGlobalTemplate: Boolean,
    val overrideGlobalSettings: Boolean,
    val openUrlExternal: Boolean,
    val allowCookies: Boolean,
    val allowThirdPartyCookies: Boolean,
    val restorePage: Boolean,
    val allowJs: Boolean,
    val requestDesktop: Boolean,
    val clearCache: Boolean,
    val useAdblock: Boolean,
    val adblockSourceCount: Int,
    val sendSaveDataRequest: Boolean,
    val blockImages: Boolean,
    val allowHttp: Boolean,
    val allowLocationAccess: Boolean,
    val useCustomUserAgent: Boolean,
    val hasCustomUserAgent: Boolean,
    val autoreload: Boolean,
    val timeAutoreloadSeconds: Int,
    val forceDarkMode: Boolean,
    val forceDarkOnlyWhenSystemDark: Boolean,
    val useTimespanDarkMode: Boolean,
    val timespanDarkModeBegin: String?,
    val timespanDarkModeEnd: String?,
    val ignoreSslErrors: Boolean,
    val showExpertSettings: Boolean,
    val safeBrowsing: Boolean,
    val blockThirdPartyRequests: Boolean,
    val useContainer: Boolean,
    val hasAssignedContainerId: Boolean,
    val drmAllowed: Boolean,
    val showFullscreen: Boolean,
    val keepAwake: Boolean,
    val cameraPermission: Boolean,
    val microphonePermission: Boolean,
    val enableZooming: Boolean,
    val biometricProtection: Boolean,
    val allowMediaPlaybackInBackground: Boolean,
    val alwaysUseFallbackContextMenu: Boolean,
    val useBuiltinPdfViewer: Boolean,
)

/**
 * Collects and formats non-PII diagnostic device, WebView, and app information for clipboard sharing.
 */
object DebugInfoFormatter {
    /**
     * Collects live diagnostic metadata from [context], [Build], [WebViewCompat], and [DataManager].
     * Safe to invoke off the main thread because it may query `getprop` for OEM ROM version.
     */
    fun collect(
        context: Context,
        getProperty: (String) -> String? = ::readSystemProperty,
    ): DebugInfo {
        val localeTag = resolveLocaleTag(context)
        val webViewPkg = runCatching { WebViewCompat.getCurrentWebViewPackage(context) }.getOrNull()
        val powerManager = context.getSystemService(PowerManager::class.java)
        val ignoringBattery =
            runCatching {
                powerManager?.isIgnoringBatteryOptimizations(context.packageName)
            }.getOrNull()

        val dataManager = DataManager.getInstance()
        val settings = runCatching { dataManager.settings }.getOrNull()
        val activeApps = runCatching { dataManager.activeWebsites }.getOrDefault(emptyList())
        val themeMode =
            when (settings?.themeId) {
                0 -> "System"
                1 -> "Dark"
                2 -> "Light"
                null -> "Unknown"
                else -> "Custom(${settings.themeId})"
            }

        return DebugInfo(
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            buildFlavor = BuildConfig.FLAVOR,
            buildType = BuildConfig.BUILD_TYPE,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH.orEmpty(),
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            model = Build.MODEL.orEmpty(),
            device = Build.DEVICE.orEmpty(),
            buildDisplay = Build.DISPLAY.orEmpty(),
            romVersion = detectRomVersion(Build.MANUFACTURER.orEmpty(), getProperty),
            webViewPackage = webViewPkg?.packageName,
            webViewVersion = webViewPkg?.versionName,
            appLocale = localeTag,
            themeMode = themeMode,
            dynamicColor = settings?.isDynamicColor ?: false,
            ignoringBatteryOptimizations = ignoringBattery,
            activeWebAppCount = activeApps.size,
            sandboxedWebAppCount = activeApps.count { dataManager.isEffectivelySandboxed(it) },
            globalAdblockEnabled = settings?.globalWebApp?.isUseAdblock ?: false,
            globalBiometricEnabled = settings?.globalWebApp?.isBiometricProtection ?: false,
        )
    }

    private val CANONICAL_TIME_REGEX = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

    internal fun sanitizeTime(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        return trimmed.takeIf { CANONICAL_TIME_REGEX.matches(it) }
    }

    /**
     * Collects a sanitized snapshot of [webApp]'s effective settings.
     * When [isGlobalTemplate] is false and [webApp].isOverrideGlobalSettings is false, values are taken from [globalTemplate].
     */
    fun collectWebApp(
        webApp: WebApp,
        isGlobalTemplate: Boolean,
        globalTemplate: WebApp? = runCatching { DataManager.getInstance().settings.globalWebApp }.getOrNull(),
        appWideClearCache: Boolean = runCatching { DataManager.getInstance().settings.isClearCache }.getOrDefault(false),
    ): WebAppDebugInfo {
        val effective =
            if (isGlobalTemplate || webApp.isOverrideGlobalSettings) {
                webApp
            } else {
                globalTemplate ?: webApp
            }
        val adblockSourceOwner = if (isGlobalTemplate) webApp else (globalTemplate ?: effective)
        return WebAppDebugInfo(
            isGlobalTemplate = isGlobalTemplate,
            overrideGlobalSettings = webApp.isOverrideGlobalSettings,
            openUrlExternal = effective.isOpenUrlExternal,
            allowCookies = effective.isAllowCookies,
            allowThirdPartyCookies = effective.isAllowThirdPartyCookies,
            restorePage = effective.isRestorePage,
            allowJs = effective.isAllowJs,
            requestDesktop = effective.isRequestDesktop,
            clearCache = effective.isClearCache || appWideClearCache,
            useAdblock = effective.isUseAdblock,
            adblockSourceCount = adblockSourceOwner.adBlockSettings.size,
            sendSaveDataRequest = effective.isSendSavedataRequest,
            blockImages = effective.isBlockImages,
            allowHttp = effective.isAllowHttp,
            allowLocationAccess = effective.isAllowLocationAccess,
            useCustomUserAgent = effective.isUseCustomUserAgent,
            hasCustomUserAgent = !effective.userAgent.isNullOrBlank(),
            autoreload = effective.isAutoreload,
            timeAutoreloadSeconds = effective.timeAutoreload,
            forceDarkMode = effective.isForceDarkMode,
            forceDarkOnlyWhenSystemDark = effective.isForceDarkOnlyWhenSystemDark,
            useTimespanDarkMode = effective.isUseTimespanDarkMode,
            timespanDarkModeBegin = sanitizeTime(effective.timespanDarkModeBegin),
            timespanDarkModeEnd = sanitizeTime(effective.timespanDarkModeEnd),
            ignoreSslErrors = effective.isIgnoreSslErrors,
            showExpertSettings = effective.isShowExpertSettings,
            safeBrowsing = effective.isSafeBrowsing,
            blockThirdPartyRequests = effective.isBlockThirdPartyRequests,
            useContainer = effective.isUseContainer,
            hasAssignedContainerId = !isGlobalTemplate && SandboxManager.isValidSandboxId(webApp.containerId),
            drmAllowed = effective.isDrmAllowed,
            showFullscreen = effective.isShowFullscreen,
            keepAwake = effective.isKeepAwake,
            cameraPermission = effective.isCameraPermission,
            microphonePermission = effective.isMicrophonePermission,
            enableZooming = effective.isEnableZooming,
            biometricProtection = effective.isBiometricProtection,
            allowMediaPlaybackInBackground = effective.isAllowMediaPlaybackInBackground,
            alwaysUseFallbackContextMenu = effective.alwaysUseFallbackContextMenu,
            useBuiltinPdfViewer = effective.isUseBuiltinPdfViewer,
        )
    }

    /**
     * Formats [info] as a GitHub-flavored Markdown collapsible block suitable for pasting into issue trackers.
     */
    fun format(info: DebugInfo): String =
        buildString {
            appendLine("<details>")
            appendLine("<summary>Native Alpha Debug Info (v${info.appVersionName})</summary>")
            appendLine()
            appendEnvironmentBullets(info)
            appendLine()
            append("</details>")
        }

    /**
     * Formats [envInfo] and [webAppInfo] as a GitHub-flavored Markdown collapsible block suitable for bug reports.
     */
    fun formatWebApp(
        envInfo: DebugInfo,
        webAppInfo: WebAppDebugInfo,
    ): String =
        buildString {
            val label = if (webAppInfo.isGlobalTemplate) "Global Web App" else "Web App"
            val sectionTitle = if (webAppInfo.isGlobalTemplate) "Global Web App Settings" else "Web App Settings"
            val scope =
                when {
                    webAppInfo.isGlobalTemplate -> "Global Web App Template"
                    webAppInfo.overrideGlobalSettings -> "Per-app overrides enabled"
                    else -> "Inheriting Global Web App Settings"
                }
            val darkModeTimespan =
                if (webAppInfo.useTimespanDarkMode) {
                    val begin = sanitizeTime(webAppInfo.timespanDarkModeBegin)
                    val end = sanitizeTime(webAppInfo.timespanDarkModeEnd)
                    if (begin != null && end != null) "true ($begin-$end)" else "true"
                } else {
                    "false"
                }
            val autoreloadText =
                if (webAppInfo.autoreload) {
                    "true (${webAppInfo.timeAutoreloadSeconds}s)"
                } else {
                    "false"
                }
            val sandboxText =
                if (!webAppInfo.isGlobalTemplate && webAppInfo.useContainer) {
                    "${webAppInfo.useContainer} (assigned=${webAppInfo.hasAssignedContainerId})"
                } else {
                    "${webAppInfo.useContainer}"
                }

            appendLine("<details>")
            appendLine("<summary>Native Alpha $label Debug Info (v${envInfo.appVersionName})</summary>")
            appendLine()
            appendLine("### Environment")
            appendEnvironmentBullets(envInfo)
            appendLine()
            appendLine("### $sectionTitle")
            appendLine("- **Scope:** $scope")
            appendLine(
                "- **JavaScript:** ${webAppInfo.allowJs} | " +
                    "**Cookies:** ${webAppInfo.allowCookies} (3P: ${webAppInfo.allowThirdPartyCookies}) | " +
                    "**Adblock:** ${webAppInfo.useAdblock} (sources: ${webAppInfo.adblockSourceCount})",
            )
            appendLine(
                "- **Privacy & Security:** Safe Browsing=${webAppInfo.safeBrowsing}, " +
                    "Block 3P Requests=${webAppInfo.blockThirdPartyRequests}, " +
                    "Allow HTTP=${webAppInfo.allowHttp}, " +
                    "Ignore SSL Errors=${webAppInfo.ignoreSslErrors}, " +
                    "Biometric=${webAppInfo.biometricProtection}",
            )
            appendLine("- **Sandbox / Container:** $sandboxText")
            appendLine(
                "- **Content & Rendering:** Desktop Mode=${webAppInfo.requestDesktop}, " +
                    "Custom User-Agent=${webAppInfo.useCustomUserAgent} (configured=${webAppInfo.hasCustomUserAgent}), " +
                    "Block Images=${webAppInfo.blockImages}, " +
                    "Save-Data=${webAppInfo.sendSaveDataRequest}, " +
                    "Built-in PDF Viewer=${webAppInfo.useBuiltinPdfViewer}, " +
                    "Zoom=${webAppInfo.enableZooming}",
            )
            appendLine(
                "- **Dark Mode:** Force Dark=${webAppInfo.forceDarkMode}, " +
                    "Only When System Dark=${webAppInfo.forceDarkOnlyWhenSystemDark}, " +
                    "Timespan=$darkModeTimespan",
            )
            appendLine(
                "- **Behavior & Navigation:** Open External Links=${webAppInfo.openUrlExternal}, " +
                    "Restore Page=${webAppInfo.restorePage}, " +
                    "Clear Cache on Exit=${webAppInfo.clearCache}, " +
                    "Autoreload=$autoreloadText, " +
                    "Fullscreen=${webAppInfo.showFullscreen}, " +
                    "Keep Awake=${webAppInfo.keepAwake}, " +
                    "Fallback Context Menu=${webAppInfo.alwaysUseFallbackContextMenu}",
            )
            appendLine(
                "- **Permissions & Media:** Location=${webAppInfo.allowLocationAccess}, " +
                    "Camera=${webAppInfo.cameraPermission}, " +
                    "Microphone=${webAppInfo.microphonePermission}, " +
                    "DRM=${webAppInfo.drmAllowed}, " +
                    "Background Media=${webAppInfo.allowMediaPlaybackInBackground}",
            )
            appendLine("- **Expert Settings Shown:** ${webAppInfo.showExpertSettings}")
            appendLine()
            append("</details>")
        }

    private fun StringBuilder.appendEnvironmentBullets(info: DebugInfo) {
        appendLine("- **App:** Native Alpha ${info.appVersionName} (${info.appVersionCode}, ${info.buildFlavor}/${info.buildType})")
        appendLine("- **Android:** ${info.androidRelease} (API ${info.sdkInt})")
        if (info.securityPatch.isNotBlank()) {
            appendLine("- **Security Patch:** ${info.securityPatch}")
        }
        appendLine("- **Device:** ${info.manufacturer} ${info.model} (${info.brand}/${info.device})")
        if (!info.romVersion.isNullOrBlank()) {
            appendLine("- **ROM:** ${info.romVersion}")
        }
        if (info.buildDisplay.isNotBlank()) {
            appendLine("- **Build:** ${info.buildDisplay}")
        }
        if (!info.webViewPackage.isNullOrBlank()) {
            val versionSuffix =
                info.webViewVersion
                    ?.takeIf { it.isNotBlank() }
                    ?.let { " ($it)" }
                    .orEmpty()
            appendLine("- **WebView:** ${info.webViewPackage}$versionSuffix")
        }
        appendLine("- **Locale:** ${info.appLocale} | **Theme:** ${info.themeMode} (DynamicColor=${info.dynamicColor})")
        if (info.ignoringBatteryOptimizations != null) {
            appendLine("- **Battery Optimization Ignored:** ${info.ignoringBatteryOptimizations}")
        }
        appendLine(
            "- **WebApps:** ${info.activeWebAppCount} active (${info.sandboxedWebAppCount} sandboxed) | " +
                "Global Adblock=${info.globalAdblockEnabled}, Biometric=${info.globalBiometricEnabled}",
        )
    }

    /**
     * Detects common OEM skin / custom ROM version strings from standard system properties.
     */
    internal fun detectRomVersion(
        manufacturer: String,
        getProperty: (String) -> String?,
    ): String? {
        val mfr = manufacturer.trim().lowercase()

        val oneUi = formatOneUiVersion(getProperty("ro.build.version.oneui"))
        if (oneUi != null) return oneUi
        if (mfr == "samsung") {
            getProperty("ro.build.PDA")?.takeIf { it.isNotBlank() }?.let { return "One UI ($it)" }
        }

        getProperty("ro.mi.os.version.name")?.takeIf { it.isNotBlank() }?.let { return "HyperOS $it" }
        getProperty("ro.miui.ui.version.name")?.takeIf { it.isNotBlank() }?.let { return "MIUI $it" }

        getProperty("ro.build.version.oplusrom")?.takeIf { it.isNotBlank() }?.let {
            val label = if (mfr == "oneplus") "OxygenOS" else "ColorOS"
            return "$label $it"
        }

        getProperty("ro.nothing.version.id")?.takeIf { it.isNotBlank() }?.let { return "Nothing OS $it" }
        getProperty("ro.lineage.version")?.takeIf { it.isNotBlank() }?.let { return "LineageOS $it" }

        return null
    }

    /**
     * Converts Samsung's integer `ro.build.version.oneui` property (e.g. `"80000"`, `"60101"`)
     * into a human-readable string (e.g. `"One UI 8.0"`, `"One UI 6.1.1"`).
     */
    internal fun formatOneUiVersion(rawVersion: String?): String? {
        val code = rawVersion?.trim()?.toIntOrNull() ?: return null
        if (code < 10000) return null
        val major = code / 10000
        val minor = (code % 10000) / 100
        val patch = code % 100
        return if (patch > 0) "One UI $major.$minor.$patch" else "One UI $major.$minor"
    }

    private fun resolveLocaleTag(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val appLocales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (appLocales != null && !appLocales.isEmpty) {
                return appLocales.toLanguageTags()
            }
        }
        val locales = context.resources.configuration.locales
        return if (!locales.isEmpty) locales[0].toLanguageTag() else "default"
    }

    private fun readSystemProperty(key: String): String? =
        try {
            val process =
                ProcessBuilder("getprop", key)
                    .redirectErrorStream(true)
                    .start()
            val output = process.inputStream.bufferedReader().use { it.readText().trim() }
            if (process.waitFor() == 0 && output.isNotEmpty()) output else null
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
}
