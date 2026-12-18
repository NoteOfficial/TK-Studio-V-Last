package com.example.data.apktool.java;

import android.content.res.Resources;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Pure-Java streaming APK modification operations:
 * - Quick Edit & Clone APK (Manifest patch + optional PNG launcher icon override + ZipAlign + Sign)
 * - XML Batch Replacement & Translation Mode across all compiled binary *.xml files
 * - Resource Optimization, Confusion/Obfuscation Audit & Duplicate Payload Analyzer/Multiplexing
 * - Split Bundle (.apks/.xapk/.apkm) module inspector & device ABI/DPI/locale matcher.
 */
public final class ApkModOperationsEngine {

    private static final int STREAM_BUFFER_SIZE = 65536;

    private ApkModOperationsEngine() {
    }

    public static final class SplitModuleInfo {
        public final String fileName;
        public final String entryPath;
        public final long sizeBytes;
        public final boolean isBase;
        public final String packageName;
        public final long versionCode;
        public final String abiTag;
        public final String densityTag;
        public final String localeTag;
        public final boolean matchesDevice;

        public SplitModuleInfo(
                String fileName,
                String entryPath,
                long sizeBytes,
                boolean isBase,
                String packageName,
                long versionCode,
                String abiTag,
                String densityTag,
                String localeTag,
                boolean matchesDevice
        ) {
            this.fileName = fileName;
            this.entryPath = entryPath;
            this.sizeBytes = sizeBytes;
            this.isBase = isBase;
            this.packageName = packageName;
            this.versionCode = versionCode;
            this.abiTag = abiTag;
            this.densityTag = densityTag;
            this.localeTag = localeTag;
            this.matchesDevice = matchesDevice;
        }
    }

    public static final class XmlBatchResult {
        public final File outputFile;
        public final int xmlFilesScanned;
        public final int xmlFilesModified;
        public final int stringsReplaced;
        public final boolean signed;
        public final boolean zipAligned;

        public XmlBatchResult(
                File outputFile,
                int xmlFilesScanned,
                int xmlFilesModified,
                int stringsReplaced,
                boolean signed,
                boolean zipAligned
        ) {
            this.outputFile = outputFile;
            this.xmlFilesScanned = xmlFilesScanned;
            this.xmlFilesModified = xmlFilesModified;
            this.stringsReplaced = stringsReplaced;
            this.signed = signed;
            this.zipAligned = zipAligned;
        }
    }

    public static final class ResourceOptimizeReport {
        public final File outputFile;
        public final long originalBytes;
        public final long optimizedBytes;
        public final int totalResourceEntries;
        public final int obfuscatedResourceEntries;
        public final int duplicateEntryCount;
        public final long duplicateWastedBytes;
        public final int strippedEntries;
        public final boolean signed;
        public final boolean zipAligned;

        public ResourceOptimizeReport(
                File outputFile,
                long originalBytes,
                long optimizedBytes,
                int totalResourceEntries,
                int obfuscatedResourceEntries,
                int duplicateEntryCount,
                long duplicateWastedBytes,
                int strippedEntries,
                boolean signed,
                boolean zipAligned
        ) {
            this.outputFile = outputFile;
            this.originalBytes = originalBytes;
            this.optimizedBytes = optimizedBytes;
            this.totalResourceEntries = totalResourceEntries;
            this.obfuscatedResourceEntries = obfuscatedResourceEntries;
            this.duplicateEntryCount = duplicateEntryCount;
            this.duplicateWastedBytes = duplicateWastedBytes;
            this.strippedEntries = strippedEntries;
            this.signed = signed;
            this.zipAligned = zipAligned;
        }
    }

