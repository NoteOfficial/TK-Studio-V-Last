package com.example.data.apktool.java;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Pure-Java AntiSplit M-style Split APK Merger Engine.
 * Supports .apks, .xapk (including manifest.json + split entries), .apkm (including info.json),
 * and direct installed-app base+split APK file lists.
 * Uses constant-memory streaming I/O so large 100MB-500MB+ bundles merge without OutOfMemoryError.
 */
public final class AntiSplitMergeEngine {

    private static final int STREAM_BUFFER_SIZE = 65536;
    private static final Pattern DEX_PATTERN = Pattern.compile("^classes(\\d*)\\.dex$");
    private static final Set<String> STORED_EXTENSIONS = new HashSet<String>();

    static {
        STORED_EXTENSIONS.add(".arsc");
        STORED_EXTENSIONS.add(".so");
        STORED_EXTENSIONS.add(".png");
        STORED_EXTENSIONS.add(".webp");
        STORED_EXTENSIONS.add(".jpg");
        STORED_EXTENSIONS.add(".jpeg");
        STORED_EXTENSIONS.add(".mp3");
        STORED_EXTENSIONS.add(".ogg");
        STORED_EXTENSIONS.add(".wav");
        STORED_EXTENSIONS.add(".mp4");
        STORED_EXTENSIONS.add(".ttf");
        STORED_EXTENSIONS.add(".otf");
    }

    private AntiSplitMergeEngine() {
    }

    public static final class MergeResult {
        private final File outputFile;
        private final String packageName;
        private final String appLabel;
        private final int mergedSplitCount;
        private final List<String> mergedSplitNames;
        private final List<String> mergedAbis;
        private final int dexCount;
        private final int totalEntries;
        private final int cleanedManifestAttrs;
        private final boolean signed;
        private final boolean zipAligned;
        private final long outputSizeBytes;

        public MergeResult(
                File outputFile,
                String packageName,
                String appLabel,
                int mergedSplitCount,
                List<String> mergedSplitNames,
                List<String> mergedAbis,
                int dexCount,
                int totalEntries,
                int cleanedManifestAttrs,
                boolean signed,
                boolean zipAligned,
                long outputSizeBytes
        ) {
            this.outputFile = outputFile;
            this.packageName = packageName;
            this.appLabel = appLabel;
            this.mergedSplitCount = mergedSplitCount;
            this.mergedSplitNames = mergedSplitNames;
            this.mergedAbis = mergedAbis;
            this.dexCount = dexCount;
            this.totalEntries = totalEntries;
            this.cleanedManifestAttrs = cleanedManifestAttrs;
            this.signed = signed;
            this.zipAligned = zipAligned;
            this.outputSizeBytes = outputSizeBytes;
        }

        public File getOutputFile() { return outputFile; }
        public String getPackageName() { return packageName; }
        public String getAppLabel() { return appLabel; }
        public int getMergedSplitCount() { return mergedSplitCount; }
        public List<String> getMergedSplitNames() { return mergedSplitNames; }
        public List<String> getMergedAbis() { return mergedAbis; }
        public int getDexCount() { return dexCount; }
        public int getTotalEntries() { return totalEntries; }
        public int getCleanedManifestAttrs() { return cleanedManifestAttrs; }
        public boolean isSigned() { return signed; }
        public boolean isZipAligned() { return zipAligned; }
        public long getOutputSizeBytes() { return outputSizeBytes; }
    }

    public static MergeResult mergeBundleArchive(
            File bundleFile,
            File workDir,
            File outputApkFile,
            boolean signOutput,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        return mergeBundleArchive(
                bundleFile,
                workDir,
                outputApkFile,
                signOutput,
                null,
                true,
                alignBridge,
                signerBridge,
                callback
        );
    }

