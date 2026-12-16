package com.example.data.apktool.java;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java binary AndroidManifest.xml (AXML) cleaner for AntiSplit M merging.
 * Parses Android binary XML chunks (0x0003), resolving attributes by BOTH string pool
 * names AND CHUNK_RESOURCE_IDS (0x0180) so compiled AAPT2/bundletool manifests with empty
 * attribute names in the string pool are cleaned reliably:
 * - Strips &lt;manifest&gt; split attrs: isSplitRequired (0x0101055c), requiredSplitTypes (0x0101064e),
 *   splitTypes (0x0101064f), split (0x0101053b), isolatedSplits (0x0101056b)
 * - Strips &lt;application&gt; extractNativeLibs (0x010104ea) &amp; isSplitRequired (0x0101055c)
 * - Strips split/Play-stamp &lt;meta-data&gt; tags: com.android.vending.splits*,
 *   com.android.dynamic.apk.fused.modules, com.android.vending.derived.apk.id,
 *   com.android.stamp.source, com.android.stamp.type
 */
public final class BinaryXmlSplitCleaner {

    private static final int CHUNK_AXML_FILE = 0x0003;
    private static final int CHUNK_STRING_POOL = 0x0001;
    private static final int CHUNK_RESOURCE_IDS = 0x0180;
    private static final int CHUNK_START_TAG = 0x0102;
    private static final int CHUNK_END_TAG = 0x0103;

    private static final int ATTR_RES_NAME = 0x01010003;
    private static final int ATTR_RES_RESOURCE = 0x01010025;
    private static final int ATTR_RES_EXTRACT_NATIVE_LIBS = 0x010104ea;
    private static final int ATTR_RES_SPLIT = 0x0101053b;
    private static final int ATTR_RES_IS_SPLIT_REQUIRED = 0x0101055c;
    private static final int ATTR_RES_ISOLATED_SPLITS = 0x0101056b;
    private static final int ATTR_RES_REQUIRED_SPLIT_TYPES = 0x0101064e;
    private static final int ATTR_RES_SPLIT_TYPES = 0x0101064f;

    private static final Map<Integer, String> KNOWN_SPLIT_RES_ID_NAMES = new HashMap<Integer, String>();
    static {
        KNOWN_SPLIT_RES_ID_NAMES.put(ATTR_RES_EXTRACT_NATIVE_LIBS, "extractNativeLibs");
        KNOWN_SPLIT_RES_ID_NAMES.put(ATTR_RES_SPLIT, "split");
        KNOWN_SPLIT_RES_ID_NAMES.put(ATTR_RES_IS_SPLIT_REQUIRED, "isSplitRequired");
        KNOWN_SPLIT_RES_ID_NAMES.put(ATTR_RES_ISOLATED_SPLITS, "isolatedSplits");
        KNOWN_SPLIT_RES_ID_NAMES.put(ATTR_RES_REQUIRED_SPLIT_TYPES, "requiredSplitTypes");
        KNOWN_SPLIT_RES_ID_NAMES.put(ATTR_RES_SPLIT_TYPES, "splitTypes");
    }

    private static final Set<String> MANIFEST_SPLIT_ATTRS = new HashSet<String>(Arrays.asList(
            "isSplitRequired",
            "requiredSplitTypes",
            "splitTypes",
            "split",
            "isolatedSplits"
    ));

    private static final Set<String> APPLICATION_SPLIT_ATTRS = new HashSet<String>(Arrays.asList(
            "isSplitRequired",
            "extractNativeLibs"
    ));

    private static final Set<String> SPLIT_METADATA_NAMES = new HashSet<String>(Arrays.asList(
            "com.android.vending.splits.required",
            "com.android.vending.splits",
            "com.android.dynamic.apk.fused.modules",
            "com.android.vending.derived.apk.id",
            "com.android.stamp.source",
            "com.android.stamp.type"
    ));

    private BinaryXmlSplitCleaner() {
    }

    public static final class CleanResult {
        private final byte[] cleanedBytes;
        private final int removedAttributes;
        private final int strippedMetaTags;
        private final List<String> notes;
        private final boolean removedExtractNativeLibs;
        private final int splitsXmlResId;

        public CleanResult(byte[] cleanedBytes, int removedAttributes, int strippedMetaTags, List<String> notes) {
            this(cleanedBytes, removedAttributes, strippedMetaTags, notes, false, 0);
        }