    public static List<SplitModuleInfo> inspectSplitBundleModules(File bundleFile) throws ApkToolDiagnosticException {
        if (bundleFile == null || !bundleFile.isFile()) {
            throw new ApkToolDiagnosticException(
                    "Split Inspector",
                    bundleFile == null ? "null" : bundleFile.getName(),
                    "Bundle file does not exist.",
                    "Cannot inspect split modules on a missing file.",
                    "Select a valid .apks, .xapk, or .apkm bundle."
            );
        }

        List<SplitModuleInfo> modules = new ArrayList<SplitModuleInfo>();
        String baseHint = null;
        String pkgHint = "";
        String[] deviceAbis = Build.SUPPORTED_ABIS != null ? Build.SUPPORTED_ABIS : new String[]{"arm64-v8a"};
        String deviceLang = Locale.getDefault().getLanguage().toLowerCase(Locale.US);

        try (ZipFile zip = new ZipFile(bundleFile)) {
            ZipEntry manifestJson = zip.getEntry("manifest.json");
            if (manifestJson == null) manifestJson = zip.getEntry("info.json");
            if (manifestJson != null) {
                try {
                    String json = new String(readAll(zip.getInputStream(manifestJson)), StandardCharsets.UTF_8);
                    JSONObject obj = new JSONObject(json);
                    pkgHint = obj.optString("package_name", obj.optString("pname", ""));
                    JSONArray arr = obj.optJSONArray("split_apks");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject so = arr.optJSONObject(i);
                            if (so != null && "base".equalsIgnoreCase(so.optString("id"))) {
                                baseHint = so.optString("file", null);
                                break;
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            List<SplitModuleInfo> rawModules = new ArrayList<SplitModuleInfo>();
            Set<String> availableAbis = new LinkedHashSet<String>();
            Set<String> availableDpis = new LinkedHashSet<String>();

            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (ze.isDirectory()) continue;
                String entryName = ze.getName();
                if (!entryName.toLowerCase(Locale.US).endsWith(".apk")) continue;
                String fileName = new File(entryName).getName();
                String lower = fileName.toLowerCase(Locale.US);
                boolean isBase = lower.equals("base.apk") || lower.equals("base-master.apk") ||
                        (baseHint != null && entryName.endsWith(baseHint)) ||
                        (!lower.contains("config.") && !lower.contains("split_") && !lower.contains(".config."));

                String abiTag = detectAbiTag(lower);
                String dpiTag = detectDpiTag(lower);
                String langTag = detectLocaleTag(lower, abiTag, dpiTag, isBase);
                if (!abiTag.isEmpty()) availableAbis.add(abiTag.toLowerCase(Locale.US));
                if (!dpiTag.isEmpty()) availableDpis.add(dpiTag.toLowerCase(Locale.US));

                rawModules.add(new SplitModuleInfo(
                        fileName,
                        entryName,
                        Math.max(0L, ze.getSize()),
                        isBase,
                        pkgHint,
                        0L,
                        abiTag,
                        dpiTag,
                        langTag,
                        true
                ));
            }

            String preferredAbi = resolveBestAbi(availableAbis, deviceAbis);
            int deviceDensityDpi = 480;
            try {
                int sysDpi = Resources.getSystem().getDisplayMetrics().densityDpi;
                if (sysDpi > 0) deviceDensityDpi = sysDpi;
            } catch (Exception ignored) {
            }
            String preferredDpi = resolveBestDpi(availableDpis, deviceDensityDpi);

            for (SplitModuleInfo m : rawModules) {
                boolean matchesDevice = m.isBase || matchesCurrentDevice(
                        m.abiTag, m.densityTag, m.localeTag, preferredAbi, preferredDpi, deviceAbis, deviceLang
                );
                modules.add(new SplitModuleInfo(
                        m.fileName,
                        m.entryPath,
                        m.sizeBytes,
                        m.isBase,
                        m.packageName,
                        m.versionCode,
                        m.abiTag,
                        m.densityTag,
                        m.localeTag,
                        matchesDevice
                ));
            }
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "Split Inspector",
                    bundleFile.getName(),
                    "Unable to inspect split modules: " + ex.getMessage(),
                    "Failed reading bundle directory.",
                    "Verify the archive is a valid .apks/.xapk/.apkm file.",
                    ex
            );
        }
        return modules;
    }

    public static BinaryXmlEditorEngine.QuickEditInfo inspectApkManifest(File apkFile) throws ApkToolDiagnosticException {
        if (apkFile == null || !apkFile.isFile()) {
            throw new ApkToolDiagnosticException(
                    "Manifest Read",
                    apkFile == null ? "null" : apkFile.getName(),
                    "APK file does not exist.",
                    "Cannot read AndroidManifest.xml.",
                    "Pick or load a valid .apk file."
            );
        }
        try (ZipFile zip = new ZipFile(apkFile)) {
            ZipEntry entry = zip.getEntry("AndroidManifest.xml");
            if (entry == null) {
                throw new ApkToolDiagnosticException(
                        "Manifest Read",
                        apkFile.getName(),
                        "AndroidManifest.xml missing from APK.",
                        "Input ZIP does not contain a root AndroidManifest.xml.",
                        "Open a compiled Android .apk package."
                );
            }
            byte[] raw = readAll(zip.getInputStream(entry));
            return BinaryXmlEditorEngine.inspectManifestQuickEdit(raw);
        } catch (ApkToolDiagnosticException dexErr) {
            throw dexErr;
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "Manifest Read",
                    apkFile.getName(),
                    "Failed inspecting AndroidManifest.xml: " + ex.getMessage(),
                    "ZIP or binary AXML read failure.",
                    "Select an intact .apk archive.",
                    ex
            );
        }
    }