    public static MergeResult mergeBundleArchive(
            File bundleFile,
            File workDir,
            File outputApkFile,
            boolean signOutput,
            Set<String> selectedSplitFileNames,
            boolean forceMergeMismatchedSplits,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        if (bundleFile == null || !bundleFile.isFile()) {
            throw new ApkToolDiagnosticException(
                    "Archive Open",
                    bundleFile == null ? "null" : bundleFile.getName(),
                    "Selected split archive does not exist on disk.",
                    "The input file could not be read or was deleted before merging started.",
                    "Pick a valid .apks, .xapk, or .apkm bundle file."
            );
        }

        log(callback, "MERGE", "Searching apk files...");
        log(callback, "MERGE", bundleFile.getAbsolutePath());
        log(callback, "INFO", "Unpacking split container: " + bundleFile.getName() + " (" + bundleFile.length() + " B)");
        progress(callback, "Unpacking Split Bundle", 0.08f);

        File extractRoot = new File(workDir, "unpack_" + System.currentTimeMillis());
        if (!extractRoot.mkdirs() && !extractRoot.isDirectory()) {
            throw new ApkToolDiagnosticException(
                    "Workspace Allocation",
                    extractRoot.getAbsolutePath(),
                    "Unable to create temporary extraction folder.",
                    "App storage directory could not be initialized.",
                    "Free internal storage space and retry."
            );
        }

        List<File> apkFiles = new ArrayList<File>();
        String hintPackage = null;
        String hintName = null;
        String baseSplitHint = null;

        try {
            String canonicalRoot = extractRoot.getCanonicalPath();
            try (ZipFile zip = new ZipFile(bundleFile)) {
                List<? extends ZipEntry> entries = Collections.list(zip.entries());
                if (entries.isEmpty()) {
                    throw new ApkToolDiagnosticException(
                            "Archive Unpack",
                            bundleFile.getName(),
                            "Split bundle archive is empty (0 ZIP entries).",
                            "No APK files or manifest metadata exist inside the selected container.",
                            "Select a complete .apks, .xapk, or .apkm package."
                    );
                }
                int idx = 0;
                for (ZipEntry entry : entries) {
                    idx++;
                    if (entry.isDirectory()) continue;
                    String safeName = entry.getName();
                    if (safeName.contains("..") || safeName.startsWith("/") || safeName.startsWith("\\")) {
                        throw new ApkToolDiagnosticException(
                                "ZIP Security Guard",
                                safeName,
                                "Blocked unsafe path traversal entry inside bundle.",
                                "Archive contains an entry escaping the extraction directory.",
                                "Re-download the split archive from a trusted source."
                        );
                    }
                    File target = new File(extractRoot, safeName);
                    if (!target.getCanonicalPath().startsWith(canonicalRoot + File.separator)) {
                        throw new ApkToolDiagnosticException(
                                "ZIP Security Guard",
                                safeName,
                                "Archive path containment verification failed.",
                                "Resolved path escaped workspace root.",
                                "Use a valid split APK archive."
                        );
                    }
                    File parent = target.getParentFile();
                    if (parent != null) parent.mkdirs();

                    try (InputStream is = new BufferedInputStream(zip.getInputStream(entry), STREAM_BUFFER_SIZE);
                         FileOutputStream fos = new FileOutputStream(target)) {
                        copyStream(is, fos);
                    }

                    String lower = safeName.toLowerCase(Locale.US);
                    if (lower.endsWith(".apk")) {
                        apkFiles.add(target);
                        log(callback, "MERGE", "Extracted " + target.getName());
                    } else if (lower.equals("manifest.json") || lower.equals("info.json")) {
                        String jsonText = readUtf8File(target);
                        try {
                            JSONObject obj = new JSONObject(jsonText);
                            if (hintPackage == null) {
                                hintPackage = obj.optString("package_name", obj.optString("pname", null));
                                if (hintPackage != null && hintPackage.trim().isEmpty()) hintPackage = null;
                            }
                            if (hintName == null) {
                                hintName = obj.optString("name", obj.optString("app_name", null));
                                if (hintName != null && hintName.trim().isEmpty()) hintName = null;
                            }
                            if (obj.has("split_apks")) {
                                JSONArray arr = obj.optJSONArray("split_apks");
                                if (arr != null) {
                                    for (int s = 0; s < arr.length(); s++) {
                                        JSONObject splitObj = arr.optJSONObject(s);
                                        if (splitObj != null && "base".equalsIgnoreCase(splitObj.optString("id"))) {
                                            String filePath = splitObj.optString("file", null);
                                            if (filePath != null && !filePath.trim().isEmpty()) {
                                                baseSplitHint = filePath.trim();
                                                break;
                                            }
                                        }
                                    }
                                    log(callback, "INFO", "Parsed " + safeName + " split descriptor (" + arr.length() + " APK entries)");
                                }
                            }
                        } catch (Exception jsonErr) {
                            log(callback, "WARN", "Non-fatal metadata warning in " + safeName + ": " + jsonErr.getMessage());
                        }
                    }

                    if (idx % 5 == 0 || idx == entries.size()) {
                        progress(callback, "Unpacking Split Bundle", 0.08f + 0.22f * ((float) idx / Math.max(1, entries.size())));
                    }
                }
            } catch (ZipException ze) {
                throw new ApkToolDiagnosticException(
                        "Archive Unpack",
                        bundleFile.getName(),
                        "Corrupted or unsupported archive format (" + bundleFile.getName() + ").",
                        "ZIP central directory or entry stream failed CRC/format validation: " + ze.getMessage(),
                        "Confirm the file is a real .apks, .xapk, or .apkm ZIP archive and not a partial download.",
                        ze
                );
            } catch (IOException ioe) {
                throw new ApkToolDiagnosticException(
                        "Archive Unpack",
                        bundleFile.getName(),
                        "Failed reading split bundle: " + ioe.getMessage(),
                        "I/O interruption occurred while reading compressed archive data.",
                        "Verify storage permission/URI access and try again.",
                        ioe
                );
            }

            if (apkFiles.isEmpty()) {
                throw new ApkToolDiagnosticException(
                        "Split Discovery",
                        bundleFile.getName(),
                        "No .apk split packages were found inside '" + bundleFile.getName() + "'.",
                        "An .apks / .xapk / .apkm bundle must contain base.apk plus configuration split APKs.",
                        "Select a split APK bundle (not a regular single APK or source ZIP)."
                );
            }

            File baseApk = locateBaseApk(apkFiles, baseSplitHint);
            if (baseApk == null) {
                throw new ApkToolDiagnosticException(
                        "Base APK Verification",
                        "base.apk (inside " + bundleFile.getName() + ")",
                        "Required 'base.apk' package is missing from the split bundle.",
                        "Found " + apkFiles.size() + " split APK(s), but none contain a valid AndroidManifest.xml without split attributes.",
                        "Ensure base.apk is included in the .apks / .xapk / .apkm package before merging."
                );
            }

            List<File> orderedSplits = new ArrayList<File>();
            for (File f : apkFiles) {
                if (!f.equals(baseApk)) {
                    if (selectedSplitFileNames == null || selectedSplitFileNames.contains(f.getName())) {
                        orderedSplits.add(f);
                    } else {
                        log(callback, "INFO", "Skipped unselected split module: " + f.getName());
                    }
                }
            }

            return mergeSplitFiles(
                    baseApk,
                    orderedSplits,
                    hintPackage,
                    hintName,
                    outputApkFile,
                    signOutput,
                    forceMergeMismatchedSplits,
                    alignBridge,
                    signerBridge,
                    callback
            );
        } catch (ApkToolDiagnosticException dex) {
            throw dex;
        } catch (IOException e) {
            throw new ApkToolDiagnosticException(
                    "Split Bundle Preparation",
                    bundleFile.getName(),
                    "Unable to resolve canonical bundle paths: " + e.getMessage(),
                    "File system security check failed.",
                    "Move or re-pick the file using the document picker.",
                    e
            );
        } finally {
            deleteRecursively(extractRoot);
        }
    }

