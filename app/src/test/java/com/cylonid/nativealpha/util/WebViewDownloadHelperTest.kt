package com.cylonid.nativealpha.util

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.cylonid.nativealpha.activities.PdfViewerActivity
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewDownloadHelperTest {
    private lateinit var context: Context
    private lateinit var activity: Activity
    private lateinit var fakeMediaProvider: FakeMediaDownloadsProvider

    @Before
    fun setUp() {
        clearFileProviderCache()
        context = ApplicationProvider.getApplicationContext()
        fakeMediaProvider = FakeMediaDownloadsProvider(context.cacheDir)
        val providerInfo =
            android.content.pm.ProviderInfo().apply {
                authority = MediaStore.AUTHORITY
            }
        fakeMediaProvider.attachInfo(context, providerInfo)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, fakeMediaProvider)
        activity =
            Robolectric.buildActivity(Activity::class.java).create().get().apply {
                setTheme(com.cylonid.nativealpha.R.style.AppTheme)
            }
    }

    @After
    fun tearDown() {
        fakeMediaProvider.clear()
        clearFileProviderCache()
    }

    @Test
    fun getFileNameFromDownload_parsesRfc5987InlineAndLiteralPlus() {
        val name =
            Utility.getFileNameFromDownload(
                "blob:https://gemini.google.com/abc-123",
                "inline; filename=\"fallback.txt\"; filename*=UTF-8''my%20report%2Bfinal%20%C3%BC.csv; size=42",
                "text/csv",
            )
        assertEquals("my report+final ü.csv", name)
    }

    @Test
    fun getFileNameFromDownload_parsesQuotedFilenameWithEscapesAndPathTraversal() {
        val name =
            Utility.getFileNameFromDownload(
                "https://contribution.usercontent.google.com/download?c=longtoken",
                "attachment; filename=\"../../dir/foo\\\"bar.png\"",
                "image/png",
            )
        assertEquals("foo_bar.png", name)
    }

    @Test
    fun getFileNameFromDownload_usesSuggestedNameAndFixesMissingOrBinExtensionForBlob() {
        val missingExt =
            Utility.getFileNameFromDownload(
                "blob:https://gemini.google.com/1234",
                null,
                "image/webp",
                "generated_image",
            )
        assertEquals("generated_image.webp", missingExt)

        val binExt =
            Utility.getFileNameFromDownload(
                "blob:https://gemini.google.com/1234",
                "attachment; filename=\"artifact.bin\"",
                "image/png",
                null,
            )
        assertEquals("artifact.png", binExt)
    }

    @Test
    fun getFileNameFromDownload_truncatesLongNamesPreservingExtensionWithinUtf8Limit() {
        val longBase = "a".repeat(250)
        val name =
            Utility.getFileNameFromDownload(
                "https://lh3.googleusercontent.com/$longBase",
                "attachment; filename=\"$longBase.png\"",
                "image/png",
            )
        assertTrue(name.endsWith(".png"))
        assertTrue(name.toByteArray(StandardCharsets.UTF_8).size <= 180)
    }

    @Test
    fun sanitizeDownloadFileName_stripsLeadingDotsWithSpacesInSinglePass() {
        assertEquals("report.csv", Utility.sanitizeDownloadFileName(". . .  report.csv", "text/csv"))
        assertEquals("download.txt", Utility.sanitizeDownloadFileName(". . .", "text/plain"))
        val largePrefixName = ".".repeat(25_000) + "a.txt"
        assertEquals("a.txt", Utility.sanitizeDownloadFileName(largePrefixName, "text/plain"))
    }

    @Test
    fun getFileNameFromDownload_fallsBackToPlainFilenameWhenRfc5987DecodeFails() {
        val fallback =
            Utility.getFileNameFromDownload(
                "https://gemini.google.com/export",
                "inline; filename=\"report.csv\"; filename*=UTF-8''bad%ZZ.csv",
                "text/csv",
            )
        assertEquals("report.csv", fallback)

        val preferred =
            Utility.getFileNameFromDownload(
                "https://gemini.google.com/export",
                "inline; filename=\"report.csv\"; filename*=UTF-8''preferred%20name.csv",
                "text/csv",
            )
        assertEquals("preferred name.csv", preferred)
    }

    @Test
    fun parseDataUri_decodesBase64AndUtf8AndRejectsMalformedOrOversized() {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val b64 = Base64.encodeToString(pngBytes, Base64.NO_WRAP)
        val parsedPng = WebViewDownloadHelper.parseDataUri("data:image/png;base64,$b64")
        assertEquals("image/png", parsedPng.mimeType)
        assertArrayEquals(pngBytes, parsedPng.bytes)

        val parsedCsv = WebViewDownloadHelper.parseDataUri("data:text/csv;charset=utf-8,col1%2Ccol2%0Aa%2Bb%2Cc")
        assertEquals("text/csv", parsedCsv.mimeType)
        assertEquals("col1,col2\na+b,c", String(parsedCsv.bytes, StandardCharsets.UTF_8))

        val parsedRawFf = WebViewDownloadHelper.parseDataUri("data:application/octet-stream,%FF")
        assertEquals("application/octet-stream", parsedRawFf.mimeType)
        assertArrayEquals(byteArrayOf(0xFF.toByte()), parsedRawFf.bytes)

        val parsedMixedOctets = WebViewDownloadHelper.parseDataUri("data:application/octet-stream,%00A%7F%80%FF+")
        assertArrayEquals(
            byteArrayOf(0x00, 0x41, 0x7F, 0x80.toByte(), 0xFF.toByte(), '+'.code.toByte()),
            parsedMixedOctets.bytes,
        )

        try {
            WebViewDownloadHelper.parseDataUri("data:text/plain;no-comma")
            fail("Expected IllegalArgumentException for missing comma")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        try {
            WebViewDownloadHelper.parseDataUri("data:text/plain;base64,$b64", maxBytes = 4L)
            fail("Expected IOException for oversized payload")
        } catch (_: IOException) {
            // Expected
        }

        try {
            WebViewDownloadHelper.parseDataUri("data:text/plain,%41%42%43%44%45", maxBytes = 4L)
            fail("Expected IOException for oversized percent-encoded payload")
        } catch (_: IOException) {
            // Expected
        }
    }

    @Test
    fun computeSafeReferer_followsStrictOriginWhenCrossOrigin() {
        assertEquals(
            "https://gemini.google.com/app/chat123",
            WebViewDownloadHelper.computeSafeReferer(
                "https://gemini.google.com/app/chat123#section",
                "https://gemini.google.com/download/file.csv",
            ),
        )
        assertEquals(
            "https://gemini.google.com/",
            WebViewDownloadHelper.computeSafeReferer(
                "https://gemini.google.com/app/chat123",
                "https://contribution.usercontent.google.com/download?c=1",
            ),
        )
        assertNull(
            WebViewDownloadHelper.computeSafeReferer(
                "https://gemini.google.com/app/chat123",
                "http://insecure.example.com/file.zip",
            ),
        )
    }

    @Test
    fun blobBridge_rejectsForgedIdsOutOfOrderChunksAndOversizePayloads() {
        val maxCheckIdx = WebViewDownloadHelper.BLOB_HOOK_SCRIPT.indexOf("if (totalSize > MAX_BLOB_BYTES)")
        val fileReaderIdx = WebViewDownloadHelper.BLOB_HOOK_SCRIPT.indexOf("new FileReader()")
        assertTrue(maxCheckIdx in 0 until fileReaderIdx)
        assertTrue(WebViewDownloadHelper.BLOB_HOOK_SCRIPT.contains("if (accepted === false)"))
        assertTrue(WebViewDownloadHelper.BLOB_HOOK_SCRIPT.contains("if (chunkAccepted === false)"))

        val helper = createDirectHelper()
        try {
            // Unknown transferId must be ignored and rejected immediately
            assertFalse(helper.jsBridge.onBlobStart("forged-id", "image/png", "hack.png", 10))
            assertFalse(
                helper.jsBridge.onBlobChunk(
                    "forged-id",
                    0,
                    Base64.encodeToString(byteArrayOf(1, 2), Base64.NO_WRAP),
                ),
            )
            helper.jsBridge.onBlobComplete("forged-id")
            assertEquals(0, fakeMediaProvider.records.size)

            // Out-of-order chunk aborts and removes temp file
            val temp1 = helper.registerTestBlobTransfer("tx-order", initialMimeType = "text/plain")
            assertTrue(helper.jsBridge.onBlobStart("tx-order", "text/plain", "note.txt", 10))
            assertFalse(
                helper.jsBridge.onBlobChunk(
                    "tx-order",
                    1,
                    Base64.encodeToString(byteArrayOf(1), Base64.NO_WRAP),
                ),
            )
            assertFalse(helper.hasActiveTransfer("tx-order"))
            assertFalse(temp1.exists())

            // Exceeding MAX_BLOB_BYTES aborts and returns false so JS does not read chunks
            val temp2 = helper.registerTestBlobTransfer("tx-huge", initialMimeType = "application/zip")
            assertFalse(
                helper.jsBridge.onBlobStart(
                    "tx-huge",
                    "application/zip",
                    "huge.zip",
                    WebViewDownloadHelper.MAX_BLOB_BYTES + 1L,
                ),
            )
            assertFalse(helper.hasActiveTransfer("tx-huge"))
            assertFalse(temp2.exists())

            // Invalid negative sizes (other than -1 unknown sentinel) abort and return false
            val temp3 = helper.registerTestBlobTransfer("tx-neg2", initialMimeType = "text/plain")
            assertFalse(helper.jsBridge.onBlobStart("tx-neg2", "text/plain", "bad.txt", -2L))
            assertFalse(helper.hasActiveTransfer("tx-neg2"))
            assertFalse(temp3.exists())

            // Duplicate start aborts and returns false
            val temp4 = helper.registerTestBlobTransfer("tx-dup", initialMimeType = "text/plain")
            assertTrue(helper.jsBridge.onBlobStart("tx-dup", "text/plain", "dup.txt", 4L))
            assertFalse(helper.jsBridge.onBlobStart("tx-dup", "text/plain", "dup.txt", 4L))
            assertFalse(helper.hasActiveTransfer("tx-dup"))
            assertFalse(temp4.exists())
        } finally {
            helper.dispose(null)
        }
    }

    @Test
    fun blobBridge_reassemblesMultiChunkTransferAndSavesToMediaStore() {
        val helper = createDirectHelper()
        try {
            val part1 = "Hello Gemini "
            val part2 = "Generated Export 🚀"
            val expectedBytes = (part1 + part2).toByteArray(StandardCharsets.UTF_8)

            val tempFile =
                helper.registerTestBlobTransfer(
                    transferId = "tx-valid",
                    blobUrl = "blob:https://gemini.google.com/550e8400",
                    contentDisposition = null,
                    initialMimeType = "application/octet-stream",
                )

            helper.jsBridge.onBlobStart(
                "tx-valid",
                "text/markdown",
                "analysis",
                expectedBytes.size.toLong(),
            )
            helper.jsBridge.onBlobChunk(
                "tx-valid",
                0,
                Base64.encodeToString(part1.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP),
            )
            helper.jsBridge.onBlobChunk(
                "tx-valid",
                1,
                Base64.encodeToString(part2.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP),
            )
            helper.jsBridge.onBlobComplete("tx-valid")

            assertFalse(tempFile.exists())
            assertEquals(1, fakeMediaProvider.records.size)
            val saved = fakeMediaProvider.records.values.first()
            assertEquals("analysis.md", saved.displayName)
            assertEquals("text/markdown", saved.mimeType)
            assertEquals(0, saved.isPending)
            assertArrayEquals(expectedBytes, saved.file.readBytes())
        } finally {
            helper.dispose(null)
        }
    }

    @Test
    fun blobBridge_pdfWithBuiltinViewerRoutesToPdfViewerActivity() {
        val helper = createDirectHelper()
        try {
            val pdfBytes = "%PDF-1.4\n%test\n".toByteArray(StandardCharsets.US_ASCII)
            helper.registerTestBlobTransfer(
                transferId = "tx-pdf",
                blobUrl = "blob:https://gemini.google.com/pdf-doc",
                useBuiltinPdfViewer = true,
                webAppId = 7,
                allowHttp = false,
            )

            helper.jsBridge.onBlobStart("tx-pdf", "application/pdf", "report", pdfBytes.size.toLong())
            helper.jsBridge.onBlobChunk("tx-pdf", 0, Base64.encodeToString(pdfBytes, Base64.NO_WRAP))
            helper.jsBridge.onBlobComplete("tx-pdf")

            val started = Shadows.shadowOf(activity).nextStartedActivity
            assertNotNull(started)
            assertEquals(PdfViewerActivity::class.java.name, started!!.component?.className)
            val stagedUrl = started.getStringExtra(PdfViewerActivity.EXTRA_PDF_URL)
            assertNotNull(stagedUrl)
            assertTrue(stagedUrl!!.startsWith("content://${context.packageName}.fileprovider/webview_downloads/"))
            assertEquals("report.pdf", started.getStringExtra(PdfViewerActivity.EXTRA_FILE_NAME))
            assertEquals(7, started.getIntExtra(PdfViewerActivity.EXTRA_WEBAPP_ID, -1))
            assertEquals(0, fakeMediaProvider.records.size)
        } finally {
            helper.dispose(null)
        }
    }

    @Test
    fun downloadHttpInProcess_followsRedirectsPerHopCookiesAndSavesFinalPayload() =
        runBlocking {
            val payload = ByteArray(1024) { (it % 251).toByte() }
            var hop1CookieReceived: String? = null
            var hop2CookieReceived: String? = null
            var hop2RefererReceived: String? = null
            val cookiesSet = mutableListOf<Pair<String, String>>()

            val serverB = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val serverA = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            try {
                val portB = serverB.address.port
                val portA = serverA.address.port

                serverB.createContext("/asset") { exchange ->
                    hop2CookieReceived = exchange.requestHeaders.getFirst("Cookie")
                    hop2RefererReceived = exchange.requestHeaders.getFirst("Referer")
                    exchange.responseHeaders.add("Content-Type", "image/png")
                    exchange.responseHeaders.add(
                        "Content-Disposition",
                        "attachment; filename*=UTF-8''gemini%20chart%2B1.png",
                    )
                    exchange.sendResponseHeaders(200, payload.size.toLong())
                    exchange.responseBody.use { it.write(payload) }
                }

                serverA.createContext("/start") { exchange ->
                    hop1CookieReceived = exchange.requestHeaders.getFirst("Cookie")
                    exchange.responseHeaders.add("Set-Cookie", "sid=fromA; Path=/")
                    exchange.responseHeaders.add("Location", "http://127.0.0.1:$portB/asset")
                    exchange.sendResponseHeaders(302, -1)
                    exchange.close()
                }

                serverB.start()
                serverA.start()

                val helper =
                    WebViewDownloadHelper(
                        activity = activity,
                        ioDispatcher = Dispatchers.Unconfined,
                        mainDispatcher = Dispatchers.Unconfined,
                        customBlobExecutor = Executor { it.run() },
                        cookieProvider = { url ->
                            when {
                                url.contains(":$portA/") -> "authA=secretA"
                                url.contains(":$portB/") -> "authB=secretB"
                                else -> null
                            }
                        },
                        cookieSetter = { url, cookie -> cookiesSet.add(url to cookie) },
                    )
                try {
                    helper.downloadHttpInProcess(
                        urlStr = "http://127.0.0.1:$portA/start",
                        pageUrl = "http://127.0.0.1:$portA/app#chat",
                        userAgent = "TestAgent/1.0",
                        contentDisposition = null,
                        mimeType = null,
                        allowCookies = true,
                        allowHttp = true,
                        useBuiltinPdfViewer = false,
                        webAppId = 0,
                    )
                } finally {
                    helper.dispose(null)
                }

                assertEquals("authA=secretA", hop1CookieReceived)
                assertEquals("authB=secretB", hop2CookieReceived)
                assertEquals("http://127.0.0.1:$portA/", hop2RefererReceived)
                assertTrue(cookiesSet.any { it.first.contains(":$portA/") && it.second.contains("sid=fromA") })

                assertEquals(1, fakeMediaProvider.records.size)
                val saved = fakeMediaProvider.records.values.first()
                assertEquals("gemini chart+1.png", saved.displayName)
                assertEquals("image/png", saved.mimeType)
                assertArrayEquals(payload, saved.file.readBytes())
            } finally {
                serverA.stop(0)
                serverB.stop(0)
            }
        }

    @Test
    fun downloadHttpInProcess_disallowsHttpWhenPolicyForbidsItAndFailsOnHttp404() =
        runBlocking {
            val requestCount = AtomicInteger(0)
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            try {
                server.createContext("/missing") { exchange ->
                    requestCount.incrementAndGet()
                    exchange.sendResponseHeaders(404, -1)
                    exchange.close()
                }
                server.start()
                val port = server.address.port

                val helper = createDirectHelper()
                try {
                    try {
                        helper.downloadHttpInProcess(
                            urlStr = "http://127.0.0.1:$port/missing",
                            pageUrl = "https://gemini.google.com",
                            userAgent = "TestAgent/1.0",
                            contentDisposition = null,
                            mimeType = null,
                            allowCookies = true,
                            allowHttp = false,
                            useBuiltinPdfViewer = false,
                            webAppId = 0,
                        )
                        fail("Expected IOException when allowHttp=false")
                    } catch (_: IOException) {
                        // Expected
                    }
                    assertEquals(0, requestCount.get())

                    try {
                        helper.downloadHttpInProcess(
                            urlStr = "http://127.0.0.1:$port/missing",
                            pageUrl = "http://127.0.0.1:$port/",
                            userAgent = "TestAgent/1.0",
                            contentDisposition = null,
                            mimeType = null,
                            allowCookies = true,
                            allowHttp = true,
                            useBuiltinPdfViewer = false,
                            webAppId = 0,
                        )
                        fail("Expected IOException on HTTP 404")
                    } catch (e: IOException) {
                        assertTrue(e.message?.contains("404") == true)
                    }
                    assertEquals(1, requestCount.get())
                    assertEquals(0, fakeMediaProvider.records.size)
                } finally {
                    helper.dispose(null)
                }
            } finally {
                server.stop(0)
            }
        }

    @Test
    fun startDownload_httpTransferCompletesAfterActivityDispose() {
        val payload = "survived-activity-destruction".toByteArray(StandardCharsets.UTF_8)
        val requestStartedLatch = CountDownLatch(1)
        val releaseResponseLatch = CountDownLatch(1)
        val downloadDoneLatch = CountDownLatch(1)
        var cookieReceived: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val ownerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            server.createContext("/slow") { exchange ->
                cookieReceived = exchange.requestHeaders.getFirst("Cookie")
                requestStartedLatch.countDown()
                releaseResponseLatch.await(5, TimeUnit.SECONDS)
                exchange.responseHeaders.add("Content-Type", "text/plain")
                exchange.responseHeaders.add("Content-Disposition", "attachment; filename=\"after-close.txt\"")
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
            server.start()
            val port = server.address.port

            val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
            val helper =
                WebViewDownloadHelper(
                    activity = activity,
                    ioDispatcher = Dispatchers.IO,
                    mainDispatcher = Dispatchers.Main,
                    cookieProvider = { "session=alive" },
                    cookieSetter = { _, _ -> },
                    downloadScope = ownerScope,
                    outcomeListener = { outcome ->
                        outcomes.add(outcome)
                        if (outcome == WebViewDownloadHelper.DownloadOutcome.SUCCEEDED ||
                            outcome == WebViewDownloadHelper.DownloadOutcome.FAILED
                        ) {
                            downloadDoneLatch.countDown()
                        }
                    },
                )

            helper.startDownload(
                webView = null,
                url = "http://127.0.0.1:$port/slow",
                pageUrl = "http://127.0.0.1:$port/app",
                userAgent = "TestAgent/1.0",
                contentDisposition = null,
                mimeType = null,
                allowCookies = true,
                allowHttp = true,
                useBuiltinPdfViewer = false,
                webAppId = 0,
            )

            assertTrue(requestStartedLatch.await(5, TimeUnit.SECONDS))
            helper.dispose(null)
            releaseResponseLatch.countDown()
            assertTrue(downloadDoneLatch.await(5, TimeUnit.SECONDS))

            assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))
            assertFalse(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.FAILED))
            assertEquals("session=alive", cookieReceived)
            assertEquals(1, fakeMediaProvider.records.size)
            val saved = fakeMediaProvider.records.values.first()
            assertEquals("after-close.txt", saved.displayName)
            assertArrayEquals(payload, saved.file.readBytes())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun downloadHttpInProcess_predictedPdfResolvedToCsvRequestsLegacyPermissionBeforePublicWrite() =
        runBlocking {
            val legacyDir = Files.createTempDirectory("legacy-dl-http").toFile()
            val stageDir = File(context.cacheDir, "webview_downloads")
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            try {
                val csvPayload = "col1,col2\n1,2\n".toByteArray(StandardCharsets.UTF_8)
                val denyHitCount = AtomicInteger(0)
                val grantHitCount = AtomicInteger(0)
                server.createContext("/deny.pdf") { exchange ->
                    if (denyHitCount.incrementAndGet() > 1) {
                        exchange.sendResponseHeaders(410, -1)
                        exchange.close()
                        return@createContext
                    }
                    exchange.responseHeaders.add("Content-Type", "text/csv")
                    exchange.responseHeaders.add("Content-Disposition", "attachment; filename=\"report.csv\"")
                    exchange.sendResponseHeaders(200, csvPayload.size.toLong())
                    exchange.responseBody.use { it.write(csvPayload) }
                }
                server.createContext("/grant.pdf") { exchange ->
                    if (grantHitCount.incrementAndGet() > 1) {
                        exchange.sendResponseHeaders(410, -1)
                        exchange.close()
                        return@createContext
                    }
                    exchange.responseHeaders.add("Content-Type", "text/csv")
                    exchange.responseHeaders.add("Content-Disposition", "attachment; filename=\"report.csv\"")
                    exchange.sendResponseHeaders(200, csvPayload.size.toLong())
                    exchange.responseBody.use { it.write(csvPayload) }
                }
                server.start()
                val port = server.address.port

                val hasPermission = AtomicBoolean(false)
                val promptCount = AtomicInteger(0)
                val capturedGranted = AtomicReference<Runnable?>(null)
                val capturedDenied = AtomicReference<Runnable?>(null)
                val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()

                val helper =
                    createDirectHelper(
                        useMediaStore = false,
                        legacyDownloadsDirProvider = { legacyDir },
                        hasLegacyStoragePermission = { hasPermission.get() },
                        legacyStoragePermissionRequester =
                            WebViewDownloadHelper.LegacyStoragePermissionRequester { onGranted, onDenied ->
                                promptCount.incrementAndGet()
                                capturedGranted.set(onGranted)
                                capturedDenied.set(onDenied)
                            },
                        outcomeListener = { outcomes.add(it) },
                    )
                try {
                    helper.downloadHttpInProcess(
                        urlStr = "http://127.0.0.1:$port/deny.pdf",
                        pageUrl = "http://127.0.0.1:$port/",
                        userAgent = "TestAgent/1.0",
                        contentDisposition = null,
                        mimeType = "application/pdf",
                        allowCookies = true,
                        allowHttp = true,
                        useBuiltinPdfViewer = true,
                        webAppId = 1,
                    )
                    assertEquals(1, promptCount.get())
                    assertEquals(1, denyHitCount.get())
                    assertEquals(0, legacyDir.listFiles()?.size ?: 0)
                    assertEquals(1, stageDir.listFiles { _, name -> name.endsWith(".tmp") }?.size ?: 0)
                    assertFalse(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))
                    assertFalse(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.FAILED))

                    capturedDenied.get()!!.run()
                    assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.FAILED))
                    assertEquals(0, legacyDir.listFiles()?.size ?: 0)
                    assertEquals(0, stageDir.listFiles { _, name -> name.endsWith(".tmp") }?.size ?: 0)

                    outcomes.clear()
                    helper.downloadHttpInProcess(
                        urlStr = "http://127.0.0.1:$port/grant.pdf",
                        pageUrl = "http://127.0.0.1:$port/",
                        userAgent = "TestAgent/1.0",
                        contentDisposition = null,
                        mimeType = "application/pdf",
                        allowCookies = true,
                        allowHttp = true,
                        useBuiltinPdfViewer = true,
                        webAppId = 1,
                    )
                    assertEquals(2, promptCount.get())
                    assertEquals(1, grantHitCount.get())
                    assertEquals(0, legacyDir.listFiles()?.size ?: 0)
                    assertEquals(1, stageDir.listFiles { _, name -> name.endsWith(".tmp") }?.size ?: 0)

                    hasPermission.set(true)
                    capturedGranted.get()!!.run()

                    assertEquals(1, grantHitCount.get())
                    assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))
                    assertEquals(0, stageDir.listFiles { _, name -> name.endsWith(".tmp") }?.size ?: 0)
                    val written = File(legacyDir, "report.csv")
                    assertTrue(written.exists())
                    assertArrayEquals(csvPayload, written.readBytes())
                } finally {
                    helper.dispose(null)
                }
            } finally {
                server.stop(0)
                legacyDir.deleteRecursively()
            }
        }

    @Test
    fun stagedPdf_usesUniqueFilePerTransferWhilePreservingDisplayName() {
        val helper = createDirectHelper()
        try {
            val pdf1Bytes = "%PDF-1.4\n%first\n".toByteArray(StandardCharsets.US_ASCII)
            val pdf2Bytes = "%PDF-1.4\n%second\n".toByteArray(StandardCharsets.US_ASCII)

            helper.registerTestBlobTransfer(
                transferId = "tx-pdf-unique-1",
                blobUrl = "blob:https://gemini.google.com/pdf-1",
                useBuiltinPdfViewer = true,
            )
            helper.registerTestBlobTransfer(
                transferId = "tx-pdf-unique-2",
                blobUrl = "blob:https://gemini.google.com/pdf-2",
                useBuiltinPdfViewer = true,
            )

            val shadowActivity = Shadows.shadowOf(activity)
            assertTrue(helper.jsBridge.onBlobStart("tx-pdf-unique-1", "application/pdf", "report", pdf1Bytes.size.toLong()))
            assertTrue(helper.jsBridge.onBlobChunk("tx-pdf-unique-1", 0, Base64.encodeToString(pdf1Bytes, Base64.NO_WRAP)))
            helper.jsBridge.onBlobComplete("tx-pdf-unique-1")
            val firstIntent = shadowActivity.nextStartedActivity
            assertNotNull(firstIntent)

            assertTrue(helper.jsBridge.onBlobStart("tx-pdf-unique-2", "application/pdf", "report", pdf2Bytes.size.toLong()))
            assertTrue(helper.jsBridge.onBlobChunk("tx-pdf-unique-2", 0, Base64.encodeToString(pdf2Bytes, Base64.NO_WRAP)))
            helper.jsBridge.onBlobComplete("tx-pdf-unique-2")
            val secondIntent = shadowActivity.nextStartedActivity
            assertNotNull(secondIntent)
            assertNull(shadowActivity.nextStartedActivity)

            val firstUriStr = firstIntent!!.getStringExtra(PdfViewerActivity.EXTRA_PDF_URL)
            val secondUriStr = secondIntent!!.getStringExtra(PdfViewerActivity.EXTRA_PDF_URL)
            assertNotNull(firstUriStr)
            assertNotNull(secondUriStr)
            assertFalse(firstUriStr == secondUriStr)
            assertEquals("report.pdf", firstIntent.getStringExtra(PdfViewerActivity.EXTRA_FILE_NAME))
            assertEquals("report.pdf", secondIntent.getStringExtra(PdfViewerActivity.EXTRA_FILE_NAME))

            val firstRead = context.contentResolver.openInputStream(Uri.parse(firstUriStr))!!.use { it.readBytes() }
            val secondRead = context.contentResolver.openInputStream(Uri.parse(secondUriStr))!!.use { it.readBytes() }
            assertArrayEquals(pdf1Bytes, firstRead)
            assertArrayEquals(pdf2Bytes, secondRead)
        } finally {
            helper.dispose(null)
        }
    }

    @Test
    fun downloadHttpInProcess_actualPdfStagesPrivatelyWithoutLegacyPermissionPrompt() =
        runBlocking {
            val legacyDir = Files.createTempDirectory("legacy-dl-pdf").toFile()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            try {
                val pdfBytes = "%PDF-1.4\n%test\n".toByteArray(StandardCharsets.US_ASCII)
                server.createContext("/report.pdf") { exchange ->
                    exchange.responseHeaders.add("Content-Type", "application/pdf")
                    exchange.sendResponseHeaders(200, pdfBytes.size.toLong())
                    exchange.responseBody.use { it.write(pdfBytes) }
                }
                server.start()
                val port = server.address.port

                val promptCount = AtomicInteger(0)
                val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
                val helper =
                    createDirectHelper(
                        useMediaStore = false,
                        legacyDownloadsDirProvider = { legacyDir },
                        hasLegacyStoragePermission = { false },
                        legacyStoragePermissionRequester =
                            WebViewDownloadHelper.LegacyStoragePermissionRequester { _, _ ->
                                promptCount.incrementAndGet()
                            },
                        outcomeListener = { outcomes.add(it) },
                    )
                try {
                    helper.downloadHttpInProcess(
                        urlStr = "http://127.0.0.1:$port/report.pdf",
                        pageUrl = "http://127.0.0.1:$port/",
                        userAgent = "TestAgent/1.0",
                        contentDisposition = null,
                        mimeType = "application/pdf",
                        allowCookies = true,
                        allowHttp = true,
                        useBuiltinPdfViewer = true,
                        webAppId = 4,
                    )

                    assertEquals(0, promptCount.get())
                    assertEquals(0, legacyDir.listFiles()?.size ?: 0)
                    assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.OPENED_PDF))
                    val started = Shadows.shadowOf(activity).nextStartedActivity
                    assertNotNull(started)
                    assertEquals(PdfViewerActivity::class.java.name, started!!.component?.className)
                } finally {
                    helper.dispose(null)
                }
            } finally {
                server.stop(0)
                legacyDir.deleteRecursively()
            }
        }

    @Test
    fun blobComplete_legacyPermissionPromptCleansUpOnDenyAndSavesOnGrant() {
        val legacyDir = Files.createTempDirectory("legacy-dl-blob").toFile()
        try {
            val hasPermission = AtomicBoolean(false)
            val promptCount = AtomicInteger(0)
            val capturedGranted = AtomicReference<Runnable?>(null)
            val capturedDenied = AtomicReference<Runnable?>(null)
            val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()

            val helper =
                createDirectHelper(
                    useMediaStore = false,
                    legacyDownloadsDirProvider = { legacyDir },
                    hasLegacyStoragePermission = { hasPermission.get() },
                    legacyStoragePermissionRequester =
                        WebViewDownloadHelper.LegacyStoragePermissionRequester { onGranted, onDenied ->
                            promptCount.incrementAndGet()
                            capturedGranted.set(onGranted)
                            capturedDenied.set(onDenied)
                        },
                    outcomeListener = { outcomes.add(it) },
                )
            try {
                val payload = "x,y".toByteArray(StandardCharsets.UTF_8)
                val temp1 = helper.registerTestBlobTransfer("tx-legacy-deny", initialMimeType = "text/csv")
                assertTrue(helper.jsBridge.onBlobStart("tx-legacy-deny", "text/csv", "export", payload.size.toLong()))
                assertTrue(
                    helper.jsBridge.onBlobChunk(
                        "tx-legacy-deny",
                        0,
                        Base64.encodeToString(payload, Base64.NO_WRAP),
                    ),
                )
                helper.jsBridge.onBlobComplete("tx-legacy-deny")

                assertEquals(1, promptCount.get())
                assertEquals(0, legacyDir.listFiles()?.size ?: 0)
                capturedDenied.get()!!.run()
                assertFalse(temp1.exists())
                assertEquals(0, legacyDir.listFiles()?.size ?: 0)
                assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.FAILED))

                outcomes.clear()
                val temp2 = helper.registerTestBlobTransfer("tx-legacy-grant", initialMimeType = "text/csv")
                assertTrue(helper.jsBridge.onBlobStart("tx-legacy-grant", "text/csv", "export", payload.size.toLong()))
                assertTrue(
                    helper.jsBridge.onBlobChunk(
                        "tx-legacy-grant",
                        0,
                        Base64.encodeToString(payload, Base64.NO_WRAP),
                    ),
                )
                helper.jsBridge.onBlobComplete("tx-legacy-grant")

                assertEquals(2, promptCount.get())
                hasPermission.set(true)
                capturedGranted.get()!!.run()

                assertFalse(temp2.exists())
                assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))
                val written = File(legacyDir, "export.csv")
                assertTrue(written.exists())
                assertArrayEquals(payload, written.readBytes())
            } finally {
                helper.dispose(null)
            }
        } finally {
            legacyDir.deleteRecursively()
        }
    }

    @Test
    fun blobBridge_rollsBackMediaStoreRowWhenUpdateReturnsZeroOrThrows() {
        val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
        val helper = createDirectHelper(outcomeListener = { outcomes.add(it) })
        try {
            val data = "hello".toByteArray(StandardCharsets.UTF_8)

            fakeMediaProvider.updateMode = FakeMediaDownloadsProvider.UpdateMode.RETURN_ZERO
            val tempZero = helper.registerTestBlobTransfer("tx-ms-zero", initialMimeType = "text/plain")
            assertTrue(helper.jsBridge.onBlobStart("tx-ms-zero", "text/plain", "zero", data.size.toLong()))
            assertTrue(helper.jsBridge.onBlobChunk("tx-ms-zero", 0, Base64.encodeToString(data, Base64.NO_WRAP)))
            helper.jsBridge.onBlobComplete("tx-ms-zero")

            assertFalse(tempZero.exists())
            assertEquals(1, fakeMediaProvider.deleteCount.get())
            assertEquals(0, fakeMediaProvider.records.size)
            assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.FAILED))
            assertFalse(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))

            outcomes.clear()
            fakeMediaProvider.updateMode = FakeMediaDownloadsProvider.UpdateMode.THROW
            val tempThrow = helper.registerTestBlobTransfer("tx-ms-throw", initialMimeType = "text/plain")
            assertTrue(helper.jsBridge.onBlobStart("tx-ms-throw", "text/plain", "throw", data.size.toLong()))
            assertTrue(helper.jsBridge.onBlobChunk("tx-ms-throw", 0, Base64.encodeToString(data, Base64.NO_WRAP)))
            helper.jsBridge.onBlobComplete("tx-ms-throw")

            assertFalse(tempThrow.exists())
            assertEquals(2, fakeMediaProvider.deleteCount.get())
            assertEquals(0, fakeMediaProvider.records.size)
            assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.FAILED))
            assertFalse(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))
        } finally {
            helper.dispose(null)
        }
    }

    @Test
    fun saveInputStreamToPublicDownloads_legacyConcurrentSavesReserveDistinctFilesAndRollbackOnFailure() {
        val legacyDir = Files.createTempDirectory("legacy-dl-concurrent").toFile()
        try {
            val helper =
                createDirectHelper(
                    useMediaStore = false,
                    legacyDownloadsDirProvider = { legacyDir },
                    hasLegacyStoragePermission = { true },
                )
            try {
                val bothStartedLatch = CountDownLatch(2)
                val errors = CopyOnWriteArrayList<Throwable>()

                fun gatedInputStream(content: ByteArray): InputStream {
                    val delegate = ByteArrayInputStream(content)
                    var signaled = false
                    return object : InputStream() {
                        override fun read(): Int = delegate.read()

                        override fun read(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ): Int {
                            if (!signaled) {
                                signaled = true
                                bothStartedLatch.countDown()
                                bothStartedLatch.await(5, TimeUnit.SECONDS)
                            }
                            return delegate.read(b, off, len)
                        }
                    }
                }

                val t1 =
                    Thread {
                        try {
                            helper.saveInputStreamToPublicDownloads(
                                fileName = "report.csv",
                                mimeType = "text/csv",
                                input = gatedInputStream("first-payload".toByteArray(StandardCharsets.UTF_8)),
                            )
                        } catch (t: Throwable) {
                            errors.add(t)
                        }
                    }
                val t2 =
                    Thread {
                        try {
                            helper.saveInputStreamToPublicDownloads(
                                fileName = "report.csv",
                                mimeType = "text/csv",
                                input = gatedInputStream("second-payload".toByteArray(StandardCharsets.UTF_8)),
                            )
                        } catch (t: Throwable) {
                            errors.add(t)
                        }
                    }

                t1.start()
                t2.start()
                t1.join(5000)
                t2.join(5000)

                assertTrue(errors.isEmpty())
                val filesAfterConcurrent = legacyDir.listFiles()?.toList().orEmpty()
                assertEquals(setOf("report.csv", "report (1).csv"), filesAfterConcurrent.map { it.name }.toSet())
                assertEquals(
                    setOf("first-payload", "second-payload"),
                    filesAfterConcurrent.map { it.readText(StandardCharsets.UTF_8) }.toSet(),
                )

                val failingStream =
                    object : InputStream() {
                        override fun read(): Int = throw IOException("Simulated read error")

                        override fun read(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ): Int = throw IOException("Simulated read error")
                    }
                try {
                    helper.saveInputStreamToPublicDownloads(
                        fileName = "broken.csv",
                        mimeType = "text/csv",
                        input = failingStream,
                    )
                    fail("Expected IOException from failing InputStream")
                } catch (_: IOException) {
                    // Expected
                }
                val filesAfterFailure = legacyDir.listFiles()?.toList().orEmpty()
                assertEquals(setOf("report.csv", "report (1).csv"), filesAfterFailure.map { it.name }.toSet())
            } finally {
                helper.dispose(null)
            }
        } finally {
            legacyDir.deleteRecursively()
        }
    }

    @Test
    fun blobBridge_closesStreamAndDeletesTempFileWhenFlushThrows() {
        val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
        val helper = createDirectHelper(outcomeListener = { outcomes.add(it) })
        try {
            val closed = AtomicBoolean(false)
            val tempFile =
                helper.registerTestBlobTransfer(
                    transferId = "tx-flush-fail",
                    initialMimeType = "text/plain",
                    customOutputStreamFactory = { file ->
                        val delegate = FileOutputStream(file)
                        object : OutputStream() {
                            override fun write(b: Int) {
                                delegate.write(b)
                            }

                            override fun write(
                                b: ByteArray,
                                off: Int,
                                len: Int,
                            ) {
                                delegate.write(b, off, len)
                            }

                            override fun flush(): Unit = throw IOException("Simulated disk full on flush")

                            override fun close() {
                                try {
                                    delegate.close()
                                } finally {
                                    closed.set(true)
                                }
                            }
                        }
                    },
                )
            val data = "abc".toByteArray(StandardCharsets.UTF_8)
            assertTrue(helper.jsBridge.onBlobStart("tx-flush-fail", "text/plain", "note", data.size.toLong()))
            assertTrue(helper.jsBridge.onBlobChunk("tx-flush-fail", 0, Base64.encodeToString(data, Base64.NO_WRAP)))
            assertTrue(tempFile.exists())
            assertFalse(closed.get())

            helper.jsBridge.onBlobComplete("tx-flush-fail")

            assertTrue(closed.get())
            assertFalse(tempFile.exists())
            assertEquals(0, fakeMediaProvider.records.size)
            assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.FAILED))
            assertFalse(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))
        } finally {
            helper.dispose(null)
        }
    }

    @Test
    fun blobBridge_enforcesDeclaredTotalSizeAndSupportsZeroOrUnknownSize() {
        val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
        val helper = createDirectHelper(outcomeListener = { outcomes.add(it) })
        try {
            // Declared 2 bytes, delivered 1 byte -> must reject on complete
            val tempTrunc = helper.registerTestBlobTransfer("tx-trunc", initialMimeType = "text/plain")
            assertTrue(helper.jsBridge.onBlobStart("tx-trunc", "text/plain", "trunc", 2L))
            assertTrue(helper.jsBridge.onBlobChunk("tx-trunc", 0, Base64.encodeToString(byteArrayOf(0x41), Base64.NO_WRAP)))
            helper.jsBridge.onBlobComplete("tx-trunc")

            assertFalse(tempTrunc.exists())
            assertEquals(0, fakeMediaProvider.records.size)
            assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.FAILED))
            assertFalse(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))

            // Declared 0 bytes -> valid empty blob file
            outcomes.clear()
            val tempZero = helper.registerTestBlobTransfer("tx-zero", initialMimeType = "text/plain")
            assertTrue(helper.jsBridge.onBlobStart("tx-zero", "text/plain", "empty", 0L))
            helper.jsBridge.onBlobComplete("tx-zero")

            assertFalse(tempZero.exists())
            assertEquals(1, fakeMediaProvider.records.size)
            val emptyRecord = fakeMediaProvider.records.values.first()
            assertEquals("empty.txt", emptyRecord.displayName)
            assertEquals(0, emptyRecord.file.readBytes().size)
            assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))

            // Unknown-size sentinel (-1) -> publishes delivered bytes
            outcomes.clear()
            fakeMediaProvider.clear()
            val payload = "streamed".toByteArray(StandardCharsets.UTF_8)
            val tempUnknown = helper.registerTestBlobTransfer("tx-unknown", initialMimeType = "text/plain")
            assertTrue(helper.jsBridge.onBlobStart("tx-unknown", "text/plain", "streamed", -1L))
            assertTrue(
                helper.jsBridge.onBlobChunk(
                    "tx-unknown",
                    0,
                    Base64.encodeToString(payload, Base64.NO_WRAP),
                ),
            )
            helper.jsBridge.onBlobComplete("tx-unknown")

            assertFalse(tempUnknown.exists())
            assertEquals(1, fakeMediaProvider.records.size)
            val unknownRecord = fakeMediaProvider.records.values.first()
            assertEquals("streamed.txt", unknownRecord.displayName)
            assertArrayEquals(payload, unknownRecord.file.readBytes())
            assertTrue(outcomes.contains(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED))
        } finally {
            helper.dispose(null)
        }
    }

    @Test
    fun publishStagedFileToPublicDownloads_movesWhenSupportedAndFallsBackToCheckedCopy() {
        val downloadsDir = File(context.cacheDir, "legacy_dl_${System.nanoTime()}").apply { mkdirs() }
        val stageDir = File(context.cacheDir, "legacy_stage_${System.nanoTime()}").apply { mkdirs() }
        val moveCalls = AtomicInteger(0)
        val helperWithMove =
            createDirectHelper(
                useMediaStore = false,
                legacyDownloadsDirProvider = { downloadsDir },
                hasLegacyStoragePermission = { true },
                moveFile = { src, dst ->
                    moveCalls.incrementAndGet()
                    src.renameTo(dst)
                },
            )
        val fallbackMoveCalls = AtomicInteger(0)
        val firstChunkLen = 8
        val checkpointVerified = AtomicBoolean(false)
        val helperWithFallback =
            createDirectHelper(
                useMediaStore = false,
                legacyDownloadsDirProvider = { downloadsDir },
                hasLegacyStoragePermission = { true },
                moveFile = { _, _ ->
                    fallbackMoveCalls.incrementAndGet()
                    false
                },
                stagedFileInputOpener = { file ->
                    val delegate = FileInputStream(file)
                    var firstReadDone = false
                    object : InputStream() {
                        override fun read(): Int {
                            val single = ByteArray(1)
                            return if (read(single, 0, 1) == -1) -1 else single[0].toInt() and 0xFF
                        }

                        override fun read(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ): Int {
                            if (!firstReadDone) {
                                firstReadDone = true
                                return delegate.read(b, off, minOf(len, firstChunkLen))
                            }
                            if (!checkpointVerified.get()) {
                                assertFalse(File(downloadsDir, "cross-fs.txt").exists())
                                val tempFiles =
                                    downloadsDir
                                        .listFiles()
                                        ?.filter { it.name.startsWith(".download_") && it.name.endsWith(".tmp") }
                                        .orEmpty()
                                assertEquals(1, tempFiles.size)
                                assertEquals(firstChunkLen.toLong(), tempFiles.single().length())
                                checkpointVerified.set(true)
                            }
                            return delegate.read(b, off, len)
                        }

                        override fun close() {
                            delegate.close()
                        }
                    }
                },
            )
        val helperWithFailingFallback =
            createDirectHelper(
                useMediaStore = false,
                legacyDownloadsDirProvider = { downloadsDir },
                hasLegacyStoragePermission = { true },
                moveFile = { src, _ ->
                    src.writeBytes(ByteArray(32) { 0x55 })
                    false
                },
            )
        try {
            val payload1 = "zero-copy-move-payload".toByteArray(StandardCharsets.UTF_8)
            val staged1 = File(stageDir, "stage1.tmp").apply { writeBytes(payload1) }
            val uri1 = helperWithMove.publishStagedFileToPublicDownloads(staged1, "zero-copy.bin", "application/octet-stream")
            assertNull(uri1)
            assertEquals(1, moveCalls.get())
            assertFalse(staged1.exists())
            val dest1 = File(downloadsDir, "zero-copy.bin")
            assertTrue(dest1.exists())
            assertArrayEquals(payload1, dest1.readBytes())

            val payload2 = "cross-fs-fallback-payload".toByteArray(StandardCharsets.UTF_8)
            val staged2 = File(stageDir, "stage2.tmp").apply { writeBytes(payload2) }
            val uri2 = helperWithFallback.publishStagedFileToPublicDownloads(staged2, "cross-fs.txt", "text/plain")
            assertNull(uri2)
            assertTrue(checkpointVerified.get())
            assertEquals(1, fallbackMoveCalls.get())
            assertFalse(staged2.exists())
            val dest2 = File(downloadsDir, "cross-fs.txt")
            assertTrue(dest2.exists())
            assertArrayEquals(payload2, dest2.readBytes())
            assertEquals(setOf("zero-copy.bin", "cross-fs.txt"), downloadsDir.listFiles()?.map { it.name }?.toSet())

            val oversized = File(stageDir, "oversized.tmp").apply { writeBytes(ByteArray(64) { 0x42 }) }
            try {
                helperWithFallback.publishStagedFileToPublicDownloads(
                    stagedFile = oversized,
                    fileName = "too-big.bin",
                    mimeType = "application/octet-stream",
                    maxBytes = 16L,
                )
                fail("Expected oversized staged publish to throw IOException")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("maximum allowed size"))
            }
            assertFalse(File(downloadsDir, "too-big.bin").exists())

            val grownDuringMove = File(stageDir, "grown.tmp").apply { writeBytes(ByteArray(8) { 0x11 }) }
            try {
                helperWithFailingFallback.publishStagedFileToPublicDownloads(
                    stagedFile = grownDuringMove,
                    fileName = "grown.bin",
                    mimeType = "application/octet-stream",
                    maxBytes = 16L,
                )
                fail("Expected fallback copy exceeding maxBytes to throw IOException")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("maximum allowed size"))
            }
            assertFalse(File(downloadsDir, "grown.bin").exists())
            assertEquals(setOf("zero-copy.bin", "cross-fs.txt"), downloadsDir.listFiles()?.map { it.name }?.toSet())
        } finally {
            helperWithMove.dispose(null)
            helperWithFallback.dispose(null)
            helperWithFailingFallback.dispose(null)
            downloadsDir.deleteRecursively()
            stageDir.deleteRecursively()
        }
    }

    @Test
    fun downloadHttpInProcess_legacyPermissionStagingStopsAndCleansUpOnDispose() {
        val downloadsDir = File(context.cacheDir, "dispose_dl_${System.nanoTime()}").apply { mkdirs() }
        val stageDir = File(context.cacheDir, "webview_downloads").apply { mkdirs() }
        stageDir.listFiles { file -> file.name.endsWith(".tmp") }?.forEach { it.delete() }

        val secondReadEnteredLatch = CountDownLatch(1)
        val disconnectLatch = CountDownLatch(1)
        val disconnectCalled = AtomicBoolean(false)
        val headersMap =
            mutableMapOf(
                "Content-Type" to mutableListOf("application/octet-stream"),
                "Content-Disposition" to mutableListOf("attachment; filename=\"slow.bin\""),
            )
        val connectionOpener: (URL) -> HttpURLConnection = { url ->
            object : HttpURLConnection(url) {
                private val chunkBytes = "initial-chunk-".toByteArray(StandardCharsets.UTF_8)
                private var offset = 0

                override fun connect() = Unit

                override fun usingProxy(): Boolean = false

                override fun disconnect() {
                    disconnectCalled.set(true)
                    disconnectLatch.countDown()
                }

                override fun getResponseCode(): Int = HTTP_OK

                override fun getHeaderField(name: String?): String? =
                    headersMap.entries
                        .firstOrNull { it.key.equals(name, ignoreCase = true) }
                        ?.value
                        ?.firstOrNull()

                override fun getHeaderFields(): MutableMap<String, MutableList<String>> = headersMap

                override fun getInputStream(): InputStream =
                    object : InputStream() {
                        override fun read(): Int {
                            val single = ByteArray(1)
                            return if (read(single, 0, 1) == -1) -1 else single[0].toInt() and 0xFF
                        }

                        override fun read(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ): Int {
                            if (offset < chunkBytes.size) {
                                val count = minOf(len, chunkBytes.size - offset)
                                System.arraycopy(chunkBytes, offset, b, off, count)
                                offset += count
                                return count
                            }
                            secondReadEnteredLatch.countDown()
                            disconnectLatch.await(5, TimeUnit.SECONDS)
                            if (disconnectCalled.get()) {
                                throw IOException("Socket closed")
                            }
                            return -1
                        }
                    }
            }
        }

        val promptCount = AtomicInteger(0)
        val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val helper =
            createDirectHelper(
                ioDispatcher = Dispatchers.IO,
                downloadScope = ioScope,
                useMediaStore = false,
                legacyDownloadsDirProvider = { downloadsDir },
                hasLegacyStoragePermission = { false },
                legacyStoragePermissionRequester =
                    WebViewDownloadHelper.LegacyStoragePermissionRequester { _, onDenied ->
                        promptCount.incrementAndGet()
                        onDenied.run()
                    },
                outcomeListener = { outcomes.add(it) },
                connectionOpener = connectionOpener,
            )
        val stagingDoneLatch = CountDownLatch(1)
        val stagingError = AtomicReference<Throwable?>(null)
        try {
            ioScope.launch {
                try {
                    helper.downloadHttpInProcess(
                        urlStr = "https://example.com/slow.bin",
                        pageUrl = null,
                        userAgent = null,
                        contentDisposition = null,
                        mimeType = "application/octet-stream",
                        allowCookies = false,
                        allowHttp = true,
                        useBuiltinPdfViewer = false,
                        webAppId = 1,
                    )
                } catch (t: Throwable) {
                    stagingError.set(t)
                } finally {
                    stagingDoneLatch.countDown()
                }
            }

            assertTrue(secondReadEnteredLatch.await(5, TimeUnit.SECONDS))
            val tmpFiles = stageDir.listFiles { file -> file.name.endsWith(".tmp") }
            assertTrue(
                "Expected staged temp file to receive initial bytes before dispose",
                tmpFiles != null && tmpFiles.any { it.length() > 0L },
            )

            helper.dispose(null)

            assertTrue(
                "Expected permission-dependent HTTP staging to stop promptly on dispose",
                stagingDoneLatch.await(3, TimeUnit.SECONDS),
            )
            assertTrue(disconnectCalled.get())
            assertNull(stagingError.get())
            assertEquals(0, promptCount.get())
            assertTrue(outcomes.isEmpty())
            assertTrue(stageDir.listFiles { file -> file.name.endsWith(".tmp") }.isNullOrEmpty())
            assertTrue(downloadsDir.listFiles().isNullOrEmpty())
        } finally {
            disconnectLatch.countDown()
            helper.dispose(null)
            ioScope.cancel()
            downloadsDir.deleteRecursively()
        }
    }

    @Test
    fun downloadHttpInProcess_legacyPermissionDispatchExceptionSettlesOnceAndDeletesStage() {
        val downloadsDir = File(context.cacheDir, "dispatch_fail_dl_${System.nanoTime()}").apply { mkdirs() }
        val stageDir = File(context.cacheDir, "webview_downloads").apply { mkdirs() }
        stageDir.listFiles { file -> file.name.endsWith(".tmp") }?.forEach { it.delete() }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/dispatch-fail.bin") { exchange ->
            val payload = "legacy-dispatch-fail".toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.responseHeaders.add("Content-Disposition", "attachment; filename=\"dispatch-fail.bin\"")
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()

        val permissionGranted = AtomicBoolean(false)
        val capturedGranted = AtomicReference<Runnable?>(null)
        val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
        val helper =
            createDirectHelper(
                useMediaStore = false,
                legacyDownloadsDirProvider = { downloadsDir },
                hasLegacyStoragePermission = { permissionGranted.get() },
                legacyStoragePermissionRequester =
                    WebViewDownloadHelper.LegacyStoragePermissionRequester { onGranted, _ ->
                        capturedGranted.set(onGranted)
                        throw IllegalStateException("Simulated dispatch exception")
                    },
                outcomeListener = { outcomes.add(it) },
            )
        try {
            val url = "http://127.0.0.1:${server.address.port}/dispatch-fail.bin"
            runBlocking {
                helper.downloadHttpInProcess(
                    urlStr = url,
                    pageUrl = null,
                    userAgent = null,
                    contentDisposition = null,
                    mimeType = "application/octet-stream",
                    allowCookies = false,
                    allowHttp = true,
                    useBuiltinPdfViewer = false,
                    webAppId = 1,
                )
            }

            assertNotNull(capturedGranted.get())
            assertEquals(listOf(WebViewDownloadHelper.DownloadOutcome.FAILED), outcomes)
            assertTrue(stageDir.listFiles { file -> file.name.endsWith(".tmp") }.isNullOrEmpty())

            // Even if a previously captured grant callback later runs, it must be ignored.
            permissionGranted.set(true)
            capturedGranted.get()!!.run()
            assertEquals(listOf(WebViewDownloadHelper.DownloadOutcome.FAILED), outcomes)
            assertTrue(downloadsDir.listFiles().isNullOrEmpty())
        } finally {
            helper.dispose(null)
            server.stop(0)
            downloadsDir.deleteRecursively()
        }
    }

    @Test
    fun downloadHttpInProcess_releasesActivityOwnershipWhenPermissionGrantedBeforeBody() {
        val downloadsDir = File(context.cacheDir, "release_ownership_dl_${System.nanoTime()}").apply { mkdirs() }
        val permissionGranted = AtomicBoolean(false)
        val headersRequestedLatch = CountDownLatch(1)
        val allowHeadersLatch = CountDownLatch(1)
        val bodyReadStartedLatch = CountDownLatch(1)
        val allowBodyFinishLatch = CountDownLatch(1)
        val bodyCompleted = AtomicBoolean(false)
        val disconnectedBeforeBodyDone = AtomicBoolean(false)
        val inputStreamCalls = AtomicInteger(0)
        val headersMap =
            mutableMapOf(
                "Content-Type" to mutableListOf("text/csv"),
                "Content-Disposition" to mutableListOf("attachment; filename=\"report.csv\""),
            )
        val connectionOpener: (URL) -> HttpURLConnection = { url ->
            object : HttpURLConnection(url) {
                private val part1 = "col1,col2\n".toByteArray(StandardCharsets.UTF_8)
                private val part2 = "1,2\n".toByteArray(StandardCharsets.UTF_8)
                private var stage = 0
                private var offset = 0

                override fun connect() = Unit

                override fun usingProxy(): Boolean = false

                override fun disconnect() {
                    if (!bodyCompleted.get()) {
                        disconnectedBeforeBodyDone.set(true)
                        allowBodyFinishLatch.countDown()
                    }
                }

                override fun getResponseCode(): Int {
                    headersRequestedLatch.countDown()
                    allowHeadersLatch.await(5, TimeUnit.SECONDS)
                    return HTTP_OK
                }

                override fun getHeaderField(name: String?): String? =
                    headersMap.entries
                        .firstOrNull { it.key.equals(name, ignoreCase = true) }
                        ?.value
                        ?.firstOrNull()

                override fun getHeaderFields(): MutableMap<String, MutableList<String>> = headersMap

                override fun getInputStream(): InputStream {
                    inputStreamCalls.incrementAndGet()
                    return object : InputStream() {
                        override fun read(): Int {
                            val single = ByteArray(1)
                            return if (read(single, 0, 1) == -1) -1 else single[0].toInt() and 0xFF
                        }

                        override fun read(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ): Int {
                            if (stage == 0) {
                                val count = minOf(len, part1.size - offset)
                                System.arraycopy(part1, offset, b, off, count)
                                offset += count
                                if (offset >= part1.size) {
                                    stage = 1
                                    offset = 0
                                }
                                return count
                            }
                            if (stage == 1) {
                                bodyReadStartedLatch.countDown()
                                allowBodyFinishLatch.await(5, TimeUnit.SECONDS)
                                if (disconnectedBeforeBodyDone.get()) {
                                    throw IOException("Socket closed")
                                }
                                val count = minOf(len, part2.size - offset)
                                System.arraycopy(part2, offset, b, off, count)
                                offset += count
                                if (offset >= part2.size) {
                                    stage = 2
                                }
                                return count
                            }
                            bodyCompleted.set(true)
                            return -1
                        }
                    }
                }
            }
        }

        val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
        val controllableIo = ControllableIoDispatcher()
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val helper =
            createDirectHelper(
                ioDispatcher = controllableIo,
                downloadScope = ioScope,
                useMediaStore = false,
                legacyDownloadsDirProvider = { downloadsDir },
                hasLegacyStoragePermission = { permissionGranted.get() },
                legacyStoragePermissionRequester =
                    WebViewDownloadHelper.LegacyStoragePermissionRequester { _, _ ->
                        fail("Should not prompt once storage permission was granted")
                    },
                outcomeListener = { outcomes.add(it) },
                connectionOpener = connectionOpener,
            )
        val downloadDoneLatch = CountDownLatch(1)
        val downloadError = AtomicReference<Throwable?>(null)
        try {
            ioScope.launch {
                try {
                    helper.downloadHttpInProcess(
                        urlStr = "https://example.com/report.pdf",
                        pageUrl = null,
                        userAgent = null,
                        contentDisposition = null,
                        mimeType = "application/pdf",
                        allowCookies = false,
                        allowHttp = true,
                        useBuiltinPdfViewer = true,
                        webAppId = 1,
                    )
                } catch (t: Throwable) {
                    downloadError.set(t)
                } finally {
                    downloadDoneLatch.countDown()
                }
            }

            assertTrue(headersRequestedLatch.await(5, TimeUnit.SECONDS))
            permissionGranted.set(true)
            allowHeadersLatch.countDown()

            assertTrue(bodyReadStartedLatch.await(5, TimeUnit.SECONDS))
            controllableIo.pauseNewDispatches()
            helper.dispose(null)
            val ranDisposalTasks = controllableIo.runAllQueuedSynchronously()
            assertEquals(0, ranDisposalTasks)
            assertFalse(disconnectedBeforeBodyDone.get())

            allowBodyFinishLatch.countDown()
            assertTrue(downloadDoneLatch.await(5, TimeUnit.SECONDS))
            assertEquals(1, inputStreamCalls.get())
            assertNull(downloadError.get())
            assertFalse(disconnectedBeforeBodyDone.get())
            assertEquals("col1,col2\n1,2\n", File(downloadsDir, "report.csv").readText())
            assertEquals(listOf(WebViewDownloadHelper.DownloadOutcome.SUCCEEDED), outcomes)
        } finally {
            allowHeadersLatch.countDown()
            allowBodyFinishLatch.countDown()
            helper.dispose(null)
            controllableIo.runAllQueuedSynchronously()
            ioScope.cancel()
            downloadsDir.deleteRecursively()
        }
    }

    @Test
    fun downloadHttpInProcess_disposedBeforeHeadersBecomePublicSaveDoesNotPublish() {
        val downloadsDir = File(context.cacheDir, "preheader_dispose_dl_${System.nanoTime()}").apply { mkdirs() }
        val permissionGranted = AtomicBoolean(false)
        val headersRequestedLatch = CountDownLatch(1)
        val allowHeadersLatch = CountDownLatch(1)
        val inputStreamCalls = AtomicInteger(0)
        val disconnectCalls = AtomicInteger(0)
        val headersMap =
            mutableMapOf(
                "Content-Type" to mutableListOf("text/csv"),
                "Content-Disposition" to mutableListOf("attachment; filename=\"report.csv\""),
            )
        val connectionOpener: (URL) -> HttpURLConnection = { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit

                override fun usingProxy(): Boolean = false

                override fun disconnect() {
                    disconnectCalls.incrementAndGet()
                }

                override fun getResponseCode(): Int {
                    headersRequestedLatch.countDown()
                    allowHeadersLatch.await(5, TimeUnit.SECONDS)
                    return HTTP_OK
                }

                override fun getHeaderField(name: String?): String? =
                    headersMap.entries
                        .firstOrNull { it.key.equals(name, ignoreCase = true) }
                        ?.value
                        ?.firstOrNull()

                override fun getHeaderFields(): MutableMap<String, MutableList<String>> = headersMap

                override fun getInputStream(): InputStream {
                    inputStreamCalls.incrementAndGet()
                    return ByteArrayInputStream("col1,col2\n".toByteArray(StandardCharsets.UTF_8))
                }
            }
        }

        val outcomes = CopyOnWriteArrayList<WebViewDownloadHelper.DownloadOutcome>()
        val controllableIo = ControllableIoDispatcher()
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val helper =
            createDirectHelper(
                ioDispatcher = controllableIo,
                downloadScope = ioScope,
                useMediaStore = false,
                legacyDownloadsDirProvider = { downloadsDir },
                hasLegacyStoragePermission = { permissionGranted.get() },
                outcomeListener = { outcomes.add(it) },
                connectionOpener = connectionOpener,
            )
        val downloadDoneLatch = CountDownLatch(1)
        val downloadError = AtomicReference<Throwable?>(null)
        try {
            ioScope.launch {
                try {
                    helper.downloadHttpInProcess(
                        urlStr = "https://example.com/report.pdf",
                        pageUrl = null,
                        userAgent = null,
                        contentDisposition = null,
                        mimeType = "application/pdf",
                        allowCookies = false,
                        allowHttp = true,
                        useBuiltinPdfViewer = true,
                        webAppId = 1,
                    )
                } catch (t: Throwable) {
                    downloadError.set(t)
                } finally {
                    downloadDoneLatch.countDown()
                }
            }

            assertTrue(headersRequestedLatch.await(5, TimeUnit.SECONDS))
            controllableIo.pauseNewDispatches()
            helper.dispose(null)
            assertEquals(0, disconnectCalls.get())
            assertEquals(1, controllableIo.queuedTaskCount())

            permissionGranted.set(true)
            allowHeadersLatch.countDown()

            assertTrue(downloadDoneLatch.await(5, TimeUnit.SECONDS))
            assertEquals(0, inputStreamCalls.get())
            assertEquals(1, disconnectCalls.get())
            assertEquals(1, controllableIo.queuedTaskCount())
            assertNull(downloadError.get())
            assertTrue(outcomes.isEmpty())
            assertTrue(downloadsDir.listFiles().isNullOrEmpty())

            assertEquals(1, controllableIo.runAllQueuedSynchronously())
            assertEquals(2, disconnectCalls.get())
        } finally {
            allowHeadersLatch.countDown()
            helper.dispose(null)
            controllableIo.runAllQueuedSynchronously()
            ioScope.cancel()
            downloadsDir.deleteRecursively()
        }
    }

    private fun createDirectHelper(
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        downloadScope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher),
        useMediaStore: Boolean = true,
        legacyDownloadsDirProvider: () -> File = { context.cacheDir },
        hasLegacyStoragePermission: () -> Boolean = { true },
        legacyStoragePermissionRequester: WebViewDownloadHelper.LegacyStoragePermissionRequester? = null,
        outcomeListener: ((WebViewDownloadHelper.DownloadOutcome) -> Unit)? = null,
        moveFile: (File, File) -> Boolean = { src, dst -> src.renameTo(dst) },
        connectionOpener: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
        stagedFileInputOpener: (File) -> InputStream = { FileInputStream(it) },
    ): WebViewDownloadHelper =
        WebViewDownloadHelper(
            activity = activity,
            ioDispatcher = ioDispatcher,
            mainDispatcher = Dispatchers.Unconfined,
            customBlobExecutor = Executor { it.run() },
            cookieProvider = { null },
            cookieSetter = { _, _ -> },
            downloadScope = downloadScope,
            useMediaStore = useMediaStore,
            legacyDownloadsDirProvider = legacyDownloadsDirProvider,
            hasLegacyStoragePermission = hasLegacyStoragePermission,
            legacyStoragePermissionRequester = legacyStoragePermissionRequester,
            outcomeListener = outcomeListener,
            moveFile = moveFile,
            connectionOpener = connectionOpener,
            stagedFileInputOpener = stagedFileInputOpener,
        )

    private class ControllableIoDispatcher : CoroutineDispatcher() {
        private val paused = AtomicBoolean(false)
        private val queuedTasks = ConcurrentLinkedQueue<Runnable>()

        fun pauseNewDispatches() {
            paused.set(true)
        }

        fun queuedTaskCount(): Int = queuedTasks.size

        fun runAllQueuedSynchronously(): Int {
            var ran = 0
            while (true) {
                val task = queuedTasks.poll() ?: break
                task.run()
                ran++
            }
            return ran
        }

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            if (paused.get()) {
                queuedTasks.add(block)
            } else {
                Dispatchers.IO.dispatch(context, block)
            }
        }
    }

    private class FakeMediaDownloadsProvider(
        private val rootCacheDir: File,
    ) : ContentProvider() {
        enum class UpdateMode {
            NORMAL,
            RETURN_ZERO,
            THROW,
        }

        data class SavedRecord(
            val file: File,
            val displayName: String,
            val mimeType: String,
            var isPending: Int,
        )

        val records = ConcurrentHashMap<Int, SavedRecord>()
        val deleteCount = AtomicInteger(0)

        @Volatile
        var updateMode: UpdateMode = UpdateMode.NORMAL
        private val nextId = AtomicInteger(1)

        override fun onCreate(): Boolean = true

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri {
            val id = nextId.getAndIncrement()
            val dir = File(rootCacheDir, "test_mediastore").apply { mkdirs() }
            val file = File(dir, "dl_$id.dat")
            val displayName = values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) ?: "download"
            val mimeType = values?.getAsString(MediaStore.MediaColumns.MIME_TYPE) ?: "application/octet-stream"
            val isPending = values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING) ?: 0
            records[id] = SavedRecord(file, displayName, mimeType, isPending)
            return Uri.parse("content://${MediaStore.AUTHORITY}/external/downloads/$id")
        }

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor {
            val id = uri.lastPathSegment?.toIntOrNull() ?: throw IllegalArgumentException("Invalid URI $uri")
            val record = records[id] ?: throw IllegalArgumentException("Unknown URI $uri")
            return ParcelFileDescriptor.open(
                record.file,
                ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE,
            )
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            when (updateMode) {
                UpdateMode.RETURN_ZERO -> return 0
                UpdateMode.THROW -> throw IllegalStateException("Simulated MediaStore update failure")
                UpdateMode.NORMAL -> {
                    val id = uri.lastPathSegment?.toIntOrNull() ?: return 0
                    val record = records[id] ?: return 0
                    values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING)?.let {
                        record.isPending = it
                    }
                    return 1
                }
            }
        }

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            deleteCount.incrementAndGet()
            val id = uri.lastPathSegment?.toIntOrNull() ?: return 0
            val removed = records.remove(id) ?: return 0
            removed.file.delete()
            return 1
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = null

        override fun getType(uri: Uri): String? = null

        fun clear() {
            records.values.forEach { it.file.delete() }
            records.clear()
            updateMode = UpdateMode.NORMAL
            deleteCount.set(0)
        }
    }
}
