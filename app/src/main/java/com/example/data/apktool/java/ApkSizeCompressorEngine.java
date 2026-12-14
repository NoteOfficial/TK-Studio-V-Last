package com.example.data.apktool.java;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Pure-Java Standalone Maximum Safe APK Size Compressor.
 * Recompresses compressible entries (classes*.dex, XML, assets, res, kotlin metadata)
 * with Deflater.BEST_COMPRESSION (level 9), removes non-runtime junk entries safely,
 * keeps resources.arsc and native .so alignment intact for Android 11+ installability,
 * performs 4-byte/4KB zipalign, and signs/leaves unsigned per toggle.
 */
public final class ApkSizeCompressorEngine {

    private ApkSizeCompressorEngine() {
    }

    public static final class CompressionResult {
        private final File outputFile;
        private final long originalBytes;
        private final long compressedBytes;
        private final long savedBytes;
        private final double savedPercent;
        private final int entriesKept;
        private final int entriesStripped;
        private final boolean signed;
        private final boolean zipAligned;
        private final boolean integrityVerified;

        public CompressionResult(
                File outputFile,
                long originalBytes,
                long compressedBytes,
                long savedBytes,
                double savedPercent,
                int entriesKept,
                int entriesStripped,
                boolean signed,
                boolean zipAligned,
                boolean integrityVerified
        ) {
            this.outputFile = outputFile;
            this.originalBytes = originalBytes;
            this.compressedBytes = compressedBytes;
            this.savedBytes = savedBytes;
            this.savedPercent = savedPercent;
            this.entriesKept = entriesKept;
            this.entriesStripped = entriesStripped;
            this.signed = signed;
            this.zipAligned = zipAligned;
            this.integrityVerified = integrityVerified;
        }

        public File getOutputFile() { return outputFile; }
        public long getOriginalBytes() { return originalBytes; }
        public long getCompressedBytes() { return compressedBytes; }
        public long getSavedBytes() { return savedBytes; }
        public double getSavedPercent() { return savedPercent; }
        public int getEntriesKept() { return entriesKept; }
        public int getEntriesStripped() { return entriesStripped; }
        public boolean isSigned() { return signed; }
        public boolean isZipAligned() { return zipAligned; }
        public boolean isIntegrityVerified() { return integrityVerified; }
    }

    public static CompressionResult compressApk(
            File inputApk,
            File outputApk,
            boolean signOutput,
            boolean stripNonRuntimeJunk,
            ApkToolDiagnosticException.ApkAlignBridge alignBridge,
            ApkToolDiagnosticException.ApkSignerBridge signerBridge,
            ApkToolDiagnosticException.ProgressCallback callback
    ) throws ApkToolDiagnosticException {
        if (inputApk == null || !inputApk.isFile() || inputApk.length() <= 0L) {
            throw new ApkToolDiagnosticException(
                    "APK Compressor Input",
                    inputApk == null ? "null" : inputApk.getName(),
                    "Input APK file is missing or empty.",
                    "Cannot compress an APK that does not exist or has 0 bytes.",
                    "Pick a valid .apk file or run AntiSplit Merge first."
            );
        }

        long originalSize = inputApk.length();
        log(callback, "COMPRESS", "Starting max safe compression on " + inputApk.getName() + " (" + originalSize + " B)");
        progress(callback, "Analyzing APK Entries", 0.12f);

        File outParent = outputApk.getParentFile();
        if (outParent != null) outParent.mkdirs();

        File compressedTmp = new File(outParent, ".tmp_comp_" + System.currentTimeMillis() + ".apk");
        File alignedTmp = new File(outParent, ".tmp_comp_aligned_" + System.currentTimeMillis() + ".apk");

        int kept = 0;
        int stripped = 0;
        boolean sawManifest = false;
        int inputDexCount = 0;

        try {
            try (ZipFile zip = new ZipFile(inputApk);
                 ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(compressedTmp)))) {
                zos.setLevel(Deflater.BEST_COMPRESSION);
                Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    if (ze.isDirectory()) continue;
                    String name = ze.getName();
                    if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) continue;

                    if (isSignatureMetaInf(name)) {
                        stripped++;
                        continue;
                    }
                    if (stripNonRuntimeJunk && isNonRuntimeJunk(name)) {
                        stripped++;
                        continue;
                    }

