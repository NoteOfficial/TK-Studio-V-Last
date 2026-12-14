package com.example.data

internal object LocalizationUiPatternsExtra {
    private val reActiveTools = Regex("""^(\d+) Active$""")
    private val reLineChars = Regex("""^(\d+) lines • (\d+) chars$""")
    private val reYearsCount = Regex("""^(\d+) years$""")
    private val reValidityYears = Regex("""^Validity: (\d+) years$""")
    private val rePrefixFiles = Regex("""^(.+?) • (\d+) files$""")
    private val reSymbolsCount = Regex("""^(\d+) symbols$""")
    private val reCharsSaved = Regex("""^(\d+) chars saved$""")
    private val reStorageUsed = Regex("""^(.+?) used$""")
    private val reDiagReadyApk = Regex("""^(\d+) diagnostic\(s\) • Native DEX APK ready$""")
    private val reCachedEntries = Regex("""^(\d+) cached entries$""")
    private val reTrackedOutputs = Regex("""^(\d+) tracked build/APK output\(s\) • Signing continuity guard$""")
    private val reRecordCount = Regex("""^(\d+) record\(s\)$""")
    private val reRepairOptCount = Regex("""^(\d+) repair option\(s\) available$""")
    private val reItemsInFolder = Regex("""^(\d+) items in folder$""")
    private val reAssetRefsApk = Regex("""^(\d+) asset refs • (\d+) missing • Real DEX\+ARSC APK$""")
    private val reUnsavedClose = Regex("""^'(.+)' has unsaved edits\. Save before closing\?$""")
    private val reCreateNewLang = Regex("""^2\. Create New (.+) Project$""")
    private val reAccessibleRepos = Regex("""^Accessible Repositories \((\d+)\)$""")
    private val reDiffSummary = Regex("""^Added: (\d+) • Removed: (\d+) • Modified: (\d+)$""")
    private val reBranchName = Regex("""^Branch: (.+)$""")
    private val reBuildHistoryCount = Regex("""^Build History & Reports \((\d+)\)$""")
    private val reGitChanges = Regex("""^Changes: (\d+) staged • (\d+) unstaged$""")
    private val reConsoleErrors = Regex("""^Console & Errors \((\d+)\)$""")
    private val reCrashDrafts = Regex("""^Crash Recovery Drafts \((\d+)\)$""")
    private val reDetectedModules = Regex("""^Detected Modules \((\d+)\)$""")
    private val reDiagnosticsCount = Regex("""^Diagnostics \((\d+)\):$""")
    private val reDownloadedArts = Regex("""^Downloaded Artifacts \((\d+)\)$""")
    private val reFoundFixable = Regex("""^Found (\d+) fixable issue\(s\)\. Select fixes and tap OK to repair & rebuild:$""")
    private val reGenPngInto = Regex("""^Generates PNG into (.+)/assets/ using active theme palette$""")
    private val reGradlePlugins = Regex("""^Gradle Plugins \((\d+)\):$""")
    private val reGradleWarn = Regex("""^Gradle scripts and imported ZIPs can declare plugins or security flags \((\d+) warning\(s\)\)\. Offline mode does not replace script inspection\. Continue local build verification\?$""")
    private val reGitIdentity = Regex("""^Identity: (.+)$""")
    private val reIncrCache = Regex("""^Incremental SHA-256 Cache: (\d+) entries indexed$""")
    private val reInitLocalGit = Regex("""^Initialize a local \.tkstudio_git repository inside '(.+)' to unlock staging, branches, stashing, and commits\.$""")
    private val reLineNum = Regex("""^Line (\d+)$""")
    private val reMergeConflicts = Regex("""^Merge Conflicts \((\d+)\)$""")
    private val reOpenVerifyCode = Regex("""^Open (.+), enter this code, then tap Check Token\.$""")
    private val reBackupPackages = Regex("""^Packages (\d+) project\(s\) & settings \(private keys and tokens excluded\)\.$""")
    private val reProjSecScanner = Regex("""^Project Security Scanner \((\d+)\)$""")
    private val reProposedChanges = Regex("""^Proposed Changes \((\d+)\):$""")
    private val reRedactedBuildLog = Regex("""^Redacted Build Log \((\d+)\)$""")
    private val reRemoteCiArts = Regex("""^Remote CI Artifacts \((\d+)\)$""")
    private val reRemovesFinding = Regex("""^Removes (.+) \((.+)\) from (.+)\. Issue: (.+)$""")
    private val reRepairProposals = Regex("""^Repair Proposals \((\d+)\)$""")
    private val reReportHash = Regex("""^Report #(.+)$""")
    private val reRollbackDiff = Regex("""^Rollback Diff Preview \((\d+) entries\)$""")
    private val reRoomHistory = Regex("""^Room Build History \((\d+)\)$""")
    private val reSizeDelta = Regex("""^Size Delta: (.+) • SHA Match: (true|false) • Sig Match: (true|false)$""")
    private val reSplitPct = Regex("""^Split (\d+)%$""")
    private val reStashesCount = Regex("""^Stashes \((\d+)\)$""")
    private val reStepOf5Only = Regex("""^Step (\d+) of 5$""")
    private val reStepTimeline = Regex("""^Step Timeline \((\d+)/18\)$""")
    private val reSwitchBranchWarn = Regex("""^Switching to '(.+)' will discard uncommitted workspace changes unless you Stash or Commit first\.$""")
    private val rePreRollbackSnap = Regex("""^TK Studio will automatically save a pre-rollback snapshot of '(.+)' before restoring (\d+) files\.$""")
    private val reResetBranchWarn = Regex("""^This destructive action discards all staged and unstaged edits back to the last commit on '(.+)'\.$""")
    private val rePermDeleteProj = Regex("""^This permanently removes (\d+) files \((.+)\) from disk\.$""")
    private val reUploadFile = Regex("""^Upload (.+)$""")
    private val reWorkflowRuns = Regex("""^Workflow Runs \((\d+)\)$""")
    private val reWorkflowsCount = Regex("""^Workflows \((\d+)\)$""")
    private val reUnknownAppsPrompt = Regex("""^Android requires 'Install unknown apps' permission for TK Studio to install (.+) directly\. Enable the toggle in Settings and return to start installation\.$""")
    private val reVerifiedEnginesReady = Regex("""^(\d+)/(\d+) verified build engines ready$""")
    private val reSyntaxErrorsDetected = Regex("""^(\d+) syntax or project config error\(s\) detected — fix highlighted file:line before building\.$""")
    private val reRunWorkflowName = Regex("""^Run (.+)$""")
    private val reFixKotlinLine = Regex("""^Open (.+?) at line (\d+) in Live Coding and fix the syntax error\.$""")
    private val reFixJavaLine = Regex("""^Open (.+?) at line (\d+) and fix the Java syntax or delimiter\.$""")
    private val reRecentBuildFail = Regex("""^Recent Build Failure \((.+)\)$""")
    private val reOpenWithShare = Regex("""^Open-With / Share: (.+)$""")
    private val reSplitsCount = Regex("""^(\d+) Splits$""")
    private val reSavedPct = Regex("""^Saved (-?\d+(?:\.\d+)?)%$""")
    private val reApkTaskMergeApp = Regex("""^Merging Split App \((.+)\)$""")
    private val reApkTaskMergeBundle = Regex("""^AntiSplit Merge \((.+)\)$""")
    private val reApkTaskCompress = Regex("""^Compressing APK \((.+)\)$""")

