# Security Summary

**Reviewed Files**: 29
**Issues Resolved**: 8

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Cloud Backup Data Exposure | `app/src/main/AndroidManifest.xml` | 10 | Auto-backup was not explicitly disabled and lacked exclusion rules for local PIN, vault, keystore, and settings files. | High | Fixed | Set `android:allowBackup="false"` and excluded `tkstudio/vault`, `tkstudio/keys`, `tkstudio/key_exports`, `datastore`, and `sharedpref` in `backup_rules.xml` and `data_extraction_rules.xml`. |
| WebView Local File Origin Access | `app/src/main/java/com/example/ui/screens/LiveCodingScreen.kt` | 943 | Live preview loaded via a `file://` URL with `allowFileAccess` and broad file scheme navigation, risking cross-directory local reads and missing lifecycle cleanup. | High | Fixed | Switched preview to synthetic origin `https://tkpreview.local/` served via `shouldInterceptRequest`, disabled file/content/universal file access and mixed content, blocked `file://`/`content://`/`javascript:` URLs, cancelled invalid SSL handshakes, and destroyed `WebView` on disposal. |
| Archive Path Traversal & Empty Import | `app/src/main/java/com/example/data/ProjectWorkspaceRepository.kt` | 59 | ZIP imports and explorer create/rename/move actions lacked unified path confinement, entry/byte limits, empty-archive rejection, and rollback on failure. | High | Fixed | Added `WorkspaceSecurityCore` enforcing 3,000-entry / 100 MB bounds, canonical directory checks, `..`/`\`/null-byte blocking, 0-file archive rejection, self-descendant copy protection, and directory cleanup on failure. |
| Non-Atomic Backup Restore | `app/src/main/java/com/example/data/BackupRepository.kt` | 71 | Restoring a project backup extracted directly over live project files without prior validation, risking partial corruption or traversal outside the project folder. | High | Fixed | Implemented `BackupRestoreCore` 2-phase restore: extracts and validates all entries inside an isolated staging folder first, swaps existing non-git files into backup storage, restores atomically, rolls back on error, and rejects null `projectId` targets. |
| XML External Entity / DTD Parsing | `app/src/main/java/com/example/data/CodeMapScannerEngine.kt` | 272 | XML validation parsed input with default parser features without rejecting `<!DOCTYPE>` or `<!ENTITY>` declarations. | Medium | Fixed | Added pre-parse rejection for `<!DOCTYPE`/`<!ENTITY` and disabled `FEATURE_PROCESS_DOCDECL` and `FEATURE_VALIDATION` in both `CodeMapScannerEngine.kt:272` and `BuildPipelineEngine.kt:908`. |
| Unbounded Image Bitmap Decode & Path Check | `app/src/main/java/com/example/data/AssetAndQaEngines.kt` | 156 | Asset resizing decoded full-resolution images before scaling and did not enforce canonical `assets/` path containment before writing. | Medium | Fixed | Added two-pass `inJustDecodeBounds` + power-of-2 `inSampleSize` downsampling and verified output `canonicalPath` stays inside the project `assets/` folder (`AssetAndQaEngines.kt:179`). |
| Unverified APK Alignment Report | `app/src/main/java/com/example/data/ApkToolRepository.kt` | 79 | ZIP alignment reporting checked only whether file length exceeded zero instead of checking actual 4-byte binary offsets. | Medium | Fixed | Replaced stub with real binary End-of-Central-Directory, Central Directory, and Local File Header parser checking `(lfhOffset + 30 + lfhNameLen + lfhExtraLen) % 4 == 0` for `STORED` entries. |
| Unsafe Remote Pull State Overwrite | `app/src/main/java/com/example/viewmodel/StudioViewModel.kt` | 1848 | Pulling remote Git branch updates could overwrite workspace changes without first saving a local safety backup snapshot. | Low | Fixed | Added automatic pre-pull project backup snapshot creation in `pullRemoteBranchToProject()` before modifying workspace files. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Signing Keys & PIN Vault | `app/src/main/java/com/example/data/SecureCredentialStore.kt` | Tokens, key passwords, and PIN hashes use encrypted/salted PBKDF2 + AES-GCM helpers and are excluded from device cloud backups. |
| Secret Redaction in Logs | `app/src/main/java/com/example/model/StudioModels.kt` | `StudioEventLogger.redact()` masks Bearer tokens, `ghp_*` tokens, and password fields before recording diagnostic entries. |
| GitHub CI Workflow Hygiene | `.github/workflows/android-ci.yml` | Scoped to minimal `permissions: contents: read`, uses pinned v4 actions, restores `debug.keystore` locally from `debug.keystore.base64`, and exposes zero repository secrets. |
| Android Permissions & Media Access | `app/src/main/AndroidManifest.xml` | Declares only `INTERNET`, `ACCESS_NETWORK_STATE`, and `POST_NOTIFICATIONS`; uses Photo Picker / SAF rather than broad storage permissions. |

---

## PoC Verification

### 1. Live Preview WebView Path Traversal & Scheme Escape

#### Summary
| Field | Value |
|---|---|
| Issue Type | Insecure WebView Origin & Local File Navigation |
| Impact | High |
| Affected File | `app/src/main/java/com/example/ui/screens/LiveCodingScreen.kt:135` |
| Test Scenario | Attempt navigation to `file:///etc/passwd`, `content://com.android/secret`, `javascript:alert(1)`, external `https://evil.example.com` (safe mode), and asset paths `/../outside/secret.txt`, `/..\secret.txt`, and `/file\u0000.txt`. |

