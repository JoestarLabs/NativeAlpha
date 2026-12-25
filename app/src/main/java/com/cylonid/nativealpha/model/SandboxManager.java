package com.cylonid.nativealpha.model;

import timber.log.Timber;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.stream.IntStream;

public class SandboxManager {

	private static SandboxManager instance = null;
	public static final int NUM_OF_SANDBOXES = 16;
	private final Sandbox[] sandboxes = new Sandbox[NUM_OF_SANDBOXES];
	private int next_container;
	private int currentProcessWebAppId = -1;
	private String currentProcessDataDirSuffix = null;

	private SandboxManager() {
		next_container = 0;
		IntStream.range(0, NUM_OF_SANDBOXES).forEach(x -> sandboxes[x] = new Sandbox());
	}

	public static synchronized SandboxManager getInstance() {
		if (instance == null) {
			instance = new SandboxManager();
		}
		return instance;
	}

	public static boolean isValidDataDirectorySuffix(@Nullable String suffix) {
		return suffix != null && !suffix.isEmpty() && suffix.matches("[A-Za-z0-9_]+");
	}

	@NonNull
	public static String getDataDirectorySuffix(@NonNull WebApp webapp) {
		String stored = webapp.getDataDirSuffix();
		if (isValidDataDirectorySuffix(stored)) {
			return stored;
		}
		return getLegacyDataDirectorySuffix(webapp);
	}

	@NonNull
	private static String getLegacyDataDirectorySuffix(@NonNull WebApp webapp) {
		return webapp.getContainerId() + webapp.getAlphanumericBaseUrl() + "_" + webapp.getID();
	}

	@NonNull
	public static String createDeterministicDataDirectorySuffix(@NonNull WebApp webapp) {
		return "webapp_" + webapp.getAlphanumericBaseUrl() + "_" + webapp.getID();
	}

	@NonNull
	public static String createNewDataDirectorySuffix(@NonNull WebApp webapp) {
		String token = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
		return "webapp_" + webapp.getID() + "_" + token;
	}

	@NonNull
	private static String makeUniqueSuffix(@NonNull String preferred, @NonNull WebApp webapp,
			@NonNull java.util.Set<String> usedSuffixes) {
		String base = isValidDataDirectorySuffix(preferred)
				? preferred
				: createDeterministicDataDirectorySuffix(webapp);
		if (!usedSuffixes.contains(base)) {
			return base;
		}
		String deterministic = createDeterministicDataDirectorySuffix(webapp);
		if (!usedSuffixes.contains(deterministic)) {
			return deterministic;
		}
		int n = 1;
		while (usedSuffixes.contains(deterministic + "_" + n)) {
			n++;
		}
		return deterministic + "_" + n;
	}

	public int calculateNextFreeContainerId() {
		if (next_container < 0 || next_container >= NUM_OF_SANDBOXES) {
			next_container = 0;
		}
		boolean[] used = new boolean[NUM_OF_SANDBOXES];
		DataManager dm = DataManager.getInstance();
		for (WebApp w : dm.getWebsites()) {
			if (w != null && w.isActiveEntry() && dm.isEffectivelySandboxed(w)
					&& isValidSandboxId(w.getContainerId())) {
				used[w.getContainerId()] = true;
			}
		}
		for (int offset = 0; offset < NUM_OF_SANDBOXES; offset++) {
			int candidate = (next_container + offset) % NUM_OF_SANDBOXES;
			if (!used[candidate]) {
				next_container = (candidate + 1) % NUM_OF_SANDBOXES;
				return candidate;
			}
		}
		int chosen = next_container;
		next_container = (next_container + 1) % NUM_OF_SANDBOXES;
		return chosen;
	}

	public boolean deduplicateAssignedContainers(java.util.List<WebApp> websites) {
		return deduplicateAssignedContainers(websites, false);
	}