        public CleanResult(
                byte[] cleanedBytes,
                int removedAttributes,
                int strippedMetaTags,
                List<String> notes,
                boolean removedExtractNativeLibs,
                int splitsXmlResId
        ) {
            this.cleanedBytes = cleanedBytes;
            this.removedAttributes = removedAttributes;
            this.strippedMetaTags = strippedMetaTags;
            this.notes = notes;
            this.removedExtractNativeLibs = removedExtractNativeLibs;
            this.splitsXmlResId = splitsXmlResId;
        }

        public byte[] getCleanedBytes() {
            return cleanedBytes;
        }

        public int getRemovedAttributes() {
            return removedAttributes;
        }

        public int getStrippedMetaTags() {
            return strippedMetaTags;
        }

        public List<String> getNotes() {
            return notes;
        }

        public boolean isRemovedExtractNativeLibs() {
            return removedExtractNativeLibs;
        }

        public int getSplitsXmlResId() {
            return splitsXmlResId;
        }
    }

    /**
     * Reads &lt;application android:extractNativeLibs="..."&gt; from a binary AXML manifest.
     * Returns null if attribute is absent (Android defaults to true when absent).
     */
    public static Boolean readExtractNativeLibs(byte[] rawManifest) {
        if (rawManifest == null || rawManifest.length < 16) return null;
        try {
            ByteBuffer buf = ByteBuffer.wrap(rawManifest).order(ByteOrder.LITTLE_ENDIAN);
            if ((buf.getShort(0) & 0xFFFF) != CHUNK_AXML_FILE) return null;
            int headerSize = buf.getShort(2) & 0xFFFF;
            if (headerSize < 8 || headerSize > rawManifest.length) headerSize = 8;

            List<String> strings = new ArrayList<String>();
            List<Integer> resIds = new ArrayList<Integer>();
            preScanPools(rawManifest, headerSize, buf, strings, resIds);

            int offset = headerSize;
            while (offset + 8 <= rawManifest.length) {
                int chunkType = buf.getShort(offset) & 0xFFFF;
                int chunkSize = buf.getInt(offset + 4);
                if (chunkSize < 8 || offset + chunkSize > rawManifest.length) break;
                if (chunkType == CHUNK_START_TAG && offset + 36 <= offset + chunkSize) {
                    String tagName = getStringOrEmpty(strings, buf.getInt(offset + 20));
                    if ("application".equals(tagName)) {
                        int attrStart = buf.getShort(offset + 24) & 0xFFFF;
                        int attrSize = Math.max(20, buf.getShort(offset + 26) & 0xFFFF);
                        int attrCount = buf.getShort(offset + 28) & 0xFFFF;
                        int attrBase = offset + 16 + attrStart;
                        for (int i = 0; i < attrCount; i++) {
                            int pos = attrBase + i * attrSize;
                            if (pos + 20 > offset + chunkSize) break;
                            int nameIdx = buf.getInt(pos + 4);
                            int resId = getResIdOrZero(resIds, nameIdx);
                            String name = getStringOrEmpty(strings, nameIdx);
                            if (resId == ATTR_RES_EXTRACT_NATIVE_LIBS || "extractNativeLibs".equals(name)) {
                                int valType = rawManifest[pos + 15] & 0xFF;
                                int valData = buf.getInt(pos + 16);
                                if (valType == 0x12 || valType == 0x10) {
                                    return valData != 0;
                                }
                                String strVal = extractAttrRawOrString(rawManifest, pos, strings);
                                if ("false".equalsIgnoreCase(strVal)) return Boolean.FALSE;
                                if ("true".equalsIgnoreCase(strVal)) return Boolean.TRUE;
                            }
                        }
                    }
                }
                offset += chunkSize;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static CleanResult cleanManifest(byte[] rawManifest) throws ApkToolDiagnosticException {
        if (rawManifest == null || rawManifest.length < 16) {
            throw new ApkToolDiagnosticException(
                    "Binary Manifest Cleanup",
                    "AndroidManifest.xml",
                    "AndroidManifest.xml is empty or truncated (" + (rawManifest == null ? 0 : rawManifest.length) + " bytes).",
                    "A valid binary AXML manifest must be at least 16 bytes with chunk header 0x0003.",
                    "Ensure base.apk contains an uncorrupted compiled binary AndroidManifest.xml."
            );
        }

        ByteBuffer buf = ByteBuffer.wrap(rawManifest).order(ByteOrder.LITTLE_ENDIAN);
        int fileType = buf.getShort(0) & 0xFFFF;
        if (fileType != CHUNK_AXML_FILE) {
            throw new ApkToolDiagnosticException(
                    "Binary Manifest Cleanup",
                    "AndroidManifest.xml (header 0x" + Integer.toHexString(fileType) + ")",
                    "AndroidManifest.xml is not a valid Android Binary XML file.",
                    "Expected AXML header 0x0003 but found 0x" + Integer.toHexString(fileType) + ".",
                    "Verify the split archive is a compiled APK bundle, not plain-text source XML."
            );
        }

        int headerSize = buf.getShort(2) & 0xFFFF;
        if (headerSize < 8 || headerSize > rawManifest.length) {
            headerSize = 8;
        }

        List<String> strings = new ArrayList<String>();
        List<Integer> resIds = new ArrayList<Integer>();
        preScanPools(rawManifest, headerSize, buf, strings, resIds);

        ByteArrayOutputStream chunksOut = new ByteArrayOutputStream();
        List<String> notes = new ArrayList<String>();
        int removedAttrs = 0;
        int strippedMeta = 0;
        boolean[] removedExtractNativeHolder = new boolean[]{false};
        int splitsXmlResId = 0;

        int offset = headerSize;
        boolean skippingMetaEndTag = false;
        int metaNestingDepth = 0;

        while (offset + 8 <= rawManifest.length) {
            int chunkType = buf.getShort(offset) & 0xFFFF;
            int chunkSize = buf.getInt(offset + 4);
            if (chunkSize < 8 || offset + chunkSize > rawManifest.length) {
                throw new ApkToolDiagnosticException(
                        "Binary Manifest Cleanup",
                        "AndroidManifest.xml @ offset " + offset,
                        "Corrupted binary AXML chunk detected at byte offset " + offset + ".",
                        "Chunk declares size " + chunkSize + " bytes beyond manifest end (" + rawManifest.length + ").",
                        "Try re-exporting or re-downloading the split APK bundle."
                );
            }

            if (chunkType == CHUNK_START_TAG && offset + 36 <= offset + chunkSize) {
                int nameIdx = buf.getInt(offset + 20);
                String tagName = getStringOrEmpty(strings, nameIdx);

                if (skippingMetaEndTag) {
                    if ("meta-data".equals(tagName)) {
                        metaNestingDepth++;
                    }
                    offset += chunkSize;
                    continue;
                }

                int attrStart = buf.getShort(offset + 24) & 0xFFFF;
                int attrSize = Math.max(20, buf.getShort(offset + 26) & 0xFFFF);
                int attrCount = buf.getShort(offset + 28) & 0xFFFF;

                if ("meta-data".equals(tagName) && isSplitMetaTag(rawManifest, offset, chunkSize, attrStart, attrSize, attrCount, strings, resIds)) {
                    skippingMetaEndTag = true;
                    metaNestingDepth = 1;
                    strippedMeta++;
                    String metaName = extractAttrValue(rawManifest, offset, chunkSize, attrStart, attrSize, attrCount, strings, resIds, "name", ATTR_RES_NAME);
                    int refRes = extractAttrRefValue(rawManifest, offset, chunkSize, attrStart, attrSize, attrCount, strings, resIds, "resource", ATTR_RES_RESOURCE);
                    if ("com.android.vending.splits".equals(metaName) && refRes != 0) {
                        splitsXmlResId = refRes;
                    }
                    notes.add("Removed-element : <meta-data> name=\"" + (metaName != null ? metaName : "split-meta") + "\"");
                    offset += chunkSize;
                    continue;
                }

                if (("manifest".equals(tagName) || "application".equals(tagName)) && attrCount > 0) {
                    byte[] rebuilt = filterStartTagAttributes(
                            tagName, rawManifest, offset, chunkSize, attrStart, attrSize, attrCount,
                            strings, resIds, notes, removedExtractNativeHolder
                    );
                    int newAttrCount = ByteBuffer.wrap(rebuilt).order(ByteOrder.LITTLE_ENDIAN).getShort(28) & 0xFFFF;
                    removedAttrs += (attrCount - newAttrCount);
                    chunksOut.write(rebuilt, 0, rebuilt.length);
                } else {
                    chunksOut.write(rawManifest, offset, chunkSize);
                }
            } else if (chunkType == CHUNK_END_TAG && offset + 24 <= offset + chunkSize) {
                int nameIdx = buf.getInt(offset + 20);
                String tagName = getStringOrEmpty(strings, nameIdx);
                if (skippingMetaEndTag) {
                    if ("meta-data".equals(tagName)) {
                        metaNestingDepth--;
                        if (metaNestingDepth <= 0) {
                            skippingMetaEndTag = false;
                        }
                    }
                    offset += chunkSize;
                    continue;
                }
                chunksOut.write(rawManifest, offset, chunkSize);
            } else {
                chunksOut.write(rawManifest, offset, chunkSize);
            }

            offset += chunkSize;
        }

        byte[] bodyBytes = chunksOut.toByteArray();
        int totalSize = headerSize + bodyBytes.length;
        ByteBuffer out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        out.put(rawManifest, 0, headerSize);
        out.putInt(4, totalSize);
        out.position(headerSize);
        out.put(bodyBytes);

        return new CleanResult(out.array(), removedAttrs, strippedMeta, notes, removedExtractNativeHolder[0], splitsXmlResId);
    }

    private static void preScanPools(
            byte[] rawManifest,
            int headerSize,
            ByteBuffer buf,
            List<String> outStrings,
            List<Integer> outResIds
    ) throws ApkToolDiagnosticException {
        int off = headerSize;
        boolean parsedStrings = false;
        while (off + 8 <= rawManifest.length) {
            int chunkType = buf.getShort(off) & 0xFFFF;
            int chunkSize = buf.getInt(off + 4);
            if (chunkSize < 8 || off + chunkSize > rawManifest.length) {
                throw new ApkToolDiagnosticException(
                        "Binary Manifest Cleanup",
                        "AndroidManifest.xml @ offset " + off,
                        "Corrupted binary AXML chunk detected at byte offset " + off + ".",
                        "Chunk declares size " + chunkSize + " bytes beyond manifest end (" + rawManifest.length + ").",
                        "Try re-exporting or re-downloading the split APK bundle."
                );
            }
            if (chunkType == CHUNK_STRING_POOL && !parsedStrings) {
                outStrings.addAll(decodeStringPool(rawManifest, off));
                parsedStrings = true;
            } else if (chunkType == CHUNK_RESOURCE_IDS && outResIds.isEmpty()) {
                int count = (chunkSize - 8) / 4;
                for (int i = 0; i < count; i++) {
                    outResIds.add(buf.getInt(off + 8 + i * 4));
                }
            }
            off += chunkSize;
        }
    }

    private static boolean isSplitMetaTag(
            byte[] data,
            int chunkOffset,
            int chunkSize,
            int attrStart,
            int attrSize,
            int attrCount,
            List<String> strings,
            List<Integer> resIds
    ) {
        String metaName = extractAttrValue(data, chunkOffset, chunkSize, attrStart, attrSize, attrCount, strings, resIds, "name", ATTR_RES_NAME);
        if (metaName == null) return false;
        if (SPLIT_METADATA_NAMES.contains(metaName)) return true;
        return metaName.startsWith("com.android.vending.splits");
    }

    private static String extractAttrValue(
            byte[] data,
            int chunkOffset,
            int chunkSize,
            int attrStart,
            int attrSize,
            int attrCount,
            List<String> strings,
            List<Integer> resIds,
            String targetAttrName,
            int targetResId
    ) {
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int attrBase = chunkOffset + 16 + attrStart;
        for (int i = 0; i < attrCount; i++) {
            int pos = attrBase + i * attrSize;
            if (pos + 20 > chunkOffset + chunkSize) break;
            int nameIdx = buf.getInt(pos + 4);
            String attrName = getStringOrEmpty(strings, nameIdx);
            int resId = getResIdOrZero(resIds, nameIdx);
            if (targetAttrName.equals(attrName) || (targetResId != 0 && resId == targetResId)) {
                return extractAttrRawOrString(data, pos, strings);
            }
        }
        return null;
    }

    private static int extractAttrRefValue(
            byte[] data,
            int chunkOffset,
            int chunkSize,
            int attrStart,
            int attrSize,
            int attrCount,
            List<String> strings,
            List<Integer> resIds,
            String targetAttrName,
            int targetResId
    ) {
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int attrBase = chunkOffset + 16 + attrStart;
        for (int i = 0; i < attrCount; i++) {
            int pos = attrBase + i * attrSize;
            if (pos + 20 > chunkOffset + chunkSize) break;
            int nameIdx = buf.getInt(pos + 4);
            String attrName = getStringOrEmpty(strings, nameIdx);
            int resId = getResIdOrZero(resIds, nameIdx);
            if (targetAttrName.equals(attrName) || (targetResId != 0 && resId == targetResId)) {
                int valType = data[pos + 15] & 0xFF;
                int valData = buf.getInt(pos + 16);
                if (valType == 0x01 && valData != 0) {
                    return valData;
                }
            }
        }
        return 0;
    }

    private static String extractAttrRawOrString(byte[] data, int pos, List<String> strings) {
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int rawValIdx = buf.getInt(pos + 8);
        int valType = data[pos + 15] & 0xFF;
        int valData = buf.getInt(pos + 16);
        if (rawValIdx >= 0 && rawValIdx < strings.size()) {
            return strings.get(rawValIdx);
        }
        if (valType == 0x03 && valData >= 0 && valData < strings.size()) {
            return strings.get(valData);
        }
        return null;
    }

    private static byte[] filterStartTagAttributes(
            String tagName,
            byte[] data,
            int chunkOffset,
            int chunkSize,
            int attrStart,
            int attrSize,
            int attrCount,
            List<String> strings,
            List<Integer> resIds,
            List<String> notes,
            boolean[] removedExtractNativeHolder
    ) {
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int fixedPrefixLen = 16 + attrStart;
        int attrBase = chunkOffset + fixedPrefixLen;
        int origIdIdx = buf.getShort(chunkOffset + 30) & 0xFFFF;
        int origClassIdx = buf.getShort(chunkOffset + 32) & 0xFFFF;
        int origStyleIdx = buf.getShort(chunkOffset + 34) & 0xFFFF;
        int newIdIdx = 0;
        int newClassIdx = 0;
        int newStyleIdx = 0;
        List<byte[]> keptAttrs = new ArrayList<byte[]>();

        for (int i = 0; i < attrCount; i++) {
            int pos = attrBase + i * attrSize;
            if (pos + attrSize > chunkOffset + chunkSize) break;
            int nameIdx = buf.getInt(pos + 4);
            int resId = getResIdOrZero(resIds, nameIdx);
            String rawName = getStringOrEmpty(strings, nameIdx);
            String resolvedName = !rawName.isEmpty() ? rawName : KNOWN_SPLIT_RES_ID_NAMES.get(resId);
            if (resolvedName == null) resolvedName = "";

            boolean remove = false;
            if ("manifest".equals(tagName)) {
                remove = MANIFEST_SPLIT_ATTRS.contains(resolvedName)
                        || resId == ATTR_RES_IS_SPLIT_REQUIRED
                        || resId == ATTR_RES_REQUIRED_SPLIT_TYPES
                        || resId == ATTR_RES_SPLIT_TYPES
                        || resId == ATTR_RES_SPLIT
                        || resId == ATTR_RES_ISOLATED_SPLITS;
            } else if ("application".equals(tagName)) {
                remove = APPLICATION_SPLIT_ATTRS.contains(resolvedName)
                        || resId == ATTR_RES_IS_SPLIT_REQUIRED
                        || resId == ATTR_RES_EXTRACT_NATIVE_LIBS;
            }

            if (remove) {
                if ("extractNativeLibs".equals(resolvedName) || resId == ATTR_RES_EXTRACT_NATIVE_LIBS) {
                    removedExtractNativeHolder[0] = true;
                    notes.add("Attributes on <application> removed: 0x010104ea (extractNativeLibs)");
                } else if (resId != 0) {
                    notes.add(String.format(Locale.US, "Removed-attribute : @0x%08x%s",
                            resId, resolvedName.isEmpty() ? "" : " (" + resolvedName + ")"));
                } else {
                    notes.add("Removed-attribute : " + resolvedName);
                }
                continue;
            }

            byte[] entry = new byte[attrSize];
            System.arraycopy(data, pos, entry, 0, attrSize);
            keptAttrs.add(entry);
            int oneBasedOld = i + 1;
            int oneBasedNew = keptAttrs.size();
            if (oneBasedOld == origIdIdx) newIdIdx = oneBasedNew;
            if (oneBasedOld == origClassIdx) newClassIdx = oneBasedNew;
            if (oneBasedOld == origStyleIdx) newStyleIdx = oneBasedNew;
        }

        int tailStart = attrBase + attrCount * attrSize;
        int tailLen = Math.max(0, (chunkOffset + chunkSize) - tailStart);
        int newSize = fixedPrefixLen + keptAttrs.size() * attrSize + tailLen;
        ByteBuffer out = ByteBuffer.allocate(newSize).order(ByteOrder.LITTLE_ENDIAN);
        out.put(data, chunkOffset, fixedPrefixLen);
        for (byte[] entry : keptAttrs) {
            out.put(entry);
        }
        if (tailLen > 0) {
            out.put(data, tailStart, tailLen);
        }
        out.putInt(4, newSize);
        out.putShort(28, (short) keptAttrs.size());
        out.putShort(30, (short) newIdIdx);
        out.putShort(32, (short) newClassIdx);
        out.putShort(34, (short) newStyleIdx);
        return out.array();
    }

    private static int getResIdOrZero(List<Integer> resIds, int idx) {
        if (idx >= 0 && idx < resIds.size()) {
            Integer v = resIds.get(idx);
            return v != null ? v : 0;
        }
        return 0;
    }

    private static String getStringOrEmpty(List<String> strings, int idx) {
        if (idx >= 0 && idx < strings.size()) {
            return strings.get(idx);
        }
        return "";
    }

    private static List<String> decodeStringPool(byte[] bytes, int chunkOffset) {
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int stringCount = Math.min(Math.max(0, buf.getInt(chunkOffset + 8)), 65536);
        int flags = buf.getInt(chunkOffset + 16);
        boolean isUtf8 = (flags & 0x100) != 0;
        int stringsStart = chunkOffset + buf.getInt(chunkOffset + 20);
        int offsetsStart = chunkOffset + 28;
        List<String> out = new ArrayList<String>(Math.max(0, stringCount));

        for (int i = 0; i < stringCount; i++) {
            if (offsetsStart + i * 4 + 4 > bytes.length) break;
            int off = stringsStart + buf.getInt(offsetsStart + i * 4);
            if (off < 0 || off >= bytes.length - 1) {
                out.add("");
                continue;
            }
            if (isUtf8) {
                int pos = off;
                int u16 = bytes[pos] & 0xFF;
                pos += ((u16 & 0x80) != 0) ? 2 : 1;
                if (pos >= bytes.length) {
                    out.add("");
                    continue;
                }
                int u8 = bytes[pos] & 0xFF;
                int len;
                if ((u8 & 0x80) != 0 && pos + 1 < bytes.length) {
                    int b2 = bytes[pos + 1] & 0xFF;
                    pos += 2;
                    len = ((u8 & 0x7F) << 8) | b2;
                } else {
                    pos += 1;
                    len = u8;
                }
                if (pos + len <= bytes.length) {
                    out.add(new String(bytes, pos, len, StandardCharsets.UTF_8));
                } else {
                    out.add("");
                }
            } else {
                if (off + 2 > bytes.length) {
                    out.add("");
                    continue;
                }
                int len = buf.getShort(off) & 0xFFFF;
                if ((len & 0x8000) != 0 && off + 4 <= bytes.length) {
                    int high = len & 0x7FFF;
                    int low = buf.getShort(off + 2) & 0xFFFF;
                    len = (high << 16) | low;
                    int start = off + 4;
                    if (start + len * 2 <= bytes.length) {
                        out.add(new String(bytes, start, len * 2, StandardCharsets.UTF_16LE));
                    } else {
                        out.add("");
                    }
                } else {
                    int start = off + 2;
                    if (start + len * 2 <= bytes.length) {
                        out.add(new String(bytes, start, len * 2, StandardCharsets.UTF_16LE));
                    } else {
                        out.add("");
                    }
                }
            }
        }
        return out;
    }
}
