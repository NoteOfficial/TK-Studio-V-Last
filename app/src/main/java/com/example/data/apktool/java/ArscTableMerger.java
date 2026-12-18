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
 * Pure-Java Android resources.arsc (RES_TABLE_TYPE = 0x0002) merger for AntiSplit M.
 * Merges split APK configuration chunks (density splits like xhdpi/xxhdpi, language
 * splits like en/bn, and feature splits) into base APK's resources.arsc while preserving
 * all base string indices, styles, package IDs, and sparse/offset16 type encodings.
 */
public final class ArscTableMerger {

    private static final int RES_TABLE_TYPE = 0x0002;
    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_TABLE_PACKAGE_TYPE = 0x0200;
    private static final int RES_TABLE_TYPE_TYPE = 0x0201;
    private static final int RES_TABLE_TYPE_SPEC_TYPE = 0x0202;

    private static final int FLAG_UTF8 = 0x0100;
    private static final int FLAG_SORTED = 0x0001;

    private static final int TYPE_FLAG_SPARSE = 0x01;
    private static final int TYPE_FLAG_OFFSET16 = 0x02;
    private static final int ENTRY_FLAG_COMPLEX = 0x0001;
    private static final int ENTRY_FLAG_COMPACT = 0x0008;
    private static final int TYPE_STRING = 0x03;

    private ArscTableMerger() {
    }

    public static final class MergeResult {
        public final byte[] mergedArsc;
        public final int mergedTypeChunks;
        public final int appendedStrings;

        public MergeResult(byte[] mergedArsc, int mergedTypeChunks, int appendedStrings) {
            this.mergedArsc = mergedArsc;
            this.mergedTypeChunks = mergedTypeChunks;
            this.appendedStrings = appendedStrings;
        }
    }

    private static final class ParsedStringPool {
        byte[] rawBytes;
        int flags;
        int styleCount;
        byte[] rawStylesSection; // styleOffsets + styles data bytes
        final List<String> strings = new ArrayList<String>();
        final List<String> appended = new ArrayList<String>();
        final Map<String, Integer> lookup = new HashMap<String, Integer>();

        int internAppending(String s) {
            if (s == null) s = "";
            Integer existing = lookup.get(s);
            if (existing != null) return existing;
            int idx = strings.size();
            strings.add(s);
            appended.add(s);
            lookup.put(s, idx);
            return idx;
        }

        byte[] serialize() {
            if (appended.isEmpty() && rawBytes != null) {
                return rawBytes;
            }
            boolean utf8 = (flags & FLAG_UTF8) != 0;
            ByteArrayOutputStream strBytes = new ByteArrayOutputStream();
            int[] offsets = new int[strings.size()];
            for (int i = 0; i < strings.size(); i++) {
                String s = strings.get(i) != null ? strings.get(i) : "";
                offsets[i] = strBytes.size();
                if (utf8) {
                    writeUtf8Length(strBytes, s.length());
                    byte[] utf8Data = s.getBytes(StandardCharsets.UTF_8);
                    writeUtf8Length(strBytes, utf8Data.length);
                    strBytes.write(utf8Data, 0, utf8Data.length);
                    strBytes.write(0);
                } else {
                    int charLen = s.length();
                    if (charLen >= 0x8000) {
                        int h = 0x8000 | (charLen >>> 16);
                        int l = charLen & 0xFFFF;
                        strBytes.write(h & 0xFF);
                        strBytes.write((h >>> 8) & 0xFF);
                        strBytes.write(l & 0xFF);
                        strBytes.write((l >>> 8) & 0xFF);
                    } else {
                        strBytes.write(charLen & 0xFF);
                        strBytes.write((charLen >>> 8) & 0xFF);
                    }
                    byte[] utf16 = s.getBytes(StandardCharsets.UTF_16LE);
                    strBytes.write(utf16, 0, utf16.length);
                    strBytes.write(0);
                    strBytes.write(0);
                }
            }
            while ((strBytes.size() % 4) != 0) {
                strBytes.write(0);
            }

            byte[] strData = strBytes.toByteArray();
            int headerSize = 28;
            int styleOffsetsBytes = styleCount * 4;
            int stringsStart = headerSize + strings.size() * 4 + styleOffsetsBytes;
            int stylesBytesLen = (styleCount > 0 && rawStylesSection != null) ? rawStylesSection.length : 0;
            int styleDataLen = (styleCount > 0) ? Math.max(0, stylesBytesLen - styleOffsetsBytes) : 0;
            int stylesStart = (styleCount > 0) ? (stringsStart + strData.length) : 0;
            int totalSize = stringsStart + strData.length + styleDataLen;
            while ((totalSize % 4) != 0) totalSize++;

            ByteBuffer bb = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
            bb.putShort((short) RES_STRING_POOL_TYPE);
            bb.putShort((short) headerSize);
            bb.putInt(totalSize);
            bb.putInt(strings.size());
            bb.putInt(styleCount);
            bb.putInt(flags & ~FLAG_SORTED);
            bb.putInt(stringsStart);
            bb.putInt(stylesStart);
            for (int off : offsets) {
                bb.putInt(off);
            }
            if (styleCount > 0 && rawStylesSection != null) {
                if (rawStylesSection.length >= styleOffsetsBytes) {
                    bb.put(rawStylesSection, 0, styleOffsetsBytes);
                    bb.position(stringsStart);
                    bb.put(strData);
                    int rem = rawStylesSection.length - styleOffsetsBytes;
                    if (rem > 0) {
                        bb.position(stylesStart);
                        bb.put(rawStylesSection, styleOffsetsBytes, rem);
                    }
                } else {
                    bb.position(stringsStart);
                    bb.put(strData);
                }
            } else {
                bb.position(stringsStart);
                bb.put(strData);
            }
            return bb.array();
        }
    }

