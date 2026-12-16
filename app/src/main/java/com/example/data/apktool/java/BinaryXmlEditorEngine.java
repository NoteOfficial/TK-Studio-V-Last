package com.example.data.apktool.java;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java Binary AndroidManifest.xml / Binary AXML (0x0003) editor.
 * Resolves attributes by BOTH string pool names AND CHUNK_RESOURCE_IDS (0x0180),
 * preserves string pool styles, sorts START_TAG attributes by unsigned resource ID,
 * and handles safe APK cloning (expanding relative component class names, stripping
 * sharedUserId, rewriting custom &lt;permission&gt;/&lt;permission-group&gt; and
 * matching uses-permission/component permissions, and rewriting provider authorities).
 */
public final class BinaryXmlEditorEngine {

    private static final int CHUNK_AXML_FILE = 0x0003;
    private static final int CHUNK_STRING_POOL = 0x0001;
    private static final int CHUNK_RESOURCE_IDS = 0x0180;
    private static final int CHUNK_START_NS = 0x0100;
    private static final int CHUNK_END_NS = 0x0101;
    private static final int CHUNK_START_TAG = 0x0102;
    private static final int CHUNK_END_TAG = 0x0103;

    private static final int TYPE_REFERENCE = 0x01;
    private static final int TYPE_STRING = 0x03;
    private static final int TYPE_INT_DEC = 0x10;
    private static final int TYPE_INT_HEX = 0x11;
    private static final int TYPE_INT_BOOLEAN = 0x12;

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private static final int RES_THEME = 0x01010000;
    private static final int RES_LABEL = 0x01010001;
    private static final int RES_ICON = 0x01010002;
    private static final int RES_NAME = 0x01010003;
    private static final int RES_PERMISSION = 0x01010006;
    private static final int RES_READ_PERMISSION = 0x01010007;
    private static final int RES_WRITE_PERMISSION = 0x01010008;
    private static final int RES_SHARED_USER_ID = 0x0101000b;
    private static final int RES_DEBUGGABLE = 0x0101000f;
    private static final int RES_EXPORTED = 0x01010010;
    private static final int RES_AUTHORITIES = 0x01010018;
    private static final int RES_GRANT_URI_PERMISSIONS = 0x0101001b;
    private static final int RES_SCREEN_ORIENTATION = 0x0101001e;
    private static final int RES_CONFIG_CHANGES = 0x0101001f;
    private static final int RES_TARGET_ACTIVITY = 0x01010202;
    private static final int RES_MIN_SDK_VERSION = 0x0101020c;
    private static final int RES_VERSION_CODE = 0x0101021b;
    private static final int RES_VERSION_NAME = 0x0101021c;
    private static final int RES_SHARED_USER_LABEL = 0x01010261;
    private static final int RES_TARGET_SDK_VERSION = 0x01010270;
    private static final int RES_ALLOW_BACKUP = 0x01010280;
    private static final int RES_REQUIRED = 0x0101028e;
    private static final int RES_INSTALL_LOCATION = 0x010102b7;
    private static final int RES_BANNER = 0x010103f2;
    private static final int RES_USES_CLEARTEXT_TRAFFIC = 0x010104ec;

    private static final Map<String, Integer> ANDROID_ATTR_RES_IDS = new LinkedHashMap<String, Integer>();
    private static final Map<Integer, String> RES_ID_TO_ATTR_NAME = new HashMap<Integer, String>();