    fun translateDynamic(raw: String, langCode: String): String? {
        val lang = StudioLanguage.fromCode(langCode)
        reActiveTools.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি সক্রিয়"
                StudioLanguage.ARABIC -> "$n نشط"
                StudioLanguage.CHINESE -> "$n 个可用"
                StudioLanguage.URDU -> "$n فعال"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reLineChars.matchEntire(raw)?.let { m ->
            val l = m.groupValues[1]; val c = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "$l লাইন • $c অক্ষর"
                StudioLanguage.ARABIC -> "$l أسطر • $c حرف"
                StudioLanguage.CHINESE -> "$l 行 • $c 字符"
                StudioLanguage.URDU -> "$l سطریں • $c حروف"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reYearsCount.matchEntire(raw)?.let { m ->
            val y = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "$y বছর"
                StudioLanguage.ARABIC -> "$y سنة"
                StudioLanguage.CHINESE -> "$y 年"
                StudioLanguage.URDU -> "$y سال"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reValidityYears.matchEntire(raw)?.let { m ->
            val y = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "মেয়াদ: $y বছর"
                StudioLanguage.ARABIC -> "الصلاحية: $y سنة"
                StudioLanguage.CHINESE -> "有效期：$y 年"
                StudioLanguage.URDU -> "مدت: $y سال"
                StudioLanguage.ENGLISH -> raw
            }
        }
        rePrefixFiles.matchEntire(raw)?.let { m ->
            val a = m.groupValues[1]; val n = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "$a • ${n}টি ফাইল"
                StudioLanguage.ARABIC -> "$a • $n ملفات"
                StudioLanguage.CHINESE -> "$a • $n 个文件"
                StudioLanguage.URDU -> "$a • $n فائلیں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSymbolsCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি সিম্বল"
                StudioLanguage.ARABIC -> "$n رموز"
                StudioLanguage.CHINESE -> "$n 个符号"
                StudioLanguage.URDU -> "$n علامات"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reCharsSaved.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "$n অক্ষর সংরক্ষিত"
                StudioLanguage.ARABIC -> "تم حفظ $n حرف"
                StudioLanguage.CHINESE -> "已保存 $n 字符"
                StudioLanguage.URDU -> "$n حروف محفوظ"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reStorageUsed.matchEntire(raw)?.let { m ->
            val s = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "$s ব্যবহৃত"
                StudioLanguage.ARABIC -> "$s مستخدم"
                StudioLanguage.CHINESE -> "已用 $s"
                StudioLanguage.URDU -> "$s استعمال شدہ"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reDiagReadyApk.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি ডায়াগনস্টিক • নেটিভ DEX APK প্রস্তুত"
                StudioLanguage.ARABIC -> "$n تشخيصات • حزمة DEX APK جاهزة"
                StudioLanguage.CHINESE -> "$n 项诊断 • 原生 DEX APK 就绪"
                StudioLanguage.URDU -> "$n تشخیص • نیٹو DEX APK تیار"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reCachedEntries.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি ক্যাশড এন্ট্রি"
                StudioLanguage.ARABIC -> "$n إدخالات مخبأة"
                StudioLanguage.CHINESE -> "$n 个缓存条目"
                StudioLanguage.URDU -> "$n کیش اندراجات"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reTrackedOutputs.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি ট্র্যাককৃত বিল্ড/APK আউটপুট • সাইনিং ধারাবাহিকতা সুরক্ষা"
                StudioLanguage.ARABIC -> "$n مخرجات بناء/APK متتبعة • حماية استمرارية التوقيع"
                StudioLanguage.CHINESE -> "$n 个已跟踪构建/APK 产物 • 签名连续性保护"
                StudioLanguage.URDU -> "$n ٹریک کردہ بلڈ/APK آؤٹ پٹس • سائننگ تسلسل کی حفاظت"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRecordCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি রেকর্ড"
                StudioLanguage.ARABIC -> "$n سجلات"
                StudioLanguage.CHINESE -> "$n 条记录"
                StudioLanguage.URDU -> "$n ریکارڈز"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRepairOptCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি মেরামত বিকল্প উপলব্ধ"
                StudioLanguage.ARABIC -> "$n خيارات إصلاح متاحة"
                StudioLanguage.CHINESE -> "$n 个可用修复选项"
                StudioLanguage.URDU -> "$n مرمت کے اختیارات دستیاب"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reItemsInFolder.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ফোল্ডারে ${n}টি আইটেম"
                StudioLanguage.ARABIC -> "$n عناصر في المجلد"
                StudioLanguage.CHINESE -> "文件夹内共 $n 项"
                StudioLanguage.URDU -> "فولڈر میں $n آئٹمز"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reAssetRefsApk.matchEntire(raw)?.let { m ->
            val refs = m.groupValues[1]; val miss = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "${refs}টি অ্যাসেট রেফারেন্স • ${miss}টি অনুপস্থিত • রিয়েল DEX+ARSC APK"
                StudioLanguage.ARABIC -> "$refs مراجع أصول • $miss مفقودة • APK DEX+ARSC حقيقي"
                StudioLanguage.CHINESE -> "$refs 个资源引用 • $miss 个缺失 • 真实 DEX+ARSC APK"
                StudioLanguage.URDU -> "$refs اثاثہ حوالے • $miss غائب • حقیقی DEX+ARSC APK"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reUnsavedClose.matchEntire(raw)?.let { m ->
            val f = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "'$f'-এ অসংরক্ষিত পরিবর্তন রয়েছে। বন্ধ করার আগে সংরক্ষণ করবেন?"
                StudioLanguage.ARABIC -> "يحتوي '$f' على تعديلات غير محفوظة. هل تريد الحفظ قبل الإغلاق؟"
                StudioLanguage.CHINESE -> "'$f' 有未保存的更改。关闭前保存吗？"
                StudioLanguage.URDU -> "'$f' میں غیر محفوظ تبدیلیاں ہیں۔ بند کرنے سے پہلے محفوظ کریں؟"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reCreateNewLang.matchEntire(raw)?.let { m ->
            val b = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "২. নতুন $b প্রজেক্ট তৈরি করুন"
                StudioLanguage.ARABIC -> "2. إنشاء مشروع $b جديد"
                StudioLanguage.CHINESE -> "2. 创建新的 $b 项目"
                StudioLanguage.URDU -> "2. نیا $b پروجیکٹ بنائیں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reAccessibleRepos.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "প্রবেশযোগ্য রিপোজিটরি ($n)"
                StudioLanguage.ARABIC -> "المستودعات المتاحة ($n)"
                StudioLanguage.CHINESE -> "可访问仓库 ($n)"
                StudioLanguage.URDU -> "قابل رسائی ریپوزٹریز ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reDiffSummary.matchEntire(raw)?.let { m ->
            val a = m.groupValues[1]; val r = m.groupValues[2]; val mod = m.groupValues[3]
            return when (lang) {
                StudioLanguage.BENGALI -> "যোগ: $a • অপসারণ: $r • পরিবর্তিত: $mod"
                StudioLanguage.ARABIC -> "مضاف: $a • محذوف: $r • معدّل: $mod"
                StudioLanguage.CHINESE -> "新增：$a • 移除：$r • 修改：$mod"
                StudioLanguage.URDU -> "شامل: $a • حذف: $r • تبدیل شدہ: $mod"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reBranchName.matchEntire(raw)?.let { m ->
            val b = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ব্রাঞ্চ: $b"
                StudioLanguage.ARABIC -> "الفرع: $b"
                StudioLanguage.CHINESE -> "分支：$b"
                StudioLanguage.URDU -> "برانچ: $b"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reBuildHistoryCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "বিল্ড ইতিহাস ও রিপোর্ট ($n)"
                StudioLanguage.ARABIC -> "سجل البناء والتقارير ($n)"
                StudioLanguage.CHINESE -> "构建历史与报告 ($n)"
                StudioLanguage.URDU -> "بلڈ تاریخ اور رپورٹس ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGitChanges.matchEntire(raw)?.let { m ->
            val s = m.groupValues[1]; val u = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "পরিবর্তন: $s স্টেজড • $u আনস্টেজড"
                StudioLanguage.ARABIC -> "التغييرات: $s مجهّزة • $u غير مجهّزة"
                StudioLanguage.CHINESE -> "更改：$s 已暂存 • $u 未暂存"
                StudioLanguage.URDU -> "تبدیلیاں: $s اسٹیجڈ • $u ان اسٹیجڈ"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reConsoleErrors.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "কনসোল ও ত্রুটি ($n)"
                StudioLanguage.ARABIC -> "وحدة التحكم والأخطاء ($n)"
                StudioLanguage.CHINESE -> "控制台与错误 ($n)"
                StudioLanguage.URDU -> "کنسول اور خرابیاں ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reCrashDrafts.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ক্র্যাশ পুনরুদ্ধার খসড়া ($n)"
                StudioLanguage.ARABIC -> "مسودات استرداد الأعطال ($n)"
                StudioLanguage.CHINESE -> "崩溃恢复草稿 ($n)"
                StudioLanguage.URDU -> "کریش ریکوری ڈرافٹس ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reDetectedModules.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "শনাক্তকৃত মডিউল ($n)"
                StudioLanguage.ARABIC -> "الوحدات المكتشفة ($n)"
                StudioLanguage.CHINESE -> "已检测模块 ($n)"
                StudioLanguage.URDU -> "شناخت شدہ ماڈیولز ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reDiagnosticsCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ডায়াগনস্টিকস ($n):"
                StudioLanguage.ARABIC -> "التشخيص ($n):"
                StudioLanguage.CHINESE -> "诊断 ($n)："
                StudioLanguage.URDU -> "تشخیص ($n):"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reDownloadedArts.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ডাউনলোড করা আর্টিফ্যাক্ট ($n)"
                StudioLanguage.ARABIC -> "العناصر المنزّلة ($n)"
                StudioLanguage.CHINESE -> "已下载产物 ($n)"
                StudioLanguage.URDU -> "ڈاؤن لوڈ شدہ آرٹفیکٹس ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reFoundFixable.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি সংশোধনযোগ্য সমস্যা পাওয়া গেছে। ঠিক করে পুনরায় বিল্ড করতে OK চাপুন:"
                StudioLanguage.ARABIC -> "تم العثور على $n مشكلات قابلة للإصلاح. اختر الإصلاحات واضغط موافق:"
                StudioLanguage.CHINESE -> "发现 $n 个可修复问题。选择修复项并点击确定以修复并重新构建："
                StudioLanguage.URDU -> "$n قابل مرمت مسائل ملے ہیں۔ مرمت منتخب کریں اور دوبارہ بلڈ کے لیے OK دبائیں:"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGenPngInto.matchEntire(raw)?.let { m ->
            val p = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "সক্রিয় থিম প্যালেট ব্যবহার করে $p/assets/-এ PNG তৈরি করে"
                StudioLanguage.ARABIC -> "يولّد PNG داخل $p/assets/ باستخدام لوحة السمة النشطة"
                StudioLanguage.CHINESE -> "使用当前主题配色将 PNG 生成到 $p/assets/"
                StudioLanguage.URDU -> "فعال تھیم پیلیٹ استعمال کر کے $p/assets/ میں PNG بناتا ہے"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGradlePlugins.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "Gradle প্লাগইন ($n):"
                StudioLanguage.ARABIC -> "إضافات Gradle ($n):"
                StudioLanguage.CHINESE -> "Gradle 插件 ($n)："
                StudioLanguage.URDU -> "Gradle پلگ انز ($n):"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGradleWarn.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "Gradle স্ক্রিপ্ট ও ইম্পোর্ট করা ZIP-এ প্লাগইন বা নিরাপত্তা সতর্কতা (${n}টি) থাকতে পারে। স্থানীয় বিল্ড যাচাই চালিয়ে যাবেন?"
                StudioLanguage.ARABIC -> "قد تحتوي ملفات Gradle أو ZIP على إضافات أو تنبيهات أمنية ($n). هل تريد متابعة التحقق المحلي للبناء؟"
                StudioLanguage.CHINESE -> "Gradle 脚本和导入的 ZIP 可能声明了插件或安全警告（$n 条）。离线模式不能替代脚本检查。是否继续本地构建验证？"
                StudioLanguage.URDU -> "Gradle اسکرپٹس اور درآمد شدہ ZIP میں پلگ انز یا سیکیورٹی انتباہات ($n) ہو سکتے ہیں۔ کیا مقامی بلڈ تصدیق جاری رکھیں؟"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGitIdentity.matchEntire(raw)?.let { m ->
            val id = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "পরিচয়: $id"
                StudioLanguage.ARABIC -> "الهوية: $id"
                StudioLanguage.CHINESE -> "身份：$id"
                StudioLanguage.URDU -> "شناخت: $id"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reIncrCache.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ইনক্রিমেন্টাল SHA-256 ক্যাশ: ${n}টি এন্ট্রি ইনডেক্সড"
                StudioLanguage.ARABIC -> "ذاكرة SHA-256 التزايدية: $n إدخالاً مفهرسًا"
                StudioLanguage.CHINESE -> "增量 SHA-256 缓存：已索引 $n 条"
                StudioLanguage.URDU -> "انکریمنٹل SHA-256 کیش: $n اندراجات انڈیکس شدہ"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reInitLocalGit.matchEntire(raw)?.let { m ->
            val p = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "স্টেজিং, ব্রাঞ্চ, স্ট্যাশ ও কমিট আনলক করতে '$p'-এর ভেতরে একটি স্থানীয় .tkstudio_git রিপোজিটরি শুরু করুন।"
                StudioLanguage.ARABIC -> "تهيئة مستودع .tkstudio_git محلي داخل '$p' لفتح التجهيز والفروع والحفظ المؤقت والاعتماد."
                StudioLanguage.CHINESE -> "在 '$p' 内初始化本地 .tkstudio_git 仓库，以解锁暂存、分支、贮藏和提交。"
                StudioLanguage.URDU -> "اسٹیجنگ، برانچز، اسٹیش اور کمٹس کھولنے کے لیے '$p' کے اندر مقامی .tkstudio_git ریپوزٹری شروع کریں۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reLineNum.matchEntire(raw)?.let { m ->
            val l = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "লাইন $l"
                StudioLanguage.ARABIC -> "سطر $l"
                StudioLanguage.CHINESE -> "第 $l 行"
                StudioLanguage.URDU -> "لائن $l"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reMergeConflicts.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "মার্জ দ্বন্দ্ব ($n)"
                StudioLanguage.ARABIC -> "تعارضات الدمج ($n)"
                StudioLanguage.CHINESE -> "合并冲突 ($n)"
                StudioLanguage.URDU -> "مرج تنازعات ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reOpenVerifyCode.matchEntire(raw)?.let { m ->
            val u = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "$u খুলুন, এই কোডটি দিন, তারপর 'Check Token' চাপুন।"
                StudioLanguage.ARABIC -> "افتح $u وأدخل هذا الرمز ثم اضغط فحص الرمز."
                StudioLanguage.CHINESE -> "打开 $u，输入此代码，然后点击检查令牌。"
                StudioLanguage.URDU -> "$u کھولیں، یہ کوڈ درج کریں، پھر Check Token دبائیں۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reBackupPackages.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি প্রজেক্ট ও সেটিংস প্যাকেজ করে (প্রাইভেট কী ও টোকেন বাদে)।"
                StudioLanguage.ARABIC -> "يحزم $n مشاريع والإعدادات (باستثناء المفاتيح والرموز الخاصة)."
                StudioLanguage.CHINESE -> "打包 $n 个项目和设置（不含私钥和令牌）。"
                StudioLanguage.URDU -> "$n پروجیکٹس اور ترتیبات پیک کرتا ہے (پرائیویٹ کلیدیں اور ٹوکنز کے بغیر)۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reProjSecScanner.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "প্রজেক্ট নিরাপত্তা স্ক্যানার ($n)"
                StudioLanguage.ARABIC -> "ماسح أمان المشروع ($n)"
                StudioLanguage.CHINESE -> "项目安全扫描器 ($n)"
                StudioLanguage.URDU -> "پروجیکٹ سیکیورٹی اسکینر ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reProposedChanges.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "প্রস্তাবিত পরিবর্তন ($n):"
                StudioLanguage.ARABIC -> "التغييرات المقترحة ($n):"
                StudioLanguage.CHINESE -> "建议更改 ($n)："
                StudioLanguage.URDU -> "تجویز کردہ تبدیلیاں ($n):"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRedactedBuildLog.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "রিডাক্টেড বিল্ড লগ ($n)"
                StudioLanguage.ARABIC -> "سجل البناء المنقّح ($n)"
                StudioLanguage.CHINESE -> "脱敏构建日志 ($n)"
                StudioLanguage.URDU -> "ریڈیکٹ شدہ بلڈ لاگ ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRemoteCiArts.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "রিমোট CI আর্টিফ্যাক্ট ($n)"
                StudioLanguage.ARABIC -> "عناصر CI البعيدة ($n)"
                StudioLanguage.CHINESE -> "远程 CI 产物 ($n)"
                StudioLanguage.URDU -> "ریموٹ CI آرٹفیکٹس ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRemovesFinding.matchEntire(raw)?.let { m ->
            val path = m.groupValues[1]; val sz = m.groupValues[2]; val pr = m.groupValues[3]; val iss = m.groupValues[4]
            return when (lang) {
                StudioLanguage.BENGALI -> "$pr থেকে $path ($sz) অপসারণ করে। সমস্যা: $iss"
                StudioLanguage.ARABIC -> "يزيل $path ($sz) من $pr. المشكلة: $iss"
                StudioLanguage.CHINESE -> "从 $pr 移除 $path ($sz)。问题：$iss"
                StudioLanguage.URDU -> "$pr سے $path ($sz) ہٹاتا ہے۔ مسئلہ: $iss"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRepairProposals.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "মেরামত প্রস্তাব ($n)"
                StudioLanguage.ARABIC -> "مقترحات الإصلاح ($n)"
                StudioLanguage.CHINESE -> "修复建议 ($n)"
                StudioLanguage.URDU -> "مرمت کی تجاویز ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reReportHash.matchEntire(raw)?.let { m ->
            val id = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "রিপোর্ট #$id"
                StudioLanguage.ARABIC -> "تقرير #$id"
                StudioLanguage.CHINESE -> "报告 #$id"
                StudioLanguage.URDU -> "رپورٹ #$id"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRollbackDiff.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "রোলব্যাক পার্থক্য প্রিভিউ (${n}টি এন্ট্রি)"
                StudioLanguage.ARABIC -> "معاينة فروقات الاستعادة ($n إدخالات)"
                StudioLanguage.CHINESE -> "回滚差异预览（$n 项）"
                StudioLanguage.URDU -> "رول بیک فرق پیش نظارہ ($n اندراجات)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRoomHistory.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "রুম বিল্ড ইতিহাস ($n)"
                StudioLanguage.ARABIC -> "سجل بناء Room ($n)"
                StudioLanguage.CHINESE -> "Room 构建历史 ($n)"
                StudioLanguage.URDU -> "Room بلڈ تاریخ ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSizeDelta.matchEntire(raw)?.let { m ->
            val d = m.groupValues[1]; val sha = m.groupValues[2]; val sig = m.groupValues[3]
            return when (lang) {
                StudioLanguage.BENGALI -> "আকারের পার্থক্য: $d • SHA মিল: $sha • সিগনেচার মিল: $sig"
                StudioLanguage.ARABIC -> "فرق الحجم: $d • تطابق SHA: $sha • تطابق التوقيع: $sig"
                StudioLanguage.CHINESE -> "体积差：$d • SHA 匹配：$sha • 签名匹配：$sig"
                StudioLanguage.URDU -> "سائز فرق: $d • SHA مطابقت: $sha • سگنیچر مطابقت: $sig"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSplitPct.matchEntire(raw)?.let { m ->
            val p = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "স্প্লিট $p%"
                StudioLanguage.ARABIC -> "تقسيم $p%"
                StudioLanguage.CHINESE -> "分屏 $p%"
                StudioLanguage.URDU -> "اسپلٹ $p%"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reStashesCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "স্ট্যাশসমূহ ($n)"
                StudioLanguage.ARABIC -> "التخزين المؤقت ($n)"
                StudioLanguage.CHINESE -> "贮藏列表 ($n)"
                StudioLanguage.URDU -> "اسٹیشز ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reStepOf5Only.matchEntire(raw)?.let { m ->
            val s = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ধাপ $s / ৫"
                StudioLanguage.ARABIC -> "الخطوة $s من 5"
                StudioLanguage.CHINESE -> "第 $s/5 步"
                StudioLanguage.URDU -> "مرحلہ $s از 5"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reStepTimeline.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ধাপ টাইমলাইন ($n/১৮)"
                StudioLanguage.ARABIC -> "الخط الزمني للخطوات ($n/18)"
                StudioLanguage.CHINESE -> "步骤时间线 ($n/18)"
                StudioLanguage.URDU -> "مراحل ٹائم لائن ($n/18)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSwitchBranchWarn.matchEntire(raw)?.let { m ->
            val t = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "'$t'-এ সুইচ করলে আগে স্ট্যাশ বা কমিট না করলে অসংরক্ষিত পরিবর্তন মুছে যাবে।"
                StudioLanguage.ARABIC -> "التبديل إلى '$t' سيتجاهل التغييرات غير المعتمدة ما لم تحفظها أولًا."
                StudioLanguage.CHINESE -> "切换到 '$t' 将丢弃未提交的工作区更改，除非先贮藏或提交。"
                StudioLanguage.URDU -> "'$t' پر سوئچ کرنے سے غیر کمٹ تبدیلیاں ضائع ہو جائیں گی جب تک پہلے اسٹیش یا کمٹ نہ کریں۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        rePreRollbackSnap.matchEntire(raw)?.let { m ->
            val p = m.groupValues[1]; val n = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি ফাইল পুনরুদ্ধারের আগে TK Studio স্বয়ংক্রিয়ভাবে '$p'-এর একটি পূর্ববর্তী স্ন্যাপশট সংরক্ষণ করবে।"
                StudioLanguage.ARABIC -> "سيحفظ TK Studio تلقائيًا لقطة احتياطية لـ '$p' قبل استعادة $n ملفات."
                StudioLanguage.CHINESE -> "恢复 $n 个文件前，TK Studio 将自动为 '$p' 保存回滚前快照。"
                StudioLanguage.URDU -> "$n فائلیں بحال کرنے سے پہلے TK Studio خودکار طور پر '$p' کا پچھلا اسنیپ شاٹ محفوظ کرے گا۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reResetBranchWarn.matchEntire(raw)?.let { m ->
            val b = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "এই ধ্বংসাত্মক অ্যাকশন '$b'-এর শেষ কমিটের পরের সব স্টেজড ও আনস্টেজড পরিবর্তন বাতিল করে দেবে।"
                StudioLanguage.ARABIC -> "سيتجاهل هذا الإجراء المدمر جميع التعديلات منذ آخر اعتماد على '$b'."
                StudioLanguage.CHINESE -> "此破坏性操作将丢弃 '$b' 上自上次提交以来的所有已暂存和未暂存更改。"
                StudioLanguage.URDU -> "یہ عمل '$b' کے آخری کمٹ کے بعد کی تمام اسٹیجڈ اور ان اسٹیجڈ تبدیلیاں ضائع کر دے گا۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        rePermDeleteProj.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]; val sz = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "এটি ডিস্ক থেকে স্থায়ীভাবে ${n}টি ফাইল ($sz) মুছে ফেলবে।"
                StudioLanguage.ARABIC -> "سيؤدي هذا إلى حذف $n ملفات ($sz) نهائيًا من القرص."
                StudioLanguage.CHINESE -> "这将从磁盘永久删除 $n 个文件（$sz）。"
                StudioLanguage.URDU -> "یہ ڈسک سے مستقل طور پر $n فائلیں ($sz) حذف کر دے گا۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reUploadFile.matchEntire(raw)?.let { m ->
            val f = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "$f আপলোড করুন"
                StudioLanguage.ARABIC -> "رفع $f"
                StudioLanguage.CHINESE -> "上传 $f"
                StudioLanguage.URDU -> "$f اپ لوڈ کریں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reWorkflowRuns.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ওয়ার্কফ্লো রান ($n)"
                StudioLanguage.ARABIC -> "تشغيلات سير العمل ($n)"
                StudioLanguage.CHINESE -> "工作流运行 ($n)"
                StudioLanguage.URDU -> "ورک فلو رنز ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reWorkflowsCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ওয়ার্কফ্লোসমূহ ($n)"
                StudioLanguage.ARABIC -> "سير العمل ($n)"
                StudioLanguage.CHINESE -> "工作流 ($n)"
                StudioLanguage.URDU -> "ورک فلوز ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reUnknownAppsPrompt.matchEntire(raw)?.let { m ->
            val apk = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "$apk সরাসরি ইনস্টল করতে TK Studio-এর জন্য 'Install unknown apps' অনুমতি প্রয়োজন। Settings-এ টগলটি চালু করে ফিরে আসুন।"
                StudioLanguage.ARABIC -> "يتطلب Android إذن 'تثبيت التطبيقات غير المعروفة' لكي يثبّت TK Studio الحزمة $apk مباشرة. فعّل الخيار في الإعدادات ثم ارجع للبدء."
                StudioLanguage.CHINESE -> "Android 需要为 TK Studio 开启“安装未知应用”权限才能直接安装 $apk。请在设置中开启开关后返回。"
                StudioLanguage.URDU -> "$apk کو براہ راست انسٹال کرنے کے لیے TK Studio کو 'Install unknown apps' اجازت درکار ہے۔ ترتیبات میں ٹوگل آن کر کے واپس آئیں۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reVerifiedEnginesReady.matchEntire(raw)?.let { m ->
            val a = m.groupValues[1]; val b = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "$a/${b}টি যাচাইকৃত বিল্ড ইঞ্জিন প্রস্তুত"
                StudioLanguage.ARABIC -> "$a/$b محركات بناء موثّقة جاهزة"
                StudioLanguage.CHINESE -> "$a/$b 个已验证构建引擎就绪"
                StudioLanguage.URDU -> "$a/$b تصدیق شدہ بلڈ انجن تیار"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSyntaxErrorsDetected.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি সিনট্যাক্স বা প্রজেক্ট কনফিগ ত্রুটি শনাক্ত হয়েছে — বিল্ডের আগে চিহ্নিত file:line ঠিক করুন।"
                StudioLanguage.ARABIC -> "تم اكتشاف $n أخطاء في الصيغة أو إعداد المشروع — أصلح الموضع المشار إليه قبل البناء."
                StudioLanguage.CHINESE -> "检测到 $n 个语法或项目配置错误 — 请先修复标出的文件与行号后再构建。"
                StudioLanguage.URDU -> "$n نحو یا پروجیکٹ کنفگ خرابیاں ملیں — بلڈ سے پہلے نشان زد file:line ٹھیک کریں۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRunWorkflowName.matchEntire(raw)?.let { m ->
            val wf = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "$wf চালান"
                StudioLanguage.ARABIC -> "تشغيل $wf"
                StudioLanguage.CHINESE -> "运行 $wf"
                StudioLanguage.URDU -> "$wf چلائیں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reFixKotlinLine.matchEntire(raw)?.let { m ->
            val f = m.groupValues[1]; val ln = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "লাইভ কোডিংয়ে $f ফাইলটি লাইন $ln-এ খুলুন এবং সিনট্যাক্স ত্রুটি ঠিক করুন।"
                StudioLanguage.ARABIC -> "افتح $f عند السطر $ln في البرمجة الحية وأصلح خطأ الصيغة."
                StudioLanguage.CHINESE -> "在实时编码中打开 $f 第 $ln 行并修复语法错误。"
                StudioLanguage.URDU -> "لائیو کوڈنگ میں $f کو لائن $ln پر کھولیں اور نحو کی خرابی ٹھیک کریں۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reFixJavaLine.matchEntire(raw)?.let { m ->
            val f = m.groupValues[1]; val ln = m.groupValues[2]
            return when (lang) {
                StudioLanguage.BENGALI -> "$f ফাইলটি লাইন $ln-এ খুলুন এবং Java সিনট্যাক্স বা ডেলিমিটার ঠিক করুন।"
                StudioLanguage.ARABIC -> "افتح $f عند السطر $ln وأصلح صيغة Java أو الفواصل."
                StudioLanguage.CHINESE -> "打开 $f 第 $ln 行并修复 Java 语法或分隔符。"
                StudioLanguage.URDU -> "$f کو لائن $ln پر کھولیں اور Java نحو یا ڈیمی لیٹر ٹھیک کریں۔"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRecentBuildFail.matchEntire(raw)?.let { m ->
            val st = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "সাম্প্রতিক বিল্ড ব্যর্থ ($st)"
                StudioLanguage.ARABIC -> "فشل البناء الأخير ($st)"
                StudioLanguage.CHINESE -> "最近构建失败 ($st)"
                StudioLanguage.URDU -> "حالیہ بلڈ ناکام ($st)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reOpenWithShare.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "ওপেন-উইথ / শেয়ার: $n"
                StudioLanguage.ARABIC -> "فتح / مشاركة: $n"
                StudioLanguage.CHINESE -> "打开方式 / 分享：$n"
                StudioLanguage.URDU -> "اوپن وِد / شیئر: $n"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSplitsCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "${n}টি স্প্লিট"
                StudioLanguage.ARABIC -> "$n حزم مقسمة"
                StudioLanguage.CHINESE -> "$n 个分包"
                StudioLanguage.URDU -> "$n اسپلٹس"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSavedPct.matchEntire(raw)?.let { m ->
            val pct = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "$pct% সাশ্রয়"
                StudioLanguage.ARABIC -> "تم توفير $pct%"
                StudioLanguage.CHINESE -> "已节省 $pct%"
                StudioLanguage.URDU -> "$pct% بچت"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reApkTaskMergeApp.matchEntire(raw)?.let { m ->
            val pkg = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "স্প্লিট অ্যাপ মার্জ হচ্ছে ($pkg)"
                StudioLanguage.ARABIC -> "جارٍ دمج التطبيق المقسم ($pkg)"
                StudioLanguage.CHINESE -> "正在合并拆分应用 ($pkg)"
                StudioLanguage.URDU -> "اسپلٹ ایپ مرج ہو رہی ہے ($pkg)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reApkTaskMergeBundle.matchEntire(raw)?.let { m ->
            val name = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "AntiSplit মার্জ ($name)"
                StudioLanguage.ARABIC -> "دمج AntiSplit ($name)"
                StudioLanguage.CHINESE -> "AntiSplit 合并 ($name)"
                StudioLanguage.URDU -> "AntiSplit مرج ($name)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reApkTaskCompress.matchEntire(raw)?.let { m ->
            val name = m.groupValues[1]
            return when (lang) {
                StudioLanguage.BENGALI -> "APK কম্প্রেস হচ্ছে ($name)"
                StudioLanguage.ARABIC -> "جارٍ ضغط APK ($name)"
                StudioLanguage.CHINESE -> "正在压缩 APK ($name)"
                StudioLanguage.URDU -> "APK کمپریس ہو رہا ہے ($name)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        return null
    }
}
