package com.cylonid.nativealpha.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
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
import androidx.core.content.FileProvider
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.cylonid.nativealpha.R
import com.cylonid.nativealpha.activities.PdfViewerActivity
import com.google.android.material.snackbar.Snackbar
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
    ) {
        constructor(activity: Activity) : this(
            activity = activity,
            ioDispatcher = Dispatchers.IO,
            mainDispatcher = Dispatchers.Main,
            customBlobExecutor = null,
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
                      var suggestedName = downloadNames.get(blobUrl) || '';
                      if (downloadNames.has(blobUrl)) downloadNames.delete(blobUrl);
                      var mime = (blob && blob.type) ? String(blob.type) : '';
                      var totalSize = (blob && typeof blob.size === 'number') ? blob.size : -1;
                      bridge.onBlobStart(transferId, mime, suggestedName, totalSize);

                      var CHUNK_SIZE = 786432;
                      var offset = 0;
                      var chunkIndex = 0;

                      function cleanupEntry() {
                        var entry = blobMap.get(blobUrl);
                        if (entry && entry.revokedAt) {
                          blobMap.delete(blobUrl);
                        }
                      }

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
                              bridge.onBlobChunk(transferId, chunkIndex++, b64);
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
                        val decodedStr = Utility.decodePercentEncoded(payload, StandardCharsets.UTF_8)
                        val utf8Bytes = decodedStr.toByteArray(StandardCharsets.UTF_8)
                        if (utf8Bytes.size.toLong() > maxBytes) {
                            throw IOException("Data URI exceeds maximum allowed size of $maxBytes bytes")
                        }
                        utf8Bytes
                    }

                return ParsedDataUri(mimeType = normalizedMime, bytes = bytes)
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
                if (fileName != null && fileName.lowercase(Locale.ROOT).endsWith(".pdf")) return true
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
            var started: Boolean = false,
            var blobMimeType: String? = null,
            var suggestedName: String? = null,
            var expectedChunkIndex: Int = 0,
            var bytesWritten: Long = 0L,
            var outputStream: OutputStream? = null,
            var watchdogJob: Job? = null,
        )

        private val activityRef = WeakReference(activity)
        private val appContext: Context = activity.applicationContext ?: activity
        private val disposed = AtomicBoolean(false)
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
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

            scope.launch(mainDispatcher) {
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
            scope.launch {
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
            scope.launch {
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

            var currentUrl = urlStr.trim()
            var connection: HttpURLConnection? = null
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
                        (parsedUrl.openConnection() as HttpURLConnection).apply {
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

                    val responseCode = conn.responseCode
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
                    val stageDir = getStageDir()
                    pruneStaleStageFiles(stageDir)
                    val stagedPdf = File(stageDir, "${System.currentTimeMillis()}_$resolvedFileName")
                    val tempFile = File(stageDir, "${stagedPdf.name}.tmp")
                    try {
                        conn.inputStream.use { input ->
                            FileOutputStream(tempFile).use { output ->
                                copyStream(input, output, MAX_PDF_VIEWER_BYTES)
                            }
                        }
                        if (!tempFile.renameTo(stagedPdf)) {
                            tempFile.copyTo(stagedPdf, overwrite = true)
                            tempFile.delete()
                        }
                        openInPdfViewer(stagedPdf, resolvedFileName, webAppId, allowHttp)
                    } catch (e: Exception) {
                        WebViewFileChooserHelper.deleteQuietly(tempFile)
                        WebViewFileChooserHelper.deleteQuietly(stagedPdf)
                        throw e
                    }
                } else {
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
                connection?.disconnect()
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
                scope.launch {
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
                val stageDir = getStageDir()
                val stagedPdf = File(stageDir, "${System.currentTimeMillis()}_$fileName")
                if (!tempFile.renameTo(stagedPdf)) {
                    tempFile.copyTo(stagedPdf, overwrite = true)
                    WebViewFileChooserHelper.deleteQuietly(tempFile)
                }
                openInPdfViewer(stagedPdf, fileName, webAppId, allowHttp)
            } else {
                val savedUri =
                    try {
                        FileInputStream(tempFile).use { input ->
                            saveInputStreamToPublicDownloads(
                                fileName = fileName,
                                mimeType = mimeType,
                                input = input,
                                maxBytes = MAX_BLOB_BYTES,
                            )
                        }
                    } finally {
                        WebViewFileChooserHelper.deleteQuietly(tempFile)
                    }
                notifySuccess(fileName, mimeType, savedUri)
            }
        }

        private fun saveInputStreamToPublicDownloads(
            fileName: String,
            mimeType: String,
            input: InputStream,
            maxBytes: Long = Long.MAX_VALUE,
        ): Uri? {
            val normalizedMime =
                Utility.normalizeMimeType(mimeType).ifEmpty { "application/octet-stream" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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

                var copySucceeded = false
                try {
                    val out =
                        resolver.openOutputStream(uri)
                            ?: throw IOException("Could not open MediaStore output stream")
                    out.use { stream ->
                        copyStream(input, stream, maxBytes)
                    }
                    copySucceeded = true
                } finally {
                    if (!copySucceeded) {
                        try {
                            resolver.delete(uri, null, null)
                        } catch (_: Exception) {
                            // Best effort cleanup
                        }
                    }
                }

                val publishValues =
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                resolver.update(uri, publishValues, null, null)
                return uri
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir =
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloadsDir.exists()) {
                    downloadsDir.mkdirs()
                }
                val destFile = resolveUniqueDestinationFile(downloadsDir, fileName)
                val tempFile = File(downloadsDir, "${destFile.name}.${System.currentTimeMillis()}.tmp")
                try {
                    FileOutputStream(tempFile).use { output ->
                        copyStream(input, output, maxBytes)
                    }
                    if (!tempFile.renameTo(destFile)) {
                        tempFile.copyTo(destFile, overwrite = true)
                        tempFile.delete()
                    }
                    try {
                        MediaScannerConnection.scanFile(
                            appContext,
                            arrayOf(destFile.absolutePath),
                            arrayOf(normalizedMime),
                            null,
                        )
                    } catch (_: Exception) {
                        // Best effort media scan
                    }
                    return null
                } catch (e: Exception) {
                    WebViewFileChooserHelper.deleteQuietly(tempFile)
                    throw e
                }
            }
        }

        private fun resolveUniqueDestinationFile(
            downloadsDir: File,
            fileName: String,
        ): File {
            var candidate = File(downloadsDir, fileName)
            if (!candidate.exists()) return candidate

            val dotIdx = fileName.lastIndexOf('.')
            val base = if (dotIdx > 0) fileName.substring(0, dotIdx) else fileName
            val ext = if (dotIdx > 0) fileName.substring(dotIdx) else ""
            var counter = 1
            while (candidate.exists()) {
                candidate = File(downloadsDir, "$base ($counter)$ext")
                counter++
            }
            return candidate
        }

        private fun copyStream(
            input: InputStream,
            output: OutputStream,
            maxBytes: Long,
        ) {
            val buffer = ByteArray(16_384)
            var total = 0L
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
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
            scope.launch(mainDispatcher) {
                val activity = activityRef.get() ?: return@launch
                if (disposed.get() || activity.isFinishing || activity.isDestroyed) return@launch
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
                } catch (e: Exception) {
                    Timber.w(e, "Failed to open PDF in built-in viewer")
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
            scope.launch(mainDispatcher) {
                val activity = activityRef.get() ?: return@launch
                if (disposed.get()) return@launch
                NotificationUtils.showInfoSnackbar(
                    activity,
                    activity.getString(R.string.file_download),
                    Snackbar.LENGTH_SHORT,
                )
            }
        }

        private fun notifyFailure() {
            scope.launch(mainDispatcher) {
                val activity = activityRef.get() ?: return@launch
                if (disposed.get()) return@launch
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
            scope.launch(mainDispatcher) {
                val activity = activityRef.get() ?: return@launch
                if (disposed.get()) return@launch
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
            if (!disposed.compareAndSet(false, true)) return
            jsBridgeAttached = false
            scope.cancel()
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
            ) {
                if (disposed.get() || transferId.isNullOrBlank()) return
                executeOnBlobExecutor {
                    val transfer = activeTransfers[transferId] ?: return@executeOnBlobExecutor
                    synchronized(transfer) {
                        if (transfer.started) {
                            abortBlobTransfer(transferId, "Duplicate onBlobStart", notifyUser = true)
                            return@executeOnBlobExecutor
                        }
                        if (totalSize > MAX_BLOB_BYTES) {
                            abortBlobTransfer(transferId, "Blob size $totalSize exceeds limit", notifyUser = true)
                            return@executeOnBlobExecutor
                        }

                        transfer.started = true
                        transfer.blobMimeType = mimeType
                        transfer.suggestedName = suggestedName?.takeIf { it.isNotBlank() }
                        resetWatchdog(transfer, CHUNK_WATCHDOG_TIMEOUT_MS)

                        try {
                            transfer.tempFile.parentFile?.let { dir ->
                                if (!dir.exists()) dir.mkdirs()
                            }
                            transfer.outputStream = BufferedOutputStream(FileOutputStream(transfer.tempFile))
                        } catch (e: Exception) {
                            abortBlobTransfer(transferId, e.message ?: "Failed to open temp file", notifyUser = true)
                        }
                    }
                }
            }

            @JavascriptInterface
            fun onBlobChunk(
                transferId: String?,
                chunkIndex: Int,
                base64Data: String?,
            ) {
                if (disposed.get() || transferId.isNullOrBlank()) return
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
                            if (transfer.bytesWritten + decoded.size.toLong() > MAX_BLOB_BYTES) {
                                abortBlobTransfer(transferId, "Blob transfer exceeded byte cap", notifyUser = true)
                                return@executeOnBlobExecutor
                            }
                            val out =
                                transfer.outputStream
                                    ?: throw IOException("Output stream not open")
                            out.write(decoded)
                            transfer.bytesWritten += decoded.size.toLong()
                        } catch (e: Exception) {
                            abortBlobTransfer(transferId, e.message ?: "Chunk decode/write failed", notifyUser = true)
                        }
                    }
                }
            }

            @JavascriptInterface
            fun onBlobComplete(transferId: String?) {
                if (disposed.get() || transferId.isNullOrBlank()) return
                executeOnBlobExecutor {
                    val transfer = activeTransfers.remove(transferId) ?: return@executeOnBlobExecutor
                    synchronized(transfer) {
                        transfer.watchdogJob?.cancel()

                        if (!transfer.started) {
                            WebViewFileChooserHelper.deleteQuietly(transfer.tempFile)
                            notifyFailure()
                            return@executeOnBlobExecutor
                        }

                        try {
                            transfer.outputStream?.flush()
                            transfer.outputStream?.close()
                            transfer.outputStream = null
                        } catch (e: Exception) {
                            WebViewFileChooserHelper.deleteQuietly(transfer.tempFile)
                            Timber.w(e, "Failed to close blob temp stream")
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

                    scope.launch {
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