    public static File applyQuickEditAndPackage(
            File inputApk,
            File outputApk,
            BinaryXmlEditorEngine.QuickEditSpec spec,
            File customIconPng,
            boolean signOutput,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        if (inputApk == null || !inputApk.isFile()) {
            throw new ApkToolDiagnosticException(
                    "Quick Edit",
                    inputApk == null ? "null" : inputApk.getName(),
                    "Input APK file not found.",
                    "Cannot patch a non-existent APK.",
                    "Load an APK first."
            );
        }

        byte[] customIconBytes = null;
        if (customIconPng != null && customIconPng.isFile()) {
            try {
                customIconBytes = readAll(new FileInputStream(customIconPng));
            } catch (IOException ioe) {
                throw new ApkToolDiagnosticException(
                        "Launcher Icon Read",
                        customIconPng.getName(),
                        "Could not read selected icon image: " + ioe.getMessage(),
                        "Icon file stream failed.",
                        "Re-pick a PNG/WEBP launcher icon.",
                        ioe
                );
            }
        }

        File parent = outputApk.getParentFile();
        if (parent != null) parent.mkdirs();
        File rawTemp = new File(parent, ".tmp_qedit_" + System.currentTimeMillis() + ".apk");
        File alignedTemp = new File(parent, ".tmp_qedit_align_" + System.currentTimeMillis() + ".apk");
        byte[] buf = new byte[STREAM_BUFFER_SIZE];

        try {
            if (callback != null) {
                callback.onProgress("Patching Binary AndroidManifest.xml", 0.20f);
                callback.onLog("INFO", "Patching AndroidManifest.xml inside " + inputApk.getName());
            }

            try (ZipFile zip = new ZipFile(inputApk);
                 ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(rawTemp), STREAM_BUFFER_SIZE))) {
                zos.setLevel(Deflater.BEST_COMPRESSION);

                ZipEntry manifestEntry = zip.getEntry("AndroidManifest.xml");
                if (manifestEntry == null) {
                    throw new ApkToolDiagnosticException(
                            "Quick Edit",
                            inputApk.getName(),
                            "AndroidManifest.xml not found in APK.",
                            "Cannot edit manifest on an archive missing AndroidManifest.xml.",
                            "Select a valid .apk package."
                    );
                }
                byte[] rawManifestBytes = readAll(zip.getInputStream(manifestEntry));
                if (Boolean.TRUE.equals(spec.enableDocumentsProvider) && callback != null) {
                    BinaryXmlEditorEngine.QuickEditInfo checkInfo = BinaryXmlEditorEngine.inspectManifestQuickEdit(rawManifestBytes);
                    if (!checkInfo.hasDocumentsProvider) {
                        callback.onLog("WARN", "No DocumentsProvider class in DEX — skipped injecting stub <provider> to keep APK launch crash-free.");
                    }
                }
                byte[] patchedManifest = BinaryXmlEditorEngine.applyQuickEdit(rawManifestBytes, spec);
                boolean requireStoredSo = Boolean.FALSE.equals(BinaryXmlSplitCleaner.readExtractNativeLibs(patchedManifest));
                ZipEntry mOut = new ZipEntry("AndroidManifest.xml");
                mOut.setMethod(ZipEntry.DEFLATED);
                zos.putNextEntry(mOut);
                zos.write(patchedManifest);
                zos.closeEntry();

                boolean replacedExistingIcon = false;
                Enumeration<? extends ZipEntry> en = zip.entries();
                List<ZipEntry> entries = new ArrayList<ZipEntry>();
                while (en.hasMoreElements()) {
                    entries.add(en.nextElement());
                }
                int idx = 0;
                for (ZipEntry ze : entries) {
                    idx++;
                    if (ze.isDirectory()) continue;
                    String name = ze.getName();
                    if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) continue;
                    if ("AndroidManifest.xml".equals(name) || isSignatureFile(name)) continue;

                    if (customIconBytes != null && isLauncherIconEntry(name)) {
                        writeStoredBytes(zos, name, customIconBytes);
                        replacedExistingIcon = true;
                        if (callback != null) {
                            callback.onLog("INFO", "Replaced launcher icon entry: " + name);
                        }
                        continue;
                    }

                    boolean store = shouldStoreUncompressed(name, ze.getMethod(), requireStoredSo);
                    streamEntry(zip, ze, store, zos, buf);
                    if (callback != null && (idx % 30 == 0 || idx == entries.size())) {
                        callback.onProgress("Repacking APK", 0.25f + 0.45f * ((float) idx / Math.max(1, entries.size())));
                    }
                }

