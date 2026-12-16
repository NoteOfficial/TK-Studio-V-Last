package com.example.data.apktool.java;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Adler32;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Pure-Java DEX binary inspector, obfuscation/packer scanner, string pool & encoded-literal decoder,
 * and DEX redivision/checksum-repair engine.
 */
public final class ApkDexToolkitJavaEngine {

    private static final int STREAM_BUFFER_SIZE = 65536;
    private static final int MAX_DEX_BYTES_FOR_STRING_POOL = 48 * 1024 * 1024;
    private static final Pattern DEX_PATTERN = Pattern.compile("^classes(\\d*)\\.dex$");
    private static final Pattern BASE64_CANDIDATE = Pattern.compile("^[A-Za-z0-9+/]{8,}={0,2}$");
    private static final Pattern HEX_CANDIDATE = Pattern.compile("^(?:0x)?([0-9a-fA-F]{8,})$");

    private ApkDexToolkitJavaEngine() {
    }

    public static final class DexFileSummary {
        public final String entryName;
        public final int fileSize;
        public final String version;
        public final int stringCount;
        public final int typeCount;
        public final int methodCount;
        public final int classCount;
        public final int shortObfuscatedClasses;
        public final boolean checksumValid;
        public final boolean sha1Valid;
        public final List<String> detectedProtections;

        public DexFileSummary(
                String entryName,
                int fileSize,
                String version,
                int stringCount,
                int typeCount,
                int methodCount,
                int classCount,
                int shortObfuscatedClasses,
                boolean checksumValid,
                boolean sha1Valid,
                List<String> detectedProtections
        ) {
            this.entryName = entryName;
            this.fileSize = fileSize;
            this.version = version;
            this.stringCount = stringCount;
            this.typeCount = typeCount;
            this.methodCount = methodCount;
            this.classCount = classCount;
            this.shortObfuscatedClasses = shortObfuscatedClasses;
            this.checksumValid = checksumValid;
            this.sha1Valid = sha1Valid;
            this.detectedProtections = detectedProtections;
        }
    }

    public static final class DecodedDexString {
        public final String dexEntry;
        public final String rawValue;
        public final String decodedValue;
        public final String encodingKind;

        public DecodedDexString(String dexEntry, String rawValue, String decodedValue, String encodingKind) {
            this.dexEntry = dexEntry;
            this.rawValue = rawValue;
            this.decodedValue = decodedValue;
            this.encodingKind = encodingKind;
        }
    }

    public static final class DexInspectionBundle {
        public final List<DexFileSummary> dexFiles;
        public final List<String> protectionsFound;
        public final int totalClasses;
        public final int totalMethods;
        public final int obfuscatedClassCount;
        public final List<String> sampleStrings;
        public final List<DecodedDexString> decodedStrings;

        public DexInspectionBundle(
                List<DexFileSummary> dexFiles,
                List<String> protectionsFound,
                int totalClasses,
                int totalMethods,
                int obfuscatedClassCount,
                List<String> sampleStrings,
                List<DecodedDexString> decodedStrings
        ) {
            this.dexFiles = dexFiles;
            this.protectionsFound = protectionsFound;
            this.totalClasses = totalClasses;
            this.totalMethods = totalMethods;
            this.obfuscatedClassCount = obfuscatedClassCount;
            this.sampleStrings = sampleStrings;
            this.decodedStrings = decodedStrings;
        }
    }

    public static final class DexRedivisionResult {
        public final File outputFile;
        public final int inputDexCount;
        public final int outputDexCount;
        public final int removedDuplicates;
        public final int repairedChecksums;
        public final boolean signed;
        public final boolean zipAligned;

        public DexRedivisionResult(
                File outputFile,
                int inputDexCount,
                int outputDexCount,
                int removedDuplicates,
                int repairedChecksums,
                boolean signed,
                boolean zipAligned
        ) {
            this.outputFile = outputFile;
            this.inputDexCount = inputDexCount;
            this.outputDexCount = outputDexCount;
            this.removedDuplicates = removedDuplicates;
            this.repairedChecksums = repairedChecksums;
            this.signed = signed;
            this.zipAligned = zipAligned;
        }
    }