    private static final class ParsedPackage {
        byte[] headerPrefix; // everything from package chunk start up to typeStrings pool
        int packageId;
        ParsedStringPool typePool;
        ParsedStringPool keyPool;
        final List<byte[]> childChunks = new ArrayList<byte[]>();
        final Set<String> existingConfigKeys = new HashSet<String>();
        final Set<Integer> existingTypeSpecIds = new HashSet<Integer>();
    }

    /**
     * Resolves a 0x7fTTEEee resource ID inside resources.arsc to its string value (e.g. "res/xml/splits0.xml")
     * or "type/key" label if available. Returns null if not found.
     */
    public static String resolveResourcePath(byte[] arscBytes, int resId) {
        if (arscBytes == null || arscBytes.length < 24 || resId == 0) return null;
        try {
            ByteBuffer buf = ByteBuffer.wrap(arscBytes).order(ByteOrder.LITTLE_ENDIAN);
            if ((buf.getShort(0) & 0xFFFF) != RES_TABLE_TYPE) return null;
            int tableHeaderSize = buf.getShort(2) & 0xFFFF;
            int pkgIdWanted = (resId >>> 24) & 0xFF;
            int typeIdWanted = (resId >>> 16) & 0xFF;
            int entryIdWanted = resId & 0xFFFF;

            ParsedStringPool globalPool = null;
            int pos = tableHeaderSize;
            while (pos + 8 <= arscBytes.length) {
                int cType = buf.getShort(pos) & 0xFFFF;
                int cSize = buf.getInt(pos + 4);
                if (cSize < 8 || pos + cSize > arscBytes.length) break;
                if (cType == RES_STRING_POOL_TYPE && globalPool == null) {
                    globalPool = parseStringPool(arscBytes, pos, cSize);
                } else if (cType == RES_TABLE_PACKAGE_TYPE && cSize >= 284) {
                    int pkgId = buf.getInt(pos + 8);
                    if (pkgId == pkgIdWanted) {
                        int pkgHeaderSize = buf.getShort(pos + 2) & 0xFFFF;
                        int typeStringsRel = buf.getInt(pos + 268);
                        int keyStringsRel = buf.getInt(pos + 276);
                        ParsedStringPool typePool = null;
                        ParsedStringPool keyPool = null;
                        int cOff = pos + Math.max(284, pkgHeaderSize);
                        int pkgEnd = pos + cSize;
                        while (cOff + 8 <= pkgEnd) {
                            int subType = buf.getShort(cOff) & 0xFFFF;
                            int subSize = buf.getInt(cOff + 4);
                            if (subSize < 8 || cOff + subSize > pkgEnd) break;
                            int rel = cOff - pos;
                            if (subType == RES_STRING_POOL_TYPE) {
                                if (rel == typeStringsRel) typePool = parseStringPool(arscBytes, cOff, subSize);
                                else if (rel == keyStringsRel) keyPool = parseStringPool(arscBytes, cOff, subSize);
                            } else if (subType == RES_TABLE_TYPE_TYPE && subSize >= 20) {
                                int tId = arscBytes[cOff + 8] & 0xFF;
                                if (tId == typeIdWanted) {
                                    String val = lookupEntryInTypeChunk(arscBytes, cOff, subSize, entryIdWanted, globalPool, typePool, keyPool, typeIdWanted);
                                    if (val != null) return val;
                                }
                            }
                            cOff += subSize;
                        }
                    }
                }
                pos += cSize;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static MergeResult merge(byte[] baseArsc, List<byte[]> splitArscList, List<String> notes) {
        if (baseArsc == null || baseArsc.length < 24 || splitArscList == null || splitArscList.isEmpty()) {
            return new MergeResult(baseArsc, 0, 0);
        }
        try {
            ByteBuffer baseBuf = ByteBuffer.wrap(baseArsc).order(ByteOrder.LITTLE_ENDIAN);
            if ((baseBuf.getShort(0) & 0xFFFF) != RES_TABLE_TYPE) {
                return new MergeResult(baseArsc, 0, 0);
            }
            int tableHeaderSize = baseBuf.getShort(2) & 0xFFFF;
            if (tableHeaderSize < 12 || tableHeaderSize > baseArsc.length) tableHeaderSize = 12;

            ParsedStringPool baseGlobalPool = null;
            List<ParsedPackage> basePackages = new ArrayList<ParsedPackage>();
            List<byte[]> otherTopChunks = new ArrayList<byte[]>();

            int pos = tableHeaderSize;
            while (pos + 8 <= baseArsc.length) {
                int cType = baseBuf.getShort(pos) & 0xFFFF;
                int cSize = baseBuf.getInt(pos + 4);
                if (cSize < 8 || pos + cSize > baseArsc.length) break;
                if (cType == RES_STRING_POOL_TYPE && baseGlobalPool == null) {
                    baseGlobalPool = parseStringPool(baseArsc, pos, cSize);
                } else if (cType == RES_TABLE_PACKAGE_TYPE) {
                    ParsedPackage pkg = parsePackage(baseArsc, pos, cSize);
                    if (pkg != null) basePackages.add(pkg);
                    else otherTopChunks.add(Arrays.copyOfRange(baseArsc, pos, pos + cSize));
                } else {
                    otherTopChunks.add(Arrays.copyOfRange(baseArsc, pos, pos + cSize));
                }
                pos += cSize;
            }

            if (baseGlobalPool == null || basePackages.isEmpty()) {
                return new MergeResult(baseArsc, 0, 0);
            }

            int initialGlobalCount = baseGlobalPool.strings.size();
            int totalMergedChunks = 0;

            for (byte[] splitBytes : splitArscList) {
                if (splitBytes == null || splitBytes.length < 24) continue;
                ByteBuffer sBuf = ByteBuffer.wrap(splitBytes).order(ByteOrder.LITTLE_ENDIAN);
                if ((sBuf.getShort(0) & 0xFFFF) != RES_TABLE_TYPE) continue;
                int sTableHeader = sBuf.getShort(2) & 0xFFFF;
                if (sTableHeader < 12 || sTableHeader > splitBytes.length) sTableHeader = 12;

                ParsedStringPool splitGlobalPool = null;
                int sPos = sTableHeader;
                while (sPos + 8 <= splitBytes.length) {
                    int cType = sBuf.getShort(sPos) & 0xFFFF;
                    int cSize = sBuf.getInt(sPos + 4);
                    if (cSize < 8 || sPos + cSize > splitBytes.length) break;
                    if (cType == RES_STRING_POOL_TYPE && splitGlobalPool == null) {
                        splitGlobalPool = parseStringPool(splitBytes, sPos, cSize);
                    } else if (cType == RES_TABLE_PACKAGE_TYPE && splitGlobalPool != null) {
                        ParsedPackage splitPkg = parsePackage(splitBytes, sPos, cSize);
                        if (splitPkg != null) {
                            ParsedPackage targetBasePkg = findPackageById(basePackages, splitPkg.packageId);
                            if (targetBasePkg == null && !basePackages.isEmpty()) {
                                targetBasePkg = basePackages.get(0);
                            }
                            if (targetBasePkg != null) {
                                int added = mergePackageChunks(targetBasePkg, baseGlobalPool, splitPkg, splitGlobalPool);
                                totalMergedChunks += added;
                            }
                        }
                    }
                    sPos += cSize;
                }
            }

            if (totalMergedChunks == 0 && baseGlobalPool.appended.isEmpty()) {
                return new MergeResult(baseArsc, 0, 0);
            }

            byte[] globalPoolBytes = baseGlobalPool.serialize();
            List<byte[]> serializedPackages = new ArrayList<byte[]>(basePackages.size());
            int pkgsSize = 0;
            for (ParsedPackage pkg : basePackages) {
                byte[] pkgBytes = serializePackage(pkg);
                serializedPackages.add(pkgBytes);
                pkgsSize += pkgBytes.length;
            }
            int extrasSize = 0;
            for (byte[] extra : otherTopChunks) extrasSize += extra.length;

            int totalSize = tableHeaderSize + globalPoolBytes.length + pkgsSize + extrasSize;
            ByteBuffer out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
            out.put(baseArsc, 0, tableHeaderSize);
            out.putInt(4, totalSize);
            out.putInt(8, serializedPackages.size());
            out.position(tableHeaderSize);
            out.put(globalPoolBytes);
            for (byte[] pb : serializedPackages) out.put(pb);
            for (byte[] extra : otherTopChunks) out.put(extra);

            int appendedCount = baseGlobalPool.strings.size() - initialGlobalCount;
            if (notes != null && totalMergedChunks > 0) {
                notes.add("Merged " + totalMergedChunks + " split resource config chunk(s) into resources.arsc (+" + appendedCount + " strings)");
            }
            return new MergeResult(out.array(), totalMergedChunks, appendedCount);
        } catch (Exception ex) {
            if (notes != null) {
                notes.add("Non-fatal resources.arsc merge fallback: " + ex.getMessage());
            }
            return new MergeResult(baseArsc, 0, 0);
        }
    }

    private static int mergePackageChunks(
            ParsedPackage basePkg,
            ParsedStringPool baseGlobal,
            ParsedPackage splitPkg,
            ParsedStringPool splitGlobal
    ) {
        int merged = 0;
        if (basePkg.typePool == null || splitPkg.typePool == null ||
                basePkg.keyPool == null || splitPkg.keyPool == null) {
            return 0;
        }

        // Build mapping from split typeId (1-based) -> base typeId (1-based)
        Map<Integer, Integer> typeIdMap = new HashMap<Integer, Integer>();
        for (int i = 0; i < splitPkg.typePool.strings.size(); i++) {
            int splitTypeId = i + 1;
            String typeName = splitPkg.typePool.strings.get(i);
            if (typeName == null || typeName.isEmpty()) {
                typeIdMap.put(splitTypeId, splitTypeId);
                continue;
            }
            Integer existingBaseIdx = basePkg.typePool.lookup.get(typeName);
            if (existingBaseIdx != null) {
                typeIdMap.put(splitTypeId, existingBaseIdx + 1);
            } else {
                // Ensure type exists at matching slot if base pool is shorter, or append
                int baseIdx = basePkg.typePool.internAppending(typeName);
                typeIdMap.put(splitTypeId, baseIdx + 1);
            }
        }

        for (byte[] chunk : splitPkg.childChunks) {
            if (chunk.length < 16) continue;
            ByteBuffer cb = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN);
            int cType = cb.getShort(0) & 0xFFFF;
            if (cType == RES_TABLE_TYPE_SPEC_TYPE) {
                int splitTypeId = chunk[8] & 0xFF;
                int mappedTypeId = typeIdMap.containsKey(splitTypeId) ? typeIdMap.get(splitTypeId) : splitTypeId;
                if (!basePkg.existingTypeSpecIds.contains(mappedTypeId)) {
                    byte[] copy = Arrays.copyOf(chunk, chunk.length);
                    copy[8] = (byte) mappedTypeId;
                    basePkg.childChunks.add(copy);
                    basePkg.existingTypeSpecIds.add(mappedTypeId);
                }
            } else if (cType == RES_TABLE_TYPE_TYPE && chunk.length >= 20) {
                int splitTypeId = chunk[8] & 0xFF;
                int mappedTypeId = typeIdMap.containsKey(splitTypeId) ? typeIdMap.get(splitTypeId) : splitTypeId;
                String configKey = buildTypeConfigKey(mappedTypeId, chunk);
                if (basePkg.existingConfigKeys.contains(configKey)) {
                    continue;
                }
                byte[] remapped = remapSplitTypeChunk(chunk, mappedTypeId, basePkg.keyPool, splitPkg.keyPool, baseGlobal, splitGlobal);
                if (remapped != null) {
                    int insertAt = findTypeInsertionIndex(basePkg.childChunks, mappedTypeId);
                    basePkg.childChunks.add(insertAt, remapped);
                    basePkg.existingConfigKeys.add(configKey);
                    merged++;
                }
            }
        }
        return merged;
    }

    private static int findTypeInsertionIndex(List<byte[]> chunks, int typeId) {
        int lastMatching = -1;
        for (int i = 0; i < chunks.size(); i++) {
            byte[] c = chunks.get(i);
            if (c.length < 12) continue;
            int t = ((c[1] & 0xFF) << 8) | (c[0] & 0xFF);
            if (t == RES_TABLE_TYPE_SPEC_TYPE || t == RES_TABLE_TYPE_TYPE) {
                if ((c[8] & 0xFF) == typeId) {
                    lastMatching = i;
                }
            }
        }
        return (lastMatching >= 0) ? (lastMatching + 1) : chunks.size();
    }

    private static byte[] remapSplitTypeChunk(
            byte[] rawChunk,
            int mappedTypeId,
            ParsedStringPool baseKeys,
            ParsedStringPool splitKeys,
            ParsedStringPool baseGlobal,
            ParsedStringPool splitGlobal
    ) {
        byte[] out = Arrays.copyOf(rawChunk, rawChunk.length);
        ByteBuffer buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        int headerSize = buf.getShort(2) & 0xFFFF;
        int chunkSize = buf.getInt(4);
        if (headerSize < 20 || chunkSize > out.length) return null;

        out[8] = (byte) mappedTypeId;
        int flags = out[9] & 0xFF;
        int entryCount = buf.getInt(12);
        int entriesStart = buf.getInt(16);
        if (entriesStart < headerSize || entriesStart > chunkSize) return null;

        boolean isSparse = (flags & TYPE_FLAG_SPARSE) != 0;
        boolean isOffset16 = (flags & TYPE_FLAG_OFFSET16) != 0;
        int offsetsPos = headerSize;

        Set<Integer> visitedEntryOffsets = new HashSet<Integer>();
        for (int i = 0; i < entryCount; i++) {
            int entryRel = -1;
            if (isSparse) {
                if (offsetsPos + i * 4 + 4 > entriesStart) break;
                int rawOff16 = buf.getShort(offsetsPos + i * 4 + 2) & 0xFFFF;
                if (rawOff16 != 0xFFFF) {
                    entryRel = rawOff16 * 4;
                }
            } else if (isOffset16) {
                if (offsetsPos + i * 2 + 2 > entriesStart) break;
                int rawOff16 = buf.getShort(offsetsPos + i * 2) & 0xFFFF;
                if (rawOff16 != 0xFFFF) {
                    entryRel = rawOff16 * 4;
                }
            } else {
                if (offsetsPos + i * 4 + 4 > entriesStart) break;
                entryRel = buf.getInt(offsetsPos + i * 4);
            }

            if (entryRel < 0 || !visitedEntryOffsets.add(entryRel)) continue;
            int ePos = entriesStart + entryRel;
            if (ePos + 8 > chunkSize) continue;

            int entryFlags = buf.getShort(ePos + 2) & 0xFFFF;
            if ((entryFlags & ENTRY_FLAG_COMPACT) != 0) {
                int splitKeyIdx = buf.getShort(ePos) & 0xFFFF;
                if (splitKeyIdx >= 0 && splitKeyIdx < splitKeys.strings.size()) {
                    String keyStr = splitKeys.strings.get(splitKeyIdx);
                    int baseKeyIdx = baseKeys.internAppending(keyStr);
                    if (baseKeyIdx <= 0xFFFF) {
                        buf.putShort(ePos, (short) baseKeyIdx);
                    }
                }
                int dataType = (entryFlags >>> 8) & 0xFF;
                if (dataType == TYPE_STRING) {
                    int sGlobalIdx = buf.getInt(ePos + 4);
                    if (sGlobalIdx >= 0 && sGlobalIdx < splitGlobal.strings.size()) {
                        int bGlobalIdx = baseGlobal.internAppending(splitGlobal.strings.get(sGlobalIdx));
                        buf.putInt(ePos + 4, bGlobalIdx);
                    }
                }
                continue;
            }

            int entrySize = buf.getShort(ePos) & 0xFFFF;
            int splitKeyIdx = buf.getInt(ePos + 4);
            if (splitKeyIdx >= 0 && splitKeyIdx < splitKeys.strings.size()) {
                String keyStr = splitKeys.strings.get(splitKeyIdx);
                int baseKeyIdx = baseKeys.internAppending(keyStr);
                buf.putInt(ePos + 4, baseKeyIdx);
            }

            if ((entryFlags & ENTRY_FLAG_COMPLEX) == 0) {
                int vPos = ePos + entrySize;
                if (vPos + 8 <= chunkSize && (out[vPos + 3] & 0xFF) == TYPE_STRING) {
                    int sGlobalIdx = buf.getInt(vPos + 4);
                    if (sGlobalIdx >= 0 && sGlobalIdx < splitGlobal.strings.size()) {
                        int bGlobalIdx = baseGlobal.internAppending(splitGlobal.strings.get(sGlobalIdx));
                        buf.putInt(vPos + 4, bGlobalIdx);
                    }
                }
            } else if (ePos + 16 <= chunkSize && entrySize >= 16) {
                int mapCount = buf.getInt(ePos + 12);
                int mapStart = ePos + entrySize;
                for (int m = 0; m < mapCount; m++) {
                    int mPos = mapStart + m * 12;
                    if (mPos + 12 > chunkSize) break;
                    int vPos = mPos + 4;
                    if ((out[vPos + 3] & 0xFF) == TYPE_STRING) {
                        int sGlobalIdx = buf.getInt(vPos + 4);
                        if (sGlobalIdx >= 0 && sGlobalIdx < splitGlobal.strings.size()) {
                            int bGlobalIdx = baseGlobal.internAppending(splitGlobal.strings.get(sGlobalIdx));
                            buf.putInt(vPos + 4, bGlobalIdx);
                        }
                    }
                }
            }
        }
        return out;
    }

    private static String lookupEntryInTypeChunk(
            byte[] arscBytes,
            int chunkOffset,
            int chunkSize,
            int entryIndexWanted,
            ParsedStringPool globalPool,
            ParsedStringPool typePool,
            ParsedStringPool keyPool,
            int typeIdWanted
    ) {
        ByteBuffer buf = ByteBuffer.wrap(arscBytes).order(ByteOrder.LITTLE_ENDIAN);
        int headerSize = buf.getShort(chunkOffset + 2) & 0xFFFF;
        int flags = arscBytes[chunkOffset + 9] & 0xFF;
        int entryCount = buf.getInt(chunkOffset + 12);
        int entriesStart = buf.getInt(chunkOffset + 16);
        if (entriesStart < headerSize || entriesStart > chunkSize) return null;

        boolean isSparse = (flags & TYPE_FLAG_SPARSE) != 0;
        boolean isOffset16 = (flags & TYPE_FLAG_OFFSET16) != 0;
        int offsetsPos = chunkOffset + headerSize;
        int entryRel = -1;
        if (isSparse) {
            for (int i = 0; i < entryCount; i++) {
                if (offsetsPos + i * 4 + 4 > chunkOffset + entriesStart) break;
                int idx = buf.getShort(offsetsPos + i * 4) & 0xFFFF;
                if (idx == entryIndexWanted) {
                    int off16 = buf.getShort(offsetsPos + i * 4 + 2) & 0xFFFF;
                    if (off16 != 0xFFFF) entryRel = off16 * 4;
                    break;
                }
            }
        } else if (entryIndexWanted < entryCount) {
            if (isOffset16) {
                if (offsetsPos + entryIndexWanted * 2 + 2 <= chunkOffset + entriesStart) {
                    int off16 = buf.getShort(offsetsPos + entryIndexWanted * 2) & 0xFFFF;
                    if (off16 != 0xFFFF) entryRel = off16 * 4;
                }
            } else if (offsetsPos + entryIndexWanted * 4 + 4 <= chunkOffset + entriesStart) {
                entryRel = buf.getInt(offsetsPos + entryIndexWanted * 4);
            }
        }
        if (entryRel < 0) return null;

        int ePos = chunkOffset + entriesStart + entryRel;
        if (ePos + 8 > chunkOffset + chunkSize) return null;
        int entryFlags = buf.getShort(ePos + 2) & 0xFFFF;
        int keyIdx;
        if ((entryFlags & ENTRY_FLAG_COMPACT) != 0) {
            keyIdx = buf.getShort(ePos) & 0xFFFF;
            int dataType = (entryFlags >>> 8) & 0xFF;
            if (dataType == TYPE_STRING && globalPool != null) {
                int strIdx = buf.getInt(ePos + 4);
                if (strIdx >= 0 && strIdx < globalPool.strings.size()) {
                    return globalPool.strings.get(strIdx);
                }
            }
        } else {
            int entrySize = buf.getShort(ePos) & 0xFFFF;
            keyIdx = buf.getInt(ePos + 4);
            if ((entryFlags & ENTRY_FLAG_COMPLEX) == 0 && ePos + entrySize + 8 <= chunkOffset + chunkSize) {
                int vPos = ePos + entrySize;
                if ((arscBytes[vPos + 3] & 0xFF) == TYPE_STRING && globalPool != null) {
                    int strIdx = buf.getInt(vPos + 4);
                    if (strIdx >= 0 && strIdx < globalPool.strings.size()) {
                        return globalPool.strings.get(strIdx);
                    }
                }
            }
        }
        if (typePool != null && keyPool != null &&
                typeIdWanted - 1 >= 0 && typeIdWanted - 1 < typePool.strings.size() &&
                keyIdx >= 0 && keyIdx < keyPool.strings.size()) {
            return typePool.strings.get(typeIdWanted - 1) + "/" + keyPool.strings.get(keyIdx);
        }
        return null;
    }

    private static ParsedPackage parsePackage(byte[] bytes, int pkgOffset, int pkgSize) {
        if (pkgSize < 284) return null;
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int pkgHeaderSize = buf.getShort(pkgOffset + 2) & 0xFFFF;
        if (pkgHeaderSize < 284 || pkgHeaderSize > pkgSize) return null;

        ParsedPackage pkg = new ParsedPackage();
        pkg.packageId = buf.getInt(pkgOffset + 8);
        int typeStringsRel = buf.getInt(pkgOffset + 268);
        int keyStringsRel = buf.getInt(pkgOffset + 276);
        int headerPrefixEnd = Math.min(pkgSize, Math.max(pkgHeaderSize, typeStringsRel > 0 ? typeStringsRel : pkgHeaderSize));
        pkg.headerPrefix = Arrays.copyOfRange(bytes, pkgOffset, pkgOffset + headerPrefixEnd);

        int off = pkgOffset + pkgHeaderSize;
        int end = pkgOffset + pkgSize;
        while (off + 8 <= end) {
            int subType = buf.getShort(off) & 0xFFFF;
            int subSize = buf.getInt(off + 4);
            if (subSize < 8 || off + subSize > end) break;
            int rel = off - pkgOffset;
            if (subType == RES_STRING_POOL_TYPE) {
                if (rel == typeStringsRel) {
                    pkg.typePool = parseStringPool(bytes, off, subSize);
                } else if (rel == keyStringsRel) {
                    pkg.keyPool = parseStringPool(bytes, off, subSize);
                } else {
                    pkg.childChunks.add(Arrays.copyOfRange(bytes, off, off + subSize));
                }
            } else {
                byte[] chunkCopy = Arrays.copyOfRange(bytes, off, off + subSize);
                pkg.childChunks.add(chunkCopy);
                if (subType == RES_TABLE_TYPE_SPEC_TYPE && chunkCopy.length >= 12) {
                    pkg.existingTypeSpecIds.add(chunkCopy[8] & 0xFF);
                } else if (subType == RES_TABLE_TYPE_TYPE && chunkCopy.length >= 20) {
                    int tId = chunkCopy[8] & 0xFF;
                    pkg.existingConfigKeys.add(buildTypeConfigKey(tId, chunkCopy));
                }
            }
            off += subSize;
        }
        return pkg;
    }

    private static byte[] serializePackage(ParsedPackage pkg) {
        byte[] typePoolBytes = pkg.typePool != null ? pkg.typePool.serialize() : new byte[0];
        byte[] keyPoolBytes = pkg.keyPool != null ? pkg.keyPool.serialize() : new byte[0];
        int childrenSize = 0;
        for (byte[] c : pkg.childChunks) childrenSize += c.length;

        int typeStringsOffset = pkg.headerPrefix.length;
        int keyStringsOffset = typeStringsOffset + typePoolBytes.length;
        int totalSize = keyStringsOffset + keyPoolBytes.length + childrenSize;

        ByteBuffer out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        out.put(pkg.headerPrefix);
        out.putInt(4, totalSize);
        if (pkg.typePool != null) {
            out.putInt(268, typeStringsOffset);
            out.putInt(272, pkg.typePool.strings.size());
        }
        if (pkg.keyPool != null) {
            out.putInt(276, keyStringsOffset);
            out.putInt(280, pkg.keyPool.strings.size());
        }
        out.position(typeStringsOffset);
        out.put(typePoolBytes);
        out.put(keyPoolBytes);
        for (byte[] c : pkg.childChunks) out.put(c);
        return out.array();
    }

    private static String buildTypeConfigKey(int typeId, byte[] typeChunk) {
        ByteBuffer buf = ByteBuffer.wrap(typeChunk).order(ByteOrder.LITTLE_ENDIAN);
        int cfgSize = Math.min(Math.max(0, buf.getInt(20)), Math.max(0, typeChunk.length - 20));
        StringBuilder sb = new StringBuilder(16 + cfgSize * 2);
        sb.append(typeId).append(':');
        for (int i = 0; i < cfgSize; i++) {
            sb.append(String.format(Locale.US, "%02x", typeChunk[20 + i] & 0xFF));
        }
        return sb.toString();
    }

    private static ParsedPackage findPackageById(List<ParsedPackage> pkgs, int pkgId) {
        for (ParsedPackage p : pkgs) {
            if (p.packageId == pkgId) return p;
        }
        return null;
    }

    private static ParsedStringPool parseStringPool(byte[] bytes, int chunkOffset, int chunkSize) {
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        ParsedStringPool pool = new ParsedStringPool();
        pool.rawBytes = Arrays.copyOfRange(bytes, chunkOffset, chunkOffset + chunkSize);
        int stringCount = Math.max(0, buf.getInt(chunkOffset + 8));
        pool.styleCount = Math.max(0, buf.getInt(chunkOffset + 12));
        pool.flags = buf.getInt(chunkOffset + 16);
        int stringsStart = buf.getInt(chunkOffset + 20);
        int stylesStart = buf.getInt(chunkOffset + 24);
        boolean isUtf8 = (pool.flags & FLAG_UTF8) != 0;

        int offsetsStart = chunkOffset + 28;
        int absStringsStart = chunkOffset + stringsStart;
        for (int i = 0; i < stringCount; i++) {
            if (offsetsStart + i * 4 + 4 > chunkOffset + chunkSize) break;
            int off = absStringsStart + buf.getInt(offsetsStart + i * 4);
            String s = decodeStringAt(bytes, off, isUtf8);
            pool.strings.add(s);
            if (!pool.lookup.containsKey(s)) {
                pool.lookup.put(s, i);
            }
        }

        if (pool.styleCount > 0 && stylesStart > 0 && stylesStart <= chunkSize) {
            int styleOffsetsStart = offsetsStart + stringCount * 4;
            int styleOffsetsLen = pool.styleCount * 4;
            int styleDataLen = chunkSize - stylesStart;
            if (styleOffsetsStart + styleOffsetsLen <= chunkOffset + chunkSize && styleDataLen >= 0) {
                ByteArrayOutputStream ss = new ByteArrayOutputStream(styleOffsetsLen + styleDataLen);
                ss.write(bytes, styleOffsetsStart, styleOffsetsLen);
                ss.write(bytes, chunkOffset + stylesStart, styleDataLen);
                pool.rawStylesSection = ss.toByteArray();
            }
        }
        return pool;
    }

    private static String decodeStringAt(byte[] bytes, int off, boolean isUtf8) {
        if (off < 0 || off >= bytes.length) return "";
        if (isUtf8) {
            int pos = off;
            int u16 = bytes[pos] & 0xFF;
            pos += ((u16 & 0x80) != 0) ? 2 : 1;
            if (pos >= bytes.length) return "";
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
                return new String(bytes, pos, len, StandardCharsets.UTF_8);
            }
            return "";
        } else {
            if (off + 2 > bytes.length) return "";
            ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            int len = buf.getShort(off) & 0xFFFF;
            if ((len & 0x8000) != 0 && off + 4 <= bytes.length) {
                int high = len & 0x7FFF;
                int low = buf.getShort(off + 2) & 0xFFFF;
                len = (high << 16) | low;
                int start = off + 4;
                if (start + len * 2 <= bytes.length) {
                    return new String(bytes, start, len * 2, StandardCharsets.UTF_16LE);
                }
                return "";
            } else {
                int start = off + 2;
                if (start + len * 2 <= bytes.length) {
                    return new String(bytes, start, len * 2, StandardCharsets.UTF_16LE);
                }
                return "";
            }
        }
    }

    private static void writeUtf8Length(ByteArrayOutputStream out, int len) {
        if (len >= 0x80) {
            out.write(((len >>> 8) & 0x7F) | 0x80);
            out.write(len & 0xFF);
        } else {
            out.write(len & 0x7F);
        }
    }
}
