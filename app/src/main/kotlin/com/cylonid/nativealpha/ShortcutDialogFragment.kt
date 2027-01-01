package com.cylonid.nativealpha

import android.app.Activity
import android.content.Context
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AppShortcut
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.fragment.app.DialogFragment
import com.cylonid.nativealpha.model.DataManager
import com.cylonid.nativealpha.model.WebApp
import com.cylonid.nativealpha.ui.theme.NativeAlphaTheme
import com.cylonid.nativealpha.util.App
import com.cylonid.nativealpha.util.Const
import com.cylonid.nativealpha.util.NotificationUtils
import com.cylonid.nativealpha.util.ShortcutIconUtils
import com.cylonid.nativealpha.util.WebViewLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import timber.log.Timber
import java.net.URL
import java.util.TreeMap
import java.util.regex.Pattern
import kotlin.time.Duration.Companion.seconds

enum class IconFetchResult(
    @JvmField val index: Int,
) {
    FAVICON(0),
    TITLE(1),
    NEW_BASEURL(2),
}

class ShortcutDialogFragment : DialogFragment() {
    private var webapp: WebApp? = null
    var baseUrl: String = ""

    companion object {
        const val RESULT_KEY_SHORTCUT_SAVED = "shortcut_saved_result"
        const val RESULT_TITLE = "result_title"
        const val RESULT_BASE_URL = "result_base_url"
        private const val ARG_WEBAPP_ID = "arg_webapp_id"
        private const val ARG_BASE_URL = "arg_base_url"
        private const val STATE_BASE_URL = "state_base_url"
        private val META_REFRESH_URL_PATTERN =
            Pattern.compile(
                "^.*?(?:^|[;\\s])URL\\s*=\\s*(?:'([^']+)'|\"([^\"]+)\"|([^\\s;'\"]+)).*$",
                Pattern.CASE_INSENSITIVE,
            )

        @JvmStatic
        fun newInstance(webapp: WebApp): ShortcutDialogFragment =
            ShortcutDialogFragment().apply {
                this.webapp = webapp
                this.baseUrl = webapp.baseUrl
                runCatching {
                    arguments =
                        Bundle().apply {
                            putInt(ARG_WEBAPP_ID, webapp.ID)
                            putString(ARG_BASE_URL, webapp.baseUrl)
                        }
                }
            }

        /**
         * Returns a shortcut ID for [webappId] that does not collide with an existing pinned
         * shortcut owned by a different web app (e.g., a legacy title-based shortcut literally
         * titled `webapp_<ID>`).
         */
        internal fun resolveShortcutId(
            webappId: Int,
            pinnedShortcuts: List<android.content.pm.ShortcutInfo>,
        ): String {
            val preferredId = "webapp_$webappId"

            fun conflictsWithAnotherApp(candidateId: String): Boolean =
                pinnedShortcuts.any { info ->
                    info.id == candidateId && !ShortcutIconUtils.matchesShortcutForWebApp(info, webappId)
                }
            if (!conflictsWithAnotherApp(preferredId)) {
                return preferredId
            }
            var suffix = 1
            while (conflictsWithAnotherApp("${preferredId}_$suffix")) {
                suffix++
            }
            return "${preferredId}_$suffix"
        }

        /**
         * Attempts to pin [pinShortcutInfo] for [webappId].
         *
         * Returns `true` if a new pin request was dispatched, or `false` if an existing pinned
         * shortcut already covers this webapp (re-enabling and updating a disabled same-ID entry
         * owned by this webapp first so `requestPinShortcut` never throws `IllegalArgumentException`).
         */
        internal fun pinOrEnableShortcut(
            context: Context,
            scManager: ShortcutManager?,
            pinShortcutInfo: ShortcutInfoCompat,
            webappId: Int,
            requestPin: (Context, ShortcutInfoCompat) -> Boolean = { ctx, info ->
                ShortcutManagerCompat.requestPinShortcut(ctx, info, null)
            },
            updateShortcut: (Context, ShortcutInfoCompat) -> Boolean = { ctx, info ->
                ShortcutManagerCompat.updateShortcuts(ctx, listOf(info))
            },
        ): Boolean {
            val newScId = pinShortcutInfo.id
            val pinnedShortcuts = scManager?.pinnedShortcuts ?: return false
            val alreadyPinned =
                pinnedShortcuts.any { info ->
                    info.isEnabled && ShortcutIconUtils.matchesShortcutForWebApp(info, webappId)
                }
            if (alreadyPinned) {
                return false
            }
            if (pinnedShortcuts.any { info ->
                    !info.isEnabled &&
                        info.id == newScId &&
                        ShortcutIconUtils.matchesShortcutForWebApp(info, webappId)
                }
            ) {
                scManager.enableShortcuts(listOf(newScId))
                updateShortcut(context, pinShortcutInfo)
                return false
            }
            if (pinnedShortcuts.any { info ->
                    info.id == newScId && !ShortcutIconUtils.matchesShortcutForWebApp(info, webappId)
                }
            ) {
                return false
            }
            requestPin(context, pinShortcutInfo)
            return true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (webapp == null) {
            val id = arguments?.getInt(ARG_WEBAPP_ID, -1) ?: -1
            val savedBaseUrl = savedInstanceState?.getString(STATE_BASE_URL)?.takeIf { it.isNotBlank() }
            val effectiveBaseUrl = savedBaseUrl ?: arguments?.getString(ARG_BASE_URL)
            if (id != -1) {
                runCatching {
                    val stored = DataManager.getInstance().getWebApp(id)
                    if (stored != null && !effectiveBaseUrl.isNullOrBlank()) {
                        webapp = WebApp(stored).apply { baseUrl = effectiveBaseUrl }
                    } else {
                        webapp = stored
                    }
                    baseUrl = effectiveBaseUrl?.takeIf { it.isNotBlank() } ?: webapp?.baseUrl.orEmpty()
                }
            } else if (!effectiveBaseUrl.isNullOrBlank()) {
                baseUrl = effectiveBaseUrl
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val currentBaseUrl = baseUrl.ifBlank { webapp?.baseUrl.orEmpty() }
        if (currentBaseUrl.isNotBlank()) {
            outState.putString(STATE_BASE_URL, currentBaseUrl)
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { window ->
            window.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            window.setBackgroundDrawableResource(android.R.color.transparent)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                NativeAlphaTheme {
                    ShortcutDialogContent(
                        webapp = webapp,
                        baseUrl = baseUrl,
                        onDismiss = { dismiss() },
                        onConfirm = { finalTitle, bitmap ->
                            addShortcutToHomeScreen(finalTitle, bitmap)
                            dismiss()
                        },
                        onBaseUrlUpdated = { webappId, newBaseUrl ->
                            baseUrl = newBaseUrl
                            arguments?.putString(ARG_BASE_URL, newBaseUrl)
                            publishSavedBaseUrl(webappId, newBaseUrl)
                        },
                        fetchWebappData = { fetchWebappData() },
                        loadBitmap = { url -> loadBitmap(url) },
                        getCandidateIconUrls = { candidateIconUrls },
                    )
                }
            }
        }

    fun loadBitmap(strUrl: String?): Bitmap? = ShortcutIconUtils.fetchBitmapFromNetwork(strUrl.orEmpty())

    private fun buildIconMap(): TreeMap<Int, String> {
        val foundIcons = TreeMap<Int, String>()
        if (baseUrl.isEmpty()) return foundIcons
        val hostPart =
            baseUrl
                .replace("http://", "")
                .replace("https://", "")
                .replace("www.", "")

        if (hostPart.startsWith("amazon.")) {
            foundIcons[300] = "https://upload.wikimedia.org/wikipedia/commons/d/de/Amazon_icon.png"
        }
        if (hostPart.startsWith("paypal.")) {
            foundIcons[196] = "https://www.paypalobjects.com/webstatic/icon/pp196.png"
        }
        if (hostPart.startsWith("google.")) {
            foundIcons[240] = "https://www.gstatic.com/images/branding/googleg/2x/googleg_standard_color_120dp.png"
        }
        if (hostPart.startsWith("anchor.fm")) {
            foundIcons[Int.MAX_VALUE] = "https://d12xoj7p9moygp.cloudfront.net/favicon/apple-touch-icon-wave-152x152.png"
        }
        if (hostPart.startsWith("oebb.at")) {
            foundIcons[Int.MAX_VALUE] = "https://www.oebb.at/.resources/pv-2017/themes/images/favicons/android-chrome-192x192.png"
        }
        if (hostPart.startsWith("oe3.orf.at")) {
            foundIcons[Int.MAX_VALUE] = "https://tubestatic.orf.at/mojo/1_3/storyserver//tube/common/images/apple-icons/oe3.png"
        }
        return foundIcons
    }

    var candidateIconUrls: List<String> = emptyList()
        private set

    fun fetchWebappData(): Array<String?> {
        val outcome =
            parseMetadata(
                initialUrl = baseUrl,
                preseededIcons = buildIconMap(),
                fetchDocument = { url ->
                    Jsoup
                        .connect(url)
                        .ignoreHttpErrors(true)
                        .userAgent(Const.DESKTOP_USER_AGENT)
                        .followRedirects(true)
                        .get()
                },
                fetchManifestBody = { manifestUrl ->
                    Jsoup
                        .connect(manifestUrl)
                        .ignoreContentType(true)
                        .execute()
                        .body()
                },
            )
        baseUrl = outcome.resolvedBaseUrl
        candidateIconUrls = outcome.candidateIconUrls
        return outcome.result
    }

    @VisibleForTesting
    data class MetadataFetchOutcome(
        val result: Array<String?>,
        val resolvedBaseUrl: String,
        val candidateIconUrls: List<String>,
    )

    @VisibleForTesting
    fun parseMetadata(
        initialUrl: String,
        preseededIcons: Map<Int, String> = emptyMap(),
        fetchDocument: (String) -> Document,
        fetchManifestBody: (String) -> String,
    ): MetadataFetchOutcome {
        val result = arrayOfNulls<String>(3)
        val foundIcons = TreeMap<Int, MutableList<String>>(compareByDescending { it })
        var currentUrl = initialUrl

        for ((width, url) in preseededIcons) {
            foundIcons.getOrPut(width) { mutableListOf() }.add(url)
        }

        try {
            var doc = fetchDocument(currentUrl)

            val docLocation = doc.location()
            if (docLocation.isNotBlank()) {
                currentUrl = docLocation
            }

            // Step 1: Check for META Redirect
            val metaTags = doc.select("meta[http-equiv=refresh]")
            if (!metaTags.isEmpty()) {
                val metaTag = metaTags.first()
                val content = metaTag?.attr("content").orEmpty()
                val m = META_REFRESH_URL_PATTERN.matcher(content)
                val redirectUrl = if (m.matches()) (m.group(1) ?: m.group(2) ?: m.group(3)) else null
                if (!redirectUrl.isNullOrEmpty()) {
                    currentUrl = redirectUrl
                    doc = fetchDocument(currentUrl)
                    val newLocation = doc.location()
                    if (newLocation.isNotBlank()) {
                        currentUrl = newLocation
                    }
                }
            }

            // Step 2: Check PWA manifest
            val manifest = doc.select("link[rel=manifest]")
            if (!manifest.isEmpty()) {
                val mf = manifest.first()
                if (mf != null) {
                    val manifestHref = mf.absUrl("href")
                    val data = fetchManifestBody(manifestHref)
                    val json = JSONObject(data)

                    try {
                        result[IconFetchResult.TITLE.index] = json.getString("name")
                        val startUrl = json.getString("start_url")
                        if (startUrl.isNotEmpty()) {
                            val manifestBaseUrl = URL(manifestHref)
                            val fullUrl = URL(manifestBaseUrl, startUrl)
                            result[IconFetchResult.NEW_BASEURL.index] = fullUrl.toString()
                        }
                    } catch (e: JSONException) {
                        Timber.w(e, "Failed to parse manifest metadata")
                    }

                    try {
                        val manifestIcons = json.getJSONArray("icons")
                        for (i in 0 until manifestIcons.length()) {
                            val iconObj = manifestIcons.getJSONObject(i)
                            val iconHref = iconObj.getString("src")
                            val sizes = iconObj.getString("sizes")
                            val width = ShortcutIconUtils.getWidthFromIcon(sizes)
                            val manifestBaseUrl = URL(manifestHref)
                            val fullUrl = URL(manifestBaseUrl, iconHref)
                            foundIcons.getOrPut(width) { mutableListOf() }.add(fullUrl.toString())
                        }
                    } catch (e: JSONException) {
                        Timber.w(e, "Failed to parse manifest icons")
                    }
                }
            }

            // Step 3: Check HTML Title
            val htmlTitle = doc.select("title")
            if (!htmlTitle.isEmpty() && result[IconFetchResult.TITLE.index].isNullOrBlank()) {
                result[IconFetchResult.TITLE.index] = htmlTitle.first()?.text()
            }

            // Step 4: Check HTML icons
            val icons = doc.select("link[rel=icon]")
            icons.addAll(doc.select("link[rel=shortcut icon]"))
            if (icons.size < 3) {
                val appleIcons = doc.select("link[rel=apple-touch-icon]")
                val appleIconsPrec = doc.select("link[rel=apple-touch-icon-precomposed]")
                icons.addAll(appleIcons)
                icons.addAll(appleIconsPrec)
            }

            for (icon in icons) {
                val iconHref = icon.absUrl("href")
                if (iconHref.isBlank()) continue
                val sizes = icon.attr("sizes")
                if (sizes.isNotEmpty()) {
                    val width = ShortcutIconUtils.getWidthFromIcon(sizes)
                    foundIcons.getOrPut(width) { mutableListOf() }.add(iconHref)
                } else {
                    foundIcons.getOrPut(1) { mutableListOf() }.add(iconHref)
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Failed to fetch web app metadata for %s", currentUrl)
        }

        val resolvedCandidates = foundIcons.values.flatten().distinct()
        if (resolvedCandidates.isNotEmpty()) {
            result[IconFetchResult.FAVICON.index] = resolvedCandidates.first()
        }

        return MetadataFetchOutcome(
            result = result,
            resolvedBaseUrl = currentUrl,
            candidateIconUrls = resolvedCandidates,
        )
    }

    private fun publishSavedBaseUrl(
        webappId: Int,
        newBaseUrl: String,
    ) {
        if (isAdded) {
            parentFragmentManager.setFragmentResult(
                RESULT_KEY_SHORTCUT_SAVED,
                Bundle().apply {
                    putInt(Const.INTENT_WEBAPPID, webappId)
                    putString(RESULT_BASE_URL, newBaseUrl)
                },
            )
        }
    }

    @VisibleForTesting
    internal fun addShortcutToHomeScreen(
        finalTitleInput: String,
        bitmap: Bitmap?,
    ) {
        val currentActivity = activity ?: return
        val currentWebapp = webapp ?: return
        var finalTitle = finalTitleInput.trim()
        if (finalTitle.isEmpty()) {
            finalTitle = currentWebapp.title
        }
        if (finalTitle.isEmpty()) {
            finalTitle = "Unknown"
        }
        currentWebapp.title = finalTitle
        val stored = DataManager.getInstance().getWebAppIgnoringGlobalOverride(currentWebapp.ID, true)
        val effectiveBaseUrl = stored?.baseUrl?.takeIf { it.isNotBlank() } ?: currentWebapp.baseUrl
        currentWebapp.baseUrl = effectiveBaseUrl
        baseUrl = effectiveBaseUrl
        stored?.title = finalTitle
        DataManager.getInstance().saveWebAppData()
        if (isAdded) {
            parentFragmentManager.setFragmentResult(
                RESULT_KEY_SHORTCUT_SAVED,
                Bundle().apply {
                    putInt(Const.INTENT_WEBAPPID, currentWebapp.ID)
                    putString(RESULT_TITLE, finalTitle)
                    putString(RESULT_BASE_URL, effectiveBaseUrl)
                },
            )
        }

        if (bitmap != null) {
            ShortcutIconUtils.saveIcon(currentActivity, currentWebapp.ID, bitmap)
        }

        val effectiveWebapp = DataManager.getInstance().getWebApp(currentWebapp.ID) ?: currentWebapp
        val intent = WebViewLauncher.createShortcutIntent(effectiveWebapp, currentActivity) ?: return

        val icon: IconCompat =
            if (bitmap != null) {
                IconCompat.createWithBitmap(bitmap)
            } else {
                IconCompat.createWithResource(currentActivity, R.mipmap.native_alpha_shortcut)
            }

        if (ShortcutManagerCompat.isRequestPinShortcutSupported(currentActivity)) {
            val scManager = App.getAppContext().getSystemService(ShortcutManager::class.java)
            val shortcutId = resolveShortcutId(currentWebapp.ID, scManager?.pinnedShortcuts.orEmpty())
            val pinShortcutInfo =
                ShortcutInfoCompat
                    .Builder(currentActivity, shortcutId)
                    .setIcon(icon)
                    .setShortLabel(finalTitle)
                    .setLongLabel(finalTitle)
                    .setIntent(intent)
                    .build()
            val pinned =
                pinOrEnableShortcut(
                    context = currentActivity,
                    scManager = scManager,
                    pinShortcutInfo = pinShortcutInfo,
                    webappId = currentWebapp.ID,
                )
            if (!pinned) {
                NotificationUtils.showToast(currentActivity, getString(R.string.shortcut_already_exists))
            }
        }
    }
}

@Composable
private fun ShortcutDialogContent(
    webapp: WebApp?,
    baseUrl: String,
    onDismiss: () -> Unit,
    onConfirm: (title: String, bitmap: Bitmap?) -> Unit,
    onBaseUrlUpdated: (webappId: Int, newBaseUrl: String) -> Unit = { _, _ -> },
    fetchWebappData: () -> Array<String?>,
    loadBitmap: (String?) -> Bitmap?,
    getCandidateIconUrls: () -> List<String> = { emptyList() },
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val coroutineScope = rememberCoroutineScope()
    val iconNotFoundMsg = stringResource(R.string.icon_not_found)
    val initialIcon = remember(webapp?.ID) { webapp?.let { ShortcutIconUtils.getCachedIcon(it.ID) } }
    var titleText by remember { mutableStateOf(webapp?.title.orEmpty()) }
    var bitmap by remember(webapp?.ID) { mutableStateOf(initialIcon) }
    var isLoading by remember(webapp?.ID) { mutableStateOf(initialIcon == null) }
    var diskCheckCompleted by remember(webapp?.ID) { mutableStateOf(initialIcon != null) }

    LaunchedEffect(webapp?.ID) {
        val id = webapp?.ID
        if (id != null && bitmap == null) {
            try {
                val diskIcon = withContext(Dispatchers.IO) { ShortcutIconUtils.getIcon(context, id) }
                if (diskIcon != null && bitmap == null) {
                    bitmap = diskIcon
                    isLoading = false
                }
            } finally {
                diskCheckCompleted = true
            }
        } else {
            diskCheckCompleted = true
        }
        ShortcutIconUtils.iconUpdates.collect { updatedId ->
            if (updatedId == id && bitmap == null) {
                val loaded = withContext(Dispatchers.IO) { ShortcutIconUtils.getIcon(context, updatedId) }
                if (loaded != null && bitmap == null) {
                    bitmap = loaded
                    isLoading = false
                }
            }
        }
    }

    val iconPickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent(),
        ) { uri: Uri? ->
            if (uri != null) {
                coroutineScope.launch {
                    val customIcon =
                        withContext(Dispatchers.IO) {
                            ShortcutIconUtils.decodeSampledBitmapFromUri(
                                context,
                                uri,
                                ShortcutIconUtils.MAX_ICON_DIMENSION,
                                ShortcutIconUtils.MAX_ICON_DIMENSION,
                            )
                        }
                    if (customIcon != null) {
                        bitmap = customIcon
                        isLoading = false
                    } else {
                        if (activity != null) {
                            NotificationUtils.showToast(
                                activity,
                                iconNotFoundMsg,
                                Toast.LENGTH_SHORT,
                            )
                        } else {
                            Toast.makeText(context, iconNotFoundMsg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }

    LaunchedEffect(diskCheckCompleted) {
        if (!diskCheckCompleted) return@LaunchedEffect
        val webAppData =
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(10.seconds) {
                    fetchWebappData()
                }
            }

        var fetchedBitmap: Bitmap? = null
        val candidates = getCandidateIconUrls()
        val allCandidates =
            if (candidates.isNotEmpty()) {
                candidates
            } else {
                listOfNotNull(webAppData?.getOrNull(IconFetchResult.FAVICON.index))
            }

        if (bitmap == null && allCandidates.isNotEmpty()) {
            fetchedBitmap =
                withContext(Dispatchers.IO) {
                    for (candidate in allCandidates) {
                        val b = loadBitmap(candidate)
                        if (b != null) return@withContext b
                    }
                    null
                }
        }

        // Fallback to well-known favicon endpoints if no icon fetched yet and no existing icon
        if (fetchedBitmap == null && bitmap == null) {
            fetchedBitmap =
                withContext(Dispatchers.IO) {
                    val fallbacks = ShortcutIconUtils.getFallbackIconUrls(baseUrl)
                    for (fallbackUrl in fallbacks) {
                        val b = loadBitmap(fallbackUrl)
                        if (b != null) return@withContext b
                    }
                    null
                }
        }

        // Fallback to monogram if none found and no existing icon
        if (fetchedBitmap == null && bitmap == null) {
            val fallbackTitle =
                webAppData?.getOrNull(IconFetchResult.TITLE.index)?.takeIf { it.isNotBlank() }
                    ?: webapp?.title?.takeIf { it.isNotBlank() }
                    ?: "Web App"
            fetchedBitmap = ShortcutIconUtils.createMonogramIcon(fallbackTitle, 192)
        }

        // Apply new base url if manifest had start_url
        val newBaseUrl = webAppData?.getOrNull(IconFetchResult.NEW_BASEURL.index)
        if (!newBaseUrl.isNullOrBlank() && webapp != null) {
            webapp.baseUrl = newBaseUrl
            val stored = DataManager.getInstance().getWebAppIgnoringGlobalOverride(webapp.ID, true)
            stored?.baseUrl = newBaseUrl
            DataManager.getInstance().saveWebAppData()
            onBaseUrlUpdated(webapp.ID, newBaseUrl)
        }

        // Apply title if fetched
        val fetchedTitle = webAppData?.getOrNull(IconFetchResult.TITLE.index)
        if (!fetchedTitle.isNullOrBlank() &&
            (titleText.isBlank() || titleText == baseUrl.removePrefix("http://").removePrefix("https://").removePrefix("www."))
        ) {
            titleText = fetchedTitle
        }

        if (fetchedBitmap != null && bitmap == null) {
            bitmap = fetchedBitmap
        }
        isLoading = false
    }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.create_shortcut_on_home_screen),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(20.dp))

                Box(
                    modifier =
                        Modifier
                            .size(80.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(20.dp),
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 3.5.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else if (bitmap != null) {
                        Image(
                            bitmap = bitmap!!.asImageBitmap(),
                            contentDescription = stringResource(R.string.shortcut_icon),
                            modifier = Modifier.size(64.dp),
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        Image(
                            painter = painterResource(R.mipmap.native_alpha_shortcut),
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                FilledTonalButton(
                    onClick = { iconPickerLauncher.launch("image/*") },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.custom_icon),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.shortcut_title)) },
                    placeholder = { Text(stringResource(R.string.loading_icon_and_website_title)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.AppShortcut,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = {
                        if (titleText.isNotEmpty()) {
                            IconButton(onClick = { titleText = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = stringResource(R.string.cancel),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions =
                        KeyboardActions(
                            onDone = {
                                onConfirm(titleText, bitmap)
                            },
                        ),
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = stringResource(android.R.string.cancel),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onConfirm(titleText, bitmap) },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = stringResource(android.R.string.ok),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}