    public static DexInspectionBundle inspectApkDex(
            File apkFile,
            String searchFilter,
            int maxStrings
    ) throws ApkToolDiagnosticException {
        if (apkFile == null || !apkFile.isFile()) {
            throw new ApkToolDiagnosticException(
                    "DEX Inspector",
                    apkFile == null ? "null" : apkFile.getName(),
                    "Selected APK file does not exist.",
                    "Unable to inspect DEX bytecode without a valid APK.",
                    "Select an existing .apk file first."
            );
        }

        List<DexFileSummary> summaries = new ArrayList<DexFileSummary>();
        Set<String> allProtections = new LinkedHashSet<String>();
        List<String> collectedStrings = new ArrayList<String>();
        List<DecodedDexString> decodedList = new ArrayList<DecodedDexString>();
        Set<String> seenDecoded = new HashSet<String>();
        int totalClasses = 0;
        int totalMethods = 0;
        int obfClasses = 0;
        String filterLower = searchFilter == null ? "" : searchFilter.trim().toLowerCase(Locale.US);

        try (ZipFile zip = new ZipFile(apkFile)) {
            List<ZipEntry> dexEntries = new ArrayList<ZipEntry>();
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (!ze.isDirectory() && DEX_PATTERN.matcher(ze.getName()).matches()) {
                    dexEntries.add(ze);
                }
            }
            Collections.sort(dexEntries, (a, b) -> Integer.compare(dexOrdinal(a.getName()), dexOrdinal(b.getName())));

            for (ZipEntry ze : dexEntries) {
                if (ze.getSize() > MAX_DEX_BYTES_FOR_STRING_POOL) {
                    summaries.add(new DexFileSummary(
                            ze.getName(), (int) ze.getSize(), "large", 0, 0, 0, 0, 0, true, true,
                            Collections.singletonList("Skipped deep pool parse (>48MB cap)")
                    ));
                    continue;
                }
                byte[] dexBytes = readAll(zip.getInputStream(ze));
                DexFileSummary summary = parseSingleDex(
                        ze.getName(),
                        dexBytes,
                        filterLower,
                        maxStrings,
                        collectedStrings,
                        decodedList,
                        seenDecoded
                );
                summaries.add(summary);
                allProtections.addAll(summary.detectedProtections);
                totalClasses += summary.classCount;
                totalMethods += summary.methodCount;
                obfClasses += summary.shortObfuscatedClasses;
            }
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "DEX Inspector",
                    apkFile.getName(),
                    "Failed parsing DEX entries: " + ex.getMessage(),
                    "Archive or DEX table could not be read.",
                    "Verify the selected APK is valid.",
                    ex
            );
        }

        return new DexInspectionBundle(
                summaries,
                new ArrayList<String>(allProtections),
                totalClasses,
                totalMethods,
                obfClasses,
                collectedStrings,
                decodedList
        );
    }

    public static DexRedivisionResult redivideDexInApk(
            File inputApk,
            File outputApk,
            boolean deduplicateDex,
            boolean repairDexHeaders,
            boolean signOutput,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        if (inputApk == null || !inputApk.isFile()) {
            throw new ApkToolDiagnosticException(
                    "DEX Redivision",
                    inputApk == null ? "null" : inputApk.getName(),
                    "Input APK file does not exist.",
                    "DEX redivision requires an existing APK package.",
                    "Pick or load a valid .apk file."
            );
        }

        File parent = outputApk.getParentFile();
        if (parent != null) parent.mkdirs();
        File rawTemp = new File(parent, ".tmp_dex_rediv_" + System.currentTimeMillis() + ".apk");
        File alignedTemp = new File(parent, ".tmp_dex_aligned_" + System.currentTimeMillis() + ".apk");
        byte[] buf = new byte[STREAM_BUFFER_SIZE];

        int inDexCount = 0;
        int outDexCount = 0;
        int removedDuplicates = 0;
        int repairedChecksums = 0;

        try {
            if (callback != null) {
                callback.onProgress("Scanning DEX Files", 0.12f);
                callback.onLog("INFO", "DEX Redivision starting on " + inputApk.getName());
            }

            try (ZipFile zip = new ZipFile(inputApk);
                 ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(rawTemp), STREAM_BUFFER_SIZE))) {
                zos.setLevel(Deflater.BEST_COMPRESSION);
                ZipEntry manifestCheck = zip.getEntry("AndroidManifest.xml");
                boolean requireStoredSo = manifestCheck != null && Boolean.FALSE.equals(
                        BinaryXmlSplitCleaner.readExtractNativeLibs(readAll(zip.getInputStream(manifestCheck)))
                );

                List<ZipEntry> dexEntries = new ArrayList<ZipEntry>();
                List<ZipEntry> otherEntries = new ArrayList<ZipEntry>();
                Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    if (ze.isDirectory()) continue;
                    String name = ze.getName();
                    if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) continue;
                    if (isSignatureFile(name)) continue;
                    if (DEX_PATTERN.matcher(name).matches()) {
                        dexEntries.add(ze);
                    } else {
                        otherEntries.add(ze);
                    }
                }
                Collections.sort(dexEntries, (a, b) -> Integer.compare(dexOrdinal(a.getName()), dexOrdinal(b.getName())));
                inDexCount = dexEntries.size();

                Set<String> seenDexSha256 = new HashSet<String>();
                int dexIdx = 1;
                for (ZipEntry ze : dexEntries) {
                    byte[] dexBytes = readAll(zip.getInputStream(ze));
                    if (repairDexHeaders && dexBytes.length >= 112 &&
                            dexBytes[0] == 'd' && dexBytes[1] == 'e' && dexBytes[2] == 'x' && dexBytes[3] == '\n') {
                        if (repairDexSignatureAndChecksum(dexBytes)) {
                            repairedChecksums++;
                        }
                    }
                    if (deduplicateDex) {
                        String hash = sha256Hex(dexBytes);
                        if (!seenDexSha256.add(hash)) {
                            removedDuplicates++;
                            if (callback != null) {
                                callback.onLog("MERGE", "Deduplicated identical DEX: " + ze.getName());
                            }
                            continue;
                        }
                    }
                    String targetDexName = (dexIdx == 1) ? "classes.dex" : ("classes" + dexIdx + ".dex");
                    dexIdx++;
                    outDexCount++;
                    ZipEntry outEntry = new ZipEntry(targetDexName);
                    outEntry.setMethod(ZipEntry.DEFLATED);
                    zos.putNextEntry(outEntry);
                    zos.write(dexBytes, 0, dexBytes.length);
                    zos.closeEntry();
                    if (callback != null && !targetDexName.equals(ze.getName())) {
                        callback.onLog("INFO", "Re-indexed " + ze.getName() + " -> " + targetDexName);
                    }
                }

                if (callback != null) {
                    callback.onProgress("Streaming APK Entries (L9)", 0.50f);
                }

                for (ZipEntry ze : otherEntries) {
                    boolean store = shouldStoreUncompressed(ze.getName(), ze.getMethod(), requireStoredSo);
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

            if (signOutput) {
                if (callback != null) callback.onProgress("Signing APK (v1 + v2)", 0.90f);
                if (signerBridge == null) {
                    throw new ApkToolDiagnosticException(
                            "APK Signing",
                            "ApkSignerBridge",
                            "Signing requested, but no signer bridge was supplied.",
                            "Cannot sign redivided APK without a key pair.",
                            "Select a key or disable Sign Output."
                    );
                }
                File signed = signerBridge.signApk(alignedTemp, outputApk);
                if (signed != null && !signed.getCanonicalPath().equals(outputApk.getCanonicalPath())) {
                    copyFile(signed, outputApk);
                }
                if (callback != null) callback.onLog("SIGN", "Signed " + outputApk.getName());
            } else {
                copyFile(alignedTemp, outputApk);
            }

            if (callback != null) {
                callback.onProgress("DEX Redivision Complete", 1.0f);
                callback.onLog("INFO", "DEX Redivision complete: " + outDexCount + " DEX file(s), " + removedDuplicates + " duplicate(s) removed.");
            }
            return new DexRedivisionResult(outputApk, inDexCount, outDexCount, removedDuplicates, repairedChecksums, signOutput, alignedOk);
        } catch (ApkToolDiagnosticException dexErr) {
            throw dexErr;
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "DEX Redivision",
                    inputApk.getName(),
                    "DEX redivision failed: " + ex.getMessage(),
                    "Error occurred while validating or repackaging classes*.dex.",
                    "Ensure input APK is valid and storage has free space.",
                    ex
            );
        } finally {
            if (rawTemp.exists()) rawTemp.delete();
            if (alignedTemp.exists()) alignedTemp.delete();
        }
    }

    private static DexFileSummary parseSingleDex(
            String entryName,
            byte[] bytes,
            String filterLower,
            int maxStrings,
            List<String> collectedStrings,
            List<DecodedDexString> decodedList,
            Set<String> seenDecoded
    ) {
        if (bytes.length < 112 || bytes[0] != 'd' || bytes[1] != 'e' || bytes[2] != 'x' || bytes[3] != '\n') {
            return new DexFileSummary(entryName, bytes.length, "invalid", 0, 0, 0, 0, 0, false, false,
                    Collections.singletonList("Invalid DEX header"));
        }

        ByteBuffer bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        String version = new String(bytes, 4, 3, StandardCharsets.US_ASCII);
        long storedAdler = bb.getInt(8) & 0xFFFFFFFFL;
        byte[] storedSha1 = Arrays.copyOfRange(bytes, 12, 32);

        Adler32 adler = new Adler32();
        adler.update(bytes, 12, bytes.length - 12);
        boolean adlerOk = storedAdler == adler.getValue();

        boolean sha1Ok = false;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(bytes, 32, bytes.length - 32);
            sha1Ok = Arrays.equals(storedSha1, md.digest());
        } catch (Exception ignored) {
        }

        int stringCount = Math.max(0, bb.getInt(56));
        int stringOff = bb.getInt(60);
        int typeCount = Math.max(0, bb.getInt(64));
        int typeOff = bb.getInt(68);
        int methodCount = Math.max(0, bb.getInt(88));
        int classCount = Math.max(0, bb.getInt(96));
        int classOff = bb.getInt(100);

        List<String> stringPool = new ArrayList<String>(Math.min(stringCount, 65536));
        if (stringOff >= 112 && stringOff + stringCount * 4L <= bytes.length) {
            for (int i = 0; i < stringCount; i++) {
                int strDataOff = bb.getInt(stringOff + i * 4);
                String decoded = decodeMutf8At(bytes, strDataOff);
                stringPool.add(decoded);
            }
        }

        Set<String> protections = new LinkedHashSet<String>();
        for (int i = 0; i < stringPool.size(); i++) {
            String s = stringPool.get(i);
            if (s == null || s.isEmpty()) continue;
            detectProtectionMarker(s, protections);

            if (collectedStrings.size() < maxStrings && s.length() >= 3) {
                if (filterLower.isEmpty() || s.toLowerCase(Locale.US).contains(filterLower)) {
                    collectedStrings.add(s);
                }
            }
            if (decodedList.size() < 120) {
                DecodedDexString candidate = tryDecodeString(entryName, s);
                if (candidate != null) {
                    if (filterLower.isEmpty() ||
                            candidate.rawValue.toLowerCase(Locale.US).contains(filterLower) ||
                            candidate.decodedValue.toLowerCase(Locale.US).contains(filterLower)) {
                        String key = candidate.encodingKind + "|" + candidate.rawValue;
                        if (seenDecoded.add(key)) {
                            decodedList.add(candidate);
                        }
                    }
                }
            }
        }

        int shortObfCount = 0;
        if (classOff >= 112 && classOff + classCount * 32L <= bytes.length &&
                typeOff >= 112 && typeOff + typeCount * 4L <= bytes.length) {
            for (int i = 0; i < classCount; i++) {
                int typeIdx = bb.getInt(classOff + i * 32);
                if (typeIdx >= 0 && typeIdx < typeCount) {
                    int strIdx = bb.getInt(typeOff + typeIdx * 4);
                    if (strIdx >= 0 && strIdx < stringPool.size()) {
                        String desc = stringPool.get(strIdx);
                        if (isShortObfuscatedDescriptor(desc)) {
                            shortObfCount++;
                        }
                    }
                }
            }
        }

        if (shortObfCount > Math.max(5, classCount / 3)) {
            protections.add("ProGuard / R8 Short-Name Obfuscation (" + shortObfCount + "/" + classCount + ")");
        }

        return new DexFileSummary(
                entryName,
                bytes.length,
                version,
                stringCount,
                typeCount,
                methodCount,
                classCount,
                shortObfCount,
                adlerOk,
                sha1Ok,
                new ArrayList<String>(protections)
        );
    }

    private static void detectProtectionMarker(String s, Set<String> out) {
        if (s.contains("com/stub/StubApp") || s.contains("com.qihoo.util") || s.contains("libjiagu")) {
            out.add("360 Jiagu Packer Marker");
        } else if (s.contains("com/secneo/") || s.contains("com/bangcle/") || s.contains("libDexHelper")) {
            out.add("Bangcle / SecNeo Stub");
        } else if (s.contains("com/tencent/StubShell") || s.contains("libshella")) {
            out.add("Tencent Legu StubShell");
        } else if (s.contains("dexprotector") || s.contains("DexProtector")) {
            out.add("DexProtector Signature");
        } else if (s.contains("PairIP") || s.contains("pairip")) {
            out.add("Google Play PairIP Check");
        } else if (s.contains("com/ijiami") || s.contains("libexecmain")) {
            out.add("IJiami Packer Marker");
        }
    }

    private static boolean isShortObfuscatedDescriptor(String desc) {
        if (desc == null || !desc.startsWith("L") || !desc.endsWith(";")) return false;
        String inner = desc.substring(1, desc.length() - 1);
        int lastSlash = inner.lastIndexOf('/');
        String simple = lastSlash >= 0 ? inner.substring(lastSlash + 1) : inner;
        return simple.length() <= 2 && !simple.isEmpty();
    }

    private static DecodedDexString tryDecodeString(String dexName, String raw) {
        if (raw.length() < 8 || raw.length() > 512) return null;
        if (raw.startsWith("L") && raw.endsWith(";")) return null;

        // 1. Base64 printable ASCII/UTF-8 check
        if (raw.length() % 4 == 0 && BASE64_CANDIDATE.matcher(raw).matches()) {
            try {
                byte[] decoded = android.util.Base64.decode(raw, android.util.Base64.DEFAULT);
                if (isMostlyPrintableText(decoded)) {
                    String text = new String(decoded, StandardCharsets.UTF_8).trim();
                    if (text.length() >= 4 && !text.equals(raw)) {
                        return new DecodedDexString(dexName, raw, text, "Base64");
                    }
                }
            } catch (Throwable ignored) {
                try {
                    byte[] decoded = java.util.Base64.getDecoder().decode(raw);
                    if (isMostlyPrintableText(decoded)) {
                        String text = new String(decoded, StandardCharsets.UTF_8).trim();
                        if (text.length() >= 4 && !text.equals(raw)) {
                            return new DecodedDexString(dexName, raw, text, "Base64");
                        }
                    }
                } catch (Throwable ignored2) {
                }
            }
        }

        // 2. Hex printable bytes
        Matcher hm = HEX_CANDIDATE.matcher(raw);
        if (hm.matches()) {
            String hex = hm.group(1);
            if (hex != null && hex.length() % 2 == 0 && hex.length() >= 8) {
                byte[] out = new byte[hex.length() / 2];
                for (int i = 0; i < out.length; i++) {
                    out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
                }
                if (isMostlyPrintableText(out)) {
                    String text = new String(out, StandardCharsets.UTF_8).trim();
                    if (text.length() >= 4) {
                        return new DecodedDexString(dexName, raw, text, "Hex");
                    }
                }
            }
        }

        // 3. URL percent-encoded strings
        if (raw.contains("%3A") || raw.contains("%2F") || raw.contains("%3F")) {
            try {
                String unescaped = java.net.URLDecoder.decode(raw, "UTF-8");
                if (!unescaped.equals(raw)) {
                    return new DecodedDexString(dexName, raw, unescaped, "URL");
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static boolean isMostlyPrintableText(byte[] data) {
        if (data == null || data.length < 4) return false;
        int printable = 0;
        for (byte b : data) {
            int v = b & 0xFF;
            if ((v >= 32 && v <= 126) || v == '\n' || v == '\r' || v == '\t') {
                printable++;
            } else {
                return false;
            }
        }
        return printable >= data.length;
    }

    private static String decodeMutf8At(byte[] bytes, int offset) {
        if (offset < 0 || offset >= bytes.length) return "";
        int pos = offset;
        // Skip ULEB128 utf16_size
        for (int k = 0; k < 5 && pos < bytes.length; k++) {
            int b = bytes[pos++] & 0xFF;
            if ((b & 0x80) == 0) break;
        }
        int start = pos;
        while (pos < bytes.length && bytes[pos] != 0) {
            pos++;
        }
        return new String(bytes, start, Math.max(0, pos - start), StandardCharsets.UTF_8);
    }

    private static boolean repairDexSignatureAndChecksum(byte[] dex) {
        try {
            ByteBuffer bb = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
            int prevAdler = bb.getInt(8);
            byte[] prevSha1 = Arrays.copyOfRange(dex, 12, 32);

            bb.putInt(32, dex.length);
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(dex, 32, dex.length - 32);
            byte[] newSha1 = md.digest();
            System.arraycopy(newSha1, 0, dex, 12, 20);

            Adler32 adler = new Adler32();
            adler.update(dex, 12, dex.length - 12);
            int newAdler = (int) adler.getValue();
            bb.putInt(8, newAdler);

            return prevAdler != newAdler || !Arrays.equals(prevSha1, newSha1);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static int dexOrdinal(String name) {
        if ("classes.dex".equals(name)) return 1;
        Matcher m = DEX_PATTERN.matcher(name);
        if (m.matches() && !m.group(1).isEmpty()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return 999;
    }

    private static boolean isSignatureFile(String name) {
        String u = name.toUpperCase(Locale.US);
        return u.equals("STAMP-CERT-SHA256") || u.startsWith("META-INF/STAMP") ||
                (u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA") ||
                        u.endsWith(".DSA") || u.endsWith(".EC") || u.equals("META-INF/MANIFEST.MF")));
    }

    private static boolean shouldStoreUncompressed(String name, int origMethod, boolean requireStoredSo) {
        String lower = name.toLowerCase(Locale.US);
        if ("resources.arsc".equals(lower)) return true;
        if (lower.endsWith(".so")) return requireStoredSo;
        return origMethod == ZipEntry.STORED &&
                (lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg") ||
                        lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".mp4") || lower.endsWith(".ttf"));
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

    private static String sha256Hex(byte[] data) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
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