    static {
        ANDROID_ATTR_RES_IDS.put("theme", RES_THEME);
        ANDROID_ATTR_RES_IDS.put("label", RES_LABEL);
        ANDROID_ATTR_RES_IDS.put("icon", RES_ICON);
        ANDROID_ATTR_RES_IDS.put("name", RES_NAME);
        ANDROID_ATTR_RES_IDS.put("permission", RES_PERMISSION);
        ANDROID_ATTR_RES_IDS.put("readPermission", RES_READ_PERMISSION);
        ANDROID_ATTR_RES_IDS.put("writePermission", RES_WRITE_PERMISSION);
        ANDROID_ATTR_RES_IDS.put("sharedUserId", RES_SHARED_USER_ID);
        ANDROID_ATTR_RES_IDS.put("debuggable", RES_DEBUGGABLE);
        ANDROID_ATTR_RES_IDS.put("exported", RES_EXPORTED);
        ANDROID_ATTR_RES_IDS.put("authorities", RES_AUTHORITIES);
        ANDROID_ATTR_RES_IDS.put("grantUriPermissions", RES_GRANT_URI_PERMISSIONS);
        ANDROID_ATTR_RES_IDS.put("screenOrientation", RES_SCREEN_ORIENTATION);
        ANDROID_ATTR_RES_IDS.put("configChanges", RES_CONFIG_CHANGES);
        ANDROID_ATTR_RES_IDS.put("targetActivity", RES_TARGET_ACTIVITY);
        ANDROID_ATTR_RES_IDS.put("minSdkVersion", RES_MIN_SDK_VERSION);
        ANDROID_ATTR_RES_IDS.put("versionCode", RES_VERSION_CODE);
        ANDROID_ATTR_RES_IDS.put("versionName", RES_VERSION_NAME);
        ANDROID_ATTR_RES_IDS.put("sharedUserLabel", RES_SHARED_USER_LABEL);
        ANDROID_ATTR_RES_IDS.put("targetSdkVersion", RES_TARGET_SDK_VERSION);
        ANDROID_ATTR_RES_IDS.put("allowBackup", RES_ALLOW_BACKUP);
        ANDROID_ATTR_RES_IDS.put("required", RES_REQUIRED);
        ANDROID_ATTR_RES_IDS.put("installLocation", RES_INSTALL_LOCATION);
        ANDROID_ATTR_RES_IDS.put("banner", RES_BANNER);
        ANDROID_ATTR_RES_IDS.put("usesCleartextTraffic", RES_USES_CLEARTEXT_TRAFFIC);

        for (Map.Entry<String, Integer> e : ANDROID_ATTR_RES_IDS.entrySet()) {
            RES_ID_TO_ATTR_NAME.put(e.getValue(), e.getKey());
        }
    }