#### How It Was Fixed
Preview content now loads under the synthetic HTTPS origin `https://tkpreview.local/` with `allowFileAccess = false`, `allowContentAccess = false`, `allowFileAccessFromFileURLs = false`, `allowUniversalAccessFromFileURLs = false`, and `MIXED_CONTENT_NEVER_ALLOW`. Every request is inspected by `LivePreviewSecurityCore`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Malicious URL or relative path reaches `shouldOverrideUrlLoading` / `shouldInterceptRequest` (`LiveCodingScreen.kt:963`) | Enters preview request interceptor |
| 2 | `LivePreviewSecurityCore.isAllowedNavigationUrl` (`LiveCodingScreen.kt:135`) rejects `file://`, `content://`, `javascript:`, and untrusted origins in safe mode; `resolveConfinedPreviewFile` (`LiveCodingScreen.kt:147`) rejects `..`, `\`, `\u0000`, and canonical escapes | Returns `false` / `null` (403/404 response) |
| 3 | Tested via `AuditVerificationTest.livePreviewSecurityCoreEnforcesHttpsOriginAndPathConfinement` | **Handled Safely** |

#### Conclusion
**Fix Verified** - Neither preview navigation nor asset requests can escape the active project directory or invoke local file/content URI schemes.

---

### 2. ZIP Slip Extraction & Explorer Self-Descendant/Traversal Guard

#### Summary
| Field | Value |
|---|---|
| Issue Type | Archive Extraction Path Traversal & Unconfined File Mutations |
| Impact | High |
| Affected File | `app/src/main/java/com/example/data/ProjectWorkspaceRepository.kt:59` |
| Test Scenario | Import a ZIP containing `../evil.txt`, import a 0-file directory-only ZIP, rename a file to `../escaped.txt`, copy `sub/` into `sub/nested`, and attempt deletion of a file outside the project root. |

#### How It Was Fixed
`WorkspaceSecurityCore` enforces canonical directory confinement, rejects `..`, `\`, leading `/`, and null bytes on every entry and file node operation, caps extraction at 3,000 entries and 100 MB, blocks empty archives, prevents self-descendant copy/move, and deletes failed partial import directories.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Unsafe ZIP entry `../evil.txt` or explorer path enters `WorkspaceSecurityCore.extractZipSafely` / `renameNodeSafely` / `deleteNodesSafely` (`ProjectWorkspaceRepository.kt:59`) | Enters path validation |
| 2 | Segment validation and canonical prefix check (`canonicalPath.startsWith(canonicalTarget + File.separator)`) detect escape outside workspace root | Throws `SecurityException` or returns `false` without filesystem write |
| 3 | Tested via `AuditVerificationTest.workspaceSecurityCoreBlocksZipSlipEmptyAndSelfDescendant` | **Handled Safely** |

#### Conclusion
**Fix Verified** - Archive imports and explorer operations cannot write, rename, copy, or delete outside the targeted project workspace.

---

### 3. Backup Archive Staged Atomic Restore & Rollback

#### Summary
| Field | Value |
|---|---|
| Issue Type | Partial Workspace Overwrite & Path Escape During Backup Restore |
| Impact | High |
| Affected File | `app/src/main/java/com/example/data/BackupRepository.kt:71` |
| Test Scenario | Restore a backup archive containing `index.html` followed by traversal entry `../../outside.txt`, and restore a 0-file archive against a project containing valid `index.html` and `.tkstudio_git/head.json`. |

#### How It Was Fixed
`BackupRestoreCore.restoreProjectFromArchiveBytes` extracts and validates the entire archive inside an isolated temporary staging folder (`Phase 1`) before moving live non-git files to a rollback swap directory (`Phase 2`).

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Backup ZIP bytes arrive at `BackupRestoreCore.restoreProjectFromArchiveBytes` (`BackupRepository.kt:71`) | Enters Phase 1 staging extraction |
| 2 | `validateEntryPath` (`BackupRepository.kt:31`) rejects `../../outside.txt` before `projectRoot` is modified; 0-file check (`BackupRepository.kt:121`) aborts empty archives | Throws `SecurityException` / `IllegalStateException` |
| 3 | `finally` block cleans up `stageDir`; original `index.html` and `.tkstudio_git/head.json` remain untouched (`AuditVerificationTest.backupRestoreCoreUsesStagedAtomicSwapAndPreservesExistingOnFailure`) | **Handled Safely** |

#### Conclusion
**Fix Verified** - Malformed or hostile backup archives abort cleanly in staging with zero corruption or data loss to existing project or Git metadata files.

---

### 4. XML Validation External Entity Rejection

#### Summary
| Field | Value |
|---|---|
| Issue Type | Unsafe XML DTD / Entity Processing |
| Impact | Medium |
| Affected File | `app/src/main/java/com/example/data/CodeMapScannerEngine.kt:272` |
| Test Scenario | Pass XML markup containing `<!DOCTYPE` or `<!ENTITY` into `CodeMapScannerEngine.validateXml` or `BuildPipelineEngine.validateXmlWithLine`. |

#### How It Was Fixed
Both XML validators pre-reject `<!ENTITY` and `<!DOCTYPE` declarations and disable `FEATURE_PROCESS_DOCDECL` and `FEATURE_VALIDATION` on `XmlPullParserFactory`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Untrusted XML input enters `validateXml` (`CodeMapScannerEngine.kt:272`) or `validateXmlWithLine` (`BuildPipelineEngine.kt:908`) | Pre-parse security guard runs |
| 2 | Presence of `<!DOCTYPE` / `<!ENTITY` immediately fails validation before parsing; parser also disables DTD processing | Rejects DTD/entity expansion payloads |
| 3 | Verified via `compileDebugKotlin` and `AuditVerificationTest` / `ExampleUnitTest` suite | **Handled Safely** |

#### Conclusion
**Fix Verified** - XML scanners and preflight manifest validators cannot expand external entities or process inline document type definitions.
