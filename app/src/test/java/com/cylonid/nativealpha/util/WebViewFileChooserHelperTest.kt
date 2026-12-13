package com.cylonid.nativealpha.util

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.webkit.WebChromeClient
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewFileChooserHelperTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        clearFileProviderCache()
        context = ApplicationProvider.getApplicationContext()
    }

    @org.junit.After
    fun tearDown() {
        clearFileProviderCache()
    }

    @Test
    fun resolveAcceptTypes_nullOrEmpty_returnsAllWildcard() {
        for (input in listOf(null, emptyArray(), arrayOf("", "  "))) {
            val resolved = WebViewFileChooserHelper.resolveAcceptTypes(input)
            assertEquals("*/*", resolved.primaryMimeType)
            assertNull(resolved.extraMimeTypes)
            assertFalse(resolved.isImageOnly)
            assertFalse(resolved.isVideoOnly)
            assertTrue(resolved.acceptsImages)
            assertTrue(resolved.acceptsVideos)
        }
    }

    @Test
    fun resolveAcceptTypes_geminiImageTypes_usesImagePrimaryWithExtraMimeTypes() {
        val resolved =
            WebViewFileChooserHelper.resolveAcceptTypes(
                arrayOf("image/png", "image/jpeg", "image/webp", "image/heic", "image/heif"),
            )
        assertEquals("image/*", resolved.primaryMimeType)
        assertArrayEquals(
            arrayOf("image/png", "image/jpeg", "image/webp", "image/heic", "image/heif"),
            resolved.extraMimeTypes,
        )
        assertTrue(resolved.isImageOnly)
        assertFalse(resolved.isVideoOnly)
        assertTrue(resolved.acceptsImages)
        assertFalse(resolved.acceptsVideos)
    }

    @Test
    fun resolveAcceptTypes_commaSeparatedSingleElementAndExtensions_resolvesCorrectly() {
        val resolved =
            WebViewFileChooserHelper.resolveAcceptTypes(
                arrayOf(".jpg, .heic, image/x-png"),
            )
        assertEquals("image/*", resolved.primaryMimeType)
        assertArrayEquals(
            arrayOf("image/jpeg", "image/heic", "image/png"),
            resolved.extraMimeTypes,
        )
        assertTrue(resolved.isImageOnly)
    }

    @Test
    fun resolveAcceptTypes_singleAlias_normalizesWithoutExtraMimeTypes() {
        val resolved = WebViewFileChooserHelper.resolveAcceptTypes(arrayOf("image/jpg"))
        assertEquals("image/jpeg", resolved.primaryMimeType)
        assertNull(resolved.extraMimeTypes)
        assertTrue(resolved.isImageOnly)
    }

    @Test
    fun resolveAcceptTypes_unresolvedExtensionFallsBackToWildcard() {
        val resolved =
            WebViewFileChooserHelper.resolveAcceptTypes(
                arrayOf("image/png", ".pdf", ".py", ".unknownextxyz"),
            )
        assertEquals("*/*", resolved.primaryMimeType)
        assertNull(resolved.extraMimeTypes)
        assertFalse(resolved.isImageOnly)
        assertTrue(resolved.acceptsImages)
    }

    @Test
    fun resolveAcceptTypes_mixedKnownCategories_usesWildcardWithExtraMimeTypes() {
        val resolved = WebViewFileChooserHelper.resolveAcceptTypes(arrayOf("image/png", ".pdf"))
        assertEquals("*/*", resolved.primaryMimeType)
        assertArrayEquals(arrayOf("image/png", "application/pdf"), resolved.extraMimeTypes)
        assertFalse(resolved.isImageOnly)
        assertTrue(resolved.acceptsImages)
        assertFalse(resolved.acceptsVideos)
    }

    @Test
    fun resolveAcceptTypes_videoOnly_setsVideoFlags() {
        val resolved = WebViewFileChooserHelper.resolveAcceptTypes(arrayOf("video/mp4", "video/webm"))
        assertEquals("video/*", resolved.primaryMimeType)
        assertArrayEquals(arrayOf("video/mp4", "video/webm"), resolved.extraMimeTypes)
        assertFalse(resolved.isImageOnly)
        assertTrue(resolved.isVideoOnly)
        assertFalse(resolved.acceptsImages)
        assertTrue(resolved.acceptsVideos)
    }

    @Test
    fun buildPickerIntents_multiMode_buildsFallbackChainWithAllowMultiple() {
        val params =
            FakeFileChooserParams(
                mode = WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE,
                acceptTypes = arrayOf("image/png", "image/jpeg"),
            )

        val intents = WebViewFileChooserHelper.buildPickerIntents(params)
        assertEquals(3, intents.size)

        assertEquals(Intent.ACTION_GET_CONTENT, intents[0].action)
        assertTrue(intents[0].hasCategory(Intent.CATEGORY_OPENABLE))
        assertEquals("image/*", intents[0].type)
        assertArrayEquals(arrayOf("image/png", "image/jpeg"), intents[0].getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
        assertTrue(intents[0].getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))

        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intents[1].action)
        assertTrue(intents[1].hasCategory(Intent.CATEGORY_OPENABLE))
        assertEquals("image/*", intents[1].type)
        assertArrayEquals(arrayOf("image/png", "image/jpeg"), intents[1].getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
        assertTrue(intents[1].getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))

        assertEquals(Intent.ACTION_GET_CONTENT, intents[2].action)
        assertTrue(intents[2].hasCategory(Intent.CATEGORY_OPENABLE))
        assertEquals("*/*", intents[2].type)
        assertNull(intents[2].getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
        assertTrue(intents[2].getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
    }

    @Test
    fun buildPickerIntents_singleMode_doesNotSetAllowMultiple() {
        val params =
            FakeFileChooserParams(
                mode = WebChromeClient.FileChooserParams.MODE_OPEN,
                acceptTypes = arrayOf("image/png"),
            )

        val intents = WebViewFileChooserHelper.buildPickerIntents(params)
        assertFalse(intents[0].hasExtra(Intent.EXTRA_ALLOW_MULTIPLE))
        assertEquals("image/png", intents[0].type)
        assertNull(intents[0].getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
    }

    @Test
    fun parseFileChooserResult_singlePhotoInClipDataWithNullIntentData_returnsUri() {
        val photoUri = Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/1001")
        val data =
            Intent().apply {
                clipData = ClipData.newRawUri("photo", photoUri)
            }
        assertNull(data.data)

        val parsed = WebViewFileChooserHelper.parseFileChooserResult(Activity.RESULT_OK, data, null, null)
        assertNotNull(parsed)
        assertArrayEquals(arrayOf(photoUri), parsed)
    }

    @Test
    fun parseFileChooserResult_multiplePhotosInClipData_returnsDeduplicatedUris() {
        val uri1 = Uri.parse("content://media/picker/1")
        val uri2 = Uri.parse("content://media/picker/2")
        val clip = ClipData.newRawUri("photos", uri1)
        clip.addItem(ClipData.Item(uri2))
        clip.addItem(ClipData.Item(uri1))
        val data = Intent().apply { clipData = clip }

        val parsed = WebViewFileChooserHelper.parseFileChooserResult(Activity.RESULT_OK, data, null, null)
        assertNotNull(parsed)
        assertArrayEquals(arrayOf(uri1, uri2), parsed)
    }

    @Test
    fun parseFileChooserResult_singleUriInIntentData_returnsUri() {
        val fileUri = Uri.parse("content://com.android.providers.downloads.documents/document/42")
        val data = Intent().apply { this.data = fileUri }

        val parsed = WebViewFileChooserHelper.parseFileChooserResult(Activity.RESULT_OK, data, null, null)
        assertNotNull(parsed)
        assertArrayEquals(arrayOf(fileUri), parsed)
    }

    @Test
    fun parseFileChooserResult_cameraCaptureWithNullDataAndNonEmptyFile_returnsCameraUri() {
        val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
        val captureFile = File(dir, "test_capture.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val captureUri = Uri.parse("content://${context.packageName}.fileprovider/camera_captures/test_capture.jpg")

        val parsed =
            WebViewFileChooserHelper.parseFileChooserResult(
                Activity.RESULT_OK,
                null,
                captureUri,
                captureFile,
            )
        assertNotNull(parsed)
        assertArrayEquals(arrayOf(captureUri), parsed)
        assertTrue(captureFile.exists())
        captureFile.delete()
    }

    @Test
    fun parseFileChooserResult_cameraCaptureWithEmptyFile_deletesFileAndReturnsNull() {
        val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
        val captureFile = File(dir, "empty_capture.jpg").apply { writeBytes(ByteArray(0)) }
        val captureUri = Uri.parse("content://${context.packageName}.fileprovider/camera_captures/empty_capture.jpg")

        val parsed =
            WebViewFileChooserHelper.parseFileChooserResult(
                Activity.RESULT_OK,
                null,
                captureUri,
                captureFile,
            )
        assertNull(parsed)
        assertFalse(captureFile.exists())
    }

    @Test
    fun parseFileChooserResult_canceled_deletesTempFileAndReturnsNull() {
        val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
        val captureFile = File(dir, "canceled_capture.jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val captureUri = Uri.parse("content://${context.packageName}.fileprovider/camera_captures/canceled_capture.jpg")

        val parsed =
            WebViewFileChooserHelper.parseFileChooserResult(
                Activity.RESULT_CANCELED,
                Intent(),
                captureUri,
                captureFile,
            )
        assertNull(parsed)
        assertFalse(captureFile.exists())
    }

    @Test
    fun createCameraCaptureRequest_createsImageAndVideoIntentsWithExtraOutput() {
        val imageReq = WebViewFileChooserHelper.createCameraCaptureRequest(context, isVideo = false)
        assertNotNull(imageReq)
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, imageReq!!.intent.action)
        assertEquals(
            imageReq.uri,
            androidx.core.content.IntentCompat.getParcelableExtra(
                imageReq.intent,
                MediaStore.EXTRA_OUTPUT,
                Uri::class.java,
            ),
        )
        assertTrue(imageReq.file.name.endsWith(".jpg"))
        assertTrue(imageReq.file.exists())
        imageReq.file.delete()

        val videoReq = WebViewFileChooserHelper.createCameraCaptureRequest(context, isVideo = true)
        assertNotNull(videoReq)
        assertEquals(MediaStore.ACTION_VIDEO_CAPTURE, videoReq!!.intent.action)
        assertEquals(
            videoReq.uri,
            androidx.core.content.IntentCompat.getParcelableExtra(
                videoReq.intent,
                MediaStore.EXTRA_OUTPUT,
                Uri::class.java,
            ),
        )
        assertTrue(videoReq.file.name.endsWith(".mp4"))
        assertTrue(videoReq.file.exists())
        videoReq.file.delete()
    }

    private class FakeFileChooserParams(
        private val mode: Int,
        private val acceptTypes: Array<String>,
        private val captureEnabled: Boolean = false,
    ) : WebChromeClient.FileChooserParams() {
        override fun getMode(): Int = mode

        override fun getAcceptTypes(): Array<String> = acceptTypes

        override fun isCaptureEnabled(): Boolean = captureEnabled

        override fun getTitle(): CharSequence? = null

        override fun getFilenameHint(): String? = null

        override fun createIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT)
    }
}
