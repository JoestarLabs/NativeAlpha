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
import kotlinx.coroutines.Dispatchers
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
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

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
    fun parseDataUri_decodesBase64AndUtf8AndRejectsMalformedOrOversized() {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val b64 = Base64.encodeToString(pngBytes, Base64.NO_WRAP)
        val parsedPng = WebViewDownloadHelper.parseDataUri("data:image/png;base64,$b64")
        assertEquals("image/png", parsedPng.mimeType)
        assertArrayEquals(pngBytes, parsedPng.bytes)

        val parsedCsv = WebViewDownloadHelper.parseDataUri("data:text/csv;charset=utf-8,col1%2Ccol2%0Aa%2Bb%2Cc")
        assertEquals("text/csv", parsedCsv.mimeType)
        assertEquals("col1,col2\na+b,c", String(parsedCsv.bytes, StandardCharsets.UTF_8))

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
        val helper = createDirectHelper()
        try {
            // Unknown transferId must be ignored without creating files
            helper.jsBridge.onBlobStart("forged-id", "image/png", "hack.png", 10)
            helper.jsBridge.onBlobChunk("forged-id", 0, Base64.encodeToString(byteArrayOf(1, 2), Base64.NO_WRAP))
            helper.jsBridge.onBlobComplete("forged-id")
            assertEquals(0, fakeMediaProvider.records.size)

            // Out-of-order chunk aborts and removes temp file
            val temp1 = helper.registerTestBlobTransfer("tx-order", initialMimeType = "text/plain")
            helper.jsBridge.onBlobStart("tx-order", "text/plain", "note.txt", 10)
            helper.jsBridge.onBlobChunk("tx-order", 1, Base64.encodeToString(byteArrayOf(1), Base64.NO_WRAP))
            assertFalse(helper.hasActiveTransfer("tx-order"))
            assertFalse(temp1.exists())

            // Exceeding MAX_BLOB_BYTES aborts and cleans up
            val temp2 = helper.registerTestBlobTransfer("tx-huge", initialMimeType = "application/zip")
            helper.jsBridge.onBlobStart(
                "tx-huge",
                "application/zip",
                "huge.zip",
                WebViewDownloadHelper.MAX_BLOB_BYTES + 1L,
            )
            assertFalse(helper.hasActiveTransfer("tx-huge"))
            assertFalse(temp2.exists())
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
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            try {
                server.createContext("/missing") { exchange ->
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
                    } catch (_: IOException) {
                        // Expected
                    }
                    assertEquals(0, fakeMediaProvider.records.size)
                } finally {
                    helper.dispose(null)
                }
            } finally {
                server.stop(0)
            }
        }

    private fun createDirectHelper(): WebViewDownloadHelper =
        WebViewDownloadHelper(
            activity = activity,
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            customBlobExecutor = Executor { it.run() },
            cookieProvider = { null },
            cookieSetter = { _, _ -> },
        )

    private class FakeMediaDownloadsProvider(
        private val rootCacheDir: File,
    ) : ContentProvider() {
        data class SavedRecord(
            val file: File,
            val displayName: String,
            val mimeType: String,
            var isPending: Int,
        )

        val records = ConcurrentHashMap<Int, SavedRecord>()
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
            val id = uri.lastPathSegment?.toIntOrNull() ?: return 0
            val record = records[id] ?: return 0
            values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING)?.let {
                record.isPending = it
            }
            return 1
        }

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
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
        }
    }
}