                    byte[] bytes = readBytes(zip, ze);
                    if ("AndroidManifest.xml".equals(name)) {
                        sawManifest = true;
                    }
                    if (name.startsWith("classes") && name.endsWith(".dex")) {
                        inputDexCount++;
                    }

                    ZipEntry out = new ZipEntry(name);
                    if (mustRemainStored(name, ze.getMethod())) {
                        // Preserve STORED for resources.arsc, .so, and originally-STORED media assets
                        out.setMethod(ZipEntry.STORED);
                        out.setSize(bytes.length);
                        out.setCompressedSize(bytes.length);
                        CRC32 crc = new CRC32();
                        crc.update(bytes);
                        out.setCrc(crc.getValue());
                    } else {
                        out.setMethod(ZipEntry.DEFLATED);
                    }
                    zos.putNextEntry(out);
                    zos.write(bytes);
                    zos.closeEntry();
                    kept++;
                }
            } catch (ZipException ze) {
                throw new ApkToolDiagnosticException(
                        "APK Recompression",
                        inputApk.getName(),
                        "Corrupted ZIP archive in '" + inputApk.getName() + "'.",
                        "Failed reading compressed APK entries: " + ze.getMessage(),
                        "Ensure the file is a valid APK archive (for .apks/.xapk/.apkm bundles, run AntiSplit Merge first).",
                        ze
                );
            }

            if (!sawManifest) {
                throw new ApkToolDiagnosticException(
                        "APK Integrity Check",
                        inputApk.getName() + " -> AndroidManifest.xml",
                        "Selected archive does not contain AndroidManifest.xml.",
                        "An Android package must have AndroidManifest.xml at its archive root.",
                        "Pick a valid .apk file or unpack & merge split archives via AntiSplit Merger."
                );
            }

            progress(callback, "ZipAligning Compressed APK", 0.65f);
            boolean alignedOk = false;
            if (alignBridge != null) {
                alignBridge.alignApk(compressedTmp, alignedTmp);
                alignedOk = alignedTmp.isFile() && alignedTmp.length() > 0L;
                log(callback, "COMPRESS", "ZipAlign pass completed (" + kept + " kept, " + stripped + " stripped)");
            } else {
                copyFile(compressedTmp, alignedTmp);
            }

            if (signOutput) {
                progress(callback, "Signing Compressed APK", 0.85f);
                if (signerBridge == null) {
                    throw new ApkToolDiagnosticException(
                            "APK Signing",
                            "ApkSignerBridge",
                            "APK signing requested but signer service is unavailable.",
                            "Signing bridge was null during compression.",
                            "Select a keystore or switch Sign Output OFF for unsigned output."
                    );
                }
                File signed = signerBridge.signApk(alignedTmp, outputApk);
                if (signed != null && !signed.getCanonicalPath().equals(outputApk.getCanonicalPath())) {
                    copyFile(signed, outputApk);
                }
                log(callback, "SIGN", "Signed compressed APK (v1 + v2): " + outputApk.getName());
            } else {
                copyFile(alignedTmp, outputApk);
                log(callback, "COMPRESS", "Sign Output OFF — kept compressed APK cleanly unsigned");
            }

            // Final integrity verification pass
            progress(callback, "Verifying Output Integrity", 0.96f);
            boolean verified = verifyCompressedApk(outputApk, inputDexCount);
            if (!verified) {
                throw new ApkToolDiagnosticException(
                        "Output Verification",
                        outputApk.getName(),
                        "Compressed APK failed structural integrity check.",
                        "AndroidManifest.xml or DEX count verification did not match after compression.",
                        "Retry compression or inspect input archive for corruption."
                );
            }

            long finalSize = outputApk.length();
            long saved = originalSize - finalSize;
            double pct = originalSize > 0 ? ((double) saved * 100.0) / (double) originalSize : 0.0;
            log(callback, "COMPRESS", String.format(Locale.US,
                    "Compression done: %d B -> %d B (saved %d B / %.1f%%)",
                    originalSize, finalSize, saved, pct));
            progress(callback, "Compression Complete", 1.0f);

            return new CompressionResult(
                    outputApk,
                    originalSize,
                    finalSize,
                    saved,
                    pct,
                    kept,
                    stripped,
                    signOutput,
                    alignedOk,
                    true
            );
        } catch (ApkToolDiagnosticException dex) {
            throw dex;
        } catch (Exception ex) {
            throw new ApkToolDiagnosticException(
                    "APK Compression",
                    inputApk.getName(),
                    "Failed compressing APK: " + ex.getMessage(),
                    "Unexpected I/O or signing error during recompression.",
                    "Check Live Execution Console logs and ensure output storage is writable.",
                    ex
            );
        } finally {
            if (compressedTmp.exists()) compressedTmp.delete();
            if (alignedTmp.exists()) alignedTmp.delete();
        }
    }

    private static boolean verifyCompressedApk(File outputApk, int expectedDexCount) {
        if (outputApk == null || !outputApk.isFile() || outputApk.length() <= 0L) return false;
        try (ZipFile verifyZip = new ZipFile(outputApk)) {
            ZipEntry manifestEntry = verifyZip.getEntry("AndroidManifest.xml");
            if (manifestEntry == null) return false;
            byte[] manifestHead = readHeaderBytes(verifyZip, manifestEntry, 4);
            if (manifestHead.length < 4 || (manifestHead[0] & 0xFF) != 0x03 || (manifestHead[1] & 0xFF) != 0x00) {
                return false;
            }
            int outDex = 0;
            Enumeration<? extends ZipEntry> en = verifyZip.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (!ze.isDirectory() && ze.getName().startsWith("classes") && ze.getName().endsWith(".dex")) {
                    byte[] dexHead = readHeaderBytes(verifyZip, ze, 4);
                    if (dexHead.length < 4 || dexHead[0] != 0x64 || dexHead[1] != 0x65 || dexHead[2] != 0x78 || dexHead[3] != 0x0A) {
                        return false;
                    }
                    outDex++;
                }
            }
            return expectedDexCount == 0 || outDex >= expectedDexCount;
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] readHeaderBytes(ZipFile zip, ZipEntry ze, int count) throws IOException {
        byte[] buf = new byte[count];
        int total = 0;
        try (InputStream is = zip.getInputStream(ze)) {
            while (total < count) {
                int n = is.read(buf, total, count - total);
                if (n <= 0) break;
                total += n;
            }
        }
        if (total == count) return buf;
        byte[] trimmed = new byte[total];
        System.arraycopy(buf, 0, trimmed, 0, total);
        return trimmed;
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

    private static boolean isNonRuntimeJunk(String name) {
        String lower = name.toLowerCase(Locale.US);
        return lower.startsWith("__macosx/")
                || lower.endsWith("/.ds_store")
                || lower.equals(".ds_store")
                || lower.endsWith("/thumbs.db")
                || lower.equals("thumbs.db")
                || lower.endsWith(".bak")
                || lower.endsWith(".tmp")
                || lower.startsWith("meta-inf/proguard/")
                || lower.endsWith(".kotlin_builtins")
                || lower.endsWith(".version");
    }

    private static boolean mustRemainStored(String name, int origMethod) {
        String lower = name.toLowerCase(Locale.US);
        if ("resources.arsc".equals(lower) || lower.endsWith(".so")) {
            return true;
        }
        if (origMethod == ZipEntry.STORED) {
            return lower.endsWith(".mp3")
                    || lower.endsWith(".mp4")
                    || lower.endsWith(".ogg")
                    || lower.endsWith(".wav")
                    || lower.endsWith(".aac")
                    || lower.endsWith(".m4a")
                    || lower.endsWith(".webm")
                    || lower.endsWith(".flac")
                    || lower.endsWith(".jet")
                    || lower.endsWith(".mid")
                    || lower.endsWith(".midi")
                    || lower.endsWith(".mkv")
                    || lower.endsWith(".avi")
                    || lower.endsWith(".3gp");
        }
        return false;
    }

    private static byte[] readBytes(ZipFile zip, ZipEntry ze) throws IOException {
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

    private static void copyFile(File src, File dst) throws IOException {
        File p = dst.getParentFile();
        if (p != null) p.mkdirs();
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        }
    }

    private static void log(ApkToolDiagnosticException.ProgressCallback cb, String level, String msg) {
        if (cb != null) cb.onLog(level, msg);
    }

    private static void progress(ApkToolDiagnosticException.ProgressCallback cb, String label, float frac) {
        if (cb != null) cb.onProgress(label, frac);
    }
}
