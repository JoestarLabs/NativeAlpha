package com.cylonid.nativealpha.util

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.annotation.Keep
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.cylonid.nativealpha.R
import com.cylonid.nativealpha.activities.PdfViewerActivity
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class WebViewDownloadHelper
    @VisibleForTesting
    internal constructor(
        activity: Activity,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
        customBlobExecutor: Executor? = null,
        private val cookieProvider: (String) -> String? = { url ->
            try {
                CookieManager.getInstance().getCookie(url)
            } catch (_: Throwable) {
                null
            }
        },
        private val cookieSetter: (String, String) -> Unit = { url, setCookie ->
            try {
                CookieManager.getInstance().setCookie(url, setCookie)
            } catch (_: Throwable) {
                // Ignore if CookieManager is unavailable
            }
        },
        private val downloadScope: CoroutineScope = PublicDownloadOwner.scope,
        private val useMediaStore: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
        private val legacyDownloadsDirProvider: () -> File = {
            @Suppress("DEPRECATION")
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        },
        private val hasLegacyStoragePermission: () -> Boolean =
            defaultLegacyStoragePermissionChecker(activity.applicationContext ?: activity),
        legacyStoragePermissionRequester: LegacyStoragePermissionRequester? = null,
        private val outcomeListener: ((DownloadOutcome) -> Unit)? = null,
        private val moveFile: (File, File) -> Boolean = { src, dst -> src.renameTo(dst) },
        private val connectionOpener: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
        private val stagedFileInputOpener: (File) -> InputStream = { FileInputStream(it) },
    ) {
        fun interface LegacyStoragePermissionRequester {
            fun requestPermission(
                onGranted: Runnable,
                onDenied: Runnable,
            )
        }

        internal enum class DownloadOutcome {
            STARTED,
            SUCCEEDED,
            FAILED,
            OPENED_PDF,
        }

        private object PublicDownloadOwner {
            val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }

        @JvmOverloads
        constructor(
            activity: Activity,
            legacyStoragePermissionRequester: LegacyStoragePermissionRequester? = null,
        ) : this(
            activity = activity,
            ioDispatcher = Dispatchers.IO,
            mainDispatcher = Dispatchers.Main,
            customBlobExecutor = null,
            downloadScope = PublicDownloadOwner.scope,
            legacyStoragePermissionRequester = legacyStoragePermissionRequester,
        )

        companion object {
            const val BRIDGE_NAME = "NativeAlphaDownload"
            internal const val MAX_BLOB_BYTES = 200L * 1024L * 1024L
            private const val MAX_PDF_VIEWER_BYTES = 100L * 1024L * 1024L
            private const val MAX_REDIRECTS = 10
            private const val CONNECT_TIMEOUT_MS = 15_000
            private const val READ_TIMEOUT_MS = 30_000
            private const val INITIAL_BLOB_TIMEOUT_MS = 10_000L
            private const val CHUNK_WATCHDOG_TIMEOUT_MS = 30_000L
            private const val STALE_STAGE_AGE_MS = 60L * 60L * 1000L
            private const val DOWNLOAD_STAGE_SUBDIR = "webview_downloads"
            private const val MAX_UNIQUE_FILENAME_ATTEMPTS = 10_000
            private val LEGACY_DOWNLOAD_PUBLISH_LOCK = Any()

            private fun defaultLegacyStoragePermissionChecker(appContext: Context): () -> Boolean =
                {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        true
                    } else {
                        ContextCompat.checkSelfPermission(
                            appContext,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        ) == PackageManager.PERMISSION_GRANTED &&
                            ContextCompat.checkSelfPermission(
                                appContext,
                                Manifest.permission.READ_EXTERNAL_STORAGE,
                            ) == PackageManager.PERMISSION_GRANTED
                    }
                }

            @VisibleForTesting
            internal val BLOB_HOOK_SCRIPT =
                """
                (function() {
                  if (window.__nativeAlphaDownloadHooked) return;
                  window.__nativeAlphaDownloadHooked = true;
                  var MAX_ENTRIES = 16;
                  var blobMap = new Map();
                  var revokeTimers = new Map();
                  var downloadNames = new Map();

                  function putBounded(map, key, value) {
                    if (map.has(key)) {
                      map.delete(key);
                    }
                    map.set(key, value);
                    while (map.size > MAX_ENTRIES) {
                      var oldest = map.keys().next().value;
                      map.delete(oldest);
                    }
                  }

                  if (typeof URL !== 'undefined' && typeof URL.createObjectURL === 'function' && typeof URL.revokeObjectURL === 'function') {
                    var origCreateObjectURL = URL.createObjectURL.bind(URL);
                    var origRevokeObjectURL = URL.revokeObjectURL.bind(URL);

                    URL.createObjectURL = function(obj) {
                      var url = origCreateObjectURL(obj);
                      try {
                        if (typeof Blob !== 'undefined' && obj instanceof Blob) {
                          putBounded(blobMap, url, { blob: obj, revokedAt: 0 });
                        }
                      } catch (_) {}
                      return url;
                    };

                    URL.revokeObjectURL = function(url) {
                      if (blobMap.has(url)) {
                        var entry = blobMap.get(url);
                        if (entry && !entry.revokedAt) {
                          entry.revokedAt = Date.now();
                        }
                        if (!revokeTimers.has(url)) {
                          if (revokeTimers.size >= MAX_ENTRIES) {
                            var oldestUrl = revokeTimers.keys().next().value;
                            var oldTimer = revokeTimers.get(oldestUrl);
                            if (oldTimer) clearTimeout(oldTimer);
                            revokeTimers.delete(oldestUrl);
                            try { origRevokeObjectURL(oldestUrl); } catch (_) {}
                          }
                          var timer = setTimeout(function() {
                            revokeTimers.delete(url);
                            try { origRevokeObjectURL(url); } catch (_) {}
                          }, 15000);
                          revokeTimers.set(url, timer);
                        }
                        setTimeout(function() {
                          var cur = blobMap.get(url);
                          if (cur && cur.revokedAt) {
                            blobMap.delete(url);
                          }
                        }, 30000);
                        return;
                      }
                      return origRevokeObjectURL(url);
                    };
                  }

                  function captureAnchorDownload(el) {
                    try {
                      if (!el || typeof el.getAttribute !== 'function') return;
                      var href = el.href || el.getAttribute('href');
                      var dl = el.download || el.getAttribute('download');
                      if (href && dl && (href.indexOf('blob:') === 0 || href.indexOf('data:') === 0)) {
                        putBounded(downloadNames, href, dl);
                      }
                    } catch (_) {}
                  }

                  if (typeof document !== 'undefined' && typeof document.addEventListener === 'function') {
                    document.addEventListener('click', function(e) {
                      try {
                        var target = e.target && e.target.closest ? e.target.closest('a[download]') : null;
                        if (target) captureAnchorDownload(target);
                      } catch (_) {}
                    }, true);
                  }

                  if (typeof HTMLAnchorElement !== 'undefined' && HTMLAnchorElement.prototype && HTMLAnchorElement.prototype.click) {
                    var origAnchorClick = HTMLAnchorElement.prototype.click;
                    HTMLAnchorElement.prototype.click = function() {
                      captureAnchorDownload(this);
                      return origAnchorClick.apply(this, arguments);
                    };
                  }

                  function extractBlobOrigin(blobUrl) {
                    try {
                      if (typeof blobUrl !== 'string' || blobUrl.indexOf('blob:') !== 0) return null;
                      var u = new URL(blobUrl.slice(5));
                      return (u.origin && u.origin !== 'null') ? u.origin : null;
                    } catch (_) {
                      return null;
                    }
                  }

                  function streamBlob(transferId, blobUrl, blob) {
                    try {
                      var bridge = window.NativeAlphaDownload;
                      if (!bridge) return;
                      var MAX_BLOB_BYTES = $MAX_BLOB_BYTES;
                      function cleanupEntry() {
                        var entry = blobMap.get(blobUrl);
                        if (entry && entry.revokedAt) {
                          blobMap.delete(blobUrl);
                        }
                      }
                      var suggestedName = downloadNames.get(blobUrl) || '';
                      if (downloadNames.has(blobUrl)) downloadNames.delete(blobUrl);
                      var mime = (blob && blob.type) ? String(blob.type) : '';
                      var totalSize = (blob && typeof blob.size === 'number' && isFinite(blob.size) && blob.size >= 0) ? blob.size : -1;
                      if (totalSize > MAX_BLOB_BYTES) {
                        cleanupEntry();
                        bridge.onBlobError(transferId, 'Blob size exceeds limit');
                        return;
                      }
                      var accepted = bridge.onBlobStart(transferId, mime, suggestedName, totalSize);
                      if (accepted === false) {
                        cleanupEntry();
                        return;
                      }

                      var CHUNK_SIZE = 786432;
                      var offset = 0;
                      var chunkIndex = 0;

                      function nextChunk() {
                        try {
                          if (!blob || offset >= blob.size) {
                            cleanupEntry();
                            bridge.onBlobComplete(transferId);
                            return;
                          }
                          var slice = blob.slice(offset, Math.min(offset + CHUNK_SIZE, blob.size));
                          offset += slice.size;
                          var reader = new FileReader();
                          reader.onload = function() {
                            try {
                              var dataUrl = String(reader.result || '');
                              var commaIdx = dataUrl.indexOf(',');
                              var b64 = commaIdx >= 0 ? dataUrl.slice(commaIdx + 1) : '';
                              var chunkAccepted = bridge.onBlobChunk(transferId, chunkIndex++, b64);
                              if (chunkAccepted === false) {
                                cleanupEntry();
                                return;
                              }
                              nextChunk();
                            } catch (err) {
                              cleanupEntry();
                              bridge.onBlobError(transferId, String(err));
                            }
                          };
                          reader.onerror = function() {
                            cleanupEntry();
                            bridge.onBlobError(transferId, String(reader.error || 'FileReader error'));
                          };
                          reader.readAsDataURL(slice);
                        } catch (err) {
                          cleanupEntry();
                          bridge.onBlobError(transferId, String(err));
                        }
                      }
                      nextChunk();
                    } catch (err) {
                      if (window.NativeAlphaDownload) {
                        window.NativeAlphaDownload.onBlobError(transferId, String(err));
                      }
                    }
                  }

                  function handleBlobFetchRequest(transferId, blobUrl, allowFrameForward) {
                    var entry = blobMap.get(blobUrl);
                    if (entry && entry.blob) {
                      streamBlob(transferId, blobUrl, entry.blob);
                      return;
                    }
                    var targetOrigin = extractBlobOrigin(blobUrl);
                    var currentOrigin = (typeof location !== 'undefined' && location.origin) ? location.origin : null;
                    if (!targetOrigin || targetOrigin === currentOrigin) {
                      fetch(blobUrl)
                        .then(function(resp) {
                          if (!resp.ok) throw new Error('HTTP ' + resp.status);
                          return resp.blob();
                        })
                        .then(function(blob) {
                          streamBlob(transferId, blobUrl, blob);
                        })
                        .catch(function(err) {
                          if (allowFrameForward && typeof window.frames !== 'undefined' && window.frames.length > 0 && targetOrigin) {
                            for (var i = 0; i < window.frames.length; i++) {
                              try {
                                window.frames[i].postMessage({ __naBlobFetch: true, transferId: transferId, blobUrl: blobUrl }, targetOrigin);
                              } catch (_) {}
                            }
                          } else if (window === window.top && window.NativeAlphaDownload) {
                            window.NativeAlphaDownload.onBlobError(transferId, String(err));
                          }
                        });
                      return;
                    }
                    if (allowFrameForward && typeof window.frames !== 'undefined' && window.frames.length > 0) {
                      for (var i = 0; i < window.frames.length; i++) {
                        try {
                          window.frames[i].postMessage({ __naBlobFetch: true, transferId: transferId, blobUrl: blobUrl }, targetOrigin);
                        } catch (_) {}
                      }
                    } else if (window === window.top && window.NativeAlphaDownload) {
                      window.NativeAlphaDownload.onBlobError(transferId, 'Cross-origin blob source frame not found');
                    }
                  }

                  if (typeof window.addEventListener === 'function') {
                    window.addEventListener('message', function(e) {
                      var data = e && e.data;
                      if (!data || data.__naBlobFetch !== true || !data.transferId || !data.blobUrl) return;
                      handleBlobFetchRequest(String(data.transferId), String(data.blobUrl), true);
                    });
                  }

                  window.__nativeAlphaFetchBlob = function(transferId, blobUrl) {
                    handleBlobFetchRequest(String(transferId), String(blobUrl), true);
                  };
                })();
                """.trimIndent()

            @VisibleForTesting
            internal fun parseDataUri(
                dataUrl: String,
                maxBytes: Long = MAX_BLOB_BYTES,
            ): ParsedDataUri {
                if (!dataUrl.startsWith("data:", ignoreCase = true)) {
                    throw IllegalArgumentException("Not a data URI")
                }
                val commaIdx = dataUrl.indexOf(',')
                if (commaIdx < 0) {
                    throw IllegalArgumentException("Invalid data URI: missing comma separator")
                }

                val metadata = dataUrl.substring(5, commaIdx)
                val payload = dataUrl.substring(commaIdx + 1)

                val metaParts = metadata.split(';').map { it.trim() }.filter { it.isNotEmpty() }
                var isBase64 = false
                var rawMime = "text/plain"
                for (part in metaParts) {
                    if (part.equals("base64", ignoreCase = true)) {
                        isBase64 = true
                    } else if (part.contains('/')) {
                        rawMime = part
                    }
                }
                val normalizedMime = Utility.normalizeMimeType(rawMime).ifEmpty { "text/plain" }

                val bytes =
                    if (isBase64) {
                        val cleaned =
                            if (payload.indexOf('%') >= 0) {
                                Utility.decodePercentEncoded(payload, StandardCharsets.UTF_8)
                            } else {
                                payload
                            }
                        val estimatedMaxBytes = (cleaned.length.toLong() * 3L) / 4L
                        if (estimatedMaxBytes > maxBytes + 4L) {
                            throw IOException("Data URI exceeds maximum allowed size of $maxBytes bytes")
                        }
                        val decoded = Base64.decode(cleaned, Base64.DEFAULT)
                        if (decoded.size.toLong() > maxBytes) {
                            throw IOException("Data URI exceeds maximum allowed size of $maxBytes bytes")
                        }
                        decoded
                    } else {
                        percentDecodeToBytes(payload, maxBytes)
                    }

                return ParsedDataUri(mimeType = normalizedMime, bytes = bytes)
            }

            private fun hexDigitValue(c: Char): Int =
                when (c) {
                    in '0'..'9' -> c - '0'
                    in 'a'..'f' -> c - 'a' + 10
                    in 'A'..'F' -> c - 'A' + 10
                    else -> -1
                }

            private fun percentDecodeToBytes(
                input: String,
                maxBytes: Long,
            ): ByteArray {
                val out = ByteArrayOutputStream(minOf(input.length, 4096))
                var i = 0
                val len = input.length
                while (i < len) {
                    val ch = input[i]
                    if (ch == '%' && i + 2 < len) {
                        val hi = hexDigitValue(input[i + 1])
                        val lo = hexDigitValue(input[i + 2])
                        if (hi >= 0 && lo >= 0) {
                            if (out.size().toLong() + 1L > maxBytes) {
                                throw IOException("Data URI exceeds maximum allowed size of $maxBytes bytes")
                            }
                            out.write((hi shl 4) or lo)
                            i += 3
                            continue
                        }
                    }
                    if (ch.code < 0x80) {
                        if (out.size().toLong() + 1L > maxBytes) {
                            throw IOException("Data URI exceeds maximum allowed size of $maxBytes bytes")
                        }
                        out.write(ch.code)
                        i++
                    } else {
                        val codePoint = Character.codePointAt(input, i)
                        val utf8 = String(intArrayOf(codePoint), 0, 1).toByteArray(StandardCharsets.UTF_8)
                        if (out.size().toLong() + utf8.size.toLong() > maxBytes) {
                            throw IOException("Data URI exceeds maximum allowed size of $maxBytes bytes")
                        }
                        out.write(utf8)
                        i += Character.charCount(codePoint)
                    }
                }
                return out.toByteArray()
            }

            @VisibleForTesting
            internal fun computeSafeReferer(
                pageUrl: String?,
                targetUrl: String,
            ): String? {
                if (pageUrl.isNullOrBlank()) return null
                return try {
                    val page = URL(pageUrl)
                    val target = URL(targetUrl)
                    val pageScheme = page.protocol.lowercase(Locale.ROOT)
                    val targetScheme = target.protocol.lowercase(Locale.ROOT)
                    if (pageScheme != "http" && pageScheme != "https") return null
                    if (pageScheme == "https" && targetScheme == "http") return null

                    if (PdfDownloader.isSameOrigin(pageUrl, targetUrl)) {
                        pageUrl.substringBefore('#')
                    } else {
                        val portSuffix =
                            if (page.port != -1 && page.port != page.defaultPort) {
                                ":${page.port}"
                            } else {
                                ""
                            }
                        "$pageScheme://${page.host}$portSuffix/"
                    }
                } catch (_: Exception) {
                    null
                }
            }

            @VisibleForTesting
            internal fun chooseEffectiveMime(
                primaryMime: String?,
                fallbackMime: String?,
            ): String {
                val primary = Utility.normalizeMimeType(primaryMime)
                val fallback = Utility.normalizeMimeType(fallbackMime)
                return when {
                    primary.isNotEmpty() && primary != "application/octet-stream" -> primary
                    fallback.isNotEmpty() && fallback != "application/octet-stream" -> fallback
                    primary.isNotEmpty() -> primary
                    else -> fallback
                }
            }

            @JvmStatic
            fun isPdfDownload(
                url: String?,
                fileName: String?,
                mimeType: String?,
            ): Boolean {
                val cleanMime = Utility.normalizeMimeType(mimeType)
                if (cleanMime == "application/pdf") return true
                if (cleanMime.isNotEmpty() && cleanMime != "application/octet-stream") {
                    return false
                }
                if (!fileName.isNullOrBlank()) {
                    val lowerName = fileName.lowercase(Locale.ROOT)
                    if (lowerName.endsWith(".pdf")) return true
                    val lastDot = lowerName.lastIndexOf('.')
                    if (lastDot > 0 && lastDot < lowerName.length - 1) {
                        val ext = lowerName.substring(lastDot + 1)
                        if (ext != "bin") {
                            return false
                        }
                    }
                }
                if (url != null) {
                    val lower = url.lowercase(Locale.ROOT)
                    if ((lower.startsWith("http://") || lower.startsWith("https://")) &&
                        lower.substringBefore('?').substringBefore('#').endsWith(".pdf")
                    ) {
                        return true
                    }
                }
                return false
            }
        }

        internal data class ParsedDataUri(
            val mimeType: String,
            val bytes: ByteArray,
        )

        private data class PendingBlobTransfer(
            val transferId: String,
            val blobUrl: String,
            val contentDisposition: String?,
            val initialMimeType: String?,
            val useBuiltinPdfViewer: Boolean,
            val webAppId: Int,
            val allowHttp: Boolean,
            val tempFile: File,
            val startAccepted: AtomicBoolean = AtomicBoolean(false),
            val customOutputStreamFactory: ((File) -> OutputStream)? = null,
            var started: Boolean = false,
            var blobMimeType: String? = null,
            var suggestedName: String? = null,
            var declaredTotalSize: Long? = null,
            var expectedChunkIndex: Int = 0,
            var bytesWritten: Long = 0L,
            var outputStream: OutputStream? = null,
            var watchdogJob: Job? = null,
        )

        private val activityRef = WeakReference(activity)
        private val appContext: Context = activity.applicationContext ?: activity
        private val disposed = AtomicBoolean(false)
        private val activityScope = CoroutineScope(SupervisorJob() + ioDispatcher)
        private val activityBoundConnectionsLock = Any()
        private val activityBoundConnections = mutableSetOf<HttpURLConnection>()

        private fun trackActivityBoundConnection(conn: HttpURLConnection): Boolean =
            synchronized(activityBoundConnectionsLock) {
                if (disposed.get()) {
                    false
                } else {
                    activityBoundConnections.add(conn)
                    true
                }
            }

        private fun untrackActivityBoundConnection(conn: HttpURLConnection): Boolean =
            synchronized(activityBoundConnectionsLock) {
                activityBoundConnections.remove(conn)
            }

        @Volatile
        private var permissionRequester: LegacyStoragePermissionRequester? = legacyStoragePermissionRequester
        private val activeTransfers = ConcurrentHashMap<String, PendingBlobTransfer>()
        private val ownedBlobExecutor: ExecutorService? =
            if (customBlobExecutor == null) {
                Executors.newSingleThreadExecutor { r ->
                    Thread(r, "na-blob-download-io").apply { isDaemon = true }
                }
            } else {
                null
            }
        private val blobExecutor: Executor = customBlobExecutor ?: ownedBlobExecutor!!

        @VisibleForTesting
        internal val jsBridge = NativeAlphaDownloadBridge()

        @Volatile
        private var jsBridgeAttached = false

        @Volatile
        private var documentStartHookInstalled = false

        @Volatile
        private var documentStartScriptHandler: ScriptHandler? = null

        fun attachToWebView(
            webView: WebView,
            jsEnabled: Boolean,
        ) {
            if (disposed.get() || !jsEnabled) return
            try {
                webView.addJavascriptInterface(jsBridge, BRIDGE_NAME)
                jsBridgeAttached = true
            } catch (e: Throwable) {
                jsBridgeAttached = false
                Timber.w(e, "Failed to attach download JavaScript interface")
            }

            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    documentStartScriptHandler =
                        WebViewCompat.addDocumentStartJavaScript(webView, BLOB_HOOK_SCRIPT, setOf("*"))
                    documentStartHookInstalled = true
                }
            } catch (e: Throwable) {
                Timber.w(e, "Failed to install document-start blob download hook")
                documentStartHookInstalled = false
            }
        }

        fun ensureBlobHookInjected(webView: WebView?) {
            if (disposed.get() || webView == null || documentStartHookInstalled) return
            try {
                webView.evaluateJavascript(BLOB_HOOK_SCRIPT, null)
            } catch (e: Throwable) {
                Timber.w(e, "Failed to inject fallback blob download hook")
            }
        }

        fun startDownload(
            webView: WebView?,
            url: String?,
            pageUrl: String?,
            userAgent: String?,
            contentDisposition: String?,
            mimeType: String?,
            allowCookies: Boolean,
            allowHttp: Boolean,
            useBuiltinPdfViewer: Boolean,
            webAppId: Int,
        ) {
            if (disposed.get() || url.isNullOrBlank()) {
                notifyFailure()
                return
            }

            val effectiveUserAgent =
                userAgent?.takeIf { it.isNotBlank() }
                    ?: try {
                        webView?.settings?.userAgentString
                    } catch (_: Throwable) {
                        null
                    }

            val lowerUrl = url.trim().lowercase(Locale.ROOT)
            when {
                lowerUrl.startsWith("blob:") -> {
                    startBlobDownload(
                        webView = webView,
                        blobUrl = url,
                        contentDisposition = contentDisposition,
                        mimeType = mimeType,
                        useBuiltinPdfViewer = useBuiltinPdfViewer,
                        webAppId = webAppId,
                        allowHttp = allowHttp,
                    )
                }

                lowerUrl.startsWith("data:") -> {
                    startDataUriDownload(
                        dataUrl = url,
                        contentDisposition = contentDisposition,
                        mimeType = mimeType,
                        useBuiltinPdfViewer = useBuiltinPdfViewer,
                        webAppId = webAppId,
                        allowHttp = allowHttp,
                    )
                }

                lowerUrl.startsWith("http://") || lowerUrl.startsWith("https://") -> {
                    startHttpDownload(
                        urlStr = url,
                        pageUrl = pageUrl,
                        userAgent = effectiveUserAgent,
                        contentDisposition = contentDisposition,
                        mimeType = mimeType,
                        allowCookies = allowCookies,
                        allowHttp = allowHttp,
                        useBuiltinPdfViewer = useBuiltinPdfViewer,
                        webAppId = webAppId,
                    )
                }

                else -> {
                    Timber.w("Unsupported download URL scheme: %s", lowerUrl.substringBefore(':'))
                    notifyFailure()
                }
            }
        }

        private fun startBlobDownload(
            webView: WebView?,
            blobUrl: String,
            contentDisposition: String?,
            mimeType: String?,
            useBuiltinPdfViewer: Boolean,
            webAppId: Int,
            allowHttp: Boolean,
        ) {
            if (webView == null || !jsBridgeAttached) {
                notifyFailure()
                return
            }

            notifyStarted()
            val transferId = UUID.randomUUID().toString()
            val stageDir = getStageDir()
            pruneStaleStageFiles(stageDir)
            val tempFile = File(stageDir, "$transferId.tmp")

            val transfer =
                PendingBlobTransfer(
                    transferId = transferId,
                    blobUrl = blobUrl,
                    contentDisposition = contentDisposition,
                    initialMimeType = mimeType,
                    useBuiltinPdfViewer = useBuiltinPdfViewer,
                    webAppId = webAppId,
                    allowHttp = allowHttp,
                    tempFile = tempFile,
                )
            activeTransfers[transferId] = transfer
            resetWatchdog(transfer, INITIAL_BLOB_TIMEOUT_MS)

            val quotedId = JSONObject.quote(transferId)
            val quotedUrl = JSONObject.quote(blobUrl)
            val script =
                """
                (function() {
                  if (!window.__nativeAlphaFetchBlob) {
                    $BLOB_HOOK_SCRIPT
                  }
                  if (window.__nativeAlphaFetchBlob) {
                    window.__nativeAlphaFetchBlob($quotedId, $quotedUrl);
                  } else if (window.NativeAlphaDownload) {
                    window.NativeAlphaDownload.onBlobError($quotedId, 'Blob hook unavailable');
                  }
                })();
                """.trimIndent()

            activityScope.launch(mainDispatcher) {
                if (disposed.get()) {
                    abortBlobTransfer(transferId, "Helper disposed", notifyUser = false)
                    return@launch
                }
                try {
                    webView.evaluateJavascript(script, null)
                } catch (e: Throwable) {
                    Timber.w(e, "Failed to evaluate blob download script")
                    abortBlobTransfer(transferId, e.message ?: "JS evaluation failed", notifyUser = true)
                }
            }
        }

        private fun startDataUriDownload(
            dataUrl: String,
            contentDisposition: String?,
            mimeType: String?,
            useBuiltinPdfViewer: Boolean,
            webAppId: Int,
            allowHttp: Boolean,
        ) {
            notifyStarted()
            downloadScope.launch(ioDispatcher) {
                val stageDir = getStageDir()
                pruneStaleStageFiles(stageDir)
                val tempFile = File(stageDir, "${UUID.randomUUID()}.tmp")
                try {
                    val parsed = parseDataUri(dataUrl)
                    val effectiveMime = chooseEffectiveMime(parsed.mimeType, mimeType)
                    val fileName = Utility.getFileNameFromDownload(dataUrl, contentDisposition, effectiveMime)
                    val isPdf = isPdfDownload(dataUrl, fileName, effectiveMime)
                    val finalMime = resolveFinalMimeType(fileName, effectiveMime, isPdf)

                    if (isPdf && useBuiltinPdfViewer && parsed.bytes.size.toLong() > MAX_PDF_VIEWER_BYTES) {
                        throw IOException("PDF exceeds maximum allowed size of $MAX_PDF_VIEWER_BYTES bytes")
                    }

                    FileOutputStream(tempFile).use { out ->
                        out.write(parsed.bytes)
                        out.flush()
                    }
                    finalizeStagedTempFile(
                        tempFile = tempFile,
                        fileName = fileName,
                        mimeType = finalMime,
                        isPdf = isPdf,
                        useBuiltinPdfViewer = useBuiltinPdfViewer,
                        webAppId = webAppId,
                        allowHttp = allowHttp,
                    )
                } catch (e: Exception) {
                    WebViewFileChooserHelper.deleteQuietly(tempFile)
                    Timber.w(e, "Failed to save data URI download")
                    notifyFailure()
                }
            }
        }

        private fun startHttpDownload(
            urlStr: String,
            pageUrl: String?,
            userAgent: String?,
            contentDisposition: String?,
            mimeType: String?,
            allowCookies: Boolean,
            allowHttp: Boolean,
            useBuiltinPdfViewer: Boolean,
            webAppId: Int,
        ) {
            notifyStarted()
            downloadScope.launch(ioDispatcher) {
                try {
                    downloadHttpInProcess(
                        urlStr = urlStr,
                        pageUrl = pageUrl,
                        userAgent = userAgent,
                        contentDisposition = contentDisposition,
                        mimeType = mimeType,
                        allowCookies = allowCookies,
                        allowHttp = allowHttp,
                        useBuiltinPdfViewer = useBuiltinPdfViewer,
                        webAppId = webAppId,
                    )
                } catch (e: Exception) {
                    Timber.w(e, "In-process HTTP download failed for %s", urlStr)
                    notifyFailure()
                }
            }
        }

        @VisibleForTesting
        internal suspend fun downloadHttpInProcess(
            urlStr: String,
            pageUrl: String?,
            userAgent: String?,
            contentDisposition: String?,
            mimeType: String?,
            allowCookies: Boolean,
            allowHttp: Boolean,
            useBuiltinPdfViewer: Boolean,
            webAppId: Int,
        ) = withContext(ioDispatcher) {
            if (!allowHttp && urlStr.trim().startsWith("http://", ignoreCase = true)) {
                throw IOException("Insecure HTTP disallowed by Web App policy")
            }

            val requiresActivityBeforeHeaders = !useMediaStore && !hasLegacyStoragePermission()
            if (requiresActivityBeforeHeaders && disposed.get()) {
                return@withContext
            }

            var currentUrl = urlStr.trim()
            var connection: HttpURLConnection? = null
            var trackedAsActivityBound = false
            var redirectCount = 0

            try {
                while (redirectCount < MAX_REDIRECTS) {
                    val parsedUrl = URL(currentUrl)
                    val protocol = parsedUrl.protocol.lowercase(Locale.ROOT)
                    if (protocol != "http" && protocol != "https") {
                        throw IOException("Unsupported redirect scheme: $protocol")
                    }
                    if (!allowHttp && protocol == "http") {
                        throw IOException("Redirect to insecure HTTP disallowed by Web App policy: $currentUrl")
                    }

                    val conn =
                        connectionOpener(parsedUrl).apply {
                            connectTimeout = CONNECT_TIMEOUT_MS
                            readTimeout = READ_TIMEOUT_MS
                            instanceFollowRedirects = false
                            requestMethod = "GET"

                            if (!userAgent.isNullOrBlank()) {
                                setRequestProperty("User-Agent", userAgent)
                            }
                            computeSafeReferer(pageUrl, currentUrl)?.let { referer ->
                                setRequestProperty("Referer", referer)
                            }
                            if (allowCookies) {
                                val cookie = cookieProvider(currentUrl)
                                if (!cookie.isNullOrBlank()) {
                                    setRequestProperty("Cookie", cookie)
                                }
                            }
                        }
                    connection = conn
                    if (requiresActivityBeforeHeaders) {
                        if (!trackActivityBoundConnection(conn)) {
                            return@withContext
                        }
                        trackedAsActivityBound = true
                    }

                    val responseCode =
                        try {
                            conn.responseCode
                        } catch (e: Exception) {
                            if (requiresActivityBeforeHeaders && disposed.get()) {
                                return@withContext
                            }
                            throw e
                        }
                    if (allowCookies) {
                        propagateSetCookies(currentUrl, conn)
                    }

                    if (responseCode in 300..399) {
                        val location = conn.getHeaderField("Location")
                        if (location.isNullOrBlank()) {
                            throw IOException("Redirect without Location header (HTTP $responseCode)")
                        }
                        val nextUrl =
                            if (location.startsWith("http://", ignoreCase = true) ||
                                location.startsWith("https://", ignoreCase = true)
                            ) {
                                location
                            } else {
                                URL(parsedUrl, location).toString()
                            }
                        if (trackedAsActivityBound) {
                            untrackActivityBoundConnection(conn)
                            trackedAsActivityBound = false
                        }
                        conn.disconnect()
                        connection = null
                        currentUrl = nextUrl
                        redirectCount++
                    } else if (responseCode in 200..299) {
                        break
                    } else {
                        throw IOException("HTTP error response code: $responseCode")
                    }
                }

                if (redirectCount >= MAX_REDIRECTS || connection == null) {
                    throw IOException("Too many redirects: $redirectCount")
                }

                val conn = connection
                val responseDisposition = conn.getHeaderField("Content-Disposition")
                val effectiveDisposition =
                    if (!responseDisposition.isNullOrBlank()) responseDisposition else contentDisposition
                val responseMime = Utility.normalizeMimeType(conn.getHeaderField("Content-Type"))
                val effectiveMime = chooseEffectiveMime(responseMime, mimeType)
                val resolvedFileName =
                    Utility.getFileNameFromDownload(currentUrl, effectiveDisposition, effectiveMime)
                val isPdf = isPdfDownload(currentUrl, resolvedFileName, effectiveMime)
                val finalMime = resolveFinalMimeType(resolvedFileName, effectiveMime, isPdf)

                if (isPdf && useBuiltinPdfViewer) {
                    if (!trackActivityBoundConnection(conn)) {
                        return@withContext
                    }
                    trackedAsActivityBound = true
                    val stageDir = getStageDir()
                    pruneStaleStageFiles(stageDir)
                    val stagedPdf = createUniqueStagedPdfFile(stageDir, resolvedFileName)
                    val tempFile = File(stageDir, "${UUID.randomUUID()}.tmp")
                    try {
                        if (disposed.get()) {
                            return@withContext
                        }
                        conn.inputStream.use { input ->
                            FileOutputStream(tempFile).use { output ->
                                copyStream(input, output, MAX_PDF_VIEWER_BYTES) { disposed.get() }
                            }
                        }
                        if (disposed.get()) {
                            WebViewFileChooserHelper.deleteQuietly(tempFile)
                            WebViewFileChooserHelper.deleteQuietly(stagedPdf)
                            return@withContext
                        }
                        if (!tempFile.renameTo(stagedPdf)) {
                            tempFile.copyTo(stagedPdf, overwrite = true)
                            WebViewFileChooserHelper.deleteQuietly(tempFile)
                        }
                        openInPdfViewer(stagedPdf, resolvedFileName, webAppId, allowHttp)
                    } catch (e: Exception) {
                        WebViewFileChooserHelper.deleteQuietly(tempFile)
                        WebViewFileChooserHelper.deleteQuietly(stagedPdf)
                        if (disposed.get()) {
                            return@withContext
                        }
                        throw e
                    } finally {
                        if (trackedAsActivityBound) {
                            untrackActivityBoundConnection(conn)
                            trackedAsActivityBound = false
                        }
                    }
                } else {
                    if (!useMediaStore && !hasLegacyStoragePermission()) {
                        if (!trackActivityBoundConnection(conn)) {
                            return@withContext
                        }
                        trackedAsActivityBound = true
                        val requester = permissionRequester
                        if (disposed.get() || requester == null) {
                            if (disposed.get()) {
                                return@withContext
                            }
                            throw IOException("Storage permission required to save download to public Downloads")
                        }
                        val stageDir = getStageDir()
                        pruneStaleStageFiles(stageDir)
                        val stagedTempFile = File(stageDir, "${UUID.randomUUID()}.tmp")
                        try {
                            if (disposed.get()) {
                                return@withContext
                            }
                            conn.inputStream.use { input ->
                                FileOutputStream(stagedTempFile).use { output ->
                                    copyStream(input, output, Long.MAX_VALUE) { disposed.get() }
                                }
                            }
                        } catch (e: Exception) {
                            WebViewFileChooserHelper.deleteQuietly(stagedTempFile)
                            if (disposed.get()) {
                                return@withContext
                            }
                            throw e
                        } finally {
                            if (trackedAsActivityBound) {
                                untrackActivityBoundConnection(conn)
                                trackedAsActivityBound = false
                            }
                            conn.disconnect()
                            connection = null
                        }
                        if (disposed.get()) {
                            WebViewFileChooserHelper.deleteQuietly(stagedTempFile)
                            return@withContext
                        }
                        requestLegacyStoragePermissionAndPublishStagedFile(
                            tempFile = stagedTempFile,
                            fileName = resolvedFileName,
                            mimeType = finalMime,
                            maxBytes = Long.MAX_VALUE,
                        )
                        return@withContext
                    }

                    if (trackedAsActivityBound) {
                        val released = untrackActivityBoundConnection(conn)
                        trackedAsActivityBound = false
                        if (!released) {
                            // dispose() already snapshotted this connection for cancellation before
                            // the response became an authorized public save.
                            return@withContext
                        }
                    }
                    val savedUri =
                        conn.inputStream.use { input ->
                            saveInputStreamToPublicDownloads(
                                fileName = resolvedFileName,
                                mimeType = finalMime,
                                input = input,
                                maxBytes = Long.MAX_VALUE,
                            )
                        }
                    notifySuccess(resolvedFileName, finalMime, savedUri)
                }
            } finally {
                connection?.let {
                    if (trackedAsActivityBound) {
                        untrackActivityBoundConnection(it)
                        trackedAsActivityBound = false
                    }
                    it.disconnect()
                }
            }
        }

        private fun propagateSetCookies(
            url: String,
            conn: HttpURLConnection,
        ) {
            try {
                val headers = conn.headerFields ?: return
                for ((key, values) in headers) {
                    if (key != null && key.equals("Set-Cookie", ignoreCase = true) && values != null) {
                        for (cookie in values) {
                            if (!cookie.isNullOrBlank()) {
                                cookieSetter(url, cookie)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Best effort cookie propagation
            }
        }

        private fun resetWatchdog(
            transfer: PendingBlobTransfer,
            timeoutMs: Long,
        ) {
            transfer.watchdogJob?.cancel()
            transfer.watchdogJob =
                activityScope.launch {
                    delay(timeoutMs)
                    if (activeTransfers.containsKey(transfer.transferId)) {
                        try {
                            blobExecutor.execute {
                                abortBlobTransfer(
                                    transfer.transferId,
                                    "Blob transfer timed out after ${timeoutMs}ms",
                                    notifyUser = true,
                                )
                            }
                        } catch (_: Exception) {
                            abortBlobTransfer(
                                transfer.transferId,
                                "Blob transfer timed out after ${timeoutMs}ms",
                                notifyUser = true,
                            )
                        }
                    }
                }
        }

        private fun abortBlobTransfer(
            transferId: String,
            reason: String,
            notifyUser: Boolean,
        ) {
            val transfer = activeTransfers.remove(transferId) ?: return
            synchronized(transfer) {
                transfer.watchdogJob?.cancel()
                try {
                    transfer.outputStream?.close()
                } catch (_: Exception) {
                    // Best effort close
                }
                transfer.outputStream = null
                WebViewFileChooserHelper.deleteQuietly(transfer.tempFile)
            }
            Timber.w("Aborted blob download (%s): %s", transferId, reason)
            if (notifyUser) {
                notifyFailure()
            }
        }

        private fun createUniqueStagedPdfFile(
            stageDir: File,
            fileName: String,
        ): File = File(stageDir, "${UUID.randomUUID()}_$fileName")

        private fun requestLegacyStoragePermissionAndPublishStagedFile(
            tempFile: File,
            fileName: String,
            mimeType: String,
            maxBytes: Long,
        ) {
            downloadScope.launch(mainDispatcher) {
                val settled = AtomicBoolean(false)
                val handleGranted =
                    Runnable {
                        if (!settled.compareAndSet(false, true)) return@Runnable
                        downloadScope.launch(ioDispatcher) {
                            try {
                                if (!hasLegacyStoragePermission()) {
                                    throw IOException("Storage permission required to save download to public Downloads")
                                }
                                val savedUri =
                                    publishStagedFileToPublicDownloads(
                                        stagedFile = tempFile,
                                        fileName = fileName,
                                        mimeType = mimeType,
                                        maxBytes = maxBytes,
                                    )
                                notifySuccess(fileName, mimeType, savedUri)
                            } catch (e: Exception) {
                                Timber.w(e, "Failed to save download after storage permission grant")
                                notifyFailure()
                            } finally {
                                WebViewFileChooserHelper.deleteQuietly(tempFile)
                            }
                        }
                    }
                val handleDenied =
                    Runnable {
                        if (!settled.compareAndSet(false, true)) return@Runnable
                        WebViewFileChooserHelper.deleteQuietly(tempFile)
                        notifyFailure()
                    }
                val activeRequester = permissionRequester
                if (disposed.get() || activeRequester == null) {
                    handleDenied.run()
                    return@launch
                }
                try {
                    activeRequester.requestPermission(handleGranted, handleDenied)
                } catch (e: Exception) {
                    Timber.w(e, "Failed to request legacy storage permission")
                    handleDenied.run()
                }
            }
        }

        private suspend fun finalizeStagedTempFile(
            tempFile: File,
            fileName: String,
            mimeType: String,
            isPdf: Boolean,
            useBuiltinPdfViewer: Boolean,
            webAppId: Int,
            allowHttp: Boolean,
        ) = withContext(ioDispatcher) {
            if (isPdf && useBuiltinPdfViewer) {
                if (disposed.get()) {
                    WebViewFileChooserHelper.deleteQuietly(tempFile)
                    return@withContext
                }
                val stageDir = getStageDir()
                val stagedPdf = createUniqueStagedPdfFile(stageDir, fileName)
                if (!tempFile.renameTo(stagedPdf)) {
                    tempFile.copyTo(stagedPdf, overwrite = true)
                    WebViewFileChooserHelper.deleteQuietly(tempFile)
                }
                openInPdfViewer(stagedPdf, fileName, webAppId, allowHttp)
            } else {
                if (!useMediaStore && !hasLegacyStoragePermission()) {
                    if (disposed.get() || permissionRequester == null) {
                        WebViewFileChooserHelper.deleteQuietly(tempFile)
                        throw IOException("Storage permission required to save download to public Downloads")
                    }
                    requestLegacyStoragePermissionAndPublishStagedFile(
                        tempFile = tempFile,
                        fileName = fileName,
                        mimeType = mimeType,
                        maxBytes = MAX_BLOB_BYTES,
                    )
                    return@withContext
                }

                val savedUri =
                    try {
                        publishStagedFileToPublicDownloads(
                            stagedFile = tempFile,
                            fileName = fileName,
                            mimeType = mimeType,
                            maxBytes = MAX_BLOB_BYTES,
                        )
                    } finally {
                        WebViewFileChooserHelper.deleteQuietly(tempFile)
                    }
                notifySuccess(fileName, mimeType, savedUri)
            }
        }

        @VisibleForTesting
        internal fun publishStagedFileToPublicDownloads(
            stagedFile: File,
            fileName: String,
            mimeType: String,
            maxBytes: Long = Long.MAX_VALUE,
        ): Uri? {
            if (!stagedFile.isFile) {
                throw IOException("Staged download file does not exist: ${stagedFile.absolutePath}")
            }
            if (stagedFile.length() > maxBytes) {
                throw IOException("Download exceeds maximum allowed size of $maxBytes bytes")
            }
            if (useMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri =
                    stagedFileInputOpener(stagedFile).use { input ->
                        saveInputStreamToPublicDownloads(
                            fileName = fileName,
                            mimeType = mimeType,
                            input = input,
                            maxBytes = maxBytes,
                        )
                    }
                WebViewFileChooserHelper.deleteQuietly(stagedFile)
                return uri
            }
            if (!hasLegacyStoragePermission()) {
                throw IOException("Storage permission required to save download to public Downloads")
            }
            val downloadsDir = legacyDownloadsDirProvider()
            if (!downloadsDir.exists() && !downloadsDir.mkdirs() && !downloadsDir.isDirectory) {
                throw IOException("Could not create Downloads directory: ${downloadsDir.absolutePath}")
            }
            val normalizedMime =
                Utility.normalizeMimeType(mimeType).ifEmpty { "application/octet-stream" }
            var reservedDestFile: File? = null
            var movedDestFile: File? = null
            try {
                synchronized(LEGACY_DOWNLOAD_PUBLISH_LOCK) {
                    val reserved = reserveUniqueDestinationFile(downloadsDir, fileName)
                    reservedDestFile = reserved
                    if (moveFile(stagedFile, reserved)) {
                        movedDestFile = reserved
                        reservedDestFile = null
                    } else {
                        WebViewFileChooserHelper.deleteQuietly(reserved)
                        reservedDestFile = null
                    }
                }
            } catch (e: Exception) {
                WebViewFileChooserHelper.deleteQuietly(reservedDestFile)
                throw e
            }
            movedDestFile?.let { dest ->
                scanSavedDownload(dest, normalizedMime)
                return null
            }
            stagedFileInputOpener(stagedFile).use { input ->
                saveInputStreamToLegacyDownloads(
                    downloadsDir = downloadsDir,
                    fileName = fileName,
                    normalizedMime = normalizedMime,
                    input = input,
                    maxBytes = maxBytes,
                )
            }
            WebViewFileChooserHelper.deleteQuietly(stagedFile)
            return null
        }

        @VisibleForTesting
        internal fun saveInputStreamToPublicDownloads(
            fileName: String,
            mimeType: String,
            input: InputStream,
            maxBytes: Long = Long.MAX_VALUE,
        ): Uri? {
            val normalizedMime =
                Utility.normalizeMimeType(mimeType).ifEmpty { "application/octet-stream" }
            if (useMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = appContext.contentResolver
                val values =
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, normalizedMime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                val uri =
                    resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("MediaStore returned null URI for download")

                var published = false
                try {
                    val out =
                        resolver.openOutputStream(uri)
                            ?: throw IOException("Could not open MediaStore output stream")
                    out.use { stream ->
                        copyStream(input, stream, maxBytes)
                    }
                    val publishValues =
                        ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                    val updatedRows = resolver.update(uri, publishValues, null, null)
                    if (updatedRows != 1) {
                        throw IOException("MediaStore failed to publish download (updatedRows=$updatedRows)")
                    }
                    published = true
                } finally {
                    if (!published) {
                        try {
                            resolver.delete(uri, null, null)
                        } catch (_: Exception) {
                            // Best effort cleanup
                        }
                    }
                }
                return uri
            } else {
                if (!hasLegacyStoragePermission()) {
                    throw IOException("Storage permission required to save download to public Downloads")
                }
                val downloadsDir = legacyDownloadsDirProvider()
                if (!downloadsDir.exists() && !downloadsDir.mkdirs() && !downloadsDir.isDirectory) {
                    throw IOException("Could not create Downloads directory: ${downloadsDir.absolutePath}")
                }
                saveInputStreamToLegacyDownloads(
                    downloadsDir = downloadsDir,
                    fileName = fileName,
                    normalizedMime = normalizedMime,
                    input = input,
                    maxBytes = maxBytes,
                )
                return null
            }
        }

        private fun saveInputStreamToLegacyDownloads(
            downloadsDir: File,
            fileName: String,
            normalizedMime: String,
            input: InputStream,
            maxBytes: Long,
        ) {
            val tempFile = File(downloadsDir, ".download_${UUID.randomUUID()}.tmp")
            var reservedDestFile: File? = null
            try {
                FileOutputStream(tempFile).use { output ->
                    copyStream(input, output, maxBytes)
                }
                val finalDestFile: File
                synchronized(LEGACY_DOWNLOAD_PUBLISH_LOCK) {
                    val reserved = reserveUniqueDestinationFile(downloadsDir, fileName)
                    reservedDestFile = reserved
                    if (!tempFile.renameTo(reserved)) {
                        tempFile.copyTo(reserved, overwrite = true)
                        WebViewFileChooserHelper.deleteQuietly(tempFile)
                    }
                    finalDestFile = reserved
                    reservedDestFile = null
                }
                scanSavedDownload(finalDestFile, normalizedMime)
            } catch (e: Exception) {
                WebViewFileChooserHelper.deleteQuietly(tempFile)
                WebViewFileChooserHelper.deleteQuietly(reservedDestFile)
                throw e
            }
        }

        private fun scanSavedDownload(
            file: File,
            normalizedMime: String,
        ) {
            try {
                MediaScannerConnection.scanFile(
                    appContext,
                    arrayOf(file.absolutePath),
                    arrayOf(normalizedMime),
                    null,
                )
            } catch (_: Exception) {
                // Best effort media scan
            }
        }

        private fun reserveUniqueDestinationFile(
            downloadsDir: File,
            fileName: String,
        ): File {
            val primary = File(downloadsDir, fileName)
            if (primary.createNewFile()) return primary

            val dotIdx = fileName.lastIndexOf('.')
            val base = if (dotIdx > 0) fileName.substring(0, dotIdx) else fileName
            val ext = if (dotIdx > 0) fileName.substring(dotIdx) else ""
            for (counter in 1..MAX_UNIQUE_FILENAME_ATTEMPTS) {
                val candidate = File(downloadsDir, "$base ($counter)$ext")
                if (candidate.createNewFile()) {
                    return candidate
                }
            }
            throw IOException("Unable to reserve unique filename for $fileName")
        }

        private fun copyStream(
            input: InputStream,
            output: OutputStream,
            maxBytes: Long,
            shouldCancel: () -> Boolean = { false },
        ) {
            val buffer = ByteArray(16_384)
            var total = 0L
            var read: Int
            if (shouldCancel()) {
                throw CancellationException("Transfer cancelled on disposal")
            }
            while (input.read(buffer).also { read = it } != -1) {
                if (shouldCancel()) {
                    throw CancellationException("Transfer cancelled on disposal")
                }
                total += read
                if (total > maxBytes) {
                    throw IOException("Download exceeds maximum allowed size of $maxBytes bytes")
                }
                output.write(buffer, 0, read)
            }
            output.flush()
        }

        private fun openInPdfViewer(
            stagedPdf: File,
            fileName: String,
            webAppId: Int,
            allowHttp: Boolean,
        ) {
            downloadScope.launch(mainDispatcher) {
                val activity = activityRef.get()
                if (activity == null || disposed.get() || activity.isFinishing || activity.isDestroyed) {
                    WebViewFileChooserHelper.deleteQuietly(stagedPdf)
                    return@launch
                }
                try {
                    val authority = "${appContext.packageName}.fileprovider"
                    val uri = FileProvider.getUriForFile(activity, authority, stagedPdf)
                    val intent =
                        Intent(activity, PdfViewerActivity::class.java).apply {
                            putExtra(PdfViewerActivity.EXTRA_PDF_URL, uri.toString())
                            putExtra(PdfViewerActivity.EXTRA_FILE_NAME, fileName)
                            putExtra(PdfViewerActivity.EXTRA_WEBAPP_ID, webAppId)
                            putExtra(PdfViewerActivity.EXTRA_ALLOW_HTTP, allowHttp)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    activity.startActivity(intent)
                    outcomeListener?.invoke(DownloadOutcome.OPENED_PDF)
                } catch (e: Exception) {
                    Timber.w(e, "Failed to open PDF in built-in viewer")
                    WebViewFileChooserHelper.deleteQuietly(stagedPdf)
                    notifyFailure()
                }
            }
        }

        private fun resolveFinalMimeType(
            fileName: String,
            effectiveMime: String,
            isPdf: Boolean,
        ): String {
            if (isPdf) return "application/pdf"
            if (effectiveMime.isNotEmpty() && effectiveMime != "application/octet-stream") {
                return effectiveMime
            }
            val dotIdx = fileName.lastIndexOf('.')
            if (dotIdx > 0 && dotIdx < fileName.length - 1) {
                val inferred = Utility.mimeTypeForExtension(fileName.substring(dotIdx + 1))
                if (!inferred.isNullOrBlank()) {
                    return inferred
                }
            }
            return effectiveMime.ifEmpty { "application/octet-stream" }
        }

        private fun getStageDir(): File {
            val dir = File(appContext.cacheDir, DOWNLOAD_STAGE_SUBDIR)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            return dir
        }

        private fun pruneStaleStageFiles(dir: File) {
            try {
                val cutoff = System.currentTimeMillis() - STALE_STAGE_AGE_MS
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.lastModified() < cutoff) {
                        file.delete()
                    }
                }
            } catch (_: Exception) {
                // Best effort cleanup
            }
        }

        private fun notifyStarted() {
            outcomeListener?.invoke(DownloadOutcome.STARTED)
            downloadScope.launch(mainDispatcher) {
                val activity = activityRef.get() ?: return@launch
                if (disposed.get() || activity.isFinishing || activity.isDestroyed) return@launch
                NotificationUtils.showInfoSnackbar(
                    activity,
                    activity.getString(R.string.file_download),
                    Snackbar.LENGTH_SHORT,
                )
            }
        }

        private fun notifyFailure() {
            outcomeListener?.invoke(DownloadOutcome.FAILED)
            downloadScope.launch(mainDispatcher) {
                val activity = activityRef.get() ?: return@launch
                if (disposed.get() || activity.isFinishing || activity.isDestroyed) return@launch
                NotificationUtils.showInfoSnackbar(
                    activity,
                    activity.getString(R.string.file_download_failed),
                    Snackbar.LENGTH_SHORT,
                )
            }
        }

        private fun notifySuccess(
            fileName: String,
            mimeType: String,
            savedUri: Uri?,
        ) {
            outcomeListener?.invoke(DownloadOutcome.SUCCEEDED)
            downloadScope.launch(mainDispatcher) {
                val activity = activityRef.get() ?: return@launch
                if (disposed.get() || activity.isFinishing || activity.isDestroyed) return@launch
                val message = activity.getString(R.string.file_download_complete, fileName)
                if (savedUri == null) {
                    NotificationUtils.showInfoSnackbar(activity, message, Snackbar.LENGTH_LONG)
                    return@launch
                }

                NotificationUtils.showActionSnackbar(
                    activity,
                    message,
                    Snackbar.LENGTH_LONG,
                    activity.getString(R.string.open),
                ) {
                    openSavedDownload(activity, savedUri, mimeType)
                }
            }
        }

        private fun openSavedDownload(
            activity: Activity,
            uri: Uri,
            mimeType: String,
        ) {
            val viewIntent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            try {
                activity.startActivity(viewIntent)
            } catch (_: ActivityNotFoundException) {
                try {
                    val fallback =
                        Intent(Intent.ACTION_VIEW).apply {
                            data = uri
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    activity.startActivity(fallback)
                } catch (e: Exception) {
                    Timber.w(e, "No activity found to open downloaded file")
                    NotificationUtils.showInfoSnackbar(
                        activity,
                        activity.getString(R.string.no_filemanager),
                        Snackbar.LENGTH_SHORT,
                    )
                }
            }
        }

        @VisibleForTesting
        internal fun awaitPendingBlobTasksForTesting() {
            ownedBlobExecutor?.submit {}?.get(5, TimeUnit.SECONDS)
        }

        @VisibleForTesting
        internal fun registerTestBlobTransfer(
            transferId: String,
            blobUrl: String = "blob:https://gemini.google.com/$transferId",
            contentDisposition: String? = null,
            initialMimeType: String? = null,
            useBuiltinPdfViewer: Boolean = false,
            webAppId: Int = 0,
            allowHttp: Boolean = false,
            customOutputStreamFactory: ((File) -> OutputStream)? = null,
        ): File {
            val stageDir = getStageDir()
            val tempFile = File(stageDir, "$transferId.tmp")
            val transfer =
                PendingBlobTransfer(
                    transferId = transferId,
                    blobUrl = blobUrl,
                    contentDisposition = contentDisposition,
                    initialMimeType = initialMimeType,
                    useBuiltinPdfViewer = useBuiltinPdfViewer,
                    webAppId = webAppId,
                    allowHttp = allowHttp,
                    tempFile = tempFile,
                    customOutputStreamFactory = customOutputStreamFactory,
                )
            activeTransfers[transferId] = transfer
            return tempFile
        }

        @VisibleForTesting
        internal fun hasActiveTransfer(transferId: String): Boolean = activeTransfers.containsKey(transferId)

        private fun executeOnBlobExecutor(task: () -> Unit) {
            if (disposed.get()) return
            try {
                blobExecutor.execute {
                    if (!disposed.get()) {
                        task()
                    }
                }
            } catch (_: Exception) {
                // Executor shut down during disposal
            }
        }

        fun dispose(webView: WebView?) {
            val connectionsToDisconnect =
                synchronized(activityBoundConnectionsLock) {
                    if (!disposed.compareAndSet(false, true)) return
                    val snapshot = activityBoundConnections.toList()
                    activityBoundConnections.clear()
                    snapshot
                }
            jsBridgeAttached = false
            permissionRequester = null
            activityScope.cancel()
            if (connectionsToDisconnect.isNotEmpty()) {
                downloadScope.launch(ioDispatcher) {
                    connectionsToDisconnect.forEach { conn ->
                        try {
                            conn.disconnect()
                        } catch (_: Exception) {
                            // Best effort disconnect on disposal
                        }
                    }
                }
            }
            activeTransfers.keys.toList().forEach { id ->
                abortBlobTransfer(id, "Disposed", notifyUser = false)
            }
            activeTransfers.clear()
            ownedBlobExecutor?.shutdownNow()
            try {
                documentStartScriptHandler?.remove()
            } catch (_: Exception) {
                // Ignore during teardown
            }
            documentStartScriptHandler = null
            try {
                webView?.removeJavascriptInterface(BRIDGE_NAME)
            } catch (_: Exception) {
                // Ignore during teardown
            }
        }

        @Keep
        inner class NativeAlphaDownloadBridge {
            @JavascriptInterface
            fun onBlobStart(
                transferId: String?,
                mimeType: String?,
                suggestedName: String?,
                totalSize: Long,
            ): Boolean {
                if (disposed.get() || transferId.isNullOrBlank()) return false
                val active = activeTransfers[transferId] ?: return false
                if (!active.startAccepted.compareAndSet(false, true)) {
                    executeOnBlobExecutor {
                        abortBlobTransfer(transferId, "Duplicate onBlobStart", notifyUser = true)
                    }
                    return false
                }
                if (totalSize < -1L || totalSize > MAX_BLOB_BYTES) {
                    executeOnBlobExecutor {
                        abortBlobTransfer(transferId, "Blob size $totalSize invalid or exceeds limit", notifyUser = true)
                    }
                    return false
                }
                executeOnBlobExecutor {
                    val transfer = activeTransfers[transferId] ?: return@executeOnBlobExecutor
                    synchronized(transfer) {
                        if (transfer.started) {
                            abortBlobTransfer(transferId, "Duplicate onBlobStart", notifyUser = true)
                            return@executeOnBlobExecutor
                        }

                        transfer.started = true
                        transfer.blobMimeType = mimeType
                        transfer.suggestedName = suggestedName?.takeIf { it.isNotBlank() }
                        transfer.declaredTotalSize = if (totalSize >= 0L) totalSize else null
                        resetWatchdog(transfer, CHUNK_WATCHDOG_TIMEOUT_MS)

                        try {
                            transfer.tempFile.parentFile?.let { dir ->
                                if (!dir.exists()) dir.mkdirs()
                            }
                            transfer.outputStream =
                                transfer.customOutputStreamFactory?.invoke(transfer.tempFile)
                                    ?: BufferedOutputStream(FileOutputStream(transfer.tempFile))
                        } catch (e: Exception) {
                            abortBlobTransfer(transferId, e.message ?: "Failed to open temp file", notifyUser = true)
                        }
                    }
                }
                return !disposed.get() && activeTransfers.containsKey(transferId)
            }

            @JavascriptInterface
            fun onBlobChunk(
                transferId: String?,
                chunkIndex: Int,
                base64Data: String?,
            ): Boolean {
                if (disposed.get() || transferId.isNullOrBlank()) return false
                if (!activeTransfers.containsKey(transferId)) return false
                executeOnBlobExecutor {
                    val transfer = activeTransfers[transferId] ?: return@executeOnBlobExecutor
                    synchronized(transfer) {
                        if (!transfer.started) {
                            abortBlobTransfer(transferId, "Chunk received before onBlobStart", notifyUser = true)
                            return@executeOnBlobExecutor
                        }
                        if (chunkIndex != transfer.expectedChunkIndex) {
                            abortBlobTransfer(
                                transferId,
                                "Unexpected chunk index $chunkIndex (expected ${transfer.expectedChunkIndex})",
                                notifyUser = true,
                            )
                            return@executeOnBlobExecutor
                        }

                        transfer.expectedChunkIndex++
                        resetWatchdog(transfer, CHUNK_WATCHDOG_TIMEOUT_MS)

                        if (base64Data.isNullOrEmpty()) return@executeOnBlobExecutor

                        try {
                            val decoded = Base64.decode(base64Data, Base64.DEFAULT)
                            val newTotal = transfer.bytesWritten + decoded.size.toLong()
                            if (newTotal > MAX_BLOB_BYTES) {
                                abortBlobTransfer(transferId, "Blob transfer exceeded byte cap", notifyUser = true)
                                return@executeOnBlobExecutor
                            }
                            val declared = transfer.declaredTotalSize
                            if (declared != null && newTotal > declared) {
                                abortBlobTransfer(transferId, "Blob chunk exceeded declared size", notifyUser = true)
                                return@executeOnBlobExecutor
                            }
                            val out =
                                transfer.outputStream
                                    ?: throw IOException("Output stream not open")
                            out.write(decoded)
                            transfer.bytesWritten = newTotal
                        } catch (e: Exception) {
                            abortBlobTransfer(transferId, e.message ?: "Chunk decode/write failed", notifyUser = true)
                        }
                    }
                }
                return !disposed.get() && activeTransfers.containsKey(transferId)
            }

            @JavascriptInterface
            fun onBlobComplete(transferId: String?) {
                if (disposed.get() || transferId.isNullOrBlank()) return
                executeOnBlobExecutor {
                    val transfer = activeTransfers.remove(transferId) ?: return@executeOnBlobExecutor
                    synchronized(transfer) {
                        transfer.watchdogJob?.cancel()

                        val stream = transfer.outputStream
                        transfer.outputStream = null
                        if (!transfer.started) {
                            try {
                                stream?.close()
                            } catch (_: Exception) {
                                // Best effort close
                            }
                            WebViewFileChooserHelper.deleteQuietly(transfer.tempFile)
                            notifyFailure()
                            return@executeOnBlobExecutor
                        }

                        try {
                            stream?.use { it.flush() }
                        } catch (e: Exception) {
                            WebViewFileChooserHelper.deleteQuietly(transfer.tempFile)
                            Timber.w(e, "Failed to close blob temp stream")
                            notifyFailure()
                            return@executeOnBlobExecutor
                        }

                        val declaredSize = transfer.declaredTotalSize
                        if (declaredSize != null && transfer.bytesWritten != declaredSize) {
                            WebViewFileChooserHelper.deleteQuietly(transfer.tempFile)
                            Timber.w(
                                "Blob transfer (%s) byte count mismatch: expected=%d, actual=%d",
                                transferId,
                                declaredSize,
                                transfer.bytesWritten,
                            )
                            notifyFailure()
                            return@executeOnBlobExecutor
                        }
                    }

                    val effectiveMime =
                        chooseEffectiveMime(transfer.blobMimeType, transfer.initialMimeType)
                    val fileName =
                        Utility.getFileNameFromDownload(
                            transfer.blobUrl,
                            transfer.contentDisposition,
                            effectiveMime,
                            transfer.suggestedName,
                        )
                    val isPdf = isPdfDownload(transfer.blobUrl, fileName, effectiveMime)
                    val finalMime = resolveFinalMimeType(fileName, effectiveMime, isPdf)

                    if (isPdf && transfer.useBuiltinPdfViewer && transfer.bytesWritten > MAX_PDF_VIEWER_BYTES) {
                        WebViewFileChooserHelper.deleteQuietly(transfer.tempFile)
                        notifyFailure()
                        return@executeOnBlobExecutor
                    }

                    downloadScope.launch(ioDispatcher) {
                        try {
                            finalizeStagedTempFile(
                                tempFile = transfer.tempFile,
                                fileName = fileName,
                                mimeType = finalMime,
                                isPdf = isPdf,
                                useBuiltinPdfViewer = transfer.useBuiltinPdfViewer,
                                webAppId = transfer.webAppId,
                                allowHttp = transfer.allowHttp,
                            )
                        } catch (e: Exception) {
                            WebViewFileChooserHelper.deleteQuietly(transfer.tempFile)
                            Timber.w(e, "Failed to publish completed blob download")
                            notifyFailure()
                        }
                    }
                }
            }

            @JavascriptInterface
            fun onBlobError(
                transferId: String?,
                reason: String?,
            ) {
                if (disposed.get() || transferId.isNullOrBlank()) return
                executeOnBlobExecutor {
                    abortBlobTransfer(transferId, reason ?: "JavaScript blob error", notifyUser = true)
                }
            }
        }
    }
