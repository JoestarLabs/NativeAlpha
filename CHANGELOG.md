# Changelog

## [1.6.10](https://github.com/JoestarLabs/NativeAlpha/compare/v1.6.9...v1.6.10) (2027-01-02)


### Features

* **diagnostics:** add per-app and global web app debug info copy in markdown format ([#108](https://github.com/JoestarLabs/NativeAlpha/issues/108)) ([c87efbc](https://github.com/JoestarLabs/NativeAlpha/commit/c87efbc3e9c915088651e725467fbf38c6aaf464))
* **sandbox:** add global sandbox option in Global Web App Settings ([64a34e4](https://github.com/JoestarLabs/NativeAlpha/commit/64a34e4f07c9c9b688a4bab145881963ea88436b)), refs [#71](https://github.com/JoestarLabs/NativeAlpha/issues/71)
* **webapp:** add per-app and global screen orientation lock setting ([21717f1](https://github.com/JoestarLabs/NativeAlpha/commit/21717f1366eaa33d52a0bac16b9c9f1aa46d267d))
* **webview:** add manual force clear cache menu action ([81af677](https://github.com/JoestarLabs/NativeAlpha/commit/81af6773fdf22b16c97e17b15d0b49b0d8e8d86a))


### Bug Fixes

* **ci:** allow idempotent retry when beta tag already points to target SHA ([0ca9ecd](https://github.com/JoestarLabs/NativeAlpha/commit/0ca9ecd0d98fde760e6bfd79f998a29fc9525465))
* **ci:** harden beta release ordering, versionCode bounds, and README wording ([d537cbe](https://github.com/JoestarLabs/NativeAlpha/commit/d537cbe947e6b6102d29ccea8bd12608be0dd7d2))
* **ci:** harden beta tag creation, draft handling, and stable slot bounds ([87dcf37](https://github.com/JoestarLabs/NativeAlpha/commit/87dcf377e9b913b3ebc2412b2be79c5eab133fde))
* **ci:** harden instrumented UI tests and upload failure reports ([#113](https://github.com/JoestarLabs/NativeAlpha/issues/113)) ([d2ac318](https://github.com/JoestarLabs/NativeAlpha/commit/d2ac318d4b5dd74973ffbd0f4405dae321650cd3))
* **data:** serialize replaceWebApp and preserve newer permission approvals ([d943437](https://github.com/JoestarLabs/NativeAlpha/commit/d9434378565c50bfdf0e11bc17467a5e2e3c5e28))
* **deps:** update androidx dependencies ([c8d0069](https://github.com/JoestarLabs/NativeAlpha/commit/c8d0069432826b15b09cb3307e2940eddf785e5d))
* **deps:** update dependency org.json:json to v20261213 ([9b99d40](https://github.com/JoestarLabs/NativeAlpha/commit/9b99d40252e63597ba930caddcba7523e3aeccf2))
* **deps:** update dependency org.testng:testng to v7.13.0 ([56492c7](https://github.com/JoestarLabs/NativeAlpha/commit/56492c738e1c391c86ee97e95e013c01f73f106e))
* **download:** add WebViewDownloadHelper for blob, data, and authenticated HTTP downloads ([1bb3480](https://github.com/JoestarLabs/NativeAlpha/commit/1bb34800effa7e4da141803e01b67f626073ad06))
* **download:** address CodeRabbit review feedback on PR [#101](https://github.com/JoestarLabs/NativeAlpha/issues/101) ([ccf62ec](https://github.com/JoestarLabs/NativeAlpha/commit/ccf62ec48f0ea373a6becc6f8ee50fc9f6f082df))
* **download:** address fourth CodeRabbit review feedback on PR [#101](https://github.com/JoestarLabs/NativeAlpha/issues/101) ([736a16d](https://github.com/JoestarLabs/NativeAlpha/commit/736a16d3ac7c753ec3c420dd44c0cbf32595f8e9))
* **download:** address second CodeRabbit review feedback on PR [#101](https://github.com/JoestarLabs/NativeAlpha/issues/101) ([e429b99](https://github.com/JoestarLabs/NativeAlpha/commit/e429b99faf97bafe206ace53b927e469dcb16390))
* **download:** address third CodeRabbit review feedback on PR [#101](https://github.com/JoestarLabs/NativeAlpha/issues/101) ([dccbf28](https://github.com/JoestarLabs/NativeAlpha/commit/dccbf289ae5e94aa0f9b1a9621d2742ee79aed00))
* **download:** harden filename parsing, manifest storage scope, and snackbar helpers ([109bd75](https://github.com/JoestarLabs/NativeAlpha/commit/109bd75e3792bbb39f7a8ef797709ecc0107a1da))
* **sandbox:** address CodeRabbit review feedback on PR [#106](https://github.com/JoestarLabs/NativeAlpha/issues/106) ([4757f20](https://github.com/JoestarLabs/NativeAlpha/commit/4757f20b7644bf2636e9ba15796d0745d174edef))
* **sandbox:** address second CodeRabbit review feedback on PR [#106](https://github.com/JoestarLabs/NativeAlpha/issues/106) ([20b1a1b](https://github.com/JoestarLabs/NativeAlpha/commit/20b1a1b507a3f8c9a7a861f7867ac9147b18d96e))
* **sandbox:** avoid reactivating deleted apps on HTTP accept and verify settings draft/save ([1e08eb2](https://github.com/JoestarLabs/NativeAlpha/commit/1e08eb248b10ec2198d33a17d5f1bc7a5a821eb2))
* **sandbox:** avoid stale read-path saves, guard retained IDs, and keep WebView open on swipe launch failure ([0616df6](https://github.com/JoestarLabs/NativeAlpha/commit/0616df649140c44e99dc90518cb6a914b501a55c))
* **sandbox:** init App context before providers and sync sandbox cache after HTTP allow ([f8c115f](https://github.com/JoestarLabs/NativeAlpha/commit/f8c115f0c9166f2d50d395f18c7ed206b7f862d3))
* **sandbox:** retain valid containerId on toggle and persist effective settings on HTTP accept ([cc1e0a9](https://github.com/JoestarLabs/NativeAlpha/commit/cc1e0a9cdec5e9640b1f06ec7b08a288d82c9b08))
* **sandbox:** route HTTP allowance persistence through main-process provider ([3035c2c](https://github.com/JoestarLabs/NativeAlpha/commit/3035c2cb9a0d9e438e0b51245ca80d085485fe00))
* **sandbox:** use singleTask launch mode for sandboxed WebView activities ([d3f821c](https://github.com/JoestarLabs/NativeAlpha/commit/d3f821c261749894bc7a035b3d831fc7375ee4e2))
* **shortcut:** restore direct shortcut animations and reduce sandbox process RAM ([4f8c4b1](https://github.com/JoestarLabs/NativeAlpha/commit/4f8c4b197d73088a0d6483a584b7756171fd1785)), refs [#71](https://github.com/JoestarLabs/NativeAlpha/issues/71)
* **shortcut:** sync pinned shortcuts to active sandbox slots without exhausting rate limits ([da61b40](https://github.com/JoestarLabs/NativeAlpha/commit/da61b404724a26351a5cf796bdd1de22a2aeb64b))
* **upload:** add WebViewFileChooserHelper supporting ClipData, multi-MIME, and camera capture ([4bb48c1](https://github.com/JoestarLabs/NativeAlpha/commit/4bb48c18b4c2dc3279d75d1eb5992bd016d1c88d))
* **webapp:** add save action and refresh list after editing web app label ([3749b73](https://github.com/JoestarLabs/NativeAlpha/commit/3749b73bd704b35eaea98f363e4fed57f7cedc1c))
* **webapp:** address CodeRabbit review feedback on orientation and settings persistence ([bef1f4f](https://github.com/JoestarLabs/NativeAlpha/commit/bef1f4faef2888b842e5780a59a9b340eb1785c6))
* **webapp:** address CodeRabbit review feedback on PR [#114](https://github.com/JoestarLabs/NativeAlpha/issues/114) ([f63919d](https://github.com/JoestarLabs/NativeAlpha/commit/f63919dbc908880c708347522c3c809d01ba8b0f))
* **webapp:** batch global sandbox cleanup and synchronize DataManager.loadAppData ([97140ec](https://github.com/JoestarLabs/NativeAlpha/commit/97140ecc1ddfe4b190cc407bfb47c89fed27566c))
* **webapp:** pass deep copy of draft to ShortcutDialogFragment ([bcb0efa](https://github.com/JoestarLabs/NativeAlpha/commit/bcb0efafb1149ab0559655ee6866f19fdd08b4f4))
* **webapp:** preserve manifest baseUrl across ShortcutDialogFragment recreation ([5e71797](https://github.com/JoestarLabs/NativeAlpha/commit/5e7179786e8a34f5a760ba43633b883603da9519))
* **webapp:** sync manifest baseUrl from ShortcutDialogFragment to settings draft ([104ea81](https://github.com/JoestarLabs/NativeAlpha/commit/104ea819c12c9209d05fe4822bb14ca1c6af5090))
* **webview:** address CodeRabbit review feedback on PR [#107](https://github.com/JoestarLabs/NativeAlpha/issues/107) ([f122c57](https://github.com/JoestarLabs/NativeAlpha/commit/f122c573246f40e83d35cefdadd4ddac6c83dc9f))
* **webview:** integrate hardened file chooser and unified download helper in WebViewActivity ([09c7b15](https://github.com/JoestarLabs/NativeAlpha/commit/09c7b1557d24c9016b6b092d65468e38096eb020))
* **webview:** use activity launch handoff and suppress transition on fallback redirects ([198bc3f](https://github.com/JoestarLabs/NativeAlpha/commit/198bc3f955d6ff64406826f76837f6a38f83e766))

## [1.6.9](https://github.com/JoestarLabs/NativeAlpha/compare/v1.6.8...v1.6.9) (2026-12-08)


### Features

* **launcher:** add dynamic sandbox slot allocation and safe task cleanup ([c9d82ea](https://github.com/JoestarLabs/NativeAlpha/commit/c9d82ea07e8e4fcb35c25197ac638421f3a6181e))
* **sandbox:** expand sandbox pool to 16 slots and add ShortcutLauncherActivity trampoline ([f06d433](https://github.com/JoestarLabs/NativeAlpha/commit/f06d4332fbf833ee2f659f50a71ff4f8b08b0700))


### Bug Fixes

* **deps:** update androidx dependencies ([6f80b0a](https://github.com/JoestarLabs/NativeAlpha/commit/6f80b0acb103fbba288b2b682d1343f0f73cfd4a))
* **sandbox:** defer evicted slot reset until reservation commit succeeds ([8f0001b](https://github.com/JoestarLabs/NativeAlpha/commit/8f0001b98826a9704c383df88bbd058a0605cef7))
* **sandbox:** make slot registry atomic with pending claims and LRU saturated handoff ([b3592d2](https://github.com/JoestarLabs/NativeAlpha/commit/b3592d25da922939cacfa144abdc24844a64a4ba))
* **sandbox:** reclaim cached slots, enforce biometric gate on mismatched resume, and restore/dedupe shortcuts ([15462fa](https://github.com/JoestarLabs/NativeAlpha/commit/15462fa57896c9edb6339872a1cf195c5bac5c06))
* **sandbox:** reclaim orphan slots on restart, guard caller process, order delete/undo, and avoid legacy shortcut ID collisions ([8af6677](https://github.com/JoestarLabs/NativeAlpha/commit/8af66776c255fe97937faa6d9c3bf72afc1309c2))
* **sandbox:** reset evicted slot process, guard registry writes after read failure, and expire pending claims on reboot ([407a0df](https://github.com/JoestarLabs/NativeAlpha/commit/407a0df3df256055a36fbc60f4c7eb11b3fbade7))
* **sandbox:** serialize sandbox slot allocation across processes with persisted slot registry ([5fb4737](https://github.com/JoestarLabs/NativeAlpha/commit/5fb473739730b0ae849f61a3bfdc59b1ec1f3260))
* **ui:** render bold markdown formatting in What's New sheet ([8fa42d4](https://github.com/JoestarLabs/NativeAlpha/commit/8fa42d43d8d2c60ef5b789688d7b31b090f2f6dd))
* **webview:** route shortcuts via trampoline and self-heal stale or colliding launches ([#71](https://github.com/JoestarLabs/NativeAlpha/issues/71)) ([e54d6e9](https://github.com/JoestarLabs/NativeAlpha/commit/e54d6e9baff01715f140af201d669fd13045b84c))


### Miscellaneous Chores

* trigger release 1.6.9 ([3f714b4](https://github.com/JoestarLabs/NativeAlpha/commit/3f714b405876f7ce1fe75bc9ac7f3a3a29fae8ee))

## [1.6.8](https://github.com/JoestarLabs/NativeAlpha/compare/v1.6.7...v1.6.8) (2026-11-28)


### Features

* **about:** add copy debug info option ([7899496](https://github.com/JoestarLabs/NativeAlpha/commit/789949635017ea2c95b107af4c5af05de81f8a2f))
* **dark-mode:** add option to force dark mode only when system theme is dark ([bbf11ea](https://github.com/JoestarLabs/NativeAlpha/commit/bbf11ea1904b4f6377f3ab1d11a3b49fc95782e4))
* **dark-mode:** add option to force dark mode only when system theme is dark ([#55](https://github.com/JoestarLabs/NativeAlpha/issues/55)) ([3d9672e](https://github.com/JoestarLabs/NativeAlpha/commit/3d9672ec2397065452384d3179f6f2ccaea425cc))


### Bug Fixes

* **deps:** update mockito monorepo to v5.25.0 ([e28e8f4](https://github.com/JoestarLabs/NativeAlpha/commit/e28e8f4679cafa8635dd19f26c5d89c0bf9a2d3e))
* **shortcuts:** preserve custom icons and skip superseded intent syncs ([3b4c7c4](https://github.com/JoestarLabs/NativeAlpha/commit/3b4c7c42ca3d97068dad8c90cd961532fb3c744d))
* **shortcuts:** resolve effective settings and serialize pinned shortcut updates ([5c69ab5](https://github.com/JoestarLabs/NativeAlpha/commit/5c69ab58ca8f20d148971f4b3547ff3962fe49c0))
* **webview:** reuse existing PWA tasks and sync stale pinned shortcut intents ([#71](https://github.com/JoestarLabs/NativeAlpha/issues/71)) ([c7f0305](https://github.com/JoestarLabs/NativeAlpha/commit/c7f0305915202f1e4782dc0979b110c95461731b))
* **webview:** use needsForcedDarkMode for WebView background color ([05115a8](https://github.com/JoestarLabs/NativeAlpha/commit/05115a8dabdd0e0ed81c4694e980d2390affd8fa))

## [1.6.7](https://github.com/JoestarLabs/NativeAlpha/compare/v1.6.6...v1.6.7) (2026-11-24)


### Bug Fixes

* **sandbox:** prevent duplicate containerId assignment and repair collisions on load ([d3c07a0](https://github.com/JoestarLabs/NativeAlpha/commit/d3c07a0561e8a2d55f92e6e1fe2f526900eb9c07))

## [1.6.6](https://github.com/JoestarLabs/NativeAlpha/compare/v1.6.5...v1.6.6) (2026-11-24)


### Bug Fixes

* **adblock-client:** fix native cache-miss leak, null deref, and thread safety ([739555f](https://github.com/JoestarLabs/NativeAlpha/commit/739555f144827d11ae3eea4967550420a209346f))
* **adblock-client:** harden JNI pointer lifecycle, null termination, and local refs ([71c77de](https://github.com/JoestarLabs/NativeAlpha/commit/71c77dec3d2581fb945c0ad6f3eea369b7ce1f86))
* **adblock:** avoid double download when adding a new filter ([d5ed994](https://github.com/JoestarLabs/NativeAlpha/commit/d5ed99442263556a530d9b98cbea389b410c01d8))
* address Phase C review findings across permissions, routing, backup, and shortcut dialogs ([d707c30](https://github.com/JoestarLabs/NativeAlpha/commit/d707c30dc463410d37da035a21b44ad3c740948f))
* address PR review findings across lifecycle, state retention, and tests ([aad2aec](https://github.com/JoestarLabs/NativeAlpha/commit/aad2aecae69864cb5e02bdc30a03e46268cbf8dc))
* **backup:** handle INTENT_BACKUP_RESTORED in onCreate and chain shortcut dialogs ([6b8548c](https://github.com/JoestarLabs/NativeAlpha/commit/6b8548cda2ec5d6e16a8062ab13491a89edeebd9))
* **data:** fix inverted legacy settings migration condition ([b24394e](https://github.com/JoestarLabs/NativeAlpha/commit/b24394e7313836889f19c4762bf3bb4eaaddc67a))
* **deps:** update androidx dependencies ([e3bca23](https://github.com/JoestarLabs/NativeAlpha/commit/e3bca236e6c97b9a8dc7e9597fa61c1056faa52f))
* **deps:** update dependency androidx.compose.material3:material3 to v1.5.0-rc01 ([718a1b8](https://github.com/JoestarLabs/NativeAlpha/commit/718a1b8ad052a26553881f461019771e92e3739c))
* **deps:** update dependency com.github.edsuns.adblockandroid:ad-filter to v0.9.1 ([82f7b85](https://github.com/JoestarLabs/NativeAlpha/commit/82f7b850fc04d4c622b7dbe88375b8bc96d5140c))
* **deps:** update dependency org.robolectric:robolectric to v4.18 ([58435c6](https://github.com/JoestarLabs/NativeAlpha/commit/58435c6551861edef475cf1913d1d39b67e839ca))
* **deps:** update dependency org.robolectric:robolectric to v4.18.1 ([87c7997](https://github.com/JoestarLabs/NativeAlpha/commit/87c7997d415dce588817a4060e89170a0db76612))
* isolate WebView document tasks to keep multiple PWAs open ([#71](https://github.com/JoestarLabs/NativeAlpha/issues/71)) ([7fdd8f0](https://github.com/JoestarLabs/NativeAlpha/commit/7fdd8f04e9aebf353f5f50eb87939ad413ac7ab4))
* **security:** enforce exact/subdomain host matching for third-party and external-link checks ([04b152b](https://github.com/JoestarLabs/NativeAlpha/commit/04b152ba8433183856dc3bf471c29fbf173012a4))
* **security:** gate WebView initialization behind biometric authentication ([23fa0cc](https://github.com/JoestarLabs/NativeAlpha/commit/23fa0cce77c7f491ef31b75ed1532333916dc8e1))
* **security:** restrict web PDF interception to http/https and block private file URIs ([db86b25](https://github.com/JoestarLabs/NativeAlpha/commit/db86b25eacd210fa6e49648c79a738ac931ecb6c))
* **webview:** coalesce concurrent DRM permission dialogs and isolate sandbox taskAffinity ([deb2c0b](https://github.com/JoestarLabs/NativeAlpha/commit/deb2c0bc40dbf82e3c08cf38ac9c3f77ae39e0e6))
* **webview:** defer PermissionRequest grant/deny until async dialog and OS permissions resolve ([cf4ae63](https://github.com/JoestarLabs/NativeAlpha/commit/cf4ae6359041de79198a5216de77c6afc87e18c2))
* **webview:** guard auto-reload against 0s loop and default interval to 30s ([9569f38](https://github.com/JoestarLabs/NativeAlpha/commit/9569f38ac0639d25716f9be78c2d697cf6077d56))
* **webview:** scope burst permission denials per resource and handle request cancellation ([bf638bf](https://github.com/JoestarLabs/NativeAlpha/commit/bf638bf12afa3c0a6e14fcd6be174c8c103e49d6))

## [1.6.5](https://github.com/JoestarLabs/NativeAlpha/compare/v1.6.4...v1.6.5) (2026-11-04)


### Features

* add built-in native PDF viewer option (issue [#61](https://github.com/JoestarLabs/NativeAlpha/issues/61)) ([6d7d033](https://github.com/JoestarLabs/NativeAlpha/commit/6d7d0334eed80f2e2dbd6e8b3689d7e399184d95))
* **ui:** add Material You monochrome icons and unify Android 12+ splash screen ([cda11f6](https://github.com/JoestarLabs/NativeAlpha/commit/cda11f6cbdb0f61314a928a30dc2da7c2fe8dd6c))
* **ui:** add multiple configurable layout options for the web app (press and hold) menu ([0880430](https://github.com/JoestarLabs/NativeAlpha/commit/0880430e679d817082d3d5ae7eb6941b4cd65606))
* **ui:** modernize release notes with M3 Expressive sheet and SoC Gradle task ([84eaec1](https://github.com/JoestarLabs/NativeAlpha/commit/84eaec1db843d5a67d3d93ef0f340a00f11d3303))


### Bug Fixes

* address review findings for PDF viewer, process isolation, and lint ([3da0fcb](https://github.com/JoestarLabs/NativeAlpha/commit/3da0fcb3f957eb3f4194b0778cb5acad47acc1bf))
* close renderer asynchronously on worker thread and strengthen PDF test verifications ([ee8feba](https://github.com/JoestarLabs/NativeAlpha/commit/ee8feba904e3f5c8462445807849c4ddd8ffd41e))
* **data:** persist HTTP override, title, and start URL updates to stored WebApp entry ([89773f7](https://github.com/JoestarLabs/NativeAlpha/commit/89773f705671eb5ebedf1e497d42f8b892ee6b8f))
* **deps:** update androidx dependencies ([d558373](https://github.com/JoestarLabs/NativeAlpha/commit/d5583736422c58f4067611d18b28d00919b21cfb))
* **deps:** update androidx dependencies ([644c0aa](https://github.com/JoestarLabs/NativeAlpha/commit/644c0aa51b1e45f5c460cd12ef2bff3869ac88a9))
* **deps:** update dependency com.google.code.gson:gson to v2.15.0 ([f047097](https://github.com/JoestarLabs/NativeAlpha/commit/f0470978a2c9a219647b042f9d7c197b1c3d3a17))
* **deps:** update dependency com.google.code.gson:gson to v2.15.0 ([17b32a4](https://github.com/JoestarLabs/NativeAlpha/commit/17b32a4ec0659ff876f56fc382df80e6a2ac2f5f))
* **deps:** update dependency org.jsoup:jsoup to v1.24.1 ([eb3d8a4](https://github.com/JoestarLabs/NativeAlpha/commit/eb3d8a422f683f18b74220cfac267b2f5f728937))
* enforce URL scheme check, cookie same-origin policy, and deserializer null handling ([fcb2416](https://github.com/JoestarLabs/NativeAlpha/commit/fcb2416dcdfaacefa4fdc5d87a2ad89b5dd55a8c))
* guard PDF page rendering against oversized bitmap allocation ([c4ae899](https://github.com/JoestarLabs/NativeAlpha/commit/c4ae899dffc21696f7c9f19d2a0ddaf7e2f32e28))
* resolve back navigation multiple-swipe regression and history loop ([9519a23](https://github.com/JoestarLabs/NativeAlpha/commit/9519a2369b03999957f3dcd41df04463f6bd32d0))
* resolve review findings for data isolation, lifecycle, localization, and tests ([06d6146](https://github.com/JoestarLabs/NativeAlpha/commit/06d6146faaf60a08d4b9c83ba6aeaeb3a49ff063))
* **resources:** restore mipmap-anydpi-v26 resource qualifier for adaptive icons ([a6fecef](https://github.com/JoestarLabs/NativeAlpha/commit/a6fecef9cfbf48f2cd01a5a84893f9c1ce9f7c72))
* sanitize adblock filter download state to prevent startup deadlock and restore adblocking ([3ac9080](https://github.com/JoestarLabs/NativeAlpha/commit/3ac9080750a83182c051f147af6bae5297dd0214))
* sanitize URL scheme matching, restrict PDF launch schemes, and omit cross-origin cookies ([8f27912](https://github.com/JoestarLabs/NativeAlpha/commit/8f279120ce563b5a03d0ab78d70bd49ca8606d88))
* scale down PDF render dimensions to fit bitmap budget while preserving aspect ratio ([1d8968c](https://github.com/JoestarLabs/NativeAlpha/commit/1d8968cd153dd427fa6cde14648830552ab69d53))
* serialize PdfRendererHelper lifecycle and restrict PDF navigation to GET ([6c40202](https://github.com/JoestarLabs/NativeAlpha/commit/6c40202402d8c5ca7dab8617662727b61f561e6d))
* **shortcuts:** offload pinned shortcut cleanup to IO dispatcher to resolve ThreadConstraint lint errors ([263e468](https://github.com/JoestarLabs/NativeAlpha/commit/263e468da991f030c082183e7ee21d0dda422933))
* **ui:** ensure ExpressiveSquigglyDivider bounds are symmetric and prevent horizontal overshoot ([d03dd1f](https://github.com/JoestarLabs/NativeAlpha/commit/d03dd1f9351dc222d658f12f1009d676bb39a215))
* **ui:** pin action bar and make release notes content scrollable with sticky footer ([0a11e0a](https://github.com/JoestarLabs/NativeAlpha/commit/0a11e0a197b54ae4d2fc25397dcb82a226892d98))

## [1.6.4](https://github.com/JoestarLabs/NativeAlpha/compare/v1.6.3...v1.6.4) (2026-10-13)


### ⚠ BREAKING CHANGES

* Transition versionCode calculation from Unix timestamp to version-derived integer. In-place updates from GitHub v1.6.3 APK will require backup, uninstall, and restore.

### Features

* modernize release metadata, dynamic versionCode calculation, and backup test suite ([afa1387](https://github.com/JoestarLabs/NativeAlpha/commit/afa1387f2eaa76a42bbc896d259964a63914c4a4))


### Bug Fixes

* resolve sandbox NPE crash and enable flavor feature parity ([9358d31](https://github.com/JoestarLabs/NativeAlpha/commit/9358d311fc7e9db851c4e0a809461616f625c1df))
* resolve sandbox NPE crash and enable flavor feature parity ([188300c](https://github.com/JoestarLabs/NativeAlpha/commit/188300ce513f9ac58e3be8c67cfb025a67a6cdf7)), closes [#47](https://github.com/JoestarLabs/NativeAlpha/issues/47)

## [1.6.3](https://github.com/JoestarLabs/NativeAlpha/compare/NativeAlpha-v1.6.2...NativeAlpha-v1.6.3) (2026-10-09)


### Bug Fixes

* **deps:** update dependency androidx.compose.material3:material3 to v1.5.0-beta01 ([5894f07](https://github.com/JoestarLabs/NativeAlpha/commit/5894f07e1cf9913b571a59d46632318f0d8d1546))
* **deps:** update dependency androidx.compose.material3:material3 to v1.5.0-beta01 ([cbad7f9](https://github.com/JoestarLabs/NativeAlpha/commit/cbad7f926b3dae28649f011c4eda034b543301fa))
* resolve favicon loading for websites with standard dimensions on shortcut creation ([7e23424](https://github.com/JoestarLabs/NativeAlpha/commit/7e23424bb6559f002c8a2f2175da6c8da077fffe))
* resolve favicon loading for websites with standard dimensions on… ([b0af677](https://github.com/JoestarLabs/NativeAlpha/commit/b0af6771823ac671d51be4186778f99f6cda1e21))

## [1.6.2](https://github.com/JoestarLabs/NativeAlpha/compare/NativeAlpha-v1.6.1...NativeAlpha-v1.6.2) (2026-10-05)


### Bug Fixes

* fix adblock crash, improve adblock initialization safety and add robust unit tests ([4bac466](https://github.com/JoestarLabs/NativeAlpha/commit/4bac46634b8bbbcafdb1391cef24b4dd55bbf865))
* fix adblock crash, improve adblock initialization safety and add… ([d829054](https://github.com/JoestarLabs/NativeAlpha/commit/d829054016edfda9cfb2035a7efb8590015289bd))

## [1.6.1](https://github.com/JoestarLabs/NativeAlpha/compare/NativeAlpha-v1.6.0...NativeAlpha-v1.6.1) (2026-10-03)


### Bug Fixes

* enable R8 minification and resource shrinking for release builds ([9a271d1](https://github.com/JoestarLabs/NativeAlpha/commit/9a271d13f789c47bd6f46ed9e52ad93bd439b340))

## [1.6.0](https://github.com/JoestarLabs/NativeAlpha/compare/NativeAlpha-v1.5.2...NativeAlpha-v1.6.0) (2026-10-03)


### Features

* **about:** clarify fork authorship and extract dependencies screen to activity ([350233a](https://github.com/JoestarLabs/NativeAlpha/commit/350233a667e6b5beec6b54ab0bc6d7b53294d24b))
* **about:** modernize about screen with Jetpack Compose and Material 3 Expressive ([ec4059c](https://github.com/JoestarLabs/NativeAlpha/commit/ec4059c5b5d7c373759518f9ebe7bc0244b23091))
* **about:** modernize about screen with Jetpack Compose and Material 3 Expressive ([8516e72](https://github.com/JoestarLabs/NativeAlpha/commit/8516e729b889467fc55da63c1253911ebb274940))
* add app icon to WebAppListScreen top app bar title ([c9d3ac0](https://github.com/JoestarLabs/NativeAlpha/commit/c9d3ac0a418021d7beeb1649ebda00412cbe91ea))
* modernize main screen web app list with Material 3 Expressive and Compose ([7ce932d](https://github.com/JoestarLabs/NativeAlpha/commit/7ce932dbb2078559bdf8df4cd1c579d782f596cc))
* modernize main screen web app list with Material 3 Expressive and Compose ([c3ae703](https://github.com/JoestarLabs/NativeAlpha/commit/c3ae7031bda78709a80473d9722305950238ffa8))
* modernize ShortcutDialogFragment with Compose M3 and update docs ([eb2e086](https://github.com/JoestarLabs/NativeAlpha/commit/eb2e086030c39779ccf18fa496b48664ecd67bc4))
* **ui:** add Material You dynamic theme toggle in settings ([d4a42bb](https://github.com/JoestarLabs/NativeAlpha/commit/d4a42bb02685c4c8fc39a7a0203fe798abc7e9e5))
* **ui:** modernize Adblock & WebApp settings in Compose with predictive back gesture ([b3766b4](https://github.com/JoestarLabs/NativeAlpha/commit/b3766b417fd60422470ff0f6fc646a1233c776e9))
* **ui:** redesign settings screen with Material 3 Expressive and Jetpack Compose ([da925d5](https://github.com/JoestarLabs/NativeAlpha/commit/da925d5ea115cbdc56f2b513f452d05c3103efc6))
* **webapp:** add task title/icon in recents and robust icon fallback ([01e8054](https://github.com/JoestarLabs/NativeAlpha/commit/01e8054842f73e9859278f5f14a584a417550a01))


### Bug Fixes

* **adblock:** support 16 KB page sizes and eliminate warning suppressions ([5e4516a](https://github.com/JoestarLabs/NativeAlpha/commit/5e4516a56897a1bf7c42d769577ed3181b8dfcc3))
* **ci:** auto-bump app/build.gradle version with release-please ([2e12915](https://github.com/JoestarLabs/NativeAlpha/commit/2e12915bdb4081188bf460b43b583512d1031fc2))
* **ci:** specify target-branch main for release-please workflow ([f8ebb68](https://github.com/JoestarLabs/NativeAlpha/commit/f8ebb687523535edcd3a7383917c9471cf9e1078))
* **deps:** update androidx dependencies ([6f49ba1](https://github.com/JoestarLabs/NativeAlpha/commit/6f49ba1b24e9e6c94ed3120d8f379c3e918c8d74))
* **deps:** update androidx dependencies ([f971513](https://github.com/JoestarLabs/NativeAlpha/commit/f971513aadef4037e266e375423467b097873959))
* **i18n:** add missing translations for About screen strings in de/es/it ([1cff7b3](https://github.com/JoestarLabs/NativeAlpha/commit/1cff7b3eb07922ec9f258f2e389e2c4b1b208044))
* **i18n:** replace hardcoded strings with localized string resources ([56b90e6](https://github.com/JoestarLabs/NativeAlpha/commit/56b90e6217c188af778c54747abcc483a4002d78))
* **lint:** resolve LocalContextGetResourceValueCall Compose lint errors ([bd40e8b](https://github.com/JoestarLabs/NativeAlpha/commit/bd40e8b1a960dbf30b30ecf8e81c7217e649db17))
* **lint:** use stringResource in ShortcutDialogContent to resolve LocalContextGetResourceValueCall ([7e3e3e0](https://github.com/JoestarLabs/NativeAlpha/commit/7e3e3e09e95d88dd1f36a21b1c9090e81a1ee154))
* **recents:** ensure dynamic task icon compatibility across all Android versions ([1f5a8ca](https://github.com/JoestarLabs/NativeAlpha/commit/1f5a8ca23eb96420bda27c68cd84c76c6fdcb2a1))
* **recents:** log task description errors and refresh label on onResume ([28b7a32](https://github.com/JoestarLabs/NativeAlpha/commit/28b7a324739999a6c523cf63a8d97d0611a3813b))
* **recents:** use TaskDescription.Builder.setLabel() on API 33+ for correct web app title in Recent Apps ([f262740](https://github.com/JoestarLabs/NativeAlpha/commit/f262740783edacd0938452588af75bee11ae3561))
* resolve predictive back transition, list reordering jitter, and reactive icon updates ([ab0e859](https://github.com/JoestarLabs/NativeAlpha/commit/ab0e8597a0c77be7276fb201e9907da84a018a7f))
* **ui:** fix toggle state updates and recomposition across settings screens ([55d3bba](https://github.com/JoestarLabs/NativeAlpha/commit/55d3bba5aae7da8c6b764646d2a31257ac2380d8))
* **ui:** prevent subtitle cut-off and restore all webapp settings toggles ([4252ddb](https://github.com/JoestarLabs/NativeAlpha/commit/4252ddb3a89df10f8bc6146b2a9ed85ec8c77b07))
