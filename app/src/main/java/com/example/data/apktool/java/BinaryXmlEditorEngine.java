package com.example.data.apktool.java;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java Binary AndroidManifest.xml / Binary AXML (0x0003) editor.
 * Supports inspecting and modifying:
 * - package name, app label, versionName, versionCode
 * - minSdkVersion, targetSdkVersion, installLocation
 * - debuggable, allowBackup, usesCleartextTraffic
 * - Android TV Leanback adaptation (uses-feature + LEANBACK_LAUNCHER)
 * - uses-permission add/remove
 * - provider authorities rewriting for APK Cloning
 * - DocumentsProvider declaration injection/removal for storage workflows
 * - batch string-pool find & replace / translation across any binary AXML file.
 */
public final class BinaryXmlEditorEngine {

    private static final int CHUNK_AXML_FILE = 0x0003;
    private static final int CHUNK_STRING_POOL = 0x0001;
    private static final int CHUNK_RESOURCE_IDS = 0x0180;
    private static final int CHUNK_START_NS = 0x0100;
    private static final int CHUNK_END_NS = 0x0101;
    private static final int CHUNK_START_TAG = 0x0102;
    private static final int CHUNK_END_TAG = 0x0103;
    private static final int CHUNK_TEXT = 0x0104;

    private static final int TYPE_REFERENCE = 0x01;
    private static final int TYPE_STRING = 0x03;
    private static final int TYPE_INT_DEC = 0x10;
    private static final int TYPE_INT_BOOLEAN = 0x12;

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private static final Map<String, Integer> ANDROID_ATTR_RES_IDS = new LinkedHashMap<String, Integer>();
    static {
        ANDROID_ATTR_RES_IDS.put("theme", 0x01010000);
        ANDROID_ATTR_RES_IDS.put("label", 0x01010001);
        ANDROID_ATTR_RES_IDS.put("icon", 0x01010002);
        ANDROID_ATTR_RES_IDS.put("name", 0x01010003);
        ANDROID_ATTR_RES_IDS.put("debuggable", 0x0101000f);
        ANDROID_ATTR_RES_IDS.put("exported", 0x01010010);
        ANDROID_ATTR_RES_IDS.put("authorities", 0x01010018);
        ANDROID_ATTR_RES_IDS.put("grantUriPermissions", 0x0101001b);
        ANDROID_ATTR_RES_IDS.put("screenOrientation", 0x0101001e);
        ANDROID_ATTR_RES_IDS.put("configChanges", 0x0101001f);
        ANDROID_ATTR_RES_IDS.put("minSdkVersion", 0x0101020c);
        ANDROID_ATTR_RES_IDS.put("versionCode", 0x0101021b);
        ANDROID_ATTR_RES_IDS.put("versionName", 0x0101021c);
        ANDROID_ATTR_RES_IDS.put("targetSdkVersion", 0x01010270);
        ANDROID_ATTR_RES_IDS.put("allowBackup", 0x01010280);
        ANDROID_ATTR_RES_IDS.put("required", 0x0101028e);
        ANDROID_ATTR_RES_IDS.put("installLocation", 0x010102b7);
        ANDROID_ATTR_RES_IDS.put("banner", 0x010103f2);
        ANDROID_ATTR_RES_IDS.put("usesCleartextTraffic", 0x010104ec);
    }

    private BinaryXmlEditorEngine() {
    }

    public static final class QuickEditInfo {
        public final String appName;
        public final String packageName;
        public final String versionName;
        public final long versionCode;
        public final int minSdk;
        public final int targetSdk;
        public final int installLocation; // -1 unset, 0 auto, 1 internalOnly, 2 preferExternal
        public final boolean debuggable;
        public final boolean allowBackup;
        public final boolean usesCleartextTraffic;
        public final boolean androidTvAdapted;
        public final boolean hasDocumentsProvider;
        public final List<String> permissions;
        public final List<String> providerAuthorities;

        public QuickEditInfo(
                String appName,
                String packageName,
                String versionName,
                long versionCode,
                int minSdk,
                int targetSdk,
                int installLocation,
                boolean debuggable,
                boolean allowBackup,
                boolean usesCleartextTraffic,
                boolean androidTvAdapted,
                boolean hasDocumentsProvider,
                List<String> permissions,
                List<String> providerAuthorities
        ) {
            this.appName = appName;
            this.packageName = packageName;
            this.versionName = versionName;
            this.versionCode = versionCode;
            this.minSdk = minSdk;
            this.targetSdk = targetSdk;
            this.installLocation = installLocation;
            this.debuggable = debuggable;
            this.allowBackup = allowBackup;
            this.usesCleartextTraffic = usesCleartextTraffic;
            this.androidTvAdapted = androidTvAdapted;
            this.hasDocumentsProvider = hasDocumentsProvider;
            this.permissions = permissions;
            this.providerAuthorities = providerAuthorities;
        }
    }

    public static final class QuickEditSpec {
        public String appName;
        public String packageName;
        public String versionName;
        public Long versionCode;
        public Integer minSdk;
        public Integer targetSdk;
        public Integer installLocation; // null = preserve, -1 = remove, 0/1/2 = set
        public Boolean debuggable;
        public Boolean allowBackup;
        public Boolean usesCleartextTraffic;
        public Boolean androidTvAdapted;
        public Boolean enableDocumentsProvider;
        public Boolean updateIconReference; // optional drawable/mipmap override
        public String iconResHexRef; // optional "@0x7f..."
        public List<String> permissionsToSet; // if non-null, replaces <uses-permission> list
        public boolean rewriteAuthoritiesForClone;
        public String originalPackageName;
    }

