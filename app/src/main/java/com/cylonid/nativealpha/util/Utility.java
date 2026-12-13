package com.cylonid.nativealpha.util;

import android.net.Uri;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Utility {

	private static final int MAX_FILENAME_UTF8_BYTES = 180;
	private static final int MAX_EXTENSION_UTF8_BYTES = 20;

	private static final Map<String, String> MIME_ALIAS_MAP;
	private static final Map<String, String> MIME_TO_EXT_MAP;
	private static final Map<String, String> EXT_TO_MIME_MAP;

	static {
		Map<String, String> aliases = new HashMap<>();
		aliases.put("image/jpg", "image/jpeg");
		aliases.put("image/pjpeg", "image/jpeg");
		aliases.put("image/x-png", "image/png");
		aliases.put("audio/mp3", "audio/mpeg");
		aliases.put("text/x-comma-separated-values", "text/csv");
		aliases.put("application/csv", "text/csv");
		MIME_ALIAS_MAP = Collections.unmodifiableMap(aliases);

		Map<String, String> mimeToExt = new HashMap<>();
		mimeToExt.put("image/webp", "webp");
		mimeToExt.put("image/heic", "heic");
		mimeToExt.put("image/heif", "heif");
		mimeToExt.put("image/avif", "avif");
		mimeToExt.put("image/png", "png");
		mimeToExt.put("image/jpeg", "jpg");
		mimeToExt.put("image/gif", "gif");
		mimeToExt.put("image/svg+xml", "svg");
		mimeToExt.put("text/csv", "csv");
		mimeToExt.put("text/markdown", "md");
		mimeToExt.put("text/plain", "txt");
		mimeToExt.put("text/html", "html");
		mimeToExt.put("text/x-python", "py");
		mimeToExt.put("application/json", "json");
		mimeToExt.put("application/pdf", "pdf");
		mimeToExt.put("application/zip", "zip");
		mimeToExt.put("application/msword", "doc");
		mimeToExt.put("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx");
		mimeToExt.put("application/vnd.ms-excel", "xls");
		mimeToExt.put("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx");
		mimeToExt.put("application/vnd.ms-powerpoint", "ppt");
		mimeToExt.put("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx");
		mimeToExt.put("audio/mpeg", "mp3");
		mimeToExt.put("audio/wav", "wav");
		mimeToExt.put("audio/ogg", "ogg");
		mimeToExt.put("video/mp4", "mp4");
		mimeToExt.put("video/webm", "webm");
		MIME_TO_EXT_MAP = Collections.unmodifiableMap(mimeToExt);

		Map<String, String> extToMime = new HashMap<>();
		extToMime.put("webp", "image/webp");
		extToMime.put("heic", "image/heic");
		extToMime.put("heif", "image/heif");
		extToMime.put("avif", "image/avif");
		extToMime.put("png", "image/png");
		extToMime.put("jpg", "image/jpeg");
		extToMime.put("jpeg", "image/jpeg");
		extToMime.put("gif", "image/gif");
		extToMime.put("svg", "image/svg+xml");
		extToMime.put("csv", "text/csv");
		extToMime.put("md", "text/markdown");
		extToMime.put("markdown", "text/markdown");
		extToMime.put("txt", "text/plain");
		extToMime.put("html", "text/html");
		extToMime.put("htm", "text/html");
		extToMime.put("py", "text/x-python");
		extToMime.put("json", "application/json");
		extToMime.put("xml", "application/xml");
		extToMime.put("pdf", "application/pdf");
		extToMime.put("zip", "application/zip");
		extToMime.put("doc", "application/msword");
		extToMime.put("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
		extToMime.put("xls", "application/vnd.ms-excel");
		extToMime.put("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
		extToMime.put("ppt", "application/vnd.ms-powerpoint");
		extToMime.put("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation");
		extToMime.put("mp3", "audio/mpeg");
		extToMime.put("wav", "audio/wav");
		extToMime.put("ogg", "audio/ogg");
		extToMime.put("m4a", "audio/mp4");
		extToMime.put("flac", "audio/flac");
		extToMime.put("aac", "audio/aac");
		extToMime.put("mp4", "video/mp4");
		extToMime.put("webm", "video/webm");
		extToMime.put("mov", "video/quicktime");
		extToMime.put("mkv", "video/x-matroska");
		EXT_TO_MIME_MAP = Collections.unmodifiableMap(extToMime);
	}

	public static void Assert(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	@NonNull
	public static String getFileNameFromDownload(@Nullable String url, @Nullable String content_disposition,
			@Nullable String mime_type) {
		return getFileNameFromDownload(url, content_disposition, mime_type, null);
	}

	@NonNull
	public static String getFileNameFromDownload(@Nullable String url, @Nullable String contentDisposition,
			@Nullable String mimeType, @Nullable String suggestedName) {
		String normalizedMime = normalizeMimeType(mimeType);
		String rawName = extractFileNameFromContentDisposition(contentDisposition);

		if (isBlank(rawName) && !isBlank(suggestedName)) {
			rawName = suggestedName.trim();
		}

		if (isBlank(rawName) && isHttpOrHttpsUrl(url)) {
			rawName = extractQueryFileName(url);
		}

		if (isBlank(rawName) && isHttpOrHttpsUrl(url)) {
			try {
				rawName = URLUtil.guessFileName(url, contentDisposition,
						normalizedMime.isEmpty() ? null : normalizedMime);
			} catch (Exception ignored) {
				rawName = null;
			}
		}

		if (isBlank(rawName)) {
			rawName = "download";
		}

		return sanitizeDownloadFileName(rawName, normalizedMime);
	}

	@Nullable
	public static String extractFileNameFromContentDisposition(@Nullable String contentDisposition) {
		if (isBlank(contentDisposition)) {
			return null;
		}
		List<String> parts = splitSemicolonOutsideQuotes(contentDisposition);
		String fallbackQuoted = null;

		for (String part : parts) {
			String trimmed = part.trim();
			if (trimmed.isEmpty()) {
				continue;
			}
			int eqIdx = trimmed.indexOf('=');
			if (eqIdx <= 0) {
				continue;
			}
			String key = trimmed.substring(0, eqIdx).trim().toLowerCase(Locale.ROOT);
			String val = trimmed.substring(eqIdx + 1).trim();

			if ("filename*".equals(key)) {
				String decoded = decodeRfc5987Value(val);
				if (!isBlank(decoded)) {
					return decoded;
				}
			} else if ("filename".equals(key) && fallbackQuoted == null) {
				String parsed = unquoteHeaderParam(val);
				if (!isBlank(parsed)) {
					fallbackQuoted = parsed;
				}
			}
		}
		return fallbackQuoted;
	}

	@NonNull
	public static String sanitizeDownloadFileName(@Nullable String rawName, @Nullable String mimeType) {
		String normalizedMime = normalizeMimeType(mimeType);
		String name = rawName == null ? "" : rawName.trim();

		int lastSlash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		if (lastSlash >= 0 && lastSlash < name.length() - 1) {
			name = name.substring(lastSlash + 1);
		} else if (lastSlash >= 0) {
			name = name.replace("/", "_").replace("\\", "_");
		}

		name = name.replaceAll("[\\u0000-\\u001F\\u007F/:*?\"<>|]", "_").trim();
		int start = 0;
		int len = name.length();
		while (start < len && (name.charAt(start) == '.' || name.charAt(start) <= ' ')) {
			start++;
		}
		if (start > 0) {
			name = name.substring(start);
		}

		if (name.isEmpty()) {
			name = "download";
		}

		if (!normalizedMime.isEmpty() && !"application/octet-stream".equals(normalizedMime)) {
			String ext = extensionForMimeType(normalizedMime);
			if (!isBlank(ext)) {
				int lastDot = name.lastIndexOf('.');
				boolean hasExt = lastDot > 0 && lastDot < name.length() - 1;
				if (!hasExt) {
					name = name + "." + ext;
				} else if ("bin".equalsIgnoreCase(name.substring(lastDot + 1))) {
					name = name.substring(0, lastDot + 1) + ext;
				}
			}
		}

		return truncateUtf8FileName(name);
	}

	@NonNull
	public static String normalizeMimeType(@Nullable String mimeType) {
		if (isBlank(mimeType)) {
			return "";
		}
		String base = mimeType;
		int semiIdx = base.indexOf(';');
		if (semiIdx >= 0) {
			base = base.substring(0, semiIdx);
		}
		base = base.trim().toLowerCase(Locale.ROOT);
		if (base.isEmpty()) {
			return "";
		}
		String mapped = MIME_ALIAS_MAP.get(base);
		if (mapped != null) {
			base = mapped;
		}
		int slashIdx = base.indexOf('/');
		if (slashIdx <= 0 || slashIdx >= base.length() - 1) {
			return "";
		}
		if (base.indexOf('/', slashIdx + 1) >= 0) {
			return "";
		}
		return base;
	}

	@Nullable
	public static String extensionForMimeType(@Nullable String mimeType) {
		String normalized = normalizeMimeType(mimeType);
		if (normalized.isEmpty()) {
			return null;
		}
		String mapped = MIME_TO_EXT_MAP.get(normalized);
		if (mapped != null) {
			return mapped;
		}
		try {
			String systemExt = MimeTypeMap.getSingleton().getExtensionFromMimeType(normalized);
			if (!isBlank(systemExt)) {
				return systemExt.toLowerCase(Locale.ROOT);
			}
		} catch (Exception ignored) {
			// Fallback map already checked
		}
		return null;
	}

	@Nullable
	public static String mimeTypeForExtension(@Nullable String extension) {
		if (isBlank(extension)) {
			return null;
		}
		String clean = extension.trim().toLowerCase(Locale.ROOT);
		int dotStart = 0;
		while (dotStart < clean.length() && clean.charAt(dotStart) == '.') {
			dotStart++;
		}
		if (dotStart > 0) {
			clean = clean.substring(dotStart);
		}
		if (clean.isEmpty()) {
			return null;
		}
		String mapped = EXT_TO_MIME_MAP.get(clean);
		if (mapped != null) {
			return mapped;
		}
		try {
			String systemMime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(clean);
			if (!isBlank(systemMime)) {
				String normalized = normalizeMimeType(systemMime);
				return normalized.isEmpty() ? null : normalized;
			}
		} catch (Exception ignored) {
			// Fallback map already checked
		}
		return null;
	}

	@NonNull
	public static String decodePercentEncoded(@NonNull String value, @NonNull Charset charset) {
		String plusSafe = value.replace("+", "%2B");
		try {
			return URLDecoder.decode(plusSafe, charset.name());
		} catch (UnsupportedEncodingException e) {
			try {
				return URLDecoder.decode(plusSafe, StandardCharsets.UTF_8.name());
			} catch (UnsupportedEncodingException ignored) {
				return value;
			}
		}
	}

	private static boolean isHttpOrHttpsUrl(@Nullable String url) {
		if (isBlank(url)) {
			return false;
		}
		String lower = url.trim().toLowerCase(Locale.ROOT);
		return lower.startsWith("http://") || lower.startsWith("https://");
	}

	@Nullable
	private static String extractQueryFileName(@NonNull String url) {
		try {
			Uri uri = Uri.parse(url);
			String param = uri.getQueryParameter("filename");
			if (!isBlank(param)) {
				return param.trim();
			}
		} catch (Exception ignored) {
			// Ignore malformed URI
		}
		return null;
	}

	private static List<String> splitSemicolonOutsideQuotes(@NonNull String input) {
		List<String> result = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		boolean inQuotes = false;
		boolean escaped = false;
		for (int i = 0; i < input.length(); i++) {
			char c = input.charAt(i);
			if (escaped) {
				current.append(c);
				escaped = false;
			} else if (c == '\\' && inQuotes) {
				current.append(c);
				escaped = true;
			} else if (c == '"') {
				current.append(c);
				inQuotes = !inQuotes;
			} else if (c == ';' && !inQuotes) {
				result.add(current.toString());
				current.setLength(0);
			} else {
				current.append(c);
			}
		}
		if (current.length() > 0) {
			result.add(current.toString());
		}
		return result;
	}

	@Nullable
	private static String decodeRfc5987Value(@NonNull String rawVal) {
		String val = rawVal.trim();
		if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
			val = val.substring(1, val.length() - 1).trim();
		}
		if (val.isEmpty()) {
			return null;
		}
		Charset charset = StandardCharsets.UTF_8;
		String encodedPart = val;
		int firstQuote = val.indexOf('\'');
		if (firstQuote >= 0) {
			int secondQuote = val.indexOf('\'', firstQuote + 1);
			if (secondQuote > firstQuote) {
				String charsetName = val.substring(0, firstQuote).trim();
				if (!charsetName.isEmpty()) {
					try {
						charset = Charset.forName(charsetName);
					} catch (Exception ignored) {
						charset = StandardCharsets.UTF_8;
					}
				}
				encodedPart = val.substring(secondQuote + 1);
			}
		}
		try {
			return decodePercentEncoded(encodedPart, charset);
		} catch (Exception ignored) {
			return null;
		}
	}

	@NonNull
	private static String unquoteHeaderParam(@NonNull String rawVal) {
		String val = rawVal.trim();
		if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
			String inner = val.substring(1, val.length() - 1);
			StringBuilder sb = new StringBuilder(inner.length());
			boolean escaped = false;
			for (int i = 0; i < inner.length(); i++) {
				char c = inner.charAt(i);
				if (escaped) {
					sb.append(c);
					escaped = false;
				} else if (c == '\\') {
					escaped = true;
				} else {
					sb.append(c);
				}
			}
			return sb.toString().trim();
		}
		return val;
	}

	@NonNull
	private static String truncateUtf8FileName(@NonNull String name) {
		byte[] fullBytes = name.getBytes(StandardCharsets.UTF_8);
		if (fullBytes.length <= MAX_FILENAME_UTF8_BYTES) {
			return name;
		}
		int lastDot = name.lastIndexOf('.');
		String stem = name;
		String extPart = "";
		if (lastDot > 0 && lastDot < name.length() - 1) {
			String candidateExt = name.substring(lastDot);
			if (candidateExt.getBytes(StandardCharsets.UTF_8).length <= MAX_EXTENSION_UTF8_BYTES) {
				stem = name.substring(0, lastDot);
				extPart = candidateExt;
			}
		}
		int extBytesLen = extPart.getBytes(StandardCharsets.UTF_8).length;
		int maxStemBytes = Math.max(1, MAX_FILENAME_UTF8_BYTES - extBytesLen);

		StringBuilder truncated = new StringBuilder();
		int currentBytes = 0;
		for (int i = 0; i < stem.length();) {
			int codePoint = stem.codePointAt(i);
			int charCount = Character.charCount(codePoint);
			String cpStr = stem.substring(i, i + charCount);
			int cpBytes = cpStr.getBytes(StandardCharsets.UTF_8).length;
			if (currentBytes + cpBytes > maxStemBytes) {
				break;
			}
			truncated.append(cpStr);
			currentBytes += cpBytes;
			i += charCount;
		}
		if (truncated.length() == 0) {
			truncated.append("file");
		}
		return truncated + extPart;
	}

	private static boolean isBlank(@Nullable String value) {
		return value == null || value.trim().isEmpty();
	}
}