	public boolean deduplicateAssignedContainers(java.util.List<WebApp> websites, boolean globalSandboxEnabled) {
		if (websites == null || websites.isEmpty()) {
			return false;
		}
		// First freeze and validate each app's data directory suffix (including
		// dormant apps that still hold a valid containerId) before changing any
		// containerId, so deduplicating across all 16 sandbox slots, editing a
		// dormant app's URL, or importing duplicate/invalid backup suffixes never
		// drops cookies or shares directories across distinct WebApps.
		boolean[] used = new boolean[NUM_OF_SANDBOXES];
		java.util.Set<String> usedSuffixes = new java.util.HashSet<>();
		java.util.List<WebApp> duplicates = new java.util.ArrayList<>();
		boolean changed = false;
		for (WebApp w : websites) {
			if (w == null || !w.isActiveEntry()) {
				continue;
			}
			int id = w.getContainerId();
			if (!isValidSandboxId(id)) {
				continue;
			}
			String storedSuffix = w.getDataDirSuffix();
			String resolvedSuffix;
			if (!isValidDataDirectorySuffix(storedSuffix)) {
				resolvedSuffix = makeUniqueSuffix(getLegacyDataDirectorySuffix(w), w, usedSuffixes);
				w.setDataDirSuffix(resolvedSuffix);
				changed = true;
			} else if (usedSuffixes.contains(storedSuffix)) {
				resolvedSuffix = makeUniqueSuffix(createDeterministicDataDirectorySuffix(w), w, usedSuffixes);
				w.setDataDirSuffix(resolvedSuffix);
				changed = true;
			} else {
				resolvedSuffix = storedSuffix;
			}
			usedSuffixes.add(resolvedSuffix);

			boolean isSandboxed = w.isOverrideGlobalSettings() ? w.isUseContainer() : globalSandboxEnabled;
			if (!isSandboxed) {
				continue;
			}
			if (used[id]) {
				duplicates.add(w);
			} else {
				used[id] = true;
			}
		}
		for (WebApp dup : duplicates) {
			for (int candidate = 0; candidate < NUM_OF_SANDBOXES; candidate++) {
				if (!used[candidate]) {
					dup.setContainerId(candidate);
					used[candidate] = true;
					changed = true;
					break;
				}
			}
		}
		return changed;
	}

	public static boolean isValidSandboxId(int sandboxId) {
		return sandboxId >= 0 && sandboxId < NUM_OF_SANDBOXES;
	}

	public synchronized boolean isCurrentProcessInitializedFor(@NonNull WebApp webapp) {
		return currentProcessDataDirSuffix != null && currentProcessWebAppId == webapp.getID()
				&& currentProcessDataDirSuffix.equals(getDataDirectorySuffix(webapp));
	}

	public synchronized boolean isCurrentProcessUsedByAnotherApp(@NonNull WebApp webapp) {
		if (currentProcessDataDirSuffix == null) {
			return false;
		}
		return currentProcessWebAppId != webapp.getID()
				|| !currentProcessDataDirSuffix.equals(getDataDirectorySuffix(webapp));
	}

	public synchronized void registerCurrentProcessWebApp(@NonNull WebApp webapp) {
		currentProcessWebAppId = webapp.getID();
		currentProcessDataDirSuffix = getDataDirectorySuffix(webapp);
		registerWebAppToSandbox(webapp);
	}

	public synchronized void unregisterCurrentProcessWebApp() {
		currentProcessWebAppId = -1;
		currentProcessDataDirSuffix = null;
	}

	public void registerWebAppToSandbox(WebApp webapp) {
		int sId = webapp.getContainerId();
		if (!isValidSandboxId(sId)) {
			Timber.w("Ignoring registerWebAppToSandbox with out-of-range containerId: %d", sId);
			return;
		}
		sandboxes[sId].registerWebApp(webapp.getID(), webapp.getBaseUrl());
		Timber.d("Sandbox %d is occupied by %s", webapp.getContainerId(), webapp.getTitle());
	}

	public void unregisterWebAppFromSandbox(int sandboxId) {
		if (!isValidSandboxId(sandboxId)) {
			Timber.w("Ignoring unregisterWebAppFromSandbox with out-of-range sandboxId: %d", sandboxId);
			return;
		}
		if (!sandboxes[sandboxId].isUnoccupied()) {
			WebApp currently_set_webapp = DataManager.getInstance()
					.getWebApp(sandboxes[sandboxId].getCurrentlyRegisteredWebapp());
			sandboxes[sandboxId].unregisterWebApp();
			String title = currently_set_webapp != null ? currently_set_webapp.getTitle() : "<unknown>";
			Timber.d("Sandbox %d is left by %s", sandboxId, title);
		}
	}

	public boolean isSandboxUsedByAnotherApp(@NonNull WebApp webapp) {
		int sId = webapp.getContainerId();
		if (!isValidSandboxId(sId)) {
			return false;
		}
		return sandboxes[sId].isUsedByAnotherApp(webapp);
	}

	public int getNextContainer() {
		return next_container;
	}

	public void setNextContainer(int nextContainer) {
		if (nextContainer < 0 || nextContainer >= NUM_OF_SANDBOXES) {
			this.next_container = 0;
		} else {
			this.next_container = nextContainer;
		}
	}

}