    private static final class RawAttr {
        int nsIdx;
        int nameIdx;
        int rawValueIdx;
        int valueType;
        int valueData;
    }

    private static final class RawChunk {
        int type;
        int lineNumber;
        int commentIdx;
        int nsIdx;
        int nameIdx;
        int attrStart;
        int attrSize;
        int idIdx;
        int classIdx;
        int styleIdx;
        List<RawAttr> attrs = new ArrayList<RawAttr>();
        byte[] rawExtraBytes; // for TEXT or unknown chunks
    }

    private static final class ParsedAxml {
        List<String> strings = new ArrayList<String>();
        List<Integer> resIds = new ArrayList<Integer>();
        List<RawChunk> bodyChunks = new ArrayList<RawChunk>();
    }

    public static QuickEditInfo inspectManifestQuickEdit(byte[] rawManifest) throws ApkToolDiagnosticException {
        ParsedAxml axml = parse(rawManifest);
        String appName = "";
        String pkg = "";
        String verName = "1.0.0";
        long verCode = 1L;
        int minSdk = 24;
        int targetSdk = 36;
        int installLoc = -1;
        boolean debuggable = false;
        boolean allowBackup = false;
        boolean cleartext = false;
        boolean hasLeanbackFeature = false;
        boolean hasLeanbackCat = false;
        boolean hasDocsProvider = false;
        Set<String> perms = new LinkedHashSet<String>();
        Set<String> auths = new LinkedHashSet<String>();

        for (RawChunk c : axml.bodyChunks) {
            if (c.type != CHUNK_START_TAG) continue;
            String tag = str(axml.strings, c.nameIdx);
            if ("manifest".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    String an = str(axml.strings, a.nameIdx);
                    if ("package".equals(an)) pkg = attrAsString(axml.strings, a);
                    else if ("versionName".equals(an)) verName = attrAsString(axml.strings, a);
                    else if ("versionCode".equals(an)) verCode = attrAsLong(axml.strings, a, 1L);
                    else if ("installLocation".equals(an)) installLoc = (int) attrAsLong(axml.strings, a, -1L);
                }
            } else if ("uses-sdk".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    String an = str(axml.strings, a.nameIdx);
                    if ("minSdkVersion".equals(an)) minSdk = (int) attrAsLong(axml.strings, a, minSdk);
                    else if ("targetSdkVersion".equals(an)) targetSdk = (int) attrAsLong(axml.strings, a, targetSdk);
                }
            } else if ("application".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    String an = str(axml.strings, a.nameIdx);
                    if ("label".equals(an)) {
                        String val = attrAsString(axml.strings, a);
                        if (!val.isEmpty()) appName = val;
                    } else if ("debuggable".equals(an)) {
                        debuggable = attrAsBool(a, false);
                    } else if ("allowBackup".equals(an)) {
                        allowBackup = attrAsBool(a, false);
                    } else if ("usesCleartextTraffic".equals(an)) {
                        cleartext = attrAsBool(a, false);
                    }
                }
            } else if ("uses-permission".equals(tag) || "uses-permission-sdk-23".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    if ("name".equals(str(axml.strings, a.nameIdx))) {
                        String p = attrAsString(axml.strings, a);
                        if (!p.isEmpty()) perms.add(p);
                    }
                }
            } else if ("uses-feature".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    if ("name".equals(str(axml.strings, a.nameIdx)) &&
                            "android.software.leanback".equals(attrAsString(axml.strings, a))) {
                        hasLeanbackFeature = true;
                    }
                }
            } else if ("category".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    if ("name".equals(str(axml.strings, a.nameIdx)) &&
                            "android.intent.category.LEANBACK_LAUNCHER".equals(attrAsString(axml.strings, a))) {
                        hasLeanbackCat = true;
                    }
                }
            } else if ("provider".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    String an = str(axml.strings, a.nameIdx);
                    if ("authorities".equals(an)) {
                        String val = attrAsString(axml.strings, a);
                        if (!val.isEmpty()) auths.add(val);
                    } else if ("name".equals(an)) {
                        String val = attrAsString(axml.strings, a);
                        if (val.contains("DocumentsProvider") || val.contains("TkDocumentsProvider")) {
                            hasDocsProvider = true;
                        }
                    }
                }
            }
        }

        return new QuickEditInfo(
                appName,
                pkg,
                verName,
                verCode,
                minSdk,
                targetSdk,
                installLoc,
                debuggable,
                allowBackup,
                cleartext,
                hasLeanbackFeature || hasLeanbackCat,
                hasDocsProvider,
                new ArrayList<String>(perms),
                new ArrayList<String>(auths)
        );
    }

    public static byte[] applyQuickEdit(byte[] rawManifest, QuickEditSpec spec) throws ApkToolDiagnosticException {
        ParsedAxml axml = parse(rawManifest);
        int androidNsIdx = internStringWithRes(axml, ANDROID_NS, null);

        String oldPkg = spec.originalPackageName;
        if (oldPkg == null || oldPkg.isEmpty()) {
            oldPkg = findManifestPackage(axml);
        }
        String targetPkg = (spec.packageName != null && !spec.packageName.trim().isEmpty())
                ? spec.packageName.trim()
                : oldPkg;

        boolean sawUsesSdk = false;
        boolean sawLeanbackFeature = false;
        boolean sawDocsProvider = false;
        int manifestStartIdx = -1;
        int applicationStartIdx = -1;
        int applicationEndIdx = -1;
        int appDepth = 0;

        // First pass: update existing manifest, uses-sdk, application, providers
        for (int idx = 0; idx < axml.bodyChunks.size(); idx++) {
            RawChunk c = axml.bodyChunks.get(idx);
            if (c.type == CHUNK_START_TAG) {
                String tag = str(axml.strings, c.nameIdx);
                if ("manifest".equals(tag)) {
                    manifestStartIdx = idx;
                    if (spec.packageName != null && !spec.packageName.trim().isEmpty()) {
                        setStringAttr(axml, c, -1, "package", spec.packageName.trim(), null);
                    }
                    if (spec.versionName != null && !spec.versionName.trim().isEmpty()) {
                        setStringAttr(axml, c, androidNsIdx, "versionName", spec.versionName.trim(), 0x0101021c);
                    }
                    if (spec.versionCode != null && spec.versionCode > 0L) {
                        setIntAttr(axml, c, androidNsIdx, "versionCode", spec.versionCode.intValue(), 0x0101021b);
                    }
                    if (spec.installLocation != null) {
                        if (spec.installLocation < 0) {
                            removeAttr(axml, c, "installLocation");
                        } else {
                            setIntAttr(axml, c, androidNsIdx, "installLocation", spec.installLocation, 0x010102b7);
                        }
                    }
                } else if ("uses-sdk".equals(tag)) {
                    sawUsesSdk = true;
                    if (spec.minSdk != null && spec.minSdk > 0) {
                        setIntAttr(axml, c, androidNsIdx, "minSdkVersion", spec.minSdk, 0x0101020c);
                    }
                    if (spec.targetSdk != null && spec.targetSdk > 0) {
                        setIntAttr(axml, c, androidNsIdx, "targetSdkVersion", spec.targetSdk, 0x01010270);
                    }
                } else if ("application".equals(tag)) {
                    applicationStartIdx = idx;
                    appDepth = 1;
                    if (spec.appName != null && !spec.appName.trim().isEmpty()) {
                        setStringAttr(axml, c, androidNsIdx, "label", spec.appName.trim(), 0x01010001);
                    }
                    if (spec.debuggable != null) {
                        setBoolAttr(axml, c, androidNsIdx, "debuggable", spec.debuggable, 0x0101000f);
                    }
                    if (spec.allowBackup != null) {
                        setBoolAttr(axml, c, androidNsIdx, "allowBackup", spec.allowBackup, 0x01010280);
                    }
                    if (spec.usesCleartextTraffic != null) {
                        setBoolAttr(axml, c, androidNsIdx, "usesCleartextTraffic", spec.usesCleartextTraffic, 0x010104ec);
                    }
                    if (Boolean.TRUE.equals(spec.updateIconReference) && spec.iconResHexRef != null) {
                        setRefAttrHex(axml, c, androidNsIdx, "icon", spec.iconResHexRef, 0x01010002);
                    }
                } else {
                    if (applicationStartIdx >= 0 && applicationEndIdx < 0) {
                        appDepth++;
                    }
                    if ("uses-feature".equals(tag)) {
                        for (RawAttr a : c.attrs) {
                            if ("name".equals(str(axml.strings, a.nameIdx)) &&
                                    "android.software.leanback".equals(attrAsString(axml.strings, a))) {
                                sawLeanbackFeature = true;
                            }
                        }
                    } else if ("provider".equals(tag)) {
                        for (RawAttr a : c.attrs) {
                            String an = str(axml.strings, a.nameIdx);
                            if ("name".equals(an) && attrAsString(axml.strings, a).contains("DocumentsProvider")) {
                                sawDocsProvider = true;
                            }
                            if ("authorities".equals(an) && spec.rewriteAuthoritiesForClone &&
                                    oldPkg != null && !oldPkg.isEmpty() && !oldPkg.equals(targetPkg)) {
                                String curAuth = attrAsString(axml.strings, a);
                                String nextAuth;
                                if (curAuth.contains(oldPkg)) {
                                    nextAuth = curAuth.replace(oldPkg, targetPkg);
                                } else {
                                    nextAuth = targetPkg + "." + curAuth;
                                }
                                int strIdx = internStringWithRes(axml, nextAuth, null);
                                a.rawValueIdx = strIdx;
                                a.valueType = TYPE_STRING;
                                a.valueData = strIdx;
                            }
                        }
                    }
                }
            } else if (c.type == CHUNK_END_TAG) {
                String tag = str(axml.strings, c.nameIdx);
                if (applicationStartIdx >= 0 && applicationEndIdx < 0) {
                    if ("application".equals(tag) || appDepth <= 1) {
                        applicationEndIdx = idx;
                    }
                    appDepth--;
                }
            }
        }

        // Handle <uses-permission> list replacement if provided
        if (spec.permissionsToSet != null) {
            removeTagBlocks(axml, "uses-permission");
            removeTagBlocks(axml, "uses-permission-sdk-23");
            int insertPos = findInsertionIndexAfterManifest(axml);
            for (String perm : spec.permissionsToSet) {
                if (perm == null || perm.trim().isEmpty()) continue;
                RawChunk start = createStartTag(axml, "uses-permission", 2);
                setStringAttr(axml, start, androidNsIdx, "name", perm.trim(), 0x01010003);
                RawChunk end = createEndTag(axml, "uses-permission", 2);
                axml.bodyChunks.add(insertPos++, start);
                axml.bodyChunks.add(insertPos++, end);
            }
        }

        // Insert <uses-sdk> if missing and requested
        if (!sawUsesSdk && (spec.minSdk != null || spec.targetSdk != null)) {
            int insertPos = findInsertionIndexAfterManifest(axml);
            RawChunk start = createStartTag(axml, "uses-sdk", 2);
            if (spec.minSdk != null && spec.minSdk > 0) {
                setIntAttr(axml, start, androidNsIdx, "minSdkVersion", spec.minSdk, 0x0101020c);
            }
            if (spec.targetSdk != null && spec.targetSdk > 0) {
                setIntAttr(axml, start, androidNsIdx, "targetSdkVersion", spec.targetSdk, 0x01010270);
            }
            RawChunk end = createEndTag(axml, "uses-sdk", 2);
            axml.bodyChunks.add(insertPos, end);
            axml.bodyChunks.add(insertPos, start);
        }

        // Handle Android TV Leanback adaptation
        if (spec.androidTvAdapted != null) {
            if (spec.androidTvAdapted && !sawLeanbackFeature) {
                int insertPos = findInsertionIndexAfterManifest(axml);
                RawChunk start = createStartTag(axml, "uses-feature", 2);
                setStringAttr(axml, start, androidNsIdx, "name", "android.software.leanback", 0x01010003);
                setBoolAttr(axml, start, androidNsIdx, "required", false, 0x0101028e);
                RawChunk end = createEndTag(axml, "uses-feature", 2);
                axml.bodyChunks.add(insertPos, end);
                axml.bodyChunks.add(insertPos, start);
            } else if (!spec.androidTvAdapted && sawLeanbackFeature) {
                removeConditionalTagBlocks(axml, "uses-feature", "name", "android.software.leanback");
            }
        }

        // Handle DocumentsProvider toggle if requested
        if (spec.enableDocumentsProvider != null) {
            if (spec.enableDocumentsProvider && !sawDocsProvider) {
                int appEnd = findTagEndIndex(axml, "application");
                if (appEnd > 0) {
                    String authPkg = (targetPkg != null && !targetPkg.isEmpty()) ? targetPkg : "com.tkstudio.app";
                    RawChunk pStart = createStartTag(axml, "provider", 50);
                    setStringAttr(axml, pStart, androidNsIdx, "name", authPkg + ".TkDocumentsProvider", 0x01010003);
                    setStringAttr(axml, pStart, androidNsIdx, "authorities", authPkg + ".documents", 0x01010018);
                    setBoolAttr(axml, pStart, androidNsIdx, "exported", true, 0x01010010);
                    setBoolAttr(axml, pStart, androidNsIdx, "grantUriPermissions", true, 0x0101001b);
                    RawChunk pEnd = createEndTag(axml, "provider", 50);
                    axml.bodyChunks.add(appEnd, pEnd);
                    axml.bodyChunks.add(appEnd, pStart);
                }
            } else if (!spec.enableDocumentsProvider && sawDocsProvider) {
                removeConditionalTagBlocks(axml, "provider", "name", "TkDocumentsProvider");
            }
        }

        if (manifestStartIdx < 0 && axml.bodyChunks.isEmpty()) {
            throw new ApkToolDiagnosticException(
                    "Manifest Patch",
                    "AndroidManifest.xml",
                    "No valid <manifest> tag found in AndroidManifest.xml.",
                    "Binary AXML stream lacks a manifest start element.",
                    "Ensure the input file is a valid compiled APK."
            );
        }

        return serialize(axml);
    }

    public static List<String> extractStringPool(byte[] rawAxml) throws ApkToolDiagnosticException {
        ParsedAxml axml = parse(rawAxml);
        return new ArrayList<String>(axml.strings);
    }

    public static int batchReplaceStrings(
            byte[] rawAxml,
            Map<String, String> replacements,
            boolean exactMatch,
            ByteArrayOutputStream outBytes
    ) throws ApkToolDiagnosticException {
        ParsedAxml axml = parse(rawAxml);
        int changed = 0;
        for (int i = 0; i < axml.strings.size(); i++) {
            String cur = axml.strings.get(i);
            if (cur == null || cur.isEmpty()) continue;
            // Never corrupt XML tag names or android attribute keys when matching blindly
            if (ANDROID_ATTR_RES_IDS.containsKey(cur) || cur.startsWith("http://schemas.android.com/")) {
                continue;
            }
            String next = cur;
            for (Map.Entry<String, String> entry : replacements.entrySet()) {
                String find = entry.getKey();
                String rep = entry.getValue();
                if (find == null || find.isEmpty() || rep == null) continue;
                if (exactMatch) {
                    if (next.equals(find)) {
                        next = rep;
                    }
                } else if (next.contains(find)) {
                    next = next.replace(find, rep);
                }
            }
            if (!next.equals(cur)) {
                axml.strings.set(i, next);
                changed++;
            }
        }
        byte[] serialized = serialize(axml);
        outBytes.write(serialized, 0, serialized.length);
        return changed;
    }

    // --- Internal Binary AXML Parser & Serializer ---

    private static ParsedAxml parse(byte[] raw) throws ApkToolDiagnosticException {
        if (raw == null || raw.length < 16) {
            throw new ApkToolDiagnosticException(
                    "Binary AXML Parse",
                    "AXML Stream",
                    "Binary XML stream is empty or truncated.",
                    "Expected AXML header (>= 16 bytes).",
                    "Verify the APK entry is a compiled binary XML resource."
            );
        }
        ByteBuffer buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int fileType = buf.getShort(0) & 0xFFFF;
        if (fileType != CHUNK_AXML_FILE) {
            throw new ApkToolDiagnosticException(
                    "Binary AXML Parse",
                    "0x" + Integer.toHexString(fileType),
                    "File is not compiled Android Binary XML (expected 0x0003).",
                    "Plain-text XML or corrupted bytes encountered instead of binary AXML.",
                    "Select a compiled APK XML resource."
            );
        }
        int headerSize = buf.getShort(2) & 0xFFFF;
        if (headerSize < 8 || headerSize > raw.length) headerSize = 8;

        ParsedAxml axml = new ParsedAxml();
        int offset = headerSize;
        boolean parsedPool = false;

        while (offset + 8 <= raw.length) {
            int chunkType = buf.getShort(offset) & 0xFFFF;
            int chunkSize = buf.getInt(offset + 4);
            if (chunkSize < 8 || offset + chunkSize > raw.length) {
                throw new ApkToolDiagnosticException(
                        "Binary AXML Parse",
                        "offset " + offset,
                        "Corrupted binary XML chunk at offset " + offset + ".",
                        "Declared chunk size " + chunkSize + " exceeds buffer (" + raw.length + ").",
                        "Re-export the APK or restore from backup."
                );
            }
            if (chunkType == CHUNK_STRING_POOL && !parsedPool) {
                axml.strings = decodeStringPool(raw, offset);
                parsedPool = true;
            } else if (chunkType == CHUNK_RESOURCE_IDS) {
                int count = (chunkSize - 8) / 4;
                for (int i = 0; i < count; i++) {
                    axml.resIds.add(buf.getInt(offset + 8 + i * 4));
                }
            } else if (chunkType == CHUNK_START_NS || chunkType == CHUNK_END_NS) {
                RawChunk c = new RawChunk();
                c.type = chunkType;
                c.lineNumber = buf.getInt(offset + 8);
                c.commentIdx = buf.getInt(offset + 12);
                c.nsIdx = buf.getInt(offset + 16);
                c.nameIdx = buf.getInt(offset + 20);
                axml.bodyChunks.add(c);
            } else if (chunkType == CHUNK_START_TAG && chunkSize >= 36) {
                RawChunk c = new RawChunk();
                c.type = CHUNK_START_TAG;
                c.lineNumber = buf.getInt(offset + 8);
                c.commentIdx = buf.getInt(offset + 12);
                c.nsIdx = buf.getInt(offset + 16);
                c.nameIdx = buf.getInt(offset + 20);
                c.attrStart = buf.getShort(offset + 24) & 0xFFFF;
                c.attrSize = Math.max(20, buf.getShort(offset + 26) & 0xFFFF);
                int attrCount = buf.getShort(offset + 28) & 0xFFFF;
                c.idIdx = buf.getShort(offset + 30) & 0xFFFF;
                c.classIdx = buf.getShort(offset + 32) & 0xFFFF;
                c.styleIdx = buf.getShort(offset + 34) & 0xFFFF;
                int attrBase = offset + 16 + c.attrStart;
                for (int i = 0; i < attrCount; i++) {
                    int pos = attrBase + i * c.attrSize;
                    if (pos + 20 > offset + chunkSize) break;
                    RawAttr a = new RawAttr();
                    a.nsIdx = buf.getInt(pos);
                    a.nameIdx = buf.getInt(pos + 4);
                    a.rawValueIdx = buf.getInt(pos + 8);
                    a.valueType = raw[pos + 15] & 0xFF;
                    a.valueData = buf.getInt(pos + 16);
                    c.attrs.add(a);
                }
                axml.bodyChunks.add(c);
            } else if (chunkType == CHUNK_END_TAG && chunkSize >= 24) {
                RawChunk c = new RawChunk();
                c.type = CHUNK_END_TAG;
                c.lineNumber = buf.getInt(offset + 8);
                c.commentIdx = buf.getInt(offset + 12);
                c.nsIdx = buf.getInt(offset + 16);
                c.nameIdx = buf.getInt(offset + 20);
                axml.bodyChunks.add(c);
            } else {
                RawChunk c = new RawChunk();
                c.type = chunkType;
                c.rawExtraBytes = Arrays.copyOfRange(raw, offset, offset + chunkSize);
                axml.bodyChunks.add(c);
            }
            offset += chunkSize;
        }
        return axml;
    }

    private static byte[] serialize(ParsedAxml axml) {
        byte[] stringPoolChunk = encodeUtf16StringPool(axml.strings);
        ByteArrayOutputStream body = new ByteArrayOutputStream();

        if (!axml.resIds.isEmpty()) {
            int resSize = 8 + axml.resIds.size() * 4;
            ByteBuffer rb = ByteBuffer.allocate(resSize).order(ByteOrder.LITTLE_ENDIAN);
            rb.putShort((short) CHUNK_RESOURCE_IDS);
            rb.putShort((short) 8);
            rb.putInt(resSize);
            for (Integer id : axml.resIds) {
                rb.putInt(id == null ? 0 : id);
            }
            body.write(rb.array(), 0, resSize);
        }

        for (RawChunk c : axml.bodyChunks) {
            if (c.type == CHUNK_START_NS || c.type == CHUNK_END_NS || c.type == CHUNK_END_TAG) {
                ByteBuffer bb = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
                bb.putShort((short) c.type);
                bb.putShort((short) 16);
                bb.putInt(24);
                bb.putInt(c.lineNumber);
                bb.putInt(c.commentIdx);
                bb.putInt(c.nsIdx);
                bb.putInt(c.nameIdx);
                body.write(bb.array(), 0, 24);
            } else if (c.type == CHUNK_START_TAG) {
                int attrSize = 20;
                int chunkSize = 36 + c.attrs.size() * attrSize;
                ByteBuffer bb = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN);
                bb.putShort((short) CHUNK_START_TAG);
                bb.putShort((short) 16);
                bb.putInt(chunkSize);
                bb.putInt(c.lineNumber);
                bb.putInt(c.commentIdx);
                bb.putInt(c.nsIdx);
                bb.putInt(c.nameIdx);
                bb.putShort((short) 20);
                bb.putShort((short) attrSize);
                bb.putShort((short) c.attrs.size());
                bb.putShort((short) c.idIdx);
                bb.putShort((short) c.classIdx);
                bb.putShort((short) c.styleIdx);
                for (RawAttr a : c.attrs) {
                    bb.putInt(a.nsIdx);
                    bb.putInt(a.nameIdx);
                    bb.putInt(a.rawValueIdx);
                    bb.putShort((short) 8);
                    bb.put((byte) 0);
                    bb.put((byte) a.valueType);
                    bb.putInt(a.valueData);
                }
                body.write(bb.array(), 0, chunkSize);
            } else if (c.rawExtraBytes != null) {
                body.write(c.rawExtraBytes, 0, c.rawExtraBytes.length);
            }
        }

        byte[] bodyBytes = body.toByteArray();
        int totalSize = 8 + stringPoolChunk.length + bodyBytes.length;
        ByteBuffer out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort((short) CHUNK_AXML_FILE);
        out.putShort((short) 8);
        out.putInt(totalSize);
        out.put(stringPoolChunk);
        out.put(bodyBytes);
        return out.array();
    }

    private static int internStringWithRes(ParsedAxml axml, String value, Integer resId) {
        if (resId != null) {
            // Check if an existing resId entry matches
            for (int i = 0; i < axml.resIds.size() && i < axml.strings.size(); i++) {
                Integer existingId = axml.resIds.get(i);
                if (existingId != null && existingId.intValue() == resId.intValue()) {
                    if (!value.equals(axml.strings.get(i))) {
                        // Look for matching string or overwrite slot if needed; safer to append only if resIds doesn't overlap
                        break;
                    }
                    return i;
                }
            }
            for (int i = 0; i < axml.strings.size(); i++) {
                if (value.equals(axml.strings.get(i)) && i < axml.resIds.size() && axml.resIds.get(i) == resId.intValue()) {
                    return i;
                }
            }
            // Append into resIds range if resIds covers all strings so far, or expand resIds cleanly
            while (axml.resIds.size() < axml.strings.size()) {
                String existingStr = axml.strings.get(axml.resIds.size());
                Integer known = ANDROID_ATTR_RES_IDS.get(existingStr);
                axml.resIds.add(known != null ? known : 0);
            }
            int newIdx = axml.strings.size();
            axml.strings.add(value);
            axml.resIds.add(resId);
            return newIdx;
        }
        int existing = axml.strings.indexOf(value);
        if (existing >= 0) return existing;
        int idx = axml.strings.size();
        axml.strings.add(value);
        return idx;
    }

    private static String findManifestPackage(ParsedAxml axml) {
        for (RawChunk c : axml.bodyChunks) {
            if (c.type == CHUNK_START_TAG && "manifest".equals(str(axml.strings, c.nameIdx))) {
                for (RawAttr a : c.attrs) {
                    if ("package".equals(str(axml.strings, a.nameIdx))) {
                        return attrAsString(axml.strings, a);
                    }
                }
            }
        }
        return "";
    }

    private static void setStringAttr(ParsedAxml axml, RawChunk tag, int nsIdx, String attrName, String value, Integer resId) {
        int strIdx = internStringWithRes(axml, value, null);
        RawAttr existing = findAttr(axml.strings, tag, attrName);
        if (existing != null) {
            existing.rawValueIdx = strIdx;
            existing.valueType = TYPE_STRING;
            existing.valueData = strIdx;
            if (nsIdx >= 0 && existing.nsIdx < 0) existing.nsIdx = nsIdx;
            return;
        }
        RawAttr added = new RawAttr();
        added.nsIdx = nsIdx;
        added.nameIdx = internStringWithRes(axml, attrName, resId);
        added.rawValueIdx = strIdx;
        added.valueType = TYPE_STRING;
        added.valueData = strIdx;
        tag.attrs.add(added);
    }

    private static void setIntAttr(ParsedAxml axml, RawChunk tag, int nsIdx, String attrName, int intVal, Integer resId) {
        RawAttr existing = findAttr(axml.strings, tag, attrName);
        if (existing != null) {
            existing.rawValueIdx = -1;
            existing.valueType = TYPE_INT_DEC;
            existing.valueData = intVal;
            if (nsIdx >= 0 && existing.nsIdx < 0) existing.nsIdx = nsIdx;
            return;
        }
        RawAttr added = new RawAttr();
        added.nsIdx = nsIdx;
        added.nameIdx = internStringWithRes(axml, attrName, resId);
        added.rawValueIdx = -1;
        added.valueType = TYPE_INT_DEC;
        added.valueData = intVal;
        tag.attrs.add(added);
    }

    private static void setBoolAttr(ParsedAxml axml, RawChunk tag, int nsIdx, String attrName, boolean boolVal, Integer resId) {
        RawAttr existing = findAttr(axml.strings, tag, attrName);
        if (existing != null) {
            existing.rawValueIdx = -1;
            existing.valueType = TYPE_INT_BOOLEAN;
            existing.valueData = boolVal ? -1 : 0;
            if (nsIdx >= 0 && existing.nsIdx < 0) existing.nsIdx = nsIdx;
            return;
        }
        RawAttr added = new RawAttr();
        added.nsIdx = nsIdx;
        added.nameIdx = internStringWithRes(axml, attrName, resId);
        added.rawValueIdx = -1;
        added.valueType = TYPE_INT_BOOLEAN;
        added.valueData = boolVal ? -1 : 0;
        tag.attrs.add(added);
    }

    private static void setRefAttrHex(ParsedAxml axml, RawChunk tag, int nsIdx, String attrName, String hexRef, Integer resId) {
        int refInt;
        try {
            String clean = hexRef.trim().replace("@0x", "").replace("0x", "");
            refInt = (int) Long.parseLong(clean, 16);
        } catch (Exception ignored) {
            return;
        }
        RawAttr existing = findAttr(axml.strings, tag, attrName);
        if (existing != null) {
            existing.rawValueIdx = -1;
            existing.valueType = TYPE_REFERENCE;
            existing.valueData = refInt;
            return;
        }
        RawAttr added = new RawAttr();
        added.nsIdx = nsIdx;
        added.nameIdx = internStringWithRes(axml, attrName, resId);
        added.rawValueIdx = -1;
        added.valueType = TYPE_REFERENCE;
        added.valueData = refInt;
        tag.attrs.add(added);
    }

    private static void removeAttr(ParsedAxml axml, RawChunk tag, String attrName) {
        for (int i = tag.attrs.size() - 1; i >= 0; i--) {
            if (attrName.equals(str(axml.strings, tag.attrs.get(i).nameIdx))) {
                int removedOneBased = i + 1;
                if (tag.idIdx == removedOneBased) tag.idIdx = 0;
                else if (tag.idIdx > removedOneBased) tag.idIdx--;
                if (tag.classIdx == removedOneBased) tag.classIdx = 0;
                else if (tag.classIdx > removedOneBased) tag.classIdx--;
                if (tag.styleIdx == removedOneBased) tag.styleIdx = 0;
                else if (tag.styleIdx > removedOneBased) tag.styleIdx--;
                tag.attrs.remove(i);
            }
        }
    }

    private static RawAttr findAttr(List<String> strings, RawChunk tag, String attrName) {
        for (RawAttr a : tag.attrs) {
            if (attrName.equals(str(strings, a.nameIdx))) {
                return a;
            }
        }
        return null;
    }

    private static RawChunk createStartTag(ParsedAxml axml, String tagName, int line) {
        RawChunk c = new RawChunk();
        c.type = CHUNK_START_TAG;
        c.lineNumber = line;
        c.commentIdx = -1;
        c.nsIdx = -1;
        c.nameIdx = internStringWithRes(axml, tagName, null);
        c.attrStart = 20;
        c.attrSize = 20;
        return c;
    }

    private static RawChunk createEndTag(ParsedAxml axml, String tagName, int line) {
        RawChunk c = new RawChunk();
        c.type = CHUNK_END_TAG;
        c.lineNumber = line;
        c.commentIdx = -1;
        c.nsIdx = -1;
        c.nameIdx = internStringWithRes(axml, tagName, null);
        return c;
    }

    private static int findInsertionIndexAfterManifest(ParsedAxml axml) {
        for (int i = 0; i < axml.bodyChunks.size(); i++) {
            RawChunk c = axml.bodyChunks.get(i);
            if (c.type == CHUNK_START_TAG && "manifest".equals(str(axml.strings, c.nameIdx))) {
                return i + 1;
            }
        }
        return 0;
    }

    private static int findTagEndIndex(ParsedAxml axml, String targetTag) {
        for (int i = axml.bodyChunks.size() - 1; i >= 0; i--) {
            RawChunk c = axml.bodyChunks.get(i);
            if (c.type == CHUNK_END_TAG && targetTag.equals(str(axml.strings, c.nameIdx))) {
                return i;
            }
        }
        return -1;
    }

    private static void removeTagBlocks(ParsedAxml axml, String tagName) {
        boolean skipping = false;
        int depth = 0;
        List<RawChunk> kept = new ArrayList<RawChunk>(axml.bodyChunks.size());
        for (RawChunk c : axml.bodyChunks) {
            if (c.type == CHUNK_START_TAG && tagName.equals(str(axml.strings, c.nameIdx))) {
                if (!skipping) {
                    skipping = true;
                    depth = 1;
                } else {
                    depth++;
                }
                continue;
            }
            if (skipping) {
                if (c.type == CHUNK_START_TAG) depth++;
                else if (c.type == CHUNK_END_TAG) {
                    depth--;
                    if (depth <= 0) skipping = false;
                }
                continue;
            }
            kept.add(c);
        }
        axml.bodyChunks = kept;
    }

    private static void removeConditionalTagBlocks(ParsedAxml axml, String tagName, String attrName, String matchContains) {
        boolean skipping = false;
        int depth = 0;
        List<RawChunk> kept = new ArrayList<RawChunk>(axml.bodyChunks.size());
        for (RawChunk c : axml.bodyChunks) {
            if (!skipping && c.type == CHUNK_START_TAG && tagName.equals(str(axml.strings, c.nameIdx))) {
                RawAttr matchAttr = findAttr(axml.strings, c, attrName);
                if (matchAttr != null && attrAsString(axml.strings, matchAttr).contains(matchContains)) {
                    skipping = true;
                    depth = 1;
                    continue;
                }
            } else if (skipping) {
                if (c.type == CHUNK_START_TAG) depth++;
                else if (c.type == CHUNK_END_TAG) {
                    depth--;
                    if (depth <= 0) skipping = false;
                }
                continue;
            }
            kept.add(c);
        }
        axml.bodyChunks = kept;
    }

    private static String str(List<String> strings, int idx) {
        if (idx >= 0 && idx < strings.size()) {
            String s = strings.get(idx);
            return s != null ? s : "";
        }
        return "";
    }

    private static String attrAsString(List<String> strings, RawAttr a) {
        if (a.rawValueIdx >= 0 && a.rawValueIdx < strings.size()) {
            return str(strings, a.rawValueIdx);
        }
        if (a.valueType == TYPE_STRING && a.valueData >= 0 && a.valueData < strings.size()) {
            return str(strings, a.valueData);
        }
        if (a.valueType == TYPE_REFERENCE) {
            return "@0x" + Integer.toHexString(a.valueData);
        }
        if (a.valueType == TYPE_INT_BOOLEAN) {
            return a.valueData != 0 ? "true" : "false";
        }
        if (a.valueType == TYPE_INT_DEC) {
            return Integer.toString(a.valueData);
        }
        return "";
    }

    private static long attrAsLong(List<String> strings, RawAttr a, long fallback) {
        if (a.valueType == TYPE_INT_DEC || a.valueType == 0x11) {
            return a.valueData & 0xFFFFFFFFL;
        }
        String s = attrAsString(strings, a);
        try {
            return Long.parseLong(s.trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static boolean attrAsBool(RawAttr a, boolean fallback) {
        if (a.valueType == TYPE_INT_BOOLEAN) {
            return a.valueData != 0;
        }
        return fallback;
    }

    private static List<String> decodeStringPool(byte[] bytes, int chunkOffset) {
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int stringCount = Math.min(Math.max(0, buf.getInt(chunkOffset + 8)), 65536);
        int flags = buf.getInt(chunkOffset + 16);
        boolean isUtf8 = (flags & 0x100) != 0;
        int stringsStart = chunkOffset + buf.getInt(chunkOffset + 20);
        int offsetsStart = chunkOffset + 28;
        List<String> out = new ArrayList<String>(stringCount);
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

    private static byte[] encodeUtf16StringPool(List<String> strings) {
        ByteArrayOutputStream strData = new ByteArrayOutputStream();
        int[] offsets = new int[strings.size()];
        for (int i = 0; i < strings.size(); i++) {
            String s = strings.get(i) != null ? strings.get(i) : "";
            offsets[i] = strData.size();
            int len = s.length();
            if (len >= 0x8000) {
                int h = 0x8000 | (len >>> 16);
                int l = len & 0xFFFF;
                strData.write(h & 0xFF);
                strData.write((h >>> 8) & 0xFF);
                strData.write(l & 0xFF);
                strData.write((l >>> 8) & 0xFF);
            } else {
                strData.write(len & 0xFF);
                strData.write((len >>> 8) & 0xFF);
            }
            byte[] utf16 = s.getBytes(StandardCharsets.UTF_16LE);
            strData.write(utf16, 0, utf16.length);
            strData.write(0);
            strData.write(0);
        }
        while ((strData.size() % 4) != 0) {
            strData.write(0);
        }
        byte[] dataBytes = strData.toByteArray();
        int headerSize = 28;
        int stringsStart = headerSize + strings.size() * 4;
        int chunkSize = stringsStart + dataBytes.length;

        ByteBuffer bb = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN);
        bb.putShort((short) CHUNK_STRING_POOL);
        bb.putShort((short) headerSize);
        bb.putInt(chunkSize);
        bb.putInt(strings.size());
        bb.putInt(0); // styleCount
        bb.putInt(0); // flags (UTF-16LE)
        bb.putInt(stringsStart);
        bb.putInt(0); // stylesStart
        for (int off : offsets) {
            bb.putInt(off);
        }
        bb.put(dataBytes);
        return bb.array();
    }
}