    private static final Set<String> COMPONENT_TAGS = new LinkedHashSet<String>(Arrays.asList(
            "application", "activity", "activity-alias", "service", "receiver", "provider", "instrumentation"
    ));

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
        byte[] rawExtraBytes;
    }

    private static final class ParsedAxml {
        List<String> strings = new ArrayList<String>();
        int styleCount = 0;
        byte[] rawStylesSection = null;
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
                    String an = resolveAttrKey(axml, a);
                    if ("package".equals(an)) pkg = attrAsString(axml.strings, a);
                    else if ("versionName".equals(an)) verName = attrAsString(axml.strings, a);
                    else if ("versionCode".equals(an)) verCode = attrAsLong(axml.strings, a, 1L);
                    else if ("installLocation".equals(an)) installLoc = (int) attrAsLong(axml.strings, a, -1L);
                }
            } else if ("uses-sdk".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    String an = resolveAttrKey(axml, a);
                    if ("minSdkVersion".equals(an)) minSdk = (int) attrAsLong(axml.strings, a, minSdk);
                    else if ("targetSdkVersion".equals(an)) targetSdk = (int) attrAsLong(axml.strings, a, targetSdk);
                }
            } else if ("application".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    String an = resolveAttrKey(axml, a);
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
                    if ("name".equals(resolveAttrKey(axml, a))) {
                        String p = attrAsString(axml.strings, a);
                        if (!p.isEmpty()) perms.add(p);
                    }
                }
            } else if ("uses-feature".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    if ("name".equals(resolveAttrKey(axml, a)) &&
                            "android.software.leanback".equals(attrAsString(axml.strings, a))) {
                        hasLeanbackFeature = true;
                    }
                }
            } else if ("category".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    if ("name".equals(resolveAttrKey(axml, a)) &&
                            "android.intent.category.LEANBACK_LAUNCHER".equals(attrAsString(axml.strings, a))) {
                        hasLeanbackCat = true;
                    }
                }
            } else if ("provider".equals(tag)) {
                for (RawAttr a : c.attrs) {
                    String an = resolveAttrKey(axml, a);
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
        int androidNsIdx = ensureAndroidNamespace(axml);

        String oldPkg = spec.originalPackageName;
        if (oldPkg == null || oldPkg.isEmpty()) {
            oldPkg = findManifestPackage(axml);
        }
        String targetPkg = (spec.packageName != null && !spec.packageName.trim().isEmpty())
                ? spec.packageName.trim()
                : oldPkg;
        boolean packageChanged = oldPkg != null && !oldPkg.isEmpty() && targetPkg != null && !targetPkg.isEmpty() && !oldPkg.equals(targetPkg);

        // Pre-scan custom declared permissions if cloning / renaming package so we can rewrite all
        // custom <permission>, <permission-group>, <permission-tree> declarations and matching references
        // (avoids INSTALL_FAILED_DUPLICATE_PERMISSION "package conflicts with an existing package")
        Map<String, String> customPermissionRewrites = new HashMap<String, String>();
        if (packageChanged) {
            for (RawChunk c : axml.bodyChunks) {
                if (c.type != CHUNK_START_TAG) continue;
                String tag = str(axml.strings, c.nameIdx);
                if ("permission".equals(tag) || "permission-group".equals(tag) || "permission-tree".equals(tag)) {
                    RawAttr nameAttr = findAttr(axml, c, "name", RES_NAME);
                    if (nameAttr != null) {
                        String pName = attrAsString(axml.strings, nameAttr);
                        if (!pName.isEmpty() && !pName.startsWith("android.permission.")) {
                            String clonedPerm = rewriteScopedIdentifier(pName, oldPkg, targetPkg);
                            customPermissionRewrites.put(pName, clonedPerm);
                        }
                    }
                }
            }
        }

        boolean sawUsesSdk = false;
        boolean sawLeanbackFeature = false;
        boolean sawDocsProvider = false;
        int manifestStartIdx = -1;
        int applicationStartIdx = -1;
        int applicationEndIdx = -1;
        int appDepth = 0;

        for (int idx = 0; idx < axml.bodyChunks.size(); idx++) {
            RawChunk c = axml.bodyChunks.get(idx);
            if (c.type == CHUNK_START_TAG) {
                String tag = str(axml.strings, c.nameIdx);
                if ("manifest".equals(tag)) {
                    manifestStartIdx = idx;
                    if (spec.packageName != null && !spec.packageName.trim().isEmpty()) {
                        setStringAttr(axml, c, -1, "package", spec.packageName.trim(), null);
                    }
                    if (packageChanged) {
                        removeAttr(axml, c, "sharedUserId", RES_SHARED_USER_ID);
                        removeAttr(axml, c, "sharedUserLabel", RES_SHARED_USER_LABEL);
                    }
                    if (spec.versionName != null && !spec.versionName.trim().isEmpty()) {
                        setStringAttr(axml, c, androidNsIdx, "versionName", spec.versionName.trim(), RES_VERSION_NAME);
                    }
                    if (spec.versionCode != null && spec.versionCode > 0L) {
                        setIntAttr(axml, c, androidNsIdx, "versionCode", spec.versionCode.intValue(), RES_VERSION_CODE);
                    }
                    if (spec.installLocation != null) {
                        if (spec.installLocation < 0) {
                            removeAttr(axml, c, "installLocation", RES_INSTALL_LOCATION);
                        } else {
                            setIntAttr(axml, c, androidNsIdx, "installLocation", spec.installLocation, RES_INSTALL_LOCATION);
                        }
                    }
                } else if ("uses-sdk".equals(tag)) {
                    sawUsesSdk = true;
                    if (spec.minSdk != null && spec.minSdk > 0) {
                        setIntAttr(axml, c, androidNsIdx, "minSdkVersion", spec.minSdk, RES_MIN_SDK_VERSION);
                    }
                    if (spec.targetSdk != null && spec.targetSdk > 0) {
                        setIntAttr(axml, c, androidNsIdx, "targetSdkVersion", spec.targetSdk, RES_TARGET_SDK_VERSION);
                    }
                } else if ("application".equals(tag)) {
                    applicationStartIdx = idx;
                    appDepth = 1;
                    if (packageChanged) {
                        expandRelativeClassAttr(axml, c, androidNsIdx, "name", RES_NAME, oldPkg);
                        rewritePermissionRefAttr(axml, c, androidNsIdx, "permission", RES_PERMISSION, customPermissionRewrites);
                    }
                    if (spec.appName != null && !spec.appName.trim().isEmpty()) {
                        setStringAttr(axml, c, androidNsIdx, "label", spec.appName.trim(), RES_LABEL);
                    }
                    if (spec.debuggable != null) {
                        setBoolAttr(axml, c, androidNsIdx, "debuggable", spec.debuggable, RES_DEBUGGABLE);
                    }
                    if (spec.allowBackup != null) {
                        setBoolAttr(axml, c, androidNsIdx, "allowBackup", spec.allowBackup, RES_ALLOW_BACKUP);
                    }
                    if (spec.usesCleartextTraffic != null) {
                        setBoolAttr(axml, c, androidNsIdx, "usesCleartextTraffic", spec.usesCleartextTraffic, RES_USES_CLEARTEXT_TRAFFIC);
                    }
                    if (Boolean.TRUE.equals(spec.updateIconReference) && spec.iconResHexRef != null) {
                        setRefAttrHex(axml, c, androidNsIdx, "icon", spec.iconResHexRef, RES_ICON);
                    }
                } else {
                    if (applicationStartIdx >= 0 && applicationEndIdx < 0) {
                        appDepth++;
                    }
                    if (packageChanged) {
                        if (COMPONENT_TAGS.contains(tag)) {
                            expandRelativeClassAttr(axml, c, androidNsIdx, "name", RES_NAME, oldPkg);
                            if ("activity-alias".equals(tag)) {
                                expandRelativeClassAttr(axml, c, androidNsIdx, "targetActivity", RES_TARGET_ACTIVITY, oldPkg);
                            }
                            rewritePermissionRefAttr(axml, c, androidNsIdx, "permission", RES_PERMISSION, customPermissionRewrites);
                            rewritePermissionRefAttr(axml, c, androidNsIdx, "readPermission", RES_READ_PERMISSION, customPermissionRewrites);
                            rewritePermissionRefAttr(axml, c, androidNsIdx, "writePermission", RES_WRITE_PERMISSION, customPermissionRewrites);
                        } else if ("permission".equals(tag) || "permission-group".equals(tag) || "permission-tree".equals(tag) ||
                                "uses-permission".equals(tag) || "uses-permission-sdk-23".equals(tag)) {
                            rewritePermissionRefAttr(axml, c, androidNsIdx, "name", RES_NAME, customPermissionRewrites);
                        } else if ("path-permission".equals(tag)) {
                            rewritePermissionRefAttr(axml, c, androidNsIdx, "permission", RES_PERMISSION, customPermissionRewrites);
                            rewritePermissionRefAttr(axml, c, androidNsIdx, "readPermission", RES_READ_PERMISSION, customPermissionRewrites);
                            rewritePermissionRefAttr(axml, c, androidNsIdx, "writePermission", RES_WRITE_PERMISSION, customPermissionRewrites);
                        }
                    }
                    if ("uses-feature".equals(tag)) {
                        for (RawAttr a : c.attrs) {
                            if ("name".equals(resolveAttrKey(axml, a)) &&
                                    "android.software.leanback".equals(attrAsString(axml.strings, a))) {
                                sawLeanbackFeature = true;
                            }
                        }
                    } else if ("provider".equals(tag)) {
                        RawAttr nameAttr = findAttr(axml, c, "name", RES_NAME);
                        if (nameAttr != null && attrAsString(axml.strings, nameAttr).contains("DocumentsProvider")) {
                            sawDocsProvider = true;
                        }
                        if (spec.rewriteAuthoritiesForClone && packageChanged) {
                            RawAttr authAttr = findAttr(axml, c, "authorities", RES_AUTHORITIES);
                            if (authAttr != null) {
                                String curAuth = attrAsString(axml.strings, authAttr);
                                if (!curAuth.isEmpty()) {
                                    String rewritten = rewriteAuthoritiesList(curAuth, oldPkg, targetPkg);
                                    setStringAttr(axml, c, androidNsIdx, "authorities", rewritten, RES_AUTHORITIES);
                                }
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

        // Handle <uses-permission> list replacement if explicitly modified
        if (spec.permissionsToSet != null) {
            removeTagBlocks(axml, "uses-permission");
            removeTagBlocks(axml, "uses-permission-sdk-23");
            int insertPos = findInsertionIndexAfterManifest(axml);
            for (String perm : spec.permissionsToSet) {
                if (perm == null || perm.trim().isEmpty()) continue;
                String finalPerm = customPermissionRewrites.containsKey(perm.trim())
                        ? customPermissionRewrites.get(perm.trim())
                        : perm.trim();
                RawChunk start = createStartTag(axml, "uses-permission", 2);
                setStringAttr(axml, start, androidNsIdx, "name", finalPerm, RES_NAME);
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
                setIntAttr(axml, start, androidNsIdx, "minSdkVersion", spec.minSdk, RES_MIN_SDK_VERSION);
            }
            if (spec.targetSdk != null && spec.targetSdk > 0) {
                setIntAttr(axml, start, androidNsIdx, "targetSdkVersion", spec.targetSdk, RES_TARGET_SDK_VERSION);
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
                setStringAttr(axml, start, androidNsIdx, "name", "android.software.leanback", RES_NAME);
                setBoolAttr(axml, start, androidNsIdx, "required", false, RES_REQUIRED);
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
                    setStringAttr(axml, pStart, androidNsIdx, "name", authPkg + ".TkDocumentsProvider", RES_NAME);
                    setStringAttr(axml, pStart, androidNsIdx, "authorities", authPkg + ".documents", RES_AUTHORITIES);
                    setBoolAttr(axml, pStart, androidNsIdx, "exported", true, RES_EXPORTED);
                    setBoolAttr(axml, pStart, androidNsIdx, "grantUriPermissions", true, RES_GRANT_URI_PERMISSIONS);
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
            // Never corrupt attribute keys or schema URIs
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

    // --- Clone & Identifier Helpers ---

    private static String rewriteScopedIdentifier(String value, String oldPkg, String targetPkg) {
        if (value == null || value.isEmpty()) return value;
        if (value.equals(oldPkg)) return targetPkg;
        if (value.startsWith(oldPkg + ".")) {
            return targetPkg + value.substring(oldPkg.length());
        }
        if (value.contains(oldPkg)) {
            return value.replace(oldPkg, targetPkg);
        }
        return targetPkg + "." + value;
    }

    private static String rewriteAuthoritiesList(String authorities, String oldPkg, String targetPkg) {
        String[] parts = authorities.split(";");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(';');
            String part = parts[i].trim();
            if (part.isEmpty()) continue;
            sb.append(rewriteScopedIdentifier(part, oldPkg, targetPkg));
        }
        return sb.toString();
    }

    private static void expandRelativeClassAttr(
            ParsedAxml axml,
            RawChunk tag,
            int androidNsIdx,
            String attrName,
            int resId,
            String oldPkg
    ) {
        if (oldPkg == null || oldPkg.isEmpty()) return;
        RawAttr attr = findAttr(axml, tag, attrName, resId);
        if (attr == null) return;
        String val = attrAsString(axml.strings, attr).trim();
        if (val.isEmpty()) return;
        String expanded = null;
        if (val.startsWith(".")) {
            expanded = oldPkg + val;
        } else if (!val.contains(".")) {
            expanded = oldPkg + "." + val;
        }
        if (expanded != null) {
            setStringAttr(axml, tag, androidNsIdx, attrName, expanded, resId);
        }
    }

    private static void rewritePermissionRefAttr(
            ParsedAxml axml,
            RawChunk tag,
            int androidNsIdx,
            String attrName,
            int resId,
            Map<String, String> rewrites
    ) {
        if (rewrites.isEmpty()) return;
        RawAttr attr = findAttr(axml, tag, attrName, resId);
        if (attr == null) return;
        String cur = attrAsString(axml.strings, attr);
        String next = rewrites.get(cur);
        if (next != null && !next.equals(cur)) {
            setStringAttr(axml, tag, androidNsIdx, attrName, next, resId);
        }
    }

    private static int ensureAndroidNamespace(ParsedAxml axml) {
        for (RawChunk c : axml.bodyChunks) {
            if (c.type == CHUNK_START_NS && ANDROID_NS.equals(str(axml.strings, c.nameIdx))) {
                return c.nameIdx;
            }
        }
        int prefixIdx = internStringWithRes(axml, "android", null);
        int nsIdx = internStringWithRes(axml, ANDROID_NS, null);
        RawChunk startNs = new RawChunk();
        startNs.type = CHUNK_START_NS;
        startNs.lineNumber = 1;
        startNs.commentIdx = -1;
        startNs.nsIdx = prefixIdx;
        startNs.nameIdx = nsIdx;

        RawChunk endNs = new RawChunk();
        endNs.type = CHUNK_END_NS;
        endNs.lineNumber = 1;
        endNs.commentIdx = -1;
        endNs.nsIdx = prefixIdx;
        endNs.nameIdx = nsIdx;

        axml.bodyChunks.add(0, startNs);
        axml.bodyChunks.add(endNs);
        return nsIdx;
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
                parseStringPoolChunk(raw, offset, chunkSize, axml);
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

    private static byte[] serialize(final ParsedAxml axml) {
        byte[] stringPoolChunk = encodeUtf16StringPool(axml.strings, axml.styleCount, axml.rawStylesSection);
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
                sortAttrsAndTrackSpecialIndices(axml, c);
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

    private static void sortAttrsAndTrackSpecialIndices(final ParsedAxml axml, RawChunk c) {
        if (c.attrs.size() <= 1) return;
        RawAttr idAttr = (c.idIdx > 0 && c.idIdx <= c.attrs.size()) ? c.attrs.get(c.idIdx - 1) : null;
        RawAttr classAttr = (c.classIdx > 0 && c.classIdx <= c.attrs.size()) ? c.attrs.get(c.classIdx - 1) : null;
        RawAttr styleAttr = (c.styleIdx > 0 && c.styleIdx <= c.attrs.size()) ? c.attrs.get(c.styleIdx - 1) : null;

        Collections.sort(c.attrs, new Comparator<RawAttr>() {
            @Override
            public int compare(RawAttr a, RawAttr b) {
                long ra = attrResId(axml, a) & 0xFFFFFFFFL;
                long rb = attrResId(axml, b) & 0xFFFFFFFFL;
                long ka = ra == 0L ? Long.MAX_VALUE : ra;
                long kb = rb == 0L ? Long.MAX_VALUE : rb;
                return Long.compare(ka, kb);
            }
        });

        c.idIdx = idAttr != null ? (c.attrs.indexOf(idAttr) + 1) : 0;
        c.classIdx = classAttr != null ? (c.attrs.indexOf(classAttr) + 1) : 0;
        c.styleIdx = styleAttr != null ? (c.attrs.indexOf(styleAttr) + 1) : 0;
    }

    private static int internStringWithRes(ParsedAxml axml, String value, Integer resId) {
        if (resId != null && resId != 0) {
            // Reuse existing entry with the exact Android framework resource ID (even if name string is empty)
            for (int i = 0; i < axml.resIds.size() && i < axml.strings.size(); i++) {
                Integer existingId = axml.resIds.get(i);
                if (existingId != null && existingId.intValue() == resId.intValue()) {
                    return i;
                }
            }
            // Pad missing resId slots strictly with 0 (never guess IDs for unrelated strings)
            while (axml.resIds.size() < axml.strings.size()) {
                axml.resIds.add(0);
            }
            int newIdx = axml.strings.size();
            axml.strings.add(value);
            axml.resIds.add(resId);
            return newIdx;
        }
        // When interning a non-resource value string, prefer slots not bound to an attribute resId
        for (int i = 0; i < axml.strings.size(); i++) {
            int slotRes = (i < axml.resIds.size() && axml.resIds.get(i) != null) ? axml.resIds.get(i) : 0;
            if (slotRes == 0 && value.equals(axml.strings.get(i))) {
                return i;
            }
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
                    if ("package".equals(resolveAttrKey(axml, a))) {
                        return attrAsString(axml.strings, a);
                    }
                }
            }
        }
        return "";
    }

    private static void setStringAttr(ParsedAxml axml, RawChunk tag, int nsIdx, String attrName, String value, Integer resId) {
        int strIdx = internStringWithRes(axml, value, null);
        RawAttr existing = findAttr(axml, tag, attrName, resId);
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
        RawAttr existing = findAttr(axml, tag, attrName, resId);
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
        RawAttr existing = findAttr(axml, tag, attrName, resId);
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
        RawAttr existing = findAttr(axml, tag, attrName, resId);
        if (existing != null) {
            existing.rawValueIdx = -1;
            existing.valueType = TYPE_REFERENCE;
            existing.valueData = refInt;
            if (nsIdx >= 0 && existing.nsIdx < 0) existing.nsIdx = nsIdx;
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

    private static void removeAttr(ParsedAxml axml, RawChunk tag, String attrName, Integer resId) {
        for (int i = tag.attrs.size() - 1; i >= 0; i--) {
            RawAttr a = tag.attrs.get(i);
            boolean matchName = attrName.equals(resolveAttrKey(axml, a));
            boolean matchRes = resId != null && attrResId(axml, a) == resId.intValue();
            if (matchName || matchRes) {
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

    private static RawAttr findAttr(ParsedAxml axml, RawChunk tag, String attrName, Integer resId) {
        for (RawAttr a : tag.attrs) {
            if (resId != null && attrResId(axml, a) == resId.intValue()) {
                return a;
            }
            if (attrName.equals(resolveAttrKey(axml, a))) {
                return a;
            }
        }
        return null;
    }

    private static int attrResId(ParsedAxml axml, RawAttr a) {
        if (a.nameIdx >= 0 && a.nameIdx < axml.resIds.size()) {
            Integer id = axml.resIds.get(a.nameIdx);
            return id != null ? id : 0;
        }
        return 0;
    }

    private static String resolveAttrKey(ParsedAxml axml, RawAttr a) {
        int rId = attrResId(axml, a);
        String byRes = rId != 0 ? RES_ID_TO_ATTR_NAME.get(rId) : null;
        if (byRes != null) return byRes;
        return str(axml.strings, a.nameIdx);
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
                RawAttr matchAttr = findAttr(axml, c, attrName, ANDROID_ATTR_RES_IDS.get(attrName));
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
            return String.format(Locale.US, "@0x%08x", a.valueData);
        }
        if (a.valueType == TYPE_INT_BOOLEAN) {
            return a.valueData != 0 ? "true" : "false";
        }
        if (a.valueType == TYPE_INT_DEC) {
            return Integer.toString(a.valueData);
        }
        if (a.valueType == TYPE_INT_HEX) {
            return "0x" + Integer.toHexString(a.valueData);
        }
        return "";
    }

    private static long attrAsLong(List<String> strings, RawAttr a, long fallback) {
        if (a.valueType == TYPE_INT_DEC || a.valueType == TYPE_INT_HEX) {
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

    private static void parseStringPoolChunk(byte[] bytes, int chunkOffset, int chunkSize, ParsedAxml axml) {
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int stringCount = Math.min(Math.max(0, buf.getInt(chunkOffset + 8)), 65536);
        int styleCount = Math.max(0, buf.getInt(chunkOffset + 12));
        int flags = buf.getInt(chunkOffset + 16);
        boolean isUtf8 = (flags & 0x100) != 0;
        int stringsStartRel = buf.getInt(chunkOffset + 20);
        int stylesStartRel = buf.getInt(chunkOffset + 24);
        int stringsStart = chunkOffset + stringsStartRel;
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
        axml.strings = out;
        axml.styleCount = styleCount;
        if (styleCount > 0 && stylesStartRel > 0 && stylesStartRel <= chunkSize) {
            int styleOffsetsStart = offsetsStart + stringCount * 4;
            int styleOffsetsLen = styleCount * 4;
            int styleDataLen = chunkSize - stylesStartRel;
            if (styleOffsetsStart + styleOffsetsLen <= chunkOffset + chunkSize && styleDataLen >= 0) {
                ByteArrayOutputStream ss = new ByteArrayOutputStream(styleOffsetsLen + styleDataLen);
                ss.write(bytes, styleOffsetsStart, styleOffsetsLen);
                ss.write(bytes, chunkOffset + stylesStartRel, styleDataLen);
                axml.rawStylesSection = ss.toByteArray();
            }
        }
    }

    private static byte[] encodeUtf16StringPool(List<String> strings, int styleCount, byte[] rawStylesSection) {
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
        int effectiveStyleCount = (styleCount > 0 && rawStylesSection != null && rawStylesSection.length >= styleCount * 4) ? styleCount : 0;
        int headerSize = 28;
        int stringsStart = headerSize + strings.size() * 4 + effectiveStyleCount * 4;
        int stylesLen = effectiveStyleCount > 0 ? (rawStylesSection.length - effectiveStyleCount * 4) : 0;
        int stylesStart = effectiveStyleCount > 0 ? (stringsStart + dataBytes.length) : 0;
        int chunkSize = stringsStart + dataBytes.length + stylesLen;
        while ((chunkSize % 4) != 0) chunkSize++;

        ByteBuffer bb = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN);
        bb.putShort((short) CHUNK_STRING_POOL);
        bb.putShort((short) headerSize);
        bb.putInt(chunkSize);
        bb.putInt(strings.size());
        bb.putInt(effectiveStyleCount);
        bb.putInt(0); // flags (UTF-16LE)
        bb.putInt(stringsStart);
        bb.putInt(stylesStart);
        for (int off : offsets) {
            bb.putInt(off);
        }
        if (effectiveStyleCount > 0) {
            bb.put(rawStylesSection, 0, effectiveStyleCount * 4);
            bb.position(stringsStart);
            bb.put(dataBytes);
            if (stylesLen > 0) {
                bb.position(stylesStart);
                bb.put(rawStylesSection, effectiveStyleCount * 4, stylesLen);
            }
        } else {
            bb.position(stringsStart);
            bb.put(dataBytes);
        }
        return bb.array();
    }
}