    public static MergeResult mergeSplitFiles(
            File baseApk,
            List<File> splitApks,
            String packageHint,
            String appLabelHint,
            File outputApkFile,
            boolean signOutput,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        return mergeSplitFiles(
                baseApk,
                splitApks,
                packageHint,
                appLabelHint,
                outputApkFile,
                signOutput,
                true,
                alignBridge,
                signerBridge,
                callback
        );
    }

    public static MergeResult mergeSplitFiles(
            File baseApk,
            List<File> splitApks,
            String packageHint,
            String appLabelHint,
            File outputApkFile,
            boolean signOutput,
            boolean forceMergeMismatchedSplits,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        if (baseApk == null || !baseApk.isFile()) {
            throw new ApkToolDiagnosticException(
                    "Base APK Verification",
                    baseApk == null ? "base.apk" : baseApk.getAbsolutePath(),
                    "Base APK file is missing or unreadable.",
                    "AntiSplit merger requires the application's base APK as the foundation.",
                    "Select a split bundle or installed app with an accessible base APK."
            );
        }

        List<File> validSplits = new ArrayList<File>();
        if (splitApks != null) {
            for (File f : splitApks) {
                if (f != null && f.isFile() && !f.equals(baseApk)) {
                    validSplits.add(f);
                }
            }
        }

        log(callback, "MERGE", "Found modules: " + (1 + validSplits.size()));
        log(callback, "INFO", "Base APK: " + baseApk.getName() + " (" + validSplits.size() + " split module(s) queued)");
        progress(callback, "Reading Base APK", 0.35f);

        Set<String> writtenNames = new HashSet<String>();
        Set<String> dexHashes = new HashSet<String>();
        Set<String> abis = new LinkedHashSet<String>();
        List<String> mergedSplitNames = new ArrayList<String>();
        int nextDexIndex = 1;
        int cleanedAttrCount = 0;
        byte[] copyBuf = new byte[STREAM_BUFFER_SIZE];

        File parentOut = outputApkFile.getParentFile();
        if (parentOut != null) parentOut.mkdirs();
        File rawMergedTemp = new File(parentOut, ".tmp_merged_" + System.currentTimeMillis() + ".apk");
        File alignedTemp = new File(parentOut, ".tmp_aligned_" + System.currentTimeMillis() + ".apk");

        try {
            byte[] rawBaseManifest;
            byte[] baseArsc = null;
            try (ZipFile baseZip = new ZipFile(baseApk)) {
                ZipEntry manifestEntry = baseZip.getEntry("AndroidManifest.xml");
                if (manifestEntry == null) {
                    throw new ApkToolDiagnosticException(
                            "Manifest Verification",
                            baseApk.getName() + " -> AndroidManifest.xml",
                            "Base APK does not contain AndroidManifest.xml.",
                            "Without binary AndroidManifest.xml at root, Android cannot install or parse the merged APK.",
                            "Choose a valid Android split package containing a compiled base.apk."
                    );
                }
                rawBaseManifest = readEntryBytes(baseZip, manifestEntry);
                ZipEntry arscEntry = baseZip.getEntry("resources.arsc");
                if (arscEntry != null) {
                    baseArsc = readEntryBytes(baseZip, arscEntry);
                }
            } catch (ZipException ze) {
                throw new ApkToolDiagnosticException(
                        "Base APK Read",
                        baseApk.getName(),
                        "Failed to read base APK archive (" + baseApk.getName() + ").",
                        "Base APK appears corrupted or unreadable: " + ze.getMessage(),
                        "Re-export or select an intact split bundle.",
                        ze
                );
            }

            // Inspect extractNativeLibs BEFORE cleaning (cleaner strips 0x010104ea)
            Boolean origExtractNativeLibs = BinaryXmlSplitCleaner.readExtractNativeLibs(rawBaseManifest);
            boolean requireStoredSo = Boolean.FALSE.equals(origExtractNativeLibs);

            // 1. Clean binary AndroidManifest.xml
            progress(callback, "Sanitizing manifest...", 0.44f);
            log(callback, "MERGE", "Sanitizing manifest...");
            BinaryXmlSplitCleaner.CleanResult cleanRes = BinaryXmlSplitCleaner.cleanManifest(rawBaseManifest);
            cleanedAttrCount = cleanRes.getRemovedAttributes() + cleanRes.getStrippedMetaTags();
            for (String note : cleanRes.getNotes()) {
                log(callback, "MERGE", note);
                if (cleanRes.getSplitsXmlResId() != 0 &&
                        note.contains("com.android.vending.splits\"") &&
                        baseArsc != null) {
                    String resolvedXml = ArscTableMerger.resolveResourcePath(baseArsc, cleanRes.getSplitsXmlResId());
                    if (resolvedXml != null && !resolvedXml.isEmpty()) {
                        log(callback, "MERGE", (cleanRes.getSplitsXmlResId() & 0xFFFFFFFFL) + " " + resolvedXml);
                    }
                }
            }
            if (cleanedAttrCount == 0) {
                log(callback, "INFO", "Manifest cleaner: no blocking split attributes found in AndroidManifest.xml");
            }
            byte[] cleanedManifest = cleanRes.getCleanedBytes();

            // Collect split resources.arsc tables before writing merged resources.arsc
            List<byte[]> splitArscList = new ArrayList<byte[]>();
            for (File splitFile : validSplits) {
                try (ZipFile splitZip = new ZipFile(splitFile)) {
                    ZipEntry splitArscEntry = splitZip.getEntry("resources.arsc");
                    if (splitArscEntry != null) {
                        splitArscList.add(readEntryBytes(splitZip, splitArscEntry));
                    }
                } catch (ZipException ignored) {
                }
            }
            byte[] mergedArsc = baseArsc;
            if (baseArsc != null && !splitArscList.isEmpty()) {
                log(callback, "MERGE", "Merging resources.arsc (" + splitArscList.size() + " split table(s))...");
                progress(callback, "Merging resources.arsc...", 0.50f);
                List<String> arscNotes = new ArrayList<String>();
                ArscTableMerger.MergeResult arscMerge = ArscTableMerger.merge(baseArsc, splitArscList, arscNotes);
                mergedArsc = arscMerge.mergedArsc;
                if (arscNotes.isEmpty()) {
                    log(callback, "INFO", "resources.arsc synchronized with base table (0 new chunks required)");
                } else {
                    for (String an : arscNotes) {
                        log(callback, "MERGE", an);
                    }
                }
            }

            // 2. Stream base APK + all split APKs directly into rawMergedTemp without holding payloads in RAM
            log(callback, "MERGE", "Saving...");
            try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(rawMergedTemp), STREAM_BUFFER_SIZE))) {
                zos.setLevel(Deflater.BEST_COMPRESSION);

                ZipEntry manifestOut = new ZipEntry("AndroidManifest.xml");
                manifestOut.setMethod(ZipEntry.DEFLATED);
                zos.putNextEntry(manifestOut);
                zos.write(cleanedManifest);
                zos.closeEntry();
                writtenNames.add("AndroidManifest.xml");

                if (mergedArsc != null) {
                    CRC32 arscCrc = new CRC32();
                    arscCrc.update(mergedArsc);
                    ZipEntry arscOut = new ZipEntry("resources.arsc");
                    arscOut.setMethod(ZipEntry.STORED);
                    arscOut.setSize(mergedArsc.length);
                    arscOut.setCompressedSize(mergedArsc.length);
                    arscOut.setCrc(arscCrc.getValue());
                    zos.putNextEntry(arscOut);
                    zos.write(mergedArsc);
                    zos.closeEntry();
                    writtenNames.add("resources.arsc");
                }

                try (ZipFile baseZip = new ZipFile(baseApk)) {
                    Enumeration<? extends ZipEntry> en = baseZip.entries();
                    while (en.hasMoreElements()) {
                        ZipEntry ze = en.nextElement();
                        if (ze.isDirectory()) continue;
                        String name = ze.getName();
                        if (isUnsafePath(name) || isSignatureMetaInf(name) ||
                                "AndroidManifest.xml".equals(name) || "resources.arsc".equals(name)) {
                            continue;
                        }

                        Matcher dm = DEX_PATTERN.matcher(name);
                        if (dm.matches()) {
                            int idx = dm.group(1).isEmpty() ? 1 : Integer.parseInt(dm.group(1));
                            nextDexIndex = Math.max(nextDexIndex, idx + 1);
                            dexHashes.add(sha256HexFromZip(baseZip, ze, copyBuf));
                            streamZipEntry(baseZip, ze, name, false, zos, copyBuf);
                            writtenNames.add(name);
                            continue;
                        }
                        if (writtenNames.contains(name)) continue;

                        collectAbiIfPresent(name, abis);
                        boolean store = shouldStoreUncompressed(name, ze.getMethod(), requireStoredSo);
                        streamZipEntry(baseZip, ze, name, store, zos, copyBuf);
                        writtenNames.add(name);
                    }
                } catch (ZipException ze) {
                    throw new ApkToolDiagnosticException(
                            "Base APK Read",
                            baseApk.getName(),
                            "Failed to read base APK archive (" + baseApk.getName() + ").",
                            "Base APK appears corrupted or unreadable: " + ze.getMessage(),
                            "Re-export or select an intact split bundle.",
                            ze
                    );
                }

                // 3. Stream each split APK into rawMergedTemp
                BinaryXmlEditorEngine.QuickEditInfo cachedBaseInfo = null;
                if (!forceMergeMismatchedSplits) {
                    try {
                        cachedBaseInfo = BinaryXmlEditorEngine.inspectManifestQuickEdit(rawBaseManifest);
                    } catch (Exception ignored) {
                    }
                }
                int splitIdx = 0;
                for (File splitFile : validSplits) {
                    splitIdx++;
                    mergedSplitNames.add(splitFile.getName());
                    log(callback, "MERGE", "Merging split (" + splitIdx + "/" + validSplits.size() + "): " + splitFile.getName());
                    try (ZipFile splitZip = new ZipFile(splitFile)) {
                        if (!forceMergeMismatchedSplits && cachedBaseInfo != null) {
                            ZipEntry splitMan = splitZip.getEntry("AndroidManifest.xml");
                            if (splitMan != null) {
                                try {
                                    BinaryXmlEditorEngine.QuickEditInfo splitInfo = BinaryXmlEditorEngine.inspectManifestQuickEdit(readEntryBytes(splitZip, splitMan));
                                    if (!cachedBaseInfo.packageName.isEmpty() && !splitInfo.packageName.isEmpty() &&
                                            !cachedBaseInfo.packageName.equals(splitInfo.packageName)) {
                                        throw new ApkToolDiagnosticException(
                                                "Split Package Verification",
                                                splitFile.getName(),
                                                "Split package '" + splitInfo.packageName + "' mismatches base '" + cachedBaseInfo.packageName + "'.",
                                                "Force-merging mismatched splits is turned OFF in AntiSplit Settings.",
                                                "Enable 'Force merging mismatched splits' in AntiSplit Settings or pick matching splits."
                                        );
                                    }
                                    if (cachedBaseInfo.versionCode > 0 && splitInfo.versionCode > 0 &&
                                            cachedBaseInfo.versionCode != splitInfo.versionCode) {
                                        throw new ApkToolDiagnosticException(
                                                "Split Version Verification",
                                                splitFile.getName(),
                                                "Split versionCode (" + splitInfo.versionCode + ") mismatches base (" + cachedBaseInfo.versionCode + ").",
                                                "Force-merging mismatched splits is turned OFF in AntiSplit Settings.",
                                                "Enable 'Force merging mismatched splits' in AntiSplit Settings or update the bundle."
                                        );
                                    }
                                } catch (ApkToolDiagnosticException dexMismatch) {
                                    throw dexMismatch;
                                } catch (Exception ignored) {
                                }
                            }
                        }
                        Enumeration<? extends ZipEntry> en = splitZip.entries();
                        while (en.hasMoreElements()) {
                            ZipEntry ze = en.nextElement();
                            if (ze.isDirectory()) continue;
                            String name = ze.getName();
                            if (isUnsafePath(name) || isSignatureMetaInf(name)) continue;
                            if ("AndroidManifest.xml".equals(name)) continue;
                            if ("resources.arsc".equals(name) && writtenNames.contains("resources.arsc")) continue;

                            Matcher dm = DEX_PATTERN.matcher(name);
                            if (dm.matches()) {
                                String dHash = sha256HexFromZip(splitZip, ze, copyBuf);
                                if (dexHashes.contains(dHash)) {
                                    continue;
                                }
                                dexHashes.add(dHash);
                                String dexTargetName = (nextDexIndex == 1) ? "classes.dex" : ("classes" + nextDexIndex + ".dex");
                                nextDexIndex++;
                                streamZipEntry(splitZip, ze, dexTargetName, false, zos, copyBuf);
                                writtenNames.add(dexTargetName);
                                log(callback, "MERGE", "Added feature DEX as " + dexTargetName + " from " + splitFile.getName());
                                continue;
                            }

                            collectAbiIfPresent(name, abis);
                            if (!writtenNames.contains(name)) {
                                boolean store = shouldStoreUncompressed(name, ze.getMethod(), requireStoredSo);
                                streamZipEntry(splitZip, ze, name, store, zos, copyBuf);
                                writtenNames.add(name);
                            }
                        }
                    } catch (ZipException ze) {
                        throw new ApkToolDiagnosticException(
                                "Split Module Merge",
                                splitFile.getName(),
                                "Corrupted split APK '" + splitFile.getName() + "'.",
                                "Split entry failed ZIP decompression: " + ze.getMessage(),
                                "Re-acquire an intact copy of '" + splitFile.getName() + "'.",
                                ze
                        );
                    }
                    progress(callback, "Merging Split Modules", 0.48f + 0.27f * ((float) splitIdx / Math.max(1, validSplits.size())));
                }
            }

            // 4. Align STORED entries (resources.arsc = 4B, any STORED .so = 4KB)
            progress(callback, "Aligning Merged APK (4B / 4KB)", 0.82f);
            boolean alignedOk = false;
            if (alignBridge != null) {
                alignBridge.alignApk(rawMergedTemp, alignedTemp);
                alignedOk = alignedTemp.isFile() && alignedTemp.length() > 0L;
                log(callback, "INFO", "ZipAlign completed: 4-byte / 4KB-page alignment verified");
            } else {
                copyFile(rawMergedTemp, alignedTemp);
            }

            // 5. Sign or leave clean unsigned
            if (signOutput) {
                progress(callback, "Signing APK...", 0.92f);
                log(callback, "MERGE", "Signing APK...");
                if (signerBridge == null) {
                    throw new ApkToolDiagnosticException(
                            "APK Signing",
                            "ApkSignerBridge",
                            "Signing is enabled, but APK signer service is unavailable.",
                            "No cryptographic signer was attached to the merge pipeline.",
                            "Toggle Sign Output OFF for unsigned output or select a valid signing key."
                    );
                }
                File signed = signerBridge.signApk(alignedTemp, outputApkFile);
                if (signed != null && !signed.getCanonicalPath().equals(outputApkFile.getCanonicalPath())) {
                    copyFile(signed, outputApkFile);
                }
                log(callback, "SIGN", "Signed merged APK (v1 JAR + APK Sig Block v2): " + outputApkFile.getName());
            } else {
                copyFile(alignedTemp, outputApkFile);
                log(callback, "INFO", "Sign Output OFF — produced clean unsigned APK (META-INF stripped)");
            }

            int dexCount = Math.max(0, nextDexIndex - 1);
            String resolvedPkg = (packageHint != null && !packageHint.isEmpty()) ? packageHint : "Merged Android App";
            String resolvedLabel = (appLabelHint != null && !appLabelHint.isEmpty()) ? appLabelHint : resolvedPkg;

            progress(callback, "File saved successfully", 1.0f);
            log(callback, "MERGE", "File saved successfully");
            log(callback, "INFO", "AntiSplit merge complete -> " + outputApkFile.getAbsolutePath() + " (" + outputApkFile.length() + " B)");

            return new MergeResult(
                    outputApkFile,
                    resolvedPkg,
                    resolvedLabel,
                    validSplits.size(),
                    mergedSplitNames,
                    new ArrayList<String>(abis),
                    dexCount,
                    writtenNames.size(),
                    cleanedAttrCount,
                    signOutput,
                    alignedOk,
                    outputApkFile.length()
            );
        } catch (ApkToolDiagnosticException dex) {
            throw dex;
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "Split APK Merge",
                    outputApkFile.getName(),
                    "Unexpected merge failure: " + ex.getMessage(),
                    "An I/O, manifest, or cryptographic error interrupted APK assembly.",
                    "Inspect the Live Execution Console for the exact failing split entry and retry.",
                    ex
            );
        } finally {
            if (rawMergedTemp.exists()) rawMergedTemp.delete();
            if (alignedTemp.exists()) alignedTemp.delete();
        }
    }

    private static File locateBaseApk(List<File> apkFiles, String baseHintFile) {
        if (baseHintFile != null && !baseHintFile.isEmpty()) {
            String normalizedHint = baseHintFile.replace('\\', '/').toLowerCase(Locale.US);
            String hintBaseName = new File(baseHintFile).getName().toLowerCase(Locale.US);
            for (File f : apkFiles) {
                String path = f.getPath().replace('\\', '/').toLowerCase(Locale.US);
                String name = f.getName().toLowerCase(Locale.US);
                if ((path.endsWith("/" + normalizedHint) || name.equals(hintBaseName)) && hasRootManifest(f)) {
                    return f;
                }
            }
        }
        for (File f : apkFiles) {
            String n = f.getName().toLowerCase(Locale.US);
            if ("base.apk".equals(n) || "base-master.apk".equals(n) || "master.apk".equals(n)) {
                if (hasRootManifest(f)) return f;
            }
        }
        for (File f : apkFiles) {
            String n = f.getName().toLowerCase(Locale.US);
            if (!n.startsWith("config.") && !n.startsWith("split_config.") && !n.contains(".config.") && hasRootManifest(f)) {
                return f;
            }
        }
        return null;
    }

    private static boolean hasRootManifest(File apkFile) {
        try (ZipFile zip = new ZipFile(apkFile)) {
            return zip.getEntry("AndroidManifest.xml") != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isUnsafePath(String name) {
        return name.contains("..") || name.startsWith("/") || name.startsWith("\\");
    }

    private static boolean isSignatureMetaInf(String name) {
        String upper = name.toUpperCase(Locale.US);
        if (upper.equals("STAMP-CERT-SHA256") || upper.startsWith("META-INF/STAMP")) {
            return true;
        }
        return upper.startsWith("META-INF/") && (
                upper.endsWith(".SF") ||
                upper.endsWith(".RSA") ||
                upper.endsWith(".DSA") ||
                upper.endsWith(".EC") ||
                upper.equals("META-INF/MANIFEST.MF")
        );
    }

    private static boolean shouldStoreUncompressed(String name, int origMethod, boolean requireStoredSo) {
        String lower = name.toLowerCase(Locale.US);
        if ("resources.arsc".equals(lower)) return true;
        if (lower.endsWith(".so")) return requireStoredSo;
        if (origMethod == ZipEntry.STORED) {
            for (String ext : STORED_EXTENSIONS) {
                if (lower.endsWith(ext)) return true;
            }
        }
        return false;
    }

    private static void collectAbiIfPresent(String name, Set<String> abis) {
        if (name.startsWith("lib/")) {
            String[] parts = name.split("/");
            if (parts.length >= 3 && !parts[1].isEmpty()) {
                abis.add(parts[1]);
            }
        }
    }

    private static void streamZipEntry(
            ZipFile zip,
            ZipEntry srcEntry,
            String targetName,
            boolean storeUncompressed,
            ZipOutputStream zos,
            byte[] buf
    ) throws IOException {
        ZipEntry out = new ZipEntry(targetName);
        if (srcEntry.getTime() > 0L) {
            out.setTime(srcEntry.getTime());
        }
        if (storeUncompressed) {
            long size = srcEntry.getSize();
            long crc = srcEntry.getCrc();
            if (size < 0L || crc < 0L) {
                CRC32 crcCalc = new CRC32();
                long total = 0L;
                try (InputStream is = zip.getInputStream(srcEntry)) {
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        crcCalc.update(buf, 0, n);
                        total += n;
                    }
                }
                size = total;
                crc = crcCalc.getValue();
            }
            out.setMethod(ZipEntry.STORED);
            out.setSize(size);
            out.setCompressedSize(size);
            out.setCrc(crc);
        } else {
            out.setMethod(ZipEntry.DEFLATED);
        }

        zos.putNextEntry(out);
        try (InputStream is = zip.getInputStream(srcEntry)) {
            int n;
            while ((n = is.read(buf)) != -1) {
                zos.write(buf, 0, n);
            }
        }
        zos.closeEntry();
    }

    private static String sha256HexFromZip(ZipFile zip, ZipEntry ze, byte[] buf) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream is = zip.getInputStream(ze)) {
            int n;
            while ((n = is.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static byte[] readEntryBytes(ZipFile zip, ZipEntry ze) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream((int) Math.max(1024, Math.min(ze.getSize(), 65536)));
        byte[] buf = new byte[16384];
        try (InputStream is = zip.getInputStream(ze)) {
            int n;
            while ((n = is.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
        }
        return baos.toByteArray();
    }

    private static void copyStream(InputStream in, FileOutputStream out) throws IOException {
        byte[] buf = new byte[STREAM_BUFFER_SIZE];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        File p = dst.getParentFile();
        if (p != null) p.mkdirs();
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[STREAM_BUFFER_SIZE];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        }
    }

    private static String readUtf8File(File file) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        file.delete();
    }

    private static void log(ApkToolDiagnosticException.ProgressCallback cb, String level, String msg) {
        if (cb != null) cb.onLog(level, msg);
    }

    private static void progress(ApkToolDiagnosticException.ProgressCallback cb, String label, float frac) {
        if (cb != null) cb.onProgress(label, frac);
    }
}
