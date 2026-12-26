package com.cylonid.nativealpha;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebHistoryItem;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.app.ShareCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;

import com.cylonid.nativealpha.databinding.DialogHttpAuthBinding;
import com.cylonid.nativealpha.helper.AdblockLifecycleHelper;
import com.cylonid.nativealpha.helper.AdblockProviderApiHelper;
import com.cylonid.nativealpha.helper.BiometricPromptHelper;
import com.cylonid.nativealpha.model.AdblockConfig;
import com.cylonid.nativealpha.model.DataManager;
import com.cylonid.nativealpha.model.SandboxManager;
import com.cylonid.nativealpha.model.ScreenOrientation;
import com.cylonid.nativealpha.model.WebApp;
import com.cylonid.nativealpha.model.WebAppDataProvider;
import com.cylonid.nativealpha.util.Const;
import com.cylonid.nativealpha.util.DarkModeUtils;
import com.cylonid.nativealpha.util.DateUtils;
import com.cylonid.nativealpha.util.EntryPointUtils;
import com.cylonid.nativealpha.util.LocaleUtils;
import com.cylonid.nativealpha.util.NotificationUtils;
import com.cylonid.nativealpha.util.ShortcutIconUtils;
import com.cylonid.nativealpha.util.Utility;
import com.cylonid.nativealpha.util.WebViewDownloadHelper;
import com.cylonid.nativealpha.util.WebViewFileChooserHelper;
import com.cylonid.nativealpha.util.WebViewLauncher;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import com.cylonid.nativealpha.ui.webapp.WebAppMenuStyle;
import com.cylonid.nativealpha.ui.webapp.WebViewMenuLauncher;
import com.cylonid.nativealpha.ui.webapp.WebViewMenuListener;
import io.github.edsuns.adfilter.AdFilter;
import io.github.edsuns.adfilter.Filter;
import io.github.edsuns.adfilter.FilterResult;
import timber.log.Timber;
import pub.devrel.easypermissions.EasyPermissions;

