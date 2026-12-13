package com.cylonid.nativealpha.util

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.webkit.WebChromeClient
import androidx.core.content.FileProvider
import timber.log.Timber
import java.io.File
import java.util.Locale
import java.util.UUID

object WebViewFileChooserHelper {
    private const val CAMERA_CACHE_SUBDIR = "camera_captures"
    private const val STALE_CAPTURE_AGE_MS = 24L * 60L * 60L * 1000L

    data class ResolvedAcceptTypes(
        val primaryMimeType: String,
        val extraMimeTypes: Array<String>?,
        val isImageOnly: Boolean,
        val isVideoOnly: Boolean,
        val acceptsImages: Boolean,
        val acceptsVideos: Boolean,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as ResolvedAcceptTypes
            if (primaryMimeType != other.primaryMimeType) return false
            if (!extraMimeTypes.contentEquals(other.extraMimeTypes)) return false
            if (isImageOnly != other.isImageOnly) return false
            if (isVideoOnly != other.isVideoOnly) return false
            if (acceptsImages != other.acceptsImages) return false
            if (acceptsVideos != other.acceptsVideos) return false
            return true
        }

        override fun hashCode(): Int {
            var result = primaryMimeType.hashCode()
            result = 31 * result + (extraMimeTypes?.contentHashCode() ?: 0)
            result = 31 * result + isImageOnly.hashCode()
            result = 31 * result + isVideoOnly.hashCode()
            result = 31 * result + acceptsImages.hashCode()
            result = 31 * result + acceptsVideos.hashCode()
            return result
        }
    }

    data class CameraCaptureRequest(
        val intent: Intent,
        val uri: Uri,
        val file: File,
    )

    @JvmStatic
    fun resolveAcceptTypes(acceptTypes: Array<out String?>?): ResolvedAcceptTypes {
        val tokens =
            acceptTypes
                ?.flatMap { entry -> entry?.split(",") ?: emptyList() }
                ?.map { it.trim().lowercase(Locale.ROOT) }
                ?.filter { it.isNotEmpty() }
                .orEmpty()

        if (tokens.isEmpty()) {
            return ResolvedAcceptTypes(
                primaryMimeType = "*/*",
                extraMimeTypes = null,
                isImageOnly = false,
                isVideoOnly = false,
                acceptsImages = true,
                acceptsVideos = true,
            )
        }

        var hasWildcard = false
        var hasUnresolvedToken = false
        val resolved = LinkedHashSet<String>()

        for (token in tokens) {
            if (token == "*/*" || token == "*") {
                hasWildcard = true
            } else if (token.startsWith(".")) {
                val mappedMime = Utility.mimeTypeForExtension(token)
                if (mappedMime == null) {
                    hasUnresolvedToken = true
                } else {
                    resolved.add(mappedMime)
                }
            } else {
                val normalized = Utility.normalizeMimeType(token)
                if (normalized.isEmpty()) {
                    hasUnresolvedToken = true
                } else {
                    resolved.add(normalized)
                }
            }
        }

        if (hasWildcard || hasUnresolvedToken || resolved.isEmpty()) {
            return ResolvedAcceptTypes(
                primaryMimeType = "*/*",
                extraMimeTypes = null,
                isImageOnly = false,
                isVideoOnly = false,
                acceptsImages = true,
                acceptsVideos = true,
            )
        }

        val isImageOnly = resolved.all { it.startsWith("image/") }
        val isVideoOnly = resolved.all { it.startsWith("video/") }
        val isAudioOnly = resolved.all { it.startsWith("audio/") }
        val acceptsImages = resolved.any { it.startsWith("image/") }
        val acceptsVideos = resolved.any { it.startsWith("video/") }

        val primaryMimeType: String
        val extraMimeTypes: Array<String>?

        if (resolved.size == 1) {
            primaryMimeType = resolved.first()
            extraMimeTypes = null
        } else if (isImageOnly) {
            primaryMimeType = "image/*"
            extraMimeTypes = if ("image/*" in resolved) null else resolved.toTypedArray()
        } else if (isVideoOnly) {
            primaryMimeType = "video/*"
            extraMimeTypes = if ("video/*" in resolved) null else resolved.toTypedArray()
        } else if (isAudioOnly) {
            primaryMimeType = "audio/*"
            extraMimeTypes = if ("audio/*" in resolved) null else resolved.toTypedArray()
        } else {
            primaryMimeType = "*/*"
            extraMimeTypes = resolved.toTypedArray()
        }

        return ResolvedAcceptTypes(
            primaryMimeType = primaryMimeType,
            extraMimeTypes = extraMimeTypes,
            isImageOnly = isImageOnly,
            isVideoOnly = isVideoOnly,
            acceptsImages = acceptsImages,
            acceptsVideos = acceptsVideos,
        )
    }

    @JvmStatic
    fun buildPickerIntents(params: WebChromeClient.FileChooserParams?): List<Intent> {
        val resolved = resolveAcceptTypes(params?.acceptTypes)
        val allowMultiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE

        val getContentIntent =
            Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = resolved.primaryMimeType
                if (resolved.extraMimeTypes != null && resolved.extraMimeTypes.isNotEmpty()) {
                    putExtra(Intent.EXTRA_MIME_TYPES, resolved.extraMimeTypes)
                }
                if (allowMultiple) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }

        val openDocumentIntent =
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = resolved.primaryMimeType
                if (resolved.extraMimeTypes != null && resolved.extraMimeTypes.isNotEmpty()) {
                    putExtra(Intent.EXTRA_MIME_TYPES, resolved.extraMimeTypes)
                }
                if (allowMultiple) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }

        val fallbackIntent =
            Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                if (allowMultiple) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }

        return listOf(getContentIntent, openDocumentIntent, fallbackIntent)
    }

    @JvmStatic
    fun createCameraCaptureRequest(
        context: Context,
        isVideo: Boolean,
    ): CameraCaptureRequest? {
        var captureFile: File? = null
        return try {
            val dir = File(context.cacheDir, CAMERA_CACHE_SUBDIR)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            pruneStaleFiles(dir)

            val ext = if (isVideo) "mp4" else "jpg"
            captureFile = File(dir, "capture_${System.currentTimeMillis()}_${UUID.randomUUID()}.$ext")
            if (!captureFile.exists()) {
                captureFile.createNewFile()
            }
            val authority = "${context.applicationContext.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, captureFile)

            val action = if (isVideo) MediaStore.ACTION_VIDEO_CAPTURE else MediaStore.ACTION_IMAGE_CAPTURE
            val intent =
                Intent(action).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    clipData = ClipData.newRawUri("", uri)
                    addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

            CameraCaptureRequest(intent = intent, uri = uri, file = captureFile)
        } catch (e: Exception) {
            Timber.w(e, "Failed to prepare camera capture request")
            captureFile?.let { deleteQuietly(it) }
            null
        }
    }

    @JvmStatic
    fun parseFileChooserResult(
        resultCode: Int,
        data: Intent?,
        cameraCaptureUri: Uri?,
        cameraCaptureFile: File?,
    ): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK) {
            deleteQuietly(cameraCaptureFile)
            return null
        }

        val uris = LinkedHashSet<Uri>()

        val clipData = data?.clipData
        if (clipData != null) {
            for (i in 0 until clipData.itemCount) {
                clipData.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }

        if (uris.isEmpty()) {
            data?.data?.let { uris.add(it) }
        }

        if (uris.isEmpty() && data != null) {
            WebChromeClient.FileChooserParams
                .parseResult(resultCode, data)
                ?.forEach { uris.add(it) }
        }

        if (uris.isEmpty() && cameraCaptureUri != null) {
            val fileValid =
                cameraCaptureFile == null || (cameraCaptureFile.exists() && cameraCaptureFile.length() > 0L)
            if (fileValid) {
                uris.add(cameraCaptureUri)
            } else {
                deleteQuietly(cameraCaptureFile)
            }
        }

        return if (uris.isEmpty()) null else uris.toTypedArray()
    }

    @JvmStatic
    fun deleteQuietly(file: File?) {
        if (file == null) return
        try {
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {
            // Best effort cleanup
        }
    }

    private fun pruneStaleFiles(dir: File) {
        try {
            val cutoff = System.currentTimeMillis() - STALE_CAPTURE_AGE_MS
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
            // Best effort cleanup
        }
    }
}