                if (customIconBytes != null && !replacedExistingIcon) {
                    writeStoredBytes(zos, "res/mipmap-xxxhdpi-v4/ic_launcher.png", customIconBytes);
                    if (callback != null) {
                        callback.onLog("INFO", "Added custom icon as res/mipmap-xxxhdpi-v4/ic_launcher.png");
                    }
                }
            }

            if (callback != null) callback.onProgress("Aligning Patched APK (4B / 4KB)", 0.78f);
            if (alignBridge != null) {
                alignBridge.alignApk(rawTemp, alignedTemp);
            } else {
                copyFile(rawTemp, alignedTemp);
            }

            if (signOutput) {
                if (callback != null) callback.onProgress("Signing Patched APK (v1 + v2)", 0.92f);
                if (signerBridge == null) {
                    throw new ApkToolDiagnosticException(
                            "APK Signing",
                            "ApkSignerBridge",
                            "Signature requested, but no signer key available.",
                            "Signing failed because signer bridge was null.",
                            "Select a key or choose 'Don't sign'."
                    );
                }
                File signed = signerBridge.signApk(alignedTemp, outputApk);
                if (signed != null && !signed.getCanonicalPath().equals(outputApk.getCanonicalPath())) {
                    copyFile(signed, outputApk);
                }
                if (callback != null) callback.onLog("SIGN", "Signed output APK: " + outputApk.getName());
            } else {
                copyFile(alignedTemp, outputApk);
                if (callback != null) callback.onLog("INFO", "Saved unsigned APK: " + outputApk.getName());
            }

            if (callback != null) callback.onProgress("Quick Edit Complete", 1.0f);
            return outputApk;
        } catch (ApkToolDiagnosticException dexErr) {
            throw dexErr;
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "Quick Edit",
                    inputApk.getName(),
                    "Failed writing patched APK: " + ex.getMessage(),
                    "Manifest serialization or APK packaging error.",
                    "Confirm storage has space and input APK is intact.",
                    ex
            );
        } finally {
            if (rawTemp.exists()) rawTemp.delete();
            if (alignedTemp.exists()) alignedTemp.delete();
        }
    }

    public static XmlBatchResult batchEditXmlInApk(
            File inputApk,
            File outputApk,
            Map<String, String> replacements,
            boolean exactMatch,
            boolean signOutput,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        if (inputApk == null || !inputApk.isFile()) {
            throw new ApkToolDiagnosticException(
                    "XML Batch Edit",
                    inputApk == null ? "null" : inputApk.getName(),
                    "Input APK file does not exist.",
                    "Cannot scan XML string pools on missing file.",
                    "Select a valid APK."
            );
        }

        File parent = outputApk.getParentFile();
        if (parent != null) parent.mkdirs();
        File rawTemp = new File(parent, ".tmp_xmlbatch_" + System.currentTimeMillis() + ".apk");
        File alignedTemp = new File(parent, ".tmp_xmlbatch_align_" + System.currentTimeMillis() + ".apk");
        byte[] buf = new byte[STREAM_BUFFER_SIZE];

        int scanned = 0;
        int modified = 0;
        int replacedStrings = 0;

        try {
            if (callback != null) callback.onProgress("Scanning Binary XMLs", 0.15f);
            try (ZipFile zip = new ZipFile(inputApk);
                 ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(rawTemp), STREAM_BUFFER_SIZE))) {
                zos.setLevel(Deflater.BEST_COMPRESSION);
                ZipEntry manifestCheck = zip.getEntry("AndroidManifest.xml");
                boolean requireStoredSo = manifestCheck != null && Boolean.FALSE.equals(
                        BinaryXmlSplitCleaner.readExtractNativeLibs(readAll(zip.getInputStream(manifestCheck)))
                );
                Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    if (ze.isDirectory()) continue;
                    String name = ze.getName();
                    if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) continue;
                    if (isSignatureFile(name)) continue;

                    if (name.toLowerCase(Locale.US).endsWith(".xml") && ze.getSize() <= 8 * 1024 * 1024) {
                        scanned++;
                        byte[] raw = readAll(zip.getInputStream(ze));
                        if (raw.length >= 16 && raw[0] == 0x03 && raw[1] == 0x00) {
                            ByteArrayOutputStream patchedOut = new ByteArrayOutputStream();
                            int count = BinaryXmlEditorEngine.batchReplaceStrings(raw, replacements, exactMatch, patchedOut);
                            if (count > 0) {
                                modified++;
                                replacedStrings += count;
                                if (callback != null) {
                                    callback.onLog("INFO", "Patched " + count + " string(s) in " + name);
                                }
                            }
                            ZipEntry outEntry = new ZipEntry(name);
                            outEntry.setMethod(ZipEntry.DEFLATED);
                            zos.putNextEntry(outEntry);
                            byte[] outBytes = patchedOut.toByteArray();
                            zos.write(outBytes, 0, outBytes.length);
                            zos.closeEntry();
                            continue;
                        }
                        ZipEntry outEntry = new ZipEntry(name);
                        outEntry.setMethod(ZipEntry.DEFLATED);
                        zos.putNextEntry(outEntry);
                        zos.write(raw, 0, raw.length);
                        zos.closeEntry();
                        continue;
                    }

                    boolean store = shouldStoreUncompressed(name, ze.getMethod(), requireStoredSo);
                    streamEntry(zip, ze, store, zos, buf);
                }
            }

            if (callback != null) callback.onProgress("ZipAligning APK", 0.78f);
            boolean alignedOk = false;
            if (alignBridge != null) {
                alignBridge.alignApk(rawTemp, alignedTemp);
                alignedOk = alignedTemp.isFile() && alignedTemp.length() > 0L;
            } else {
                copyFile(rawTemp, alignedTemp);
            }

            if (signOutput && signerBridge != null) {
                if (callback != null) callback.onProgress("Signing APK (v1 + v2)", 0.92f);
                File signed = signerBridge.signApk(alignedTemp, outputApk);
                if (signed != null && !signed.getCanonicalPath().equals(outputApk.getCanonicalPath())) {
                    copyFile(signed, outputApk);
                }
            } else {
                copyFile(alignedTemp, outputApk);
            }

            if (callback != null) callback.onProgress("XML Batch Edit Complete", 1.0f);
            return new XmlBatchResult(outputApk, scanned, modified, replacedStrings, signOutput && signerBridge != null, alignedOk);
        } catch (ApkToolDiagnosticException dexErr) {
            throw dexErr;
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "XML Batch Edit",
                    inputApk.getName(),
                    "Batch XML replacement failed: " + ex.getMessage(),
                    "Binary AXML pool rewrite interrupted.",
                    "Confirm replacement keys are valid text.",
                    ex
            );
        } finally {
            if (rawTemp.exists()) rawTemp.delete();
            if (alignedTemp.exists()) alignedTemp.delete();
        }
    }

    public static ResourceOptimizeReport analyzeAndOptimizeResources(
            File inputApk,
            File outputApk,
            boolean stripJunk,
            boolean obfuscateShortResNamesNote,
            boolean signOutput,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        if (inputApk == null || !inputApk.isFile()) {
            throw new ApkToolDiagnosticException(
                    "Resource Optimizer",
                    inputApk == null ? "null" : inputApk.getName(),
                    "Input APK does not exist.",
                    "Missing target APK file.",
                    "Pick a valid .apk file."
            );
        }

        long origBytes = inputApk.length();
        int totalRes = 0;
        int obfuscatedRes = 0;
        int duplicateCount = 0;
        long duplicateWaste = 0L;
        int stripped = 0;

        File parent = outputApk.getParentFile();
        if (parent != null) parent.mkdirs();
        File rawTemp = new File(parent, ".tmp_resopt_" + System.currentTimeMillis() + ".apk");
        File alignedTemp = new File(parent, ".tmp_resopt_align_" + System.currentTimeMillis() + ".apk");
        byte[] buf = new byte[STREAM_BUFFER_SIZE];

        try {
            if (callback != null) callback.onProgress("Auditing Resources & Duplicates", 0.20f);
            Map<String, String> crcSizeSeen = new HashMap<String, String>();

            try (ZipFile zip = new ZipFile(inputApk);
                 ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(rawTemp), STREAM_BUFFER_SIZE))) {
                zos.setLevel(Deflater.BEST_COMPRESSION);
                ZipEntry manifestCheck = zip.getEntry("AndroidManifest.xml");
                boolean requireStoredSo = manifestCheck != null && Boolean.FALSE.equals(
                        BinaryXmlSplitCleaner.readExtractNativeLibs(readAll(zip.getInputStream(manifestCheck)))
                );
                Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    if (ze.isDirectory()) continue;
                    String name = ze.getName();
                    if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) continue;
                    if (isSignatureFile(name)) {
                        stripped++;
                        continue;
                    }
                    if (stripJunk && isJunkEntry(name)) {
                        stripped++;
                        continue;
                    }

                    if (name.startsWith("res/")) {
                        totalRes++;
                        String baseName = new File(name).getName();
                        String stem = baseName.contains(".") ? baseName.substring(0, baseName.lastIndexOf('.')) : baseName;
                        if (stem.length() <= 2) {
                            obfuscatedRes++;
                        }
                    }

                    if (ze.getSize() > 0 && ze.getCrc() >= 0) {
                        String key = ze.getCrc() + ":" + ze.getSize();
                        String first = crcSizeSeen.get(key);
                        if (first == null) {
                            crcSizeSeen.put(key, name);
                        } else {
                            duplicateCount++;
                            duplicateWaste += ze.getCompressedSize() > 0 ? ze.getCompressedSize() : ze.getSize();
                        }
                    }

                    boolean store = shouldStoreUncompressed(name, ze.getMethod(), requireStoredSo);
                    streamEntry(zip, ze, store, zos, buf);
                }
            }

            if (callback != null) {
                callback.onLog("INFO", "Resource audit: " + totalRes + " res entries (" + obfuscatedRes + " short/confused), " +
                        duplicateCount + " duplicate payload(s) (~" + duplicateWaste + " B)");
                callback.onProgress("Aligning Optimized APK", 0.78f);
            }

            boolean alignedOk = false;
            if (alignBridge != null) {
                alignBridge.alignApk(rawTemp, alignedTemp);
                alignedOk = alignedTemp.isFile() && alignedTemp.length() > 0L;
            } else {
                copyFile(rawTemp, alignedTemp);
            }

            if (signOutput && signerBridge != null) {
                if (callback != null) callback.onProgress("Signing Optimized APK", 0.92f);
                File signed = signerBridge.signApk(alignedTemp, outputApk);
                if (signed != null && !signed.getCanonicalPath().equals(outputApk.getCanonicalPath())) {
                    copyFile(signed, outputApk);
                }
            } else {
                copyFile(alignedTemp, outputApk);
            }

            if (callback != null) callback.onProgress("Optimization Complete", 1.0f);
            return new ResourceOptimizeReport(
                    outputApk,
                    origBytes,
                    outputApk.length(),
                    totalRes,
                    obfuscatedRes,
                    duplicateCount,
                    duplicateWaste,
                    stripped,
                    signOutput && signerBridge != null,
                    alignedOk
            );
        } catch (ApkToolDiagnosticException dexErr) {
            throw dexErr;
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "Resource Optimizer",
                    inputApk.getName(),
                    "Resource optimization failed: " + ex.getMessage(),
                    "Archive optimization interrupted.",
                    "Confirm APK integrity and retry.",
                    ex
            );
        } finally {
            if (rawTemp.exists()) rawTemp.delete();
            if (alignedTemp.exists()) alignedTemp.delete();
        }
    }

    public static List<String> listBinaryXmlEntries(File apkFile) {
        List<String> out = new ArrayList<String>();
        if (apkFile == null || !apkFile.isFile()) return out;
        try (ZipFile zip = new ZipFile(apkFile)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (!ze.isDirectory() && ze.getName().toLowerCase(Locale.US).endsWith(".xml")) {
                    out.add(ze.getName());
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static List<String> extractStringsFromXmlEntry(File apkFile, String entryName) throws ApkToolDiagnosticException {
        try (ZipFile zip = new ZipFile(apkFile)) {
            ZipEntry ze = zip.getEntry(entryName);
            if (ze == null) return new ArrayList<String>();
            byte[] raw = readAll(zip.getInputStream(ze));
            return BinaryXmlEditorEngine.extractStringPool(raw);
        } catch (ApkToolDiagnosticException dexErr) {
            throw dexErr;
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "XML String Extract",
                    entryName,
                    "Failed reading XML strings: " + ex.getMessage(),
                    "Not a valid binary AXML entry.",
                    "Choose AndroidManifest.xml or a compiled res/*.xml file.",
                    ex
            );
        }
    }

    private static String detectAbiTag(String lower) {
        if (lower.contains("arm64_v8a") || lower.contains("arm64-v8a")) return "arm64-v8a";
        if (lower.contains("armeabi_v7a") || lower.contains("armeabi-v7a")) return "armeabi-v7a";
        if (lower.contains("x86_64")) return "x86_64";
        if (lower.contains("x86")) return "x86";
        return "";
    }

    private static String detectDpiTag(String lower) {
        String[] dpis = {"xxxhdpi", "xxhdpi", "xhdpi", "hdpi", "mdpi", "ldpi", "tvdpi", "anydpi", "nodpi"};
        for (String d : dpis) {
            if (lower.contains(d)) return d;
        }
        return "";
    }

    private static String detectLocaleTag(String lower, String abiTag, String dpiTag, boolean isBase) {
        if (isBase || !abiTag.isEmpty() || !dpiTag.isEmpty()) return "";
        int cfgIdx = lower.lastIndexOf("config.");
        if (cfgIdx >= 0) {
            String tail = lower.substring(cfgIdx + 7).replace(".apk", "");
            if (tail.length() == 2 || (tail.length() >= 4 && tail.contains("-r"))) {
                return tail;
            }
        }
        return "";
    }

    private static String resolveBestAbi(Set<String> availableAbis, String[] deviceAbis) {
        if (availableAbis == null || availableAbis.isEmpty() || deviceAbis == null) return "";
        for (String abi : deviceAbis) {
            if (abi != null && availableAbis.contains(abi.toLowerCase(Locale.US))) {
                return abi.toLowerCase(Locale.US);
            }
        }
        return "";
    }

    private static int dpiRank(String tag) {
        switch (tag.toLowerCase(Locale.US)) {
            case "ldpi": return 120;
            case "mdpi": return 160;
            case "tvdpi": return 213;
            case "hdpi": return 240;
            case "xhdpi": return 320;
            case "xxhdpi": return 480;
            case "xxxhdpi": return 640;
            default: return -1;
        }
    }

    private static String resolveBestDpi(Set<String> availableDpis, int deviceDpi) {
        if (availableDpis == null || availableDpis.isEmpty()) return "";
        String bestTag = "";
        int bestScore = Integer.MAX_VALUE;
        for (String tag : availableDpis) {
            int rank = dpiRank(tag);
            if (rank < 0) continue;
            // Prefer exact or higher density, then closest lower density
            int diff = (rank >= deviceDpi) ? (rank - deviceDpi) : (deviceDpi - rank) * 2 + 1000;
            if (diff < bestScore) {
                bestScore = diff;
                bestTag = tag.toLowerCase(Locale.US);
            }
        }
        return bestTag;
    }

    private static boolean matchesCurrentDevice(
            String abiTag,
            String dpiTag,
            String langTag,
            String preferredAbi,
            String preferredDpi,
            String[] deviceAbis,
            String deviceLang
    ) {
        if (!abiTag.isEmpty()) {
            if (!preferredAbi.isEmpty()) {
                return abiTag.equalsIgnoreCase(preferredAbi);
            }
            for (String a : deviceAbis) {
                if (abiTag.equalsIgnoreCase(a)) return true;
            }
            return false;
        }
        if (!dpiTag.isEmpty()) {
            String lowerDpi = dpiTag.toLowerCase(Locale.US);
            if ("nodpi".equals(lowerDpi) || "anydpi".equals(lowerDpi)) {
                return true;
            }
            if (!preferredDpi.isEmpty()) {
                return lowerDpi.equals(preferredDpi);
            }
            return true;
        }
        if (!langTag.isEmpty()) {
            return langTag.startsWith(deviceLang) || langTag.startsWith("en");
        }
        return true;
    }

    private static boolean isLauncherIconEntry(String name) {
        String l = name.toLowerCase(Locale.US);
        return (l.contains("ic_launcher") && !l.contains("ic_launcher_background") && !l.contains("ic_launcher_monochrome")) &&
                (l.endsWith(".png") || l.endsWith(".webp"));
    }

    private static boolean isSignatureFile(String name) {
        String u = name.toUpperCase(Locale.US);
        return u.equals("STAMP-CERT-SHA256") || u.startsWith("META-INF/STAMP") ||
                (u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA") ||
                        u.endsWith(".DSA") || u.endsWith(".EC") || u.equals("META-INF/MANIFEST.MF")));
    }

    private static boolean isJunkEntry(String name) {
        String l = name.toLowerCase(Locale.US);
        return l.startsWith("__macosx/") || l.endsWith("/.ds_store") || ".ds_store".equals(l) ||
                l.endsWith("/thumbs.db") || "thumbs.db".equals(l) ||
                l.startsWith("meta-inf/proguard/") || l.endsWith(".kotlin_module") ||
                l.endsWith(".version") && l.startsWith("meta-inf/");
    }

    private static boolean shouldStoreUncompressed(String name, int origMethod, boolean requireStoredSo) {
        String lower = name.toLowerCase(Locale.US);
        if ("resources.arsc".equals(lower)) return true;
        if (lower.endsWith(".so")) return requireStoredSo;
        return origMethod == ZipEntry.STORED &&
                (lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg") ||
                        lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".mp4") || lower.endsWith(".ttf"));
    }

    private static void writeStoredBytes(ZipOutputStream zos, String name, byte[] bytes) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(bytes.length);
        entry.setCompressedSize(bytes.length);
        entry.setCrc(crc.getValue());
        zos.putNextEntry(entry);
        zos.write(bytes, 0, bytes.length);
        zos.closeEntry();
    }

    private static void streamEntry(ZipFile zip, ZipEntry src, boolean store, ZipOutputStream zos, byte[] buf) throws IOException {
        ZipEntry out = new ZipEntry(src.getName());
        if (src.getTime() > 0L) out.setTime(src.getTime());
        if (store) {
            long sz = src.getSize();
            long crc = src.getCrc();
            if (sz < 0L || crc < 0L) {
                CRC32 c = new CRC32();
                long total = 0;
                try (InputStream is = zip.getInputStream(src)) {
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        c.update(buf, 0, n);
                        total += n;
                    }
                }
                sz = total;
                crc = c.getValue();
            }
            out.setMethod(ZipEntry.STORED);
            out.setSize(sz);
            out.setCompressedSize(sz);
            out.setCrc(crc);
        } else {
            out.setMethod(ZipEntry.DEFLATED);
        }
        zos.putNextEntry(out);
        try (InputStream is = zip.getInputStream(src)) {
            int n;
            while ((n = is.read(buf)) != -1) {
                zos.write(buf, 0, n);
            }
        }
        zos.closeEntry();
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        try (InputStream in = is) {
            int n;
            while ((n = in.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
        }
        return baos.toByteArray();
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
}