public class WebViewActivity extends AppCompatActivity
		implements
			EasyPermissions.PermissionCallbacks,
			WebViewMenuListener {

	// Constants for touchlistener
	private static final int NONE = 0;
	private static final int SWIPE = 1;
	private static final int SWIPE_THRESHOLD = 100;
	int webappID = -1;
	private WebView wv;
	private ProgressBar progressBar;
	private boolean currently_reloading = true;
	private boolean restoreCacheModeAfterReload = false;
	private int savedCacheMode = WebSettings.LOAD_DEFAULT;
	@Nullable
	private String forceClearReloadUrl = null;
	private GeolocationPermissions.Callback mGeoPermissionRequestCallback = null;
	private String mGeoPermissionRequestOrigin = null;
	private PermissionRequest pendingWebPermissionRequest = null;
	private AlertDialog activeWebPermissionDialog = null;
	private int pendingWebPermissionToken = 0;
	private int pendingWebOsToken = -1;
	private int pendingWebOsRequestCode = -1;
	private String pendingWebOsResource = null;
	private final List<String> pendingWebResources = new ArrayList<>();
	private final List<PendingWebResource> pendingWebResourceQueue = new ArrayList<>();
	private final List<PermissionRequest> queuedWebPermissionRequests = new ArrayList<>();
	private final java.util.Set<String> burstDeniedWebResources = new java.util.HashSet<>();

	private static final class PendingWebResource {
		final int titleRes;
		final int messageRes;
		final java.util.function.BooleanSupplier isAllowed;
		final String[] androidPermissions;
		final int requestCode;
		final String webkitResource;
		final String permissionKey;
		final PermissionGrantedCallback successCallback;

		PendingWebResource(int titleRes, int messageRes, java.util.function.BooleanSupplier isAllowed,
				String[] androidPermissions, int requestCode, String webkitResource, String permissionKey,
				PermissionGrantedCallback successCallback) {
			this.titleRes = titleRes;
			this.messageRes = messageRes;
			this.isAllowed = isAllowed;
			this.androidPermissions = androidPermissions;
			this.requestCode = requestCode;
			this.webkitResource = webkitResource;
			this.permissionKey = permissionKey;
			this.successCallback = successCallback;
		}
	}
	private static final class PendingStoragePermissionRequest {
		final Runnable onGranted;
		final Runnable onDenied;

		PendingStoragePermissionRequest(@NonNull Runnable onGranted, @NonNull Runnable onDenied) {
			this.onGranted = onGranted;
			this.onDenied = onDenied;
		}
	}

	private WebViewDownloadHelper downloadHelper;
	private final List<PendingStoragePermissionRequest> pendingStoragePermissionRequests = new ArrayList<>();
	private boolean storagePermissionPromptDispatched = false;
	@VisibleForTesting
	@androidx.annotation.Nullable
	java.util.function.Consumer<String[]> storagePermissionPromptDispatcherForTesting = null;
	private Uri pendingCameraCaptureUri = null;
	private File pendingCameraCaptureFile = null;
	private WebChromeClient.FileChooserParams pendingFileChooserParams = null;
	private Map<String, String> CUSTOM_HEADERS;
	protected ValueCallback<Uri[]> filePathCallback;
	private final ActivityResultLauncher<Intent> fileChooserLauncher = registerForActivityResult(
			new ActivityResultContracts.StartActivityForResult(), result -> {
				ValueCallback<Uri[]> callback = filePathCallback;
				Uri cameraUri = pendingCameraCaptureUri;
				File cameraFile = pendingCameraCaptureFile;
				filePathCallback = null;
				pendingCameraCaptureUri = null;
				pendingCameraCaptureFile = null;
				pendingFileChooserParams = null;
				if (callback != null) {
					Uri[] uris = WebViewFileChooserHelper.parseFileChooserResult(result.getResultCode(),
							result.getData(), cameraUri, cameraFile);
					callback.onReceiveValue(uris);
				} else {
					WebViewFileChooserHelper.deleteQuietly(cameraFile);
				}
			});

	private boolean quitOnNextBackpress = false;
	private final Handler backPressHandler = new Handler(Looper.getMainLooper());
	private final Runnable resetBackPressRunnable = () -> quitOnNextBackpress = false;
	private Handler reload_handler = null;
	private WebApp webapp = null;
	private boolean fallbackToDefaultLongClickBehaviour = false;
	private boolean isBiometricAuthenticated = false;
	private boolean isBiometricPromptShowing = false;

	private AdFilter adFilter;

	private AdblockProviderApiHelper adblockProviderApiHelper;
	private AdblockLifecycleHelper adblockLifecycleHelper;
	private Bitmap mCurrentTaskIcon = null;

	boolean isAdFilterInitialized() {
		return adFilter != null;
	}

	private void updateTaskDescription(String title, Bitmap icon) {
		final String effectiveTitle = (title != null && !title.isEmpty()) ? title : getString(R.string.app_name);
		setTitle(effectiveTitle);
		try {
			if (Build.VERSION.SDK_INT >= 37) {
				// On API 37+, TaskDescription.Builder supports setIcon(Icon).
				ActivityManager.TaskDescription.Builder builder = new ActivityManager.TaskDescription.Builder()
						.setLabel(effectiveTitle);
				if (icon != null) {
					Bitmap scaled = ShortcutIconUtils.downscaleIfNecessary(icon, ShortcutIconUtils.MAX_ICON_DIMENSION);
					builder.setIcon(Icon.createWithBitmap(scaled));
				}
				setTaskDescription(builder.build());
			} else {
				// On API < 37, TaskDescription.Builder only accepts a drawable resource ID
				// (int).
				// To provide a dynamic Bitmap icon, we use the TaskDescription(String, Bitmap)
				// constructor.
				Bitmap scaledIcon = icon != null
						? ShortcutIconUtils.downscaleIfNecessary(icon, ShortcutIconUtils.MAX_ICON_DIMENSION)
						: null;
				@SuppressWarnings("deprecation")
				ActivityManager.TaskDescription td = new ActivityManager.TaskDescription(effectiveTitle, scaledIcon);
				setTaskDescription(td);
			}
		} catch (Exception e) {
			// Ignore if OS does not support task description updates in current state
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		webappID = getIntent().getIntExtra(Const.INTENT_WEBAPPID, -1);
		EntryPointUtils.entryPointReached();
		webapp = DataManager.getInstance().getWebApp(webappID);

		if (webapp == null) {
			// Toast is shown in getWebApp method
			finishAndRemoveTask();
			return;
		}

		boolean isSandboxActivity = WebViewLauncher.isSandboxActivity(this.getClass());
		if (webapp.isUseContainer() != isSandboxActivity) {
			ShortcutIconUtils.syncPinnedShortcutIntents(this, DataManager.getInstance().getActiveWebsites());
			WebViewLauncher.startWebView(webapp, this);
			finishRedirectWithoutTransition();
			return;
		}

		if (WebViewLauncher.moveOtherExistingTaskToFront(webapp, this)) {
			ShortcutIconUtils.syncPinnedShortcutIntents(this, DataManager.getInstance().getActiveWebsites());
			finishRedirectWithoutTransition();
			return;
		}

		if (isSandboxActivity) {
			if (!SandboxManager.isValidSandboxId(webapp.getContainerId())) {
				Timber.e("Invalid containerId %d for sandboxed WebView", webapp.getContainerId());
				finishAndRemoveTask();
				return;
			}
			if (SandboxManager.getInstance().isCurrentProcessUsedByAnotherApp(webapp)) {
				int currentSlot = WebViewLauncher.getSandboxSlotForClass(this.getClass());
				if (WebViewLauncher.startWebViewExcludingSlot(webapp, currentSlot, this)
						|| WebViewLauncher.startWebViewEvictingExcludingSlot(webapp, currentSlot, this)) {
					ShortcutIconUtils.syncPinnedShortcutIntents(this, DataManager.getInstance().getActiveWebsites());
					finishRedirectWithoutTransition();
					return;
				}
				SandboxManager.getInstance().unregisterCurrentProcessWebApp();
				SandboxManager.getInstance().unregisterWebAppFromSandbox(webapp.getContainerId());
				if (!WebViewLauncher.startWebViewInNewProcess(webapp, this)) {
					finishAndRemoveTask();
				}
				return;
			}
		}

		if (webapp.isUseAdblock()) {
			adblockLifecycleHelper = new AdblockLifecycleHelper(this);
			adblockLifecycleHelper.trySyncOperation(() -> {
				adFilter = AdblockLifecycleHelper.initAdFilter(getApplicationContext());
			});

			adblockProviderApiHelper = new AdblockProviderApiHelper(adFilter);
		}
		getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
			@Override
			public void handleOnBackPressed() {
				handleBackPressed();
			}
		});

		// Set the task description as early as possible so Recent Apps shows
		// the web app label instead of the generic app name.
		mCurrentTaskIcon = ShortcutIconUtils.getIcon(this, webapp.getID());
		if (mCurrentTaskIcon == null) {
			mCurrentTaskIcon = ShortcutIconUtils.createMonogramIcon(webapp.getTitle(), 192);
		}
		updateTaskDescription(webapp.getTitle(), mCurrentTaskIcon);
		if (webapp.isBiometricProtection()) {
			promptForBiometricUnlock(() -> {
				setupWebView();
				startAutoreloadIfEnabled();
			});
		} else {
			setupWebView();
		}
	}

	private void finishRedirectWithoutTransition() {
		finishAndRemoveTask();
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0);
		} else {
			suppressLegacyPendingTransition();
		}
	}

	@SuppressWarnings("deprecation")
	private void suppressLegacyPendingTransition() {
		overridePendingTransition(0, 0);
	}

	private void promptForBiometricUnlock(@NonNull Runnable onUnlocked) {
		if (isBiometricPromptShowing) {
			return;
		}
		isBiometricPromptShowing = true;
		new BiometricPromptHelper(WebViewActivity.this).showPrompt(() -> {
			isBiometricPromptShowing = false;
			isBiometricAuthenticated = true;
			onUnlocked.run();
		}, () -> {
			isBiometricPromptShowing = false;
			finish();
		}, getString(R.string.bioprompt_restricted_webapp));
	}

	@SuppressLint("ClickableViewAccessibility")
	private void setupWebView() {

		String processName = Application.getProcessName();
		String packageName = this.getPackageName();

		if (!packageName.equals(processName)) {
			if (!SandboxManager.isValidSandboxId(webapp.getContainerId())) {
				Timber.e("Invalid containerId %d for sandboxed WebView", webapp.getContainerId());
				finishAndRemoveTask();
				return;
			}
			if (SandboxManager.getInstance().isCurrentProcessUsedByAnotherApp(webapp)) {
				int currentSlot = WebViewLauncher.getSandboxSlotForClass(this.getClass());
				if (WebViewLauncher.startWebViewExcludingSlot(webapp, currentSlot, this)
						|| WebViewLauncher.startWebViewEvictingExcludingSlot(webapp, currentSlot, this)) {
					finishAndRemoveTask();
					return;
				}
				SandboxManager.getInstance().unregisterCurrentProcessWebApp();
				SandboxManager.getInstance().unregisterWebAppFromSandbox(webapp.getContainerId());
				if (!WebViewLauncher.startWebViewInNewProcess(webapp, this)) {
					finishAndRemoveTask();
				}
				return;
			}
			try {
				if (!SandboxManager.getInstance().isCurrentProcessInitializedFor(webapp)) {
					WebView.setDataDirectorySuffix(SandboxManager.getDataDirectorySuffix(webapp));
				}
				SandboxManager.getInstance().registerCurrentProcessWebApp(webapp);
				int currentSlot = WebViewLauncher.getSandboxSlotForClass(this.getClass());
				if (currentSlot != Const.NO_CONTAINER) {
					WebViewLauncher.recordLiveSandboxSlot(this, currentSlot, webapp.getID());
					ShortcutIconUtils.syncPinnedShortcutIntents(this, DataManager.getInstance().getActiveWebsites());
				}
			} catch (IllegalStateException e) {
				Timber.e(e, "Failed to set data directory suffix");
			}
		}

		setContentView(R.layout.full_webview);

		if (webapp.isKeepAwake()) {
			getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		}
		applyScreenOrientation();

		String url = webapp.getBaseUrl();

		wv = findViewById(R.id.webview);
		progressBar = findViewById(R.id.progressBar);

		List<AdblockConfig> adblockConfigs = DataManager.getInstance().getSettings().getGlobalWebApp()
				.getAdBlockSettings();
		if (webapp.isUseAdblock() && !adblockConfigs.isEmpty() && adFilter != null) {
			wv.setVisibility(View.GONE);
			wv = findViewById(R.id.adblockwebview);
			wv.setVisibility(View.VISIBLE);

			try {
				adFilter.setupWebView(wv);
				if (adblockProviderApiHelper != null) {
					adblockLifecycleHelper.trySyncOperation(
							() -> adblockProviderApiHelper.synchronizeAdblockProviderWithSettings(adblockConfigs));
				}

				if (adFilter.getViewModel() != null) {
					if (adFilter.getViewModel().getOnDirty() != null) {
						adFilter.getViewModel().getOnDirty().observe(this, none -> wv.clearCache(false));
					}
					if (adFilter.getViewModel().getEnabledFilterCount() != null) {
						adFilter.getViewModel().getEnabledFilterCount().observe(this, count -> {
							if (count != null && count == adblockConfigs.size()) {
								adblockLifecycleHelper.afterAdblockOperation();
							}
						});
					}
				}
			} catch (Throwable t) {
				Timber.e(t, "Error configuring adblock for WebView");
			}
		}

		String currentUa = wv.getSettings().getUserAgentString();
		if (currentUa != null) {
			wv.getSettings().setUserAgentString(currentUa.replace("; wv", ""));
		}
		if (webapp.isUseCustomUserAgent()) {
			if (webapp.getUserAgent() != null && !webapp.getUserAgent().isEmpty()) {
				wv.getSettings().setUserAgentString(
						webapp.getUserAgent().replace("\0", "").replace("\n", "").replace("\r", ""));
			}
		}

		if (webapp.isShowFullscreen()) {
			this.hideSystemBars();
		} else if (DataManager.getInstance().getSettings().getAlwaysShowSoftwareButtons()) {
			this.showSystemBars();
		}
		wv.setWebViewClient(new CustomBrowser());
		wv.getSettings().setSafeBrowsingEnabled(false);
		wv.getSettings().setDomStorageEnabled(true);
		wv.getSettings().setAllowFileAccess(true);
		wv.getSettings().setAllowContentAccess(true);
		wv.getSettings().setBlockNetworkLoads(false);
		// wv.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
		this.setDarkModeIfNeeded();

		wv.getSettings().setJavaScriptEnabled(webapp.isAllowJs());
		downloadHelper = new WebViewDownloadHelper(this, this::requestLegacyStoragePermission);
		downloadHelper.attachToWebView(wv, webapp.isAllowJs());

		CookieManager.getInstance().setAcceptCookie(webapp.isAllowCookies());
		CookieManager.getInstance().setAcceptThirdPartyCookies(wv, webapp.isAllowThirdPartyCookies());

		if (webapp.isBlockImages())
			wv.getSettings().setBlockNetworkImage(true);

		if (webapp.isRequestDesktop()) {
			wv.getSettings().setUserAgentString(Const.DESKTOP_USER_AGENT);
			wv.getSettings().setUseWideViewPort(true);
			wv.getSettings().setLoadWithOverviewMode(true);

			wv.getSettings().setSupportZoom(true);
			wv.getSettings().setBuiltInZoomControls(true);
			wv.getSettings().setDisplayZoomControls(false);

			wv.setScrollBarStyle(WebView.SCROLLBARS_OUTSIDE_OVERLAY);
			wv.setScrollbarFadingEnabled(false);

		}
		if (webapp.isEnableZooming()) {
			wv.getSettings().setSupportZoom(true);
			wv.getSettings().setBuiltInZoomControls(true);
		}

		CUSTOM_HEADERS = initCustomHeaders(webapp.isSendSavedataRequest());
		loadURL(wv, url);
		wv.setWebChromeClient(new CustomWebChromeClient());
		wv.setOnLongClickListener(view -> {
			if (webapp.getAlwaysUseFallbackContextMenu())
				return false;
			if (fallbackToDefaultLongClickBehaviour) {
				fallbackToDefaultLongClickBehaviour = false;
				return false;
			}
			showWebViewPopupMenu();
			return true;
		});

		wv.setDownloadListener(this::handleDownloadRequest);
		wv.setOnTouchListener(new View.OnTouchListener() {
			private int mode = NONE;
			private float startX;
			private float stopX;
			private float startY;
			private float stopY;

			@Override
			public boolean onTouch(View v, MotionEvent event) {
				if (WebViewActivity.this.webapp != null && WebViewActivity.this.webapp.isRequestDesktop())
					return false;

				switch (event.getAction() & MotionEvent.ACTION_MASK) {
					case MotionEvent.ACTION_POINTER_DOWN :
						// This happens when you touch the screen with two fingers
						mode = SWIPE;
						// You can also use event.getY(1) or the average of the two
						startX = event.getX(0);
						startY = event.getY(0);
						return true;

					case MotionEvent.ACTION_POINTER_UP :
						// This happens when you release the second finger
						mode = NONE;
						if (Math.abs(startX - stopX) > SWIPE_THRESHOLD) {
							if (startX > stopX) {
								if (event.getPointerCount() == 3
										&& DataManager.getInstance().getSettings().isThreeFingerMultitouch()) {
									WebApp predecessor = DataManager.getInstance().getPredecessor(webappID);
									if (predecessor != null && predecessor.getID() != webappID) {
										WebApp effectivePredecessor = DataManager.getInstance()
												.getWebApp(predecessor.getID());
										if (WebViewLauncher.tryStartWebView(
												effectivePredecessor != null ? effectivePredecessor : predecessor,
												WebViewActivity.this)) {
											finish();
										}
									}
								} else if (DataManager.getInstance().getSettings().isTwoFingerMultitouch()) {
									if (wv.canGoForward())
										wv.goForward();
								}
							} else {
								if (event.getPointerCount() == 3
										&& DataManager.getInstance().getSettings().isThreeFingerMultitouch()) {
									WebApp successor = DataManager.getInstance().getSuccessor(webappID);
									if (successor != null && successor.getID() != webappID) {
										WebApp effectiveSuccessor = DataManager.getInstance()
												.getWebApp(successor.getID());
										if (WebViewLauncher.tryStartWebView(
												effectiveSuccessor != null ? effectiveSuccessor : successor,
												WebViewActivity.this)) {
											finish();
										}
									}
								} else if (DataManager.getInstance().getSettings().isTwoFingerMultitouch())
									handleBackPressed();

							}
							return true;
						}
						if (DataManager.getInstance().getSettings().isMultitouchReload()
								&& Math.abs(startY - stopY) > SWIPE_THRESHOLD) {
							if (stopY > startY) {
								currently_reloading = true;
								restoreCacheModeIfNeeded(wv);
								wv.reload();
							}
							return true;
						}
						break;
					case MotionEvent.ACTION_MOVE :
						if (mode == SWIPE) {
							stopX = event.getX(0);
							stopY = event.getY(0);
						}
						return false;
				}
				return false;
			}
		});
	}

	private void setDarkModeIfNeeded() {
		boolean isSystemDark = DarkModeUtils.isSystemDarkMode(this);
		boolean needsForcedDarkMode = DarkModeUtils.shouldForceDarkMode(webapp, isSystemDark);
		boolean useDarkPalette = needsForcedDarkMode || isSystemDark;

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			try {
				getDelegate().setLocalNightMode(
						useDarkPalette ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
				wv.setBackgroundColor(needsForcedDarkMode ? Color.BLACK : Color.WHITE);
				wv.setForceDarkAllowed(needsForcedDarkMode);
				if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
					WebSettingsCompat.setAlgorithmicDarkeningAllowed(wv.getSettings(), needsForcedDarkMode);
				}
			} catch (Exception e) {
				Timber.w(e, "Dark mode web settings not supported on this device/environment");
			}
		}
	}

	private void showWebViewPopupMenu() {
		String currentUrl = wv.getUrl() != null ? wv.getUrl() : "";
		String pageTitle = wv.getTitle() != null && !wv.getTitle().isEmpty()
				? wv.getTitle()
				: (webapp != null ? webapp.getTitle() : "");
		WebAppMenuStyle style = WebAppMenuStyle.Companion
				.fromId(DataManager.getInstance().getSettings().getWebAppMenuStyle());
		WebViewMenuLauncher.show(this, style, pageTitle, currentUrl, wv.canGoBack(), wv.canGoForward(), webapp,
				findViewById(R.id.anchorCenterScreen), this);
	}

	@Override
	public void onBack() {
		handleBackPressed();
	}

	@Override
	public void onForward() {
		if (wv.canGoForward()) {
			wv.goForward();
		}
	}

	private void restoreCacheModeIfNeeded(@Nullable WebView view) {
		if (restoreCacheModeAfterReload && view != null) {
			view.getSettings().setCacheMode(savedCacheMode);
			restoreCacheModeAfterReload = false;
			forceClearReloadUrl = null;
		}
	}

	private static boolean isFragmentNavigationForReload(@Nullable String reloadUrl, @Nullable String finishedUrl) {
		if (reloadUrl == null || finishedUrl == null || reloadUrl.equals(finishedUrl)) {
			return false;
		}
		int reloadHash = reloadUrl.indexOf('#');
		int finishedHash = finishedUrl.indexOf('#');
		String reloadBase = reloadHash >= 0 ? reloadUrl.substring(0, reloadHash) : reloadUrl;
		String finishedBase = finishedHash >= 0 ? finishedUrl.substring(0, finishedHash) : finishedUrl;
		return reloadBase.equals(finishedBase);
	}

	@Override
	public void onReload() {
		restoreCacheModeIfNeeded(wv);
		wv.reload();
	}

	@Override
	public void onForceClearCache() {
		if (wv == null) {
			return;
		}
		WebSettings settings = wv.getSettings();
		if (!restoreCacheModeAfterReload) {
			savedCacheMode = settings.getCacheMode();
			restoreCacheModeAfterReload = true;
		}
		forceClearReloadUrl = wv.getUrl();
		settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
		wv.clearCache(true);
		wv.reload();
		NotificationUtils.showToast(this, getString(R.string.cache_cleared), Toast.LENGTH_SHORT);
	}

	@Override
	public void onShare() {
		if (wv.getUrl() != null) {
			new ShareCompat.IntentBuilder(WebViewActivity.this).setType("text/plain").setChooserTitle("Share URL")
					.setText(wv.getUrl()).startChooser();
		}
	}

	@Override
	public void onCopyUrl() {
		if (wv.getUrl() != null) {
			ClipboardManager clipboard = getSystemService(ClipboardManager.class);
			if (clipboard != null) {
				ClipData clip = ClipData.newPlainText("URL", wv.getUrl());
				clipboard.setPrimaryClip(clip);
			}
		}
	}

	@Override
	public void onMainMenu() {
		Intent intent = new Intent(this, MainActivity.class);
		startActivity(intent);
	}

	@Override
	public void onFallbackContextMenu() {
		fallbackToDefaultLongClickBehaviour = true;
	}

	@Override
	public void onCloseWebApp() {
		finishAndRemoveTask();
	}

	@Override
	public void onConfigurationChanged(@NonNull Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		this.setDarkModeIfNeeded();
	}

	private void handleBackPressed() {
		WebApp webapp = DataManager.getInstance().getWebApp(webappID);
		if (webapp == null) {
			finish();
			return;
		}

		if (wv != null && wv.canGoBack()) {
			WebBackForwardList history = wv.copyBackForwardList();
			int currentIndex = history.getCurrentIndex();
			if (currentIndex > 0) {
				String currentUrl = wv.getUrl();
				if (currentUrl == null) {
					WebHistoryItem currentItem = history.getItemAtIndex(currentIndex);
					currentUrl = currentItem != null ? currentItem.getUrl() : "";
				}

				int targetIndex = currentIndex - 1;
				while (targetIndex >= 0) {
					WebHistoryItem item = history.getItemAtIndex(targetIndex);
					if (item != null && !isSameOrRedirectUrl(currentUrl, item.getUrl())) {
						break;
					}
					targetIndex--;
				}

				if (targetIndex >= 0) {
					int steps = targetIndex - currentIndex;
					wv.goBackOrForward(steps);
					quitOnNextBackpress = false;
					backPressHandler.removeCallbacks(resetBackPressRunnable);
					return;
				}
			}
		}

		if (quitOnNextBackpress) {
			quitOnNextBackpress = false;
			backPressHandler.removeCallbacks(resetBackPressRunnable);
			moveTaskToBack(true);
			return;
		}

		quitOnNextBackpress = true;
		NotificationUtils.showToast(this, getString(R.string.press_back_again_to_exit), Toast.LENGTH_SHORT);
		backPressHandler.removeCallbacks(resetBackPressRunnable);
		backPressHandler.postDelayed(resetBackPressRunnable, 2000);
	}

	private boolean isSameOrRedirectUrl(String url1, String url2) {
		if (url1 == null || url2 == null) {
			return false;
		}
		if (url1.equals(url2)) {
			return true;
		}
		String clean1 = normalizeUrlForComparison(url1);
		String clean2 = normalizeUrlForComparison(url2);
		return clean1.equals(clean2);
	}

	private String normalizeUrlForComparison(String url) {
		if (url == null) {
			return "";
		}
		String clean = url.trim();
		if (clean.endsWith("#")) {
			clean = clean.substring(0, clean.length() - 1);
		}
		if (clean.startsWith("http://")) {
			clean = "https://" + clean.substring(7);
		}
		if (clean.endsWith("/") && clean.length() > 8) {
			clean = clean.substring(0, clean.length() - 1);
		}
		return clean;
	}

	@Override
	protected void onNewIntent(@NonNull Intent intent) {
		super.onNewIntent(intent);
		setIntent(intent);
	}

	private void hideProtectedViewIfNeeded() {
		if (webapp != null && webapp.isBiometricProtection() && !isBiometricAuthenticated) {
			View fullActivityView = findViewById(R.id.webviewActivity);
			if (fullActivityView != null) {
				fullActivityView.setVisibility(View.GONE);
			}
		}
	}

	private int getConfiguredScreenOrientation() {
		if (webapp == null) {
			return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
		}
		return ScreenOrientation.fromId(webapp.getScreenOrientation()).getActivityInfoOrientation();
	}

	private void applyScreenOrientation() {
		int desired = getConfiguredScreenOrientation();
		if (getRequestedOrientation() != desired) {
			setRequestedOrientation(desired);
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (isFinishing()) {
			return;
		}
		int new_id = getIntent().getIntExtra(Const.INTENT_WEBAPPID, -1);

		if (new_id != webappID) {
			WebApp new_webapp = DataManager.getInstance().getWebApp(new_id);
			if (wv != null && webapp != null) {
				getIntent().putExtra(Const.INTENT_WEBAPPID, webappID);
			}
			if (new_webapp == null) {
				if (wv == null) {
					finishAndRemoveTask();
					return;
				}
				// Fall through to resume the retained WebView behind the biometric gate.
			} else {
				int currentSlot = WebViewLauncher.getSandboxSlotForClass(this.getClass());
				boolean launched;
				if (new_webapp.isUseContainer() && currentSlot != Const.NO_CONTAINER) {
					launched = WebViewLauncher.startWebViewExcludingSlot(new_webapp, currentSlot, this)
							|| WebViewLauncher.startWebViewEvictingExcludingSlot(new_webapp, currentSlot, this);
					if (!launched) {
						SandboxManager.getInstance().unregisterCurrentProcessWebApp();
						SandboxManager.getInstance().unregisterWebAppFromSandbox(new_webapp.getContainerId());
						launched = WebViewLauncher.startWebViewInNewProcess(new_webapp, this);
					}
				} else {
					launched = WebViewLauncher.tryStartWebView(new_webapp, this);
				}
				if (launched) {
					ShortcutIconUtils.syncPinnedShortcutIntents(this, DataManager.getInstance().getActiveWebsites());
					hideProtectedViewIfNeeded();
					return;
				}
				if (wv == null) {
					finishAndRemoveTask();
					return;
				}
				// Launch failed while retaining the current WebView: fall through to resume +
				// biometric gate.
			}
		}

		if (wv == null || webapp == null) {
			return;
		}
		WebApp latestWebApp = DataManager.getInstance().getWebApp(webappID);
		if (latestWebApp != null) {
			webapp.setScreenOrientation(latestWebApp.getScreenOrientation());
		}
		applyScreenOrientation();

		// Refresh task description on every resume — covers re-entry from back stack
		// or system-restored tasks where the system may have reverted to the manifest
		// label.
		updateTaskDescription(webapp.getTitle(), mCurrentTaskIcon);

		wv.onResume();
		wv.resumeTimers();
		this.setDarkModeIfNeeded();

		if (webapp.isBiometricProtection() && !isBiometricAuthenticated) {
			View fullActivityView = findViewById(R.id.webviewActivity);
			if (fullActivityView != null) {
				fullActivityView.setVisibility(View.GONE);
			}
			promptForBiometricUnlock(() -> {
				if (fullActivityView != null) {
					fullActivityView.setVisibility(View.VISIBLE);
				}
				startAutoreloadIfEnabled();
			});
		} else {
			startAutoreloadIfEnabled();
		}

	}

	@Override
	protected void onResumeFragments() {
		super.onResumeFragments();
		if (storagePermissionPromptDispatched
				&& getSupportFragmentManager().findFragmentByTag("RationaleDialogFragmentCompat") == null) {
			storagePermissionPromptDispatched = false;
		}
		dispatchPendingStoragePermissionPromptIfReady();
	}

	private void startAutoreloadIfEnabled() {
		if (webapp != null && webapp.isAutoreload() && webapp.getTimeAutoreload() > 0) {
			if (reload_handler == null) {
				reload_handler = new Handler(Looper.getMainLooper());
			} else {
				reload_handler.removeCallbacksAndMessages(null);
			}
			reload();
		}
	}

	@Override
	protected void onStop() {
		super.onStop();
		if (!isBiometricPromptShowing) {
			isBiometricAuthenticated = false;
			hideProtectedViewIfNeeded();
		}
	}

	@Override
	protected void onPause() {
		super.onPause();

		if (wv != null) {
			wv.evaluateJavascript(
					"document.querySelectorAll('audio').forEach(x => x.pause());document.querySelectorAll('video').forEach(x => x.pause());",
					null);
			wv.onPause();
			wv.pauseTimers();

			if (webapp.isClearCache() || DataManager.getInstance().getSettings().isClearCache())
				wv.clearCache(true);
		}
		WebViewMenuLauncher.dismiss(this);

		if (reload_handler != null) {
			reload_handler.removeCallbacksAndMessages(null);
			Timber.d("Stopped reload handler");
		}
		if (backPressHandler != null && resetBackPressRunnable != null) {
			backPressHandler.removeCallbacks(resetBackPressRunnable);
		}
		quitOnNextBackpress = false;
	}

	@Override
	protected void onDestroy() {
		if (activeWebPermissionDialog != null && activeWebPermissionDialog.isShowing()) {
			activeWebPermissionDialog.dismiss();
		}
		activeWebPermissionDialog = null;
		queuedWebPermissionRequests.clear();
		burstDeniedWebResources.clear();
		invalidatePendingWebPermissionState();
		if (backPressHandler != null && resetBackPressRunnable != null) {
			backPressHandler.removeCallbacks(resetBackPressRunnable);
		}
		if (reload_handler != null) {
			reload_handler.removeCallbacksAndMessages(null);
		}
		cancelPendingFileChooser();
		storagePermissionPromptDispatched = false;
		List<PendingStoragePermissionRequest> abandonedStorageRequests = new ArrayList<>(
				pendingStoragePermissionRequests);
		pendingStoragePermissionRequests.clear();
		if (downloadHelper != null) {
			downloadHelper.dispose(wv);
			downloadHelper = null;
		}
		for (PendingStoragePermissionRequest request : abandonedStorageRequests) {
			request.onDenied.run();
		}
		if (wv != null) {
			ViewGroup parent = (ViewGroup) wv.getParent();
			if (parent != null) {
				parent.removeView(wv);
			}
			wv.stopLoading();
			wv.destroy();
			wv = null;
		}
		super.onDestroy();
	}

	private boolean canDispatchStoragePermissionPrompt() {
		return !isFinishing() && !isDestroyed() && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)
				&& !getSupportFragmentManager().isStateSaved();
	}

	private void requestLegacyStoragePermission(@NonNull Runnable onGranted, @NonNull Runnable onDenied) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			onGranted.run();
			return;
		}
		enqueueLegacyStoragePermissionRequest(onGranted, onDenied);
	}

	@VisibleForTesting
	void enqueueLegacyStoragePermissionRequest(@NonNull Runnable onGranted, @NonNull Runnable onDenied) {
		if (isFinishing() || isDestroyed()) {
			onDenied.run();
			return;
		}
		String[] perms = {Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE};
		if (EasyPermissions.hasPermissions(WebViewActivity.this, perms)) {
			onGranted.run();
			return;
		}
		pendingStoragePermissionRequests.add(new PendingStoragePermissionRequest(onGranted, onDenied));
		dispatchPendingStoragePermissionPromptIfReady();
	}

	private void dispatchPendingStoragePermissionPromptIfReady() {
		if (pendingStoragePermissionRequests.isEmpty() || storagePermissionPromptDispatched
				|| !canDispatchStoragePermissionPrompt()) {
			return;
		}
		String[] perms = {Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE};
		if (EasyPermissions.hasPermissions(WebViewActivity.this, perms)) {
			storagePermissionPromptDispatched = false;
			List<PendingStoragePermissionRequest> grantedRequests = new ArrayList<>(pendingStoragePermissionRequests);
			pendingStoragePermissionRequests.clear();
			for (PendingStoragePermissionRequest request : grantedRequests) {
				request.onGranted.run();
			}
			return;
		}
		storagePermissionPromptDispatched = true;
		try {
			if (storagePermissionPromptDispatcherForTesting != null) {
				storagePermissionPromptDispatcherForTesting.accept(perms);
			} else {
				EasyPermissions.requestPermissions(WebViewActivity.this,
						getString(R.string.permission_storage_rationale), Const.PERMISSION_RC_STORAGE, perms);
			}
		} catch (RuntimeException e) {
			Timber.w(e, "Failed to dispatch storage permission request");
			storagePermissionPromptDispatched = false;
			List<PendingStoragePermissionRequest> failedRequests = new ArrayList<>(pendingStoragePermissionRequests);
			pendingStoragePermissionRequests.clear();
			for (PendingStoragePermissionRequest request : failedRequests) {
				try {
					request.onDenied.run();
				} catch (RuntimeException callbackError) {
					Timber.w(callbackError, "Failed to settle denied storage permission request");
				}
			}
		}
	}

	private void handleDownloadRequest(@Nullable String dlUrl, @Nullable String userAgent,
			@Nullable String contentDisposition, @Nullable String mimeType, long contentLength) {
		if (dlUrl == null || dlUrl.trim().isEmpty()) {
			NotificationUtils.showInfoSnackbar(this, getString(R.string.file_download_failed), Snackbar.LENGTH_SHORT);
			return;
		}
		if (isHttpUrl(dlUrl) && webapp != null && !webapp.isAllowHttp()) {
			loadURL(wv, dlUrl);
			return;
		}
		if (downloadHelper == null) {
			return;
		}

		String predictedFileName = Utility.getFileNameFromDownload(dlUrl, contentDisposition, mimeType);
		boolean willOpenInPdfViewer = webapp != null && webapp.isUseBuiltinPdfViewer()
				&& WebViewDownloadHelper.isPdfDownload(dlUrl, predictedFileName, mimeType);
		boolean allowCookies = webapp != null && webapp.isAllowCookies();
		boolean allowHttp = webapp != null && webapp.isAllowHttp();
		boolean useBuiltinPdfViewer = webapp != null && webapp.isUseBuiltinPdfViewer();
		String pageUrl = wv != null ? wv.getUrl() : null;

		Runnable startAction = () -> {
			if (downloadHelper != null) {
				downloadHelper.startDownload(wv, dlUrl, pageUrl, userAgent, contentDisposition, mimeType, allowCookies,
						allowHttp, useBuiltinPdfViewer, webappID);
			}
		};

		String lowerUrl = dlUrl.trim().toLowerCase(Locale.ROOT);
		boolean isHttpOrHttps = lowerUrl.startsWith("http://") || lowerUrl.startsWith("https://");
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && isHttpOrHttps && !willOpenInPdfViewer) {
			requestLegacyStoragePermission(startAction, () -> NotificationUtils.showInfoSnackbar(this,
					getString(R.string.file_download_failed), Snackbar.LENGTH_SHORT));
			return;
		}

		startAction.run();
	}

	private void cancelPendingFileChooser() {
		if (filePathCallback != null) {
			filePathCallback.onReceiveValue(null);
			filePathCallback = null;
		}
		WebViewFileChooserHelper.deleteQuietly(pendingCameraCaptureFile);
		pendingCameraCaptureFile = null;
		pendingCameraCaptureUri = null;
		pendingFileChooserParams = null;
	}

	private boolean launchCameraFileChooser(@Nullable WebChromeClient.FileChooserParams params, boolean isVideo) {
		WebViewFileChooserHelper.CameraCaptureRequest request = WebViewFileChooserHelper
				.createCameraCaptureRequest(this, isVideo);
		if (request == null) {
			return false;
		}
		pendingCameraCaptureUri = request.getUri();
		pendingCameraCaptureFile = request.getFile();
		try {
			fileChooserLauncher.launch(request.getIntent());
			return true;
		} catch (Exception e) {
			Timber.w(e, "Failed to launch camera capture intent");
			WebViewFileChooserHelper.deleteQuietly(pendingCameraCaptureFile);
			pendingCameraCaptureFile = null;
			pendingCameraCaptureUri = null;
			return false;
		}
	}

	private void launchContentFileChooser(@Nullable WebChromeClient.FileChooserParams params) {
		List<Intent> candidateIntents = WebViewFileChooserHelper.buildPickerIntents(params);
		for (int i = 0; i < candidateIntents.size(); i++) {
			try {
				fileChooserLauncher.launch(candidateIntents.get(i));
				return;
			} catch (ActivityNotFoundException e) {
				if (i == candidateIntents.size() - 1) {
					Timber.w(e, "No activity found to handle file chooser intent");
				}
			} catch (Exception e) {
				Timber.w(e, "Failed to launch file chooser intent");
				break;
			}
		}
		NotificationUtils.showInfoSnackbar(WebViewActivity.this, getString(R.string.no_filemanager),
				Snackbar.LENGTH_LONG);
		cancelPendingFileChooser();
	}

	private void startExternalActivitySafely(@NonNull Intent intent) {
		try {
			startActivity(intent);
		} catch (ActivityNotFoundException e) {
			Timber.w(e, "No activity found to handle intent: %s", intent.getAction());
		}
	}

	private void reload() {
		if (reload_handler == null || webapp == null || !webapp.isAutoreload() || webapp.getTimeAutoreload() <= 0) {
			return;
		}
		reload_handler.postDelayed(() -> {
			currently_reloading = true;
			if (wv != null) {
				restoreCacheModeIfNeeded(wv);
				wv.reload();
			}
			reload();
		}, webapp.getTimeAutoreload() * 1000L);
	}

	public WebView getWebView() {
		return wv;
	}

	private Map<String, String> initCustomHeaders(boolean save_data) {
		Map<String, String> extraHeaders = new HashMap<>();
		extraHeaders.put("DNT", "1");
		extraHeaders.put("X-REQUESTED-WITH", "");
		if (save_data)
			extraHeaders.put("Save-Data", "on");
		return Collections.unmodifiableMap(extraHeaders);
	}

	public static boolean isHttpUrl(final String url) {
		if (url == null || url.isEmpty()) {
			return false;
		}
		try {
			final String scheme = Uri.parse(url).getScheme();
			return "http".equalsIgnoreCase(scheme);
		} catch (Exception e) {
			return false;
		}
	}

	public static boolean isHttpOrHttpsUrl(final String url) {
		if (url == null || url.isEmpty()) {
			return false;
		}
		try {
			final String scheme = Uri.parse(url).getScheme();
			return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
		} catch (Exception e) {
			return false;
		}
	}

	public static boolean isSupportedPdfScheme(final String url) {
		return isHttpOrHttpsUrl(url);
	}

	@androidx.annotation.VisibleForTesting
	static boolean isSameHostOrSubdomain(@Nullable String requestHost, @Nullable String baseHost) {
		if (requestHost == null || baseHost == null || requestHost.isEmpty() || baseHost.isEmpty()) {
			return false;
		}
		String normalizedReq = requestHost.toLowerCase(Locale.ROOT);
		String normalizedBase = baseHost.toLowerCase(Locale.ROOT);
		return normalizedReq.equals(normalizedBase) || normalizedReq.endsWith("." + normalizedBase);
	}

	private void loadURL(final WebView view, final String url) {
		final WebApp webApp = DataManager.getInstance().getWebApp(webappID);
		if (isHttpUrl(url) && !webApp.isAllowHttp()) {
			final AlertDialog.Builder builder = new AlertDialog.Builder(WebViewActivity.this);

			builder.setTitle(getString(R.string.no_https_dialog_title));
			builder.setMessage(getString(R.string.no_https_dialog_msg));
			builder.setIcon(android.R.drawable.ic_dialog_alert);
			builder.setPositiveButton(getString(R.string.no_https_dialog_accept), (dialog, id) -> {
				if (persistHttpAllowance(webApp)) {
					view.loadUrl(url, CUSTOM_HEADERS);
				} else {
					finish();
				}
			});
			builder.setNegativeButton(getString(android.R.string.cancel), (dialog, id) -> finish());
			builder.setOnCancelListener(dialog -> finish());
			final AlertDialog dialog = builder.create();
			dialog.show();
		} else
			view.loadUrl(url, CUSTOM_HEADERS);

	}

	boolean persistHttpAllowance(@NonNull WebApp effectiveWebApp) {
		boolean persisted = false;
		try {
			Bundle result = getContentResolver().call(WebAppDataProvider.getContentUri(this),
					WebAppDataProvider.METHOD_ENABLE_ALLOW_HTTP, String.valueOf(webappID), null);
			if (result != null) {
				persisted = result.getBoolean(WebAppDataProvider.KEY_PERSISTED, false);
			} else if (!isSandboxProcess()) {
				persisted = DataManager.getInstance().enableAllowHttpAndPersist(webappID);
			}
		} catch (IllegalArgumentException e) {
			if (!isSandboxProcess()) {
				persisted = DataManager.getInstance().enableAllowHttpAndPersist(webappID);
			} else {
				Timber.w(e, "Failed to persist HTTP allowance via main-process provider");
			}
		}
		if (!persisted) {
			return false;
		}
		WebApp cachedStored = DataManager.getInstance().getWebAppIgnoringGlobalOverride(webappID, true);
		if (cachedStored != null) {
			if (!cachedStored.isOverrideGlobalSettings()) {
				cachedStored.copySettings(effectiveWebApp);
			}
			cachedStored.setAllowHttp(true);
			cachedStored.setOverrideGlobalSettings(true);
		}
		effectiveWebApp.setAllowHttp(true);
		effectiveWebApp.setOverrideGlobalSettings(true);
		if (webapp != null && webapp != effectiveWebApp) {
			webapp.copySettings(effectiveWebApp);
			webapp.setOverrideGlobalSettings(true);
		}
		return true;
	}

	private boolean isSandboxProcess() {
		String processName = Application.getProcessName();
		return processName != null && processName.contains(":web_sandbox_");
	}
	private void hideSystemBars() {
		WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
		WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(),
				getWindow().getDecorView());
		if (controller != null) {
			controller.hide(WindowInsetsCompat.Type.systemBars());
			controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
		}
	}

	private void showSystemBars() {
		if (webapp.isShowFullscreen())
			return;
		WindowCompat.setDecorFitsSystemWindows(getWindow(), true);
		WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(),
				getWindow().getDecorView());
		if (controller != null) {
			controller.show(WindowInsetsCompat.Type.systemBars());
			controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
		}
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
			@NonNull int[] grantResults) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
		if (requestCode == Const.PERMISSION_RC_STORAGE && permissions.length == 0) {
			onPermissionsDenied(requestCode, Collections.emptyList());
			return;
		}

		// Forward results to EasyPermissions
		EasyPermissions.onRequestPermissionsResult(requestCode, permissions, grantResults, this);
	}
	@FunctionalInterface
	interface PermissionGrantedCallback {
		void execute();
	}

	private void enablePermissionBoolOnWebApp(@NonNull String permission, PermissionGrantedCallback successCallback) {
		boolean persisted = false;
		Bundle extras = new Bundle();
		extras.putString(WebAppDataProvider.KEY_PERMISSION, permission);
		try {
			Bundle result = getContentResolver().call(WebAppDataProvider.getContentUri(this),
					WebAppDataProvider.METHOD_ENABLE_PERMISSION, String.valueOf(webappID), extras);
			if (result != null) {
				persisted = result.getBoolean(WebAppDataProvider.KEY_PERSISTED, false);
			} else if (!isSandboxProcess()) {
				persisted = DataManager.getInstance().enablePermissionAndPersist(webappID, permission);
			}
		} catch (IllegalArgumentException e) {
			if (!isSandboxProcess()) {
				persisted = DataManager.getInstance().enablePermissionAndPersist(webappID, permission);
			} else {
				Timber.w(e, "Failed to persist permission %s via main-process provider", permission);
			}
		}
		if (persisted) {
			WebApp cachedStored = DataManager.getInstance().getWebAppIgnoringGlobalOverride(webappID, true);
			if (cachedStored != null) {
				if (!cachedStored.isOverrideGlobalSettings() && webapp != null) {
					cachedStored.copySettings(webapp);
				}
				if (WebAppDataProvider.PERMISSION_LOCATION.equals(permission)) {
					cachedStored.setAllowLocationAccess(true);
				} else if (WebAppDataProvider.PERMISSION_CAMERA.equals(permission)) {
					cachedStored.setCameraPermission(true);
				} else if (WebAppDataProvider.PERMISSION_MICROPHONE.equals(permission)) {
					cachedStored.setMicrophonePermission(true);
				} else if (WebAppDataProvider.PERMISSION_DRM.equals(permission)) {
					cachedStored.setDrmAllowed(true);
				}
				cachedStored.setOverrideGlobalSettings(true);
			}
		}
		if (webapp != null) {
			webapp.setOverrideGlobalSettings(true);
			successCallback.execute();
		}
		restoreCacheModeIfNeeded(wv);
		wv.reload();
	}

	@Override
	public void onPermissionsGranted(int requestCode, @NonNull List<String> list) {
		if (requestCode == Const.PERMISSION_RC_LOCATION) {
			enablePermissionBoolOnWebApp(WebAppDataProvider.PERMISSION_LOCATION,
					() -> webapp.setAllowLocationAccess(true));
			this.handleGeoPermissionCallback(true);
		}
		if (requestCode == Const.PERMISSION_CAMERA) {
			enablePermissionBoolOnWebApp(WebAppDataProvider.PERMISSION_CAMERA, () -> webapp.setCameraPermission(true));
		}
		if (requestCode == Const.PERMISSION_AUDIO) {
			enablePermissionBoolOnWebApp(WebAppDataProvider.PERMISSION_MICROPHONE,
					() -> webapp.setMicrophonePermission(true));
		}
		if ((requestCode == Const.PERMISSION_CAMERA || requestCode == Const.PERMISSION_AUDIO)
				&& pendingWebPermissionRequest != null && pendingWebOsToken == pendingWebPermissionToken
				&& requestCode == pendingWebOsRequestCode) {
			String resource = pendingWebOsResource;
			int token = pendingWebOsToken;
			pendingWebOsRequestCode = -1;
			pendingWebOsResource = null;
			if (resource != null && !pendingWebResources.contains(resource)) {
				pendingWebResources.add(resource);
			}
			processNextPendingWebResource(token);
		}
		if (requestCode == Const.PERMISSION_RC_STORAGE) {
			storagePermissionPromptDispatched = false;
			List<PendingStoragePermissionRequest> requests = new ArrayList<>(pendingStoragePermissionRequests);
			pendingStoragePermissionRequests.clear();
			for (PendingStoragePermissionRequest request : requests) {
				request.onGranted.run();
			}
		}
		if (requestCode == Const.PERMISSION_CAMERA_FILE_CHOOSER) {
			WebChromeClient.FileChooserParams params = pendingFileChooserParams;
			pendingFileChooserParams = null;
			if (filePathCallback != null) {
				boolean isVideoOnly = params != null
						&& WebViewFileChooserHelper.resolveAcceptTypes(params.getAcceptTypes()).isVideoOnly();
				if (!launchCameraFileChooser(params, isVideoOnly)) {
					launchContentFileChooser(params);
				}
			}
		}
	}

	@Override
	public void onPermissionsDenied(int requestCode, List<String> list) {
		if (requestCode == Const.PERMISSION_RC_LOCATION) {
			this.handleGeoPermissionCallback(false);
		}
		if ((requestCode == Const.PERMISSION_CAMERA || requestCode == Const.PERMISSION_AUDIO)
				&& pendingWebPermissionRequest != null && pendingWebOsToken == pendingWebPermissionToken
				&& requestCode == pendingWebOsRequestCode) {
			int token = pendingWebOsToken;
			pendingWebOsRequestCode = -1;
			pendingWebOsResource = null;
			processNextPendingWebResource(token);
		}
		if (requestCode == Const.PERMISSION_RC_STORAGE) {
			storagePermissionPromptDispatched = false;
			List<PendingStoragePermissionRequest> requests = new ArrayList<>(pendingStoragePermissionRequests);
			pendingStoragePermissionRequests.clear();
			if (requests.isEmpty()) {
				NotificationUtils.showInfoSnackbar(this, getString(R.string.file_download_failed),
						Snackbar.LENGTH_SHORT);
			} else {
				for (PendingStoragePermissionRequest request : requests) {
					request.onDenied.run();
				}
			}
		}
		if (requestCode == Const.PERMISSION_CAMERA_FILE_CHOOSER) {
			WebChromeClient.FileChooserParams params = pendingFileChooserParams;
			pendingFileChooserParams = null;
			if (filePathCallback != null) {
				launchContentFileChooser(params);
			}
		}
	}

	private void handleGeoPermissionCallback(boolean allow) {
		if (mGeoPermissionRequestCallback != null) {
			mGeoPermissionRequestCallback.invoke(mGeoPermissionRequestOrigin, allow, false);
			mGeoPermissionRequestCallback = null;
		}
	}

	private void processNextPendingWebResource(int token) {
		if (token != pendingWebPermissionToken || pendingWebPermissionRequest == null) {
			return;
		}
		if (pendingWebResourceQueue.isEmpty()) {
			if (pendingWebResources.isEmpty()) {
				pendingWebPermissionRequest.deny();
			} else {
				pendingWebPermissionRequest.grant(pendingWebResources.toArray(new String[0]));
			}
			pendingWebPermissionRequest = null;
			pendingWebResources.clear();
			startNextQueuedWebPermissionRequest();
			return;
		}
		PendingWebResource next = pendingWebResourceQueue.remove(0);
		if (burstDeniedWebResources.contains(next.webkitResource)) {
			processNextPendingWebResource(token);
			return;
		}
		boolean allowed = next.isAllowed.getAsBoolean();
		boolean androidPermissionsMissing = next.androidPermissions.length > 0
				&& !EasyPermissions.hasPermissions(WebViewActivity.this, next.androidPermissions);
		if (allowed && !androidPermissionsMissing) {
			if (!pendingWebResources.contains(next.webkitResource)) {
				pendingWebResources.add(next.webkitResource);
			}
			processNextPendingWebResource(token);
			return;
		}
		if (allowed) {
			pendingWebOsToken = token;
			pendingWebOsRequestCode = next.requestCode;
			pendingWebOsResource = next.webkitResource;
			ActivityCompat.requestPermissions(WebViewActivity.this, next.androidPermissions, next.requestCode);
			return;
		}
		if (activeWebPermissionDialog != null && activeWebPermissionDialog.isShowing()) {
			activeWebPermissionDialog.dismiss();
		}
		activeWebPermissionDialog = new AlertDialog.Builder(WebViewActivity.this).setTitle(next.titleRes)
				.setMessage(next.messageRes).setPositiveButton(android.R.string.ok, (dialog, id) -> {
					activeWebPermissionDialog = null;
					if (token != pendingWebPermissionToken) {
						return;
					}
					enablePermissionBoolOnWebApp(next.permissionKey, next.successCallback);
					if (androidPermissionsMissing) {
						pendingWebOsToken = token;
						pendingWebOsRequestCode = next.requestCode;
						pendingWebOsResource = next.webkitResource;
						ActivityCompat.requestPermissions(WebViewActivity.this, next.androidPermissions,
								next.requestCode);
					} else {
						if (!pendingWebResources.contains(next.webkitResource)) {
							pendingWebResources.add(next.webkitResource);
						}
						processNextPendingWebResource(token);
					}
				})
				.setNegativeButton(android.R.string.cancel,
						(dialog, id) -> handleWebPermissionDialogRejected(token, next.webkitResource))
				.setOnCancelListener(dialog -> handleWebPermissionDialogRejected(token, next.webkitResource)).create();
		activeWebPermissionDialog.show();
	}

	private void handleWebPermissionDialogRejected(int token, @NonNull String webkitResource) {
		activeWebPermissionDialog = null;
		if (token != pendingWebPermissionToken) {
			return;
		}
		burstDeniedWebResources.add(webkitResource);
		processNextPendingWebResource(token);
	}

	private void invalidatePendingWebPermissionState() {
		pendingWebPermissionToken++;
		pendingWebOsToken = -1;
		pendingWebOsRequestCode = -1;
		pendingWebOsResource = null;
		pendingWebResourceQueue.clear();
		pendingWebResources.clear();
		pendingWebPermissionRequest = null;
	}

	private void startNextQueuedWebPermissionRequest() {
		while (!queuedWebPermissionRequests.isEmpty() && pendingWebPermissionRequest == null) {
			PermissionRequest nextRequest = queuedWebPermissionRequests.remove(0);
			beginWebPermissionRequest(nextRequest);
		}
		if (pendingWebPermissionRequest == null && queuedWebPermissionRequests.isEmpty()) {
			burstDeniedWebResources.clear();
		}
	}

	private void beginWebPermissionRequest(@NonNull PermissionRequest request) {
		invalidatePendingWebPermissionState();
		pendingWebPermissionRequest = request;
		int token = pendingWebPermissionToken;

		List<String> requested = Arrays.asList(request.getResources());
		if (requested.contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) {
			pendingWebResourceQueue.add(new PendingWebResource(R.string.dialog_permission_drm_title,
					R.string.dialog_permission_drm_txt, () -> webapp != null && webapp.isDrmAllowed(), new String[]{},
					-1, PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID, WebAppDataProvider.PERMISSION_DRM,
					() -> webapp.setDrmAllowed(true)));
		}
		if (requested.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
			pendingWebResourceQueue.add(new PendingWebResource(R.string.dialog_permission_camera_title,
					R.string.dialog_permission_camera_txt, () -> webapp != null && webapp.isCameraPermission(),
					new String[]{Manifest.permission.CAMERA}, Const.PERMISSION_CAMERA,
					PermissionRequest.RESOURCE_VIDEO_CAPTURE, WebAppDataProvider.PERMISSION_CAMERA,
					() -> webapp.setCameraPermission(true)));
		}
		if (requested.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
			pendingWebResourceQueue.add(new PendingWebResource(R.string.dialog_permission_microphone_title,
					R.string.dialog_permission_microphone_txt, () -> webapp != null && webapp.isMicrophonePermission(),
					new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.MODIFY_AUDIO_SETTINGS},
					Const.PERMISSION_AUDIO, PermissionRequest.RESOURCE_AUDIO_CAPTURE,
					WebAppDataProvider.PERMISSION_MICROPHONE, () -> webapp.setMicrophonePermission(true)));
		}
		if (pendingWebResourceQueue.isEmpty()) {
			pendingWebPermissionRequest.deny();
			pendingWebPermissionRequest = null;
			return;
		}
		processNextPendingWebResource(token);
	}

	private class CustomWebChromeClient extends android.webkit.WebChromeClient {
		private View mCustomView;
		private WebChromeClient.CustomViewCallback mCustomViewCallback;
		private int mOriginalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;

		private void handleGeoPermissionDialog() {
			boolean androidPermissionsMissing = !EasyPermissions.hasPermissions(WebViewActivity.this,
					Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION);
			if (webapp.isAllowLocationAccess() && androidPermissionsMissing) {
				ActivityCompat.requestPermissions(WebViewActivity.this, new String[]{
						Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION},
						Const.PERMISSION_RC_LOCATION);
				return;
			}
			if (webapp.isAllowLocationAccess() && !androidPermissionsMissing) {
				handleGeoPermissionCallback(true);
				return;
			}
			new AlertDialog.Builder(WebViewActivity.this).setTitle(R.string.dialog_permission_location_title)
					.setMessage(R.string.dialog_permission_location_txt)
					.setPositiveButton(android.R.string.ok, (dialog, id) -> {
						enablePermissionBoolOnWebApp(WebAppDataProvider.PERMISSION_LOCATION,
								() -> webapp.setAllowLocationAccess(true));
						if (androidPermissionsMissing) {
							ActivityCompat
									.requestPermissions(WebViewActivity.this,
											new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
													Manifest.permission.ACCESS_FINE_LOCATION},
											Const.PERMISSION_RC_LOCATION);
						} else {
							handleGeoPermissionCallback(true);
						}
					}).setNegativeButton(android.R.string.cancel, (dialog, id) -> handleGeoPermissionCallback(false))
					.setOnCancelListener(dialog -> handleGeoPermissionCallback(false)).create().show();
		}

		@Override
		public void onReceivedTitle(WebView view, String title) {
			super.onReceivedTitle(view, title);
			if (title != null && !title.isEmpty() && !title.startsWith("http://") && !title.startsWith("https://")) {
				updateTaskDescription(title, mCurrentTaskIcon);
			}
		}

		@Override
		public void onReceivedIcon(WebView view, Bitmap icon) {
			super.onReceivedIcon(view, icon);
			if (icon != null && webapp != null) {
				mCurrentTaskIcon = icon;
				if (!ShortcutIconUtils.hasIcon(WebViewActivity.this, webapp.getID())) {
					ShortcutIconUtils.saveIcon(WebViewActivity.this, webapp.getID(), icon);
				}
				String currentTitle = getTitle() != null && !getTitle().toString().isEmpty()
						? getTitle().toString()
						: webapp.getTitle();
				updateTaskDescription(currentTitle, icon);
			}
		}

		@Override
		public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> pFilePathCallback,
				WebChromeClient.FileChooserParams fileChooserParams) {
			cancelPendingFileChooser();
			if (pFilePathCallback == null) {
				return false;
			}
			filePathCallback = pFilePathCallback;

			if (fileChooserParams != null && fileChooserParams.isCaptureEnabled()) {
				WebViewFileChooserHelper.ResolvedAcceptTypes resolved = WebViewFileChooserHelper
						.resolveAcceptTypes(fileChooserParams.getAcceptTypes());
				if (resolved.getAcceptsImages() || resolved.isVideoOnly()) {
					if (!EasyPermissions.hasPermissions(WebViewActivity.this, Manifest.permission.CAMERA)) {
						pendingFileChooserParams = fileChooserParams;
						ActivityCompat.requestPermissions(WebViewActivity.this,
								new String[]{Manifest.permission.CAMERA}, Const.PERMISSION_CAMERA_FILE_CHOOSER);
						return true;
					}
					if (launchCameraFileChooser(fileChooserParams, resolved.isVideoOnly())) {
						return true;
					}
				}
			}

			launchContentFileChooser(fileChooserParams);
			return true;
		}

		@Override
		public Bitmap getDefaultVideoPoster() {
			final Bitmap bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
			Canvas canvas = new Canvas(bitmap);
			canvas.drawARGB(0, 0, 0, 0);
			return bitmap;
		}

		public void onHideCustomView() {
			if (this.mCustomView != null) {
				((FrameLayout) getWindow().getDecorView()).removeView(this.mCustomView);
				this.mCustomView = null;
			}
			if (webapp != null) {
				applyScreenOrientation();
			} else {
				setRequestedOrientation(this.mOriginalOrientation);
			}
			if (this.mCustomViewCallback != null) {
				this.mCustomViewCallback.onCustomViewHidden();
				this.mCustomViewCallback = null;
			}
			showSystemBars();
		}

		public void onShowCustomView(View pView, WebChromeClient.CustomViewCallback pViewCallback) {
			if (this.mCustomView != null) {
				onHideCustomView();
				return;
			}
			this.mCustomView = pView;
			this.mOriginalOrientation = getRequestedOrientation();
			this.mCustomViewCallback = pViewCallback;
			((FrameLayout) getWindow().getDecorView()).addView(this.mCustomView, new FrameLayout.LayoutParams(-1, -1));
			hideSystemBars();
		}

		@Override
		public void onPermissionRequest(PermissionRequest request) {
			if (request == null) {
				return;
			}
			if (pendingWebPermissionRequest != null) {
				queuedWebPermissionRequests.add(request);
				return;
			}
			beginWebPermissionRequest(request);
		}

		@Override
		public void onPermissionRequestCanceled(PermissionRequest request) {
			if (request == null) {
				return;
			}
			for (int i = queuedWebPermissionRequests.size() - 1; i >= 0; i--) {
				if (queuedWebPermissionRequests.get(i) == request) {
					queuedWebPermissionRequests.remove(i);
				}
			}
			if (pendingWebPermissionRequest == request) {
				invalidatePendingWebPermissionState();
				if (activeWebPermissionDialog != null && activeWebPermissionDialog.isShowing()) {
					activeWebPermissionDialog.dismiss();
				}
				activeWebPermissionDialog = null;
				startNextQueuedWebPermissionRequest();
			}
		}

		public void onProgressChanged(WebView view, int progress) {
			if (progress == 100) {
				restoreCacheModeIfNeeded(view);
			}

			if (DataManager.getInstance().getSettings().isShowProgressbar() || currently_reloading) {
				if (progressBar.getVisibility() == ProgressBar.GONE && progress < 100) {
					progressBar.setVisibility(ProgressBar.VISIBLE);
				}

				progressBar.setProgress(progress);

				if (progress == 100) {
					progressBar.setVisibility(ProgressBar.GONE);
					currently_reloading = false;
				}
			}
		}

		@Override
		public void onGeolocationPermissionsShowPrompt(final String origin,
				final GeolocationPermissions.Callback callback) {
			mGeoPermissionRequestCallback = callback;
			mGeoPermissionRequestOrigin = origin;
			this.handleGeoPermissionDialog();
		}
	}

	private void showHttpAuthDialog(final HttpAuthHandler handler, String host, String realm) {
		DialogHttpAuthBinding localBinding = DialogHttpAuthBinding.inflate(LayoutInflater.from(this));
		new AlertDialog.Builder(this).setView(localBinding.getRoot()).setTitle(getString(R.string.http_auth_title))
				.setMessage(getString(R.string.enter_http_auth_credentials, realm, host))
				.setPositiveButton(getString(R.string.ok), (dialog, whichButton) -> {
					String username = localBinding.username.getText().toString();
					String password = localBinding.password.getText().toString();

					handler.proceed(username, password);

				}).setNegativeButton(getString(R.string.cancel), (dialog, whichButton) -> handler.cancel())
				.setOnCancelListener(dialog -> handler.cancel()).show();
	}

	private class CustomBrowser extends WebViewClient {

		@Override
		public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
			Timber.e("WebView render process gone. Crashed: %b", detail.didCrash());
			if (wv != null) {
				ViewGroup parent = (ViewGroup) wv.getParent();
				if (parent != null) {
					parent.removeView(wv);
				}
				wv.destroy();
				wv = null;
			}
			finish();
			return true;
		}

		@Override
		public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler, String host, String realm) {
			showHttpAuthDialog(handler, host, realm);
		}

		@Override
		public void onFormResubmission(WebView view, Message dontResend, Message resend) {
			restoreCacheModeIfNeeded(view);
			super.onFormResubmission(view, dontResend, resend);
		}

		@Override
		public void onPageFinished(WebView view, String url) {
			if (restoreCacheModeAfterReload && !isFragmentNavigationForReload(forceClearReloadUrl, url)) {
				restoreCacheModeIfNeeded(view);
			}
			if ("about:blank".equals(url) && wv != null) {
				String langExtension = LocaleUtils.getFileEnding();
				wv.loadUrl("file:///android_asset/errorSite/error_" + langExtension + ".html");
			}
			if (view != null) {
				if (webapp != null && webapp.isRequestDesktop()) {
					view.evaluateJavascript(
							"""
									(function() {
									  if (document.documentElement && document.documentElement.clientWidth < 1200) {
									    var vp = document.querySelector('meta[name="viewport"]');
									    if (vp) {
									      vp.setAttribute('content', 'width=1200px, initial-scale=' + (document.documentElement.clientWidth / 1200));
									    }
									  }
									})();
									""",
							null);
				}
				view.evaluateJavascript("""
						(function() {
						  if (!window.__nativeAlphaVisibilityGuard) {
						    window.__nativeAlphaVisibilityGuard = true;
						    document.addEventListener("visibilitychange", function (event) {
						      event.stopImmediatePropagation();
						    }, true);
						  }
						})();
						""", null);
				if (downloadHelper != null && webapp != null && webapp.isAllowJs()) {
					downloadHelper.ensureBlobHookInjected(view);
				}
			}
			super.onPageFinished(view, url);
		}

		@Override
		public void onPageStarted(WebView view, String url, Bitmap favicon) {
			try {
				if (adFilter != null && webapp != null && webapp.isUseAdblock()) {
					adFilter.performScript(view, url);
				}
			} catch (Throwable t) {
				Timber.e(t, "Error performing adblock script");
			}
			if (downloadHelper != null && webapp != null && webapp.isAllowJs()) {
				downloadHelper.ensureBlobHookInjected(view);
			}
			super.onPageStarted(view, url, favicon);
		}

		@Nullable
		@Override
		public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
			if (request == null) {
				return null;
			}

			if (webapp != null && webapp.isUseAdblock() && adFilter != null) {
				try {
					FilterResult filterResult = adFilter.shouldIntercept(view, request);
					if (filterResult != null && filterResult.getResourceResponse() != null) {
						return filterResult.getResourceResponse();
					}
				} catch (Throwable t) {
					Timber.e(t, "Error intercepting adblock request");
				}
			}
			if (webapp != null && webapp.isBlockThirdPartyRequests()) {
				Uri uri = request.getUrl();
				Uri webapp_uri = Uri.parse(webapp.getBaseUrl());

				if (uri != null && uri.getHost() != null && webapp_uri != null && webapp_uri.getHost() != null) {
					if (!isSameHostOrSubdomain(uri.getHost(), webapp_uri.getHost())) {
						return new WebResourceResponse("text/plain", "utf-8", null);
					}
				}
			}
			return super.shouldInterceptRequest(view, request);
		}

		@Override
		public void onReceivedSslError(WebView view, final SslErrorHandler handler, SslError error) {

			// This option is hidden in "expert settings"
			if (webapp.isIgnoreSslErrors()) {
				handler.proceed();
				return;
			}

			final AlertDialog.Builder builder = new AlertDialog.Builder(WebViewActivity.this);

			String message = getString(R.string.ssl_error_msg_line1) + " ";
			switch (error.getPrimaryError()) {
				case SslError.SSL_UNTRUSTED :
					message += getString(R.string.ssl_error_unknown_authority) + "\n";
					break;
				case SslError.SSL_EXPIRED :
					message += getString(R.string.ssl_error_expired) + "\n";
					break;
				case SslError.SSL_IDMISMATCH :
					message += getString(R.string.ssl_error_id_mismatch) + "\n";
					break;
				case SslError.SSL_NOTYETVALID :
					message += getString(R.string.ssl_error_notyetvalid) + "\n";
					break;
			}
			message += getString(R.string.ssl_error_msg_line2) + "\n";

			builder.setTitle(getString(R.string.ssl_error_title));
			builder.setMessage(message);
			builder.setIcon(android.R.drawable.ic_dialog_alert);
			builder.setPositiveButton(getString(android.R.string.cancel), (dialog, id) -> handler.cancel());
			builder.setNegativeButton(getString(R.string.load_anyway), (dialog, id) -> handler.proceed());
			builder.setOnCancelListener(dialog -> handler.cancel());
			final AlertDialog dialog = builder.create();
			dialog.show();
			// dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setPadding(5, 5, 5, 5);
			// dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setBackgroundColor(ContextCompat.getColor(WebViewActivity.this,
			// android.R.color.holo_orange_light));
			dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
					.setTextColor(ContextCompat.getColor(WebViewActivity.this, android.R.color.holo_red_dark));
			dialog.getButton(AlertDialog.BUTTON_POSITIVE)
					.setTextColor(ContextCompat.getColor(WebViewActivity.this, android.R.color.holo_green_dark));
		}

		@Override
		public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
			if (request == null || request.getUrl() == null) {
				return false;
			}
			if (!request.isForMainFrame()) {
				return false;
			}
			runOnUiThread(() -> setDarkModeIfNeeded());
			String url = request.getUrl().toString();
			WebApp webapp = DataManager.getInstance().getWebApp(webappID);

			if (url.startsWith("tel:")) {
				startExternalActivitySafely(new Intent(Intent.ACTION_DIAL, Uri.parse(url)));
				return true;
			}
			if (url.startsWith("mailto:")) {
				startExternalActivitySafely(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
				return true;
			}

			String method = request.getMethod();

			if ("GET".equalsIgnoreCase(method) && webapp != null && webapp.isUseBuiltinPdfViewer()
					&& isSupportedPdfScheme(url)) {
				String cleanUrl = url.toLowerCase(Locale.ROOT).split("\\?")[0].split("#")[0];
				if (cleanUrl.endsWith(".pdf")) {
					if (isHttpUrl(url) && !webapp.isAllowHttp()) {
						loadURL(view, url);
						return true;
					}
					String cookie = CookieManager.getInstance().getCookie(url);
					Intent intent = new Intent(view.getContext(),
							com.cylonid.nativealpha.activities.PdfViewerActivity.class);
					intent.putExtra(com.cylonid.nativealpha.activities.PdfViewerActivity.EXTRA_PDF_URL, url);
					intent.putExtra(com.cylonid.nativealpha.activities.PdfViewerActivity.EXTRA_FILE_NAME,
							Utility.getFileNameFromDownload(url, null, "application/pdf"));
					intent.putExtra(com.cylonid.nativealpha.activities.PdfViewerActivity.EXTRA_USER_AGENT,
							wv != null && wv.getSettings() != null ? wv.getSettings().getUserAgentString() : null);
					intent.putExtra(com.cylonid.nativealpha.activities.PdfViewerActivity.EXTRA_COOKIE, cookie);
					intent.putExtra(com.cylonid.nativealpha.activities.PdfViewerActivity.EXTRA_WEBAPP_ID, webappID);
					intent.putExtra(com.cylonid.nativealpha.activities.PdfViewerActivity.EXTRA_ALLOW_HTTP,
							webapp.isAllowHttp());
					view.getContext().startActivity(intent);
					return true;
				}
			}

			if (webapp != null && webapp.isOpenUrlExternal()) {
				String scheme = request.getUrl().getScheme();
				if (!isHttpOrHttpsUrl(url) && scheme != null
						&& ("sms".equalsIgnoreCase(scheme) || "smsto".equalsIgnoreCase(scheme)
								|| "mms".equalsIgnoreCase(scheme) || "mmsto".equalsIgnoreCase(scheme)
								|| "geo".equalsIgnoreCase(scheme))) {
					startExternalActivitySafely(new Intent(Intent.ACTION_VIEW, request.getUrl()));
					return true;
				}
				String base_url = webapp.getBaseUrl();
				if (base_url != null) {
					String baseHost = Uri.parse(base_url).getHost();
					String reqHost = request.getUrl().getHost();
					if (baseHost != null && reqHost != null && !isSameHostOrSubdomain(reqHost, baseHost)) {
						startExternalActivitySafely(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
						return true;
					}
				}
			}

			if (webapp != null && isHttpUrl(url) && !webapp.isAllowHttp()) {
				loadURL(view, url);
				return true;
			}

			if ("GET".equalsIgnoreCase(method) && isHttpOrHttpsUrl(url)) {
				loadURL(view, url);
				return true;
			}

			return false;
		}
	}
}
