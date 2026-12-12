package com.example.data

internal object LocalizationUiPatterns {
    private val reProjectCount = Regex("""^(\d+) project\(s\)$""")
    private val reItemCount = Regex("""^(\d+) items$""")
    private val reFileCount = Regex("""^(\d+) files$""")
    private val reSnapshotCount = Regex("""^(\d+) snapshots$""")
    private val reCacheCount = Regex("""^(\d+) cache$""")
    private val reStepsDone = Regex("""^(\d+) steps done$""")
    private val reGuidedLabs = Regex("""^(\d+) Guided Labs$""")
    private val reEntriesCount = Regex("""^(\d+) entries$""")
    private val reDiagCount = Regex("""^(\d+) diagnostic\(s\)$""")
    private val reDurationMin = Regex("""^(.+?) • (\d+) min$""")
    private val reReadyTools = Regex("""^Ready • (\d+)/(\d+) Tools$""")
    private val rePipelinePct = Regex("""^Pipeline: (.+?) \((\d+)%\)$""")
    private val reStepOf5 = Regex("""^Step (\d+) of 5 • (.+)$""")
    private val reOutputCount = Regex("""^Build Outputs \((\d+)\)$""")
    private val reKeystoreCount = Regex("""^Keystore Manager \((\d+)\)$""")
    private val reProjectMgrCount = Regex("""^Project Manager \((\d+)\)$""")
    private val reSnapshotsHeader = Regex("""^Snapshots \((\d+)\)$""")
    private val reFindingsHeader = Regex("""^Audit Findings \((\d+)\)$""")
    private val reStoredKeysHeader = Regex("""^Stored Keys \((\d+)\)$""")
    private val reLatestBuild = Regex("""^Latest Build: (.+)$""")
    private val reTargetPref = Regex("""^Target: (.+)$""")
    private val reDeleteQuoted = Regex("""^Delete '(.+)'\?$""")
    private val reRestoreQuoted = Regex("""^Restore '(.+)'\?$""")
    private val reValidateQuoted = Regex("""^Validate '(.+)'$""")
    private val reUnlockKeyQuoted = Regex("""^Unlock Signing Key '(.+)'$""")
    private val reEditUiElement = Regex("""^Edit UI Element \((.+)\)$""")
    private val reFullscreenPrev = Regex("""^Fullscreen Preview • (.+)$""")
    private val reFontSizeSp = Regex("""^Font Size: (\d+) sp$""")
    private val reTabWidthSp = Regex("""^Tab Width: (\d+) spaces$""")
    private val reGlowInt = Regex("""^Glow Intensity: (\d+)%$""")
    private val reGlassOpacity = Regex("""^Glass Surface Opacity: (\d+)%$""")
    private val reTextScale = Regex("""^Text Scale: (\d+)%$""")
    private val reActiveTextScale = Regex("""^Active Text Scale (\d+)%$""")
    private val reWorkers = Regex("""^Max Build Workers: (\d+)$""")
    private val reRecentLimit = Regex("""^Recent Projects on Home: (\d+)$""")
    private val reSplitRatio = Regex("""^Default Split Ratio: (\d+)%$""")
    private val reTargetSize = Regex("""^Target Size: (\d+)x(\d+) px$""")
    private val reQualityPct = Regex("""^Compression Quality: (\d+)%$""")
    private val reGenPng = Regex("""^Generate (\d+)px PNG$""")
    private val reBuildReportNum = Regex("""^Build Report #(.+)$""")
    private val reExportFmt = Regex("""^Export (.+)$""")
    private val reSavingOut = Regex("""^Saving (.+) to device Downloads\.\.\.$""")
    private val reSavedToPath = Regex("""^Saved to (.+)$""")
    private val rePwdForAlias = Regex("""^Password for (.+)$""")
    private val reEditorStatus = Regex("""^Ln (\d+) • (\d+) lines • (\d+) chars$""")

    fun translateDynamic(raw: String, langCode: String): String? {
        reProjectCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি প্রজেক্ট"
                StudioLanguage.ARABIC -> "$n مشروع"
                StudioLanguage.CHINESE -> "$n 个项目"
                StudioLanguage.URDU -> "$n پروجیکٹ"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reItemCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি আইটেম"
                StudioLanguage.ARABIC -> "$n عناصر"
                StudioLanguage.CHINESE -> "$n 项"
                StudioLanguage.URDU -> "$n آئٹمز"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reFileCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি ফাইল"
                StudioLanguage.ARABIC -> "$n ملفات"
                StudioLanguage.CHINESE -> "$n 个文件"
                StudioLanguage.URDU -> "$n فائلیں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSnapshotCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি স্ন্যাপশট"
                StudioLanguage.ARABIC -> "$n لقطات"
                StudioLanguage.CHINESE -> "$n 个快照"
                StudioLanguage.URDU -> "$n اسنیپ شاٹس"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reCacheCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি ক্যাশ"
                StudioLanguage.ARABIC -> "$n ذاكرة مؤقتة"
                StudioLanguage.CHINESE -> "$n 项缓存"
                StudioLanguage.URDU -> "$n کیش"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reStepsDone.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি ধাপ সম্পন্ন"
                StudioLanguage.ARABIC -> "$n خطوات مكتملة"
                StudioLanguage.CHINESE -> "已完成 $n 步"
                StudioLanguage.URDU -> "$n مراحل مکمل"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGuidedLabs.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি গাইডেড ল্যাব"
                StudioLanguage.ARABIC -> "$n مختبرات إرشادية"
                StudioLanguage.CHINESE -> "$n 节指导实验"
                StudioLanguage.URDU -> "$n گائیڈڈ لیبز"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reEntriesCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি এন্ট্রি"
                StudioLanguage.ARABIC -> "$n إدخالات"
                StudioLanguage.CHINESE -> "$n 个条目"
                StudioLanguage.URDU -> "$n اندراجات"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reDiagCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}টি ডায়াগনস্টিক"
                StudioLanguage.ARABIC -> "$n تشخيصات"
                StudioLanguage.CHINESE -> "$n 项诊断"
                StudioLanguage.URDU -> "$n تشخیص"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reDurationMin.matchEntire(raw)?.let { m ->
            val prefix = LocalizationUiDictionary.translate(m.groupValues[1], langCode)
            val mins = m.groupValues[2]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "$prefix • $mins মিনিট"
                StudioLanguage.ARABIC -> "$prefix • $mins دقيقة"
                StudioLanguage.CHINESE -> "$prefix • $mins 分钟"
                StudioLanguage.URDU -> "$prefix • $mins منٹ"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reReadyTools.matchEntire(raw)?.let { m ->
            val a = m.groupValues[1]
            val b = m.groupValues[2]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "প্রস্তুত • $a/$b টুলস"
                StudioLanguage.ARABIC -> "جاهز • $a/$b أدوات"
                StudioLanguage.CHINESE -> "就绪 • $a/$b 工具"
                StudioLanguage.URDU -> "تیار • $a/$b ٹولز"
                StudioLanguage.ENGLISH -> raw
            }
        }
        rePipelinePct.matchEntire(raw)?.let { m ->
            val stage = LocalizationUiDictionary.translate(m.groupValues[1], langCode)
            val pct = m.groupValues[2]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "পাইপলাইন: $stage ($pct%)"
                StudioLanguage.ARABIC -> "مسار البناء: $stage ($pct%)"
                StudioLanguage.CHINESE -> "流水线：$stage ($pct%)"
                StudioLanguage.URDU -> "پائپ لائن: $stage ($pct%)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reStepOf5.matchEntire(raw)?.let { m ->
            val idx = m.groupValues[1]
            val stepName = LocalizationUiDictionary.translate(m.groupValues[2], langCode)
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "ধাপ $idx / ৫ • $stepName"
                StudioLanguage.ARABIC -> "الخطوة $idx من 5 • $stepName"
                StudioLanguage.CHINESE -> "第 $idx/5 步 • $stepName"
                StudioLanguage.URDU -> "مرحلہ $idx از 5 • $stepName"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reOutputCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "বিল্ড আউটপুট ($n)"
                StudioLanguage.ARABIC -> "مخرجات البناء ($n)"
                StudioLanguage.CHINESE -> "构建产物 ($n)"
                StudioLanguage.URDU -> "بلڈ آؤٹ پٹس ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reKeystoreCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "কীস্টোর ম্যানেজার ($n)"
                StudioLanguage.ARABIC -> "مدير مخازن المفاتيح ($n)"
                StudioLanguage.CHINESE -> "密钥库管理器 ($n)"
                StudioLanguage.URDU -> "کی اسٹور مینیجر ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reProjectMgrCount.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "প্রজেক্ট ম্যানেজার ($n)"
                StudioLanguage.ARABIC -> "مدير المشاريع ($n)"
                StudioLanguage.CHINESE -> "项目管理 ($n)"
                StudioLanguage.URDU -> "پروجیکٹ مینیجر ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSnapshotsHeader.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "স্ন্যাপশটসমূহ ($n)"
                StudioLanguage.ARABIC -> "اللقطات ($n)"
                StudioLanguage.CHINESE -> "快照列表 ($n)"
                StudioLanguage.URDU -> "اسنیپ شاٹس ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reFindingsHeader.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "অডিট ফলাফল ($n)"
                StudioLanguage.ARABIC -> "نتائج التدقيق ($n)"
                StudioLanguage.CHINESE -> "审计发现 ($n)"
                StudioLanguage.URDU -> "آڈٹ نتائج ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reStoredKeysHeader.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "সংরক্ষিত কী ($n)"
                StudioLanguage.ARABIC -> "المفاتيح المحفوظة ($n)"
                StudioLanguage.CHINESE -> "已保存密钥 ($n)"
                StudioLanguage.URDU -> "محفوظ کلیدیں ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reLatestBuild.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "সর্বশেষ বিল্ড: $n"
                StudioLanguage.ARABIC -> "أحدث بناء: $n"
                StudioLanguage.CHINESE -> "最新构建：$n"
                StudioLanguage.URDU -> "تازہ ترین بلڈ: $n"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reTargetPref.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "লক্ষ্য: $n"
                StudioLanguage.ARABIC -> "الهدف: $n"
                StudioLanguage.CHINESE -> "目标：$n"
                StudioLanguage.URDU -> "ہدف: $n"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reDeleteQuoted.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "'$n' মুছবেন?"
                StudioLanguage.ARABIC -> "حذف '$n'؟"
                StudioLanguage.CHINESE -> "删除 '$n'？"
                StudioLanguage.URDU -> "'$n' حذف کریں؟"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRestoreQuoted.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "'$n' পুনরুদ্ধার করবেন?"
                StudioLanguage.ARABIC -> "استعادة '$n'؟"
                StudioLanguage.CHINESE -> "恢复 '$n'？"
                StudioLanguage.URDU -> "'$n' بحال کریں؟"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reValidateQuoted.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "'$n' যাচাই করুন"
                StudioLanguage.ARABIC -> "التحقق من '$n'"
                StudioLanguage.CHINESE -> "验证 '$n'"
                StudioLanguage.URDU -> "'$n' کی تصدیق کریں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reUnlockKeyQuoted.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "সাইনিং কী '$n' আনলক করুন"
                StudioLanguage.ARABIC -> "فتح مفتاح التوقيع '$n'"
                StudioLanguage.CHINESE -> "解锁签名密钥 '$n'"
                StudioLanguage.URDU -> "سائننگ کی '$n' ان لاک کریں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reEditUiElement.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "UI উপাদান এডিট ($n)"
                StudioLanguage.ARABIC -> "تعديل عنصر الواجهة ($n)"
                StudioLanguage.CHINESE -> "编辑界面元素 ($n)"
                StudioLanguage.URDU -> "UI عنصر ترمیم ($n)"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reFullscreenPrev.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "পূর্ণ পর্দা প্রিভিউ • $n"
                StudioLanguage.ARABIC -> "معاينة ملء الشاشة • $n"
                StudioLanguage.CHINESE -> "全屏预览 • $n"
                StudioLanguage.URDU -> "فل اسکرین پیش نظارہ • $n"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reFontSizeSp.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "ফন্টের আকার: $n sp"
                StudioLanguage.ARABIC -> "حجم الخط: $n sp"
                StudioLanguage.CHINESE -> "字体大小：$n sp"
                StudioLanguage.URDU -> "فونٹ سائز: $n sp"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reTabWidthSp.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "ট্যাব প্রস্থ: $n স্পেস"
                StudioLanguage.ARABIC -> "عرض المسافة: $n مسافات"
                StudioLanguage.CHINESE -> "制表符宽度：$n 空格"
                StudioLanguage.URDU -> "ٹیب چوڑائی: $n اسپیس"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGlowInt.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "গ্লো তীব্রতা: $n%"
                StudioLanguage.ARABIC -> "شدة التوهج: $n%"
                StudioLanguage.CHINESE -> "发光强度：$n%"
                StudioLanguage.URDU -> "گلو شدت: $n%"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGlassOpacity.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "গ্লাস স্বচ্ছতা: $n%"
                StudioLanguage.ARABIC -> "شفافية السطح الزجاجي: $n%"
                StudioLanguage.CHINESE -> "玻璃表面透明度：$n%"
                StudioLanguage.URDU -> "گلاس سطح کی شفافیت: $n%"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reTextScale.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "টেক্সট স্কেল: $n%"
                StudioLanguage.ARABIC -> "مقياس النص: $n%"
                StudioLanguage.CHINESE -> "字体缩放：$n%"
                StudioLanguage.URDU -> "ٹیکسٹ اسکیل: $n%"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reActiveTextScale.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "সক্রিয় টেক্সট স্কেল $n%"
                StudioLanguage.ARABIC -> "مقياس النص النشط $n%"
                StudioLanguage.CHINESE -> "当前字体缩放 $n%"
                StudioLanguage.URDU -> "فعال ٹیکسٹ اسکیل $n%"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reWorkers.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "সর্বোচ্চ বিল্ড ওয়ার্কার: $n"
                StudioLanguage.ARABIC -> "الحد الأقصى لعمال البناء: $n"
                StudioLanguage.CHINESE -> "最大构建工作线程：$n"
                StudioLanguage.URDU -> "زیادہ سے زیادہ بلڈ ورکرز: $n"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reRecentLimit.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "হোমে সাম্প্রতিক প্রজেক্ট: $n"
                StudioLanguage.ARABIC -> "المشاريع الأخيرة بالرئيسية: $n"
                StudioLanguage.CHINESE -> "主页最近项目数：$n"
                StudioLanguage.URDU -> "ہوم پر حالیہ پروجیکٹس: $n"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSplitRatio.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "ডিফল্ট স্প্লিট অনুপাত: $n%"
                StudioLanguage.ARABIC -> "نسبة التقسيم الافتراضية: $n%"
                StudioLanguage.CHINESE -> "默认分屏比例：$n%"
                StudioLanguage.URDU -> "ڈیفالٹ اسپلٹ تناسب: $n%"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reTargetSize.matchEntire(raw)?.let { m ->
            val a = m.groupValues[1]
            val b = m.groupValues[2]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "লক্ষ্য আকার: ${a}x${b} px"
                StudioLanguage.ARABIC -> "الحجم المستهدف: ${a}x${b} بكسل"
                StudioLanguage.CHINESE -> "目标尺寸：${a}x${b} px"
                StudioLanguage.URDU -> "ہدف سائز: ${a}x${b} px"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reQualityPct.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "কম্প্রেশন মান: $n%"
                StudioLanguage.ARABIC -> "جودة الضغط: $n%"
                StudioLanguage.CHINESE -> "压缩质量：$n%"
                StudioLanguage.URDU -> "کمپریشن کوالٹی: $n%"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reGenPng.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "${n}px PNG তৈরি করুন"
                StudioLanguage.ARABIC -> "توليد ${n}px PNG"
                StudioLanguage.CHINESE -> "生成 ${n}px PNG"
                StudioLanguage.URDU -> "${n}px PNG بنائیں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reBuildReportNum.matchEntire(raw)?.let { m ->
            val n = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "বিল্ড রিপোর্ট #$n"
                StudioLanguage.ARABIC -> "تقرير البناء #$n"
                StudioLanguage.CHINESE -> "构建报告 #$n"
                StudioLanguage.URDU -> "بلڈ رپورٹ #$n"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reExportFmt.matchEntire(raw)?.let { m ->
            val inner = LocalizationUiDictionary.translate(m.groupValues[1], langCode)
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "$inner এক্সপোর্ট করুন"
                StudioLanguage.ARABIC -> "تصدير $inner"
                StudioLanguage.CHINESE -> "导出 $inner"
                StudioLanguage.URDU -> "$inner ایکسپورٹ کریں"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSavingOut.matchEntire(raw)?.let { m ->
            val f = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "ডিভাইস Downloads-এ $f সংরক্ষণ হচ্ছে..."
                StudioLanguage.ARABIC -> "جارٍ حفظ $f في التنزيلات..."
                StudioLanguage.CHINESE -> "正在保存 $f 到设备下载目录..."
                StudioLanguage.URDU -> "ڈیوائس ڈاؤن لوڈز میں $f محفوظ ہو رہا ہے..."
                StudioLanguage.ENGLISH -> raw
            }
        }
        reSavedToPath.matchEntire(raw)?.let { m ->
            val p = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "সংরক্ষিত হয়েছে: $p"
                StudioLanguage.ARABIC -> "تم الحفظ في: $p"
                StudioLanguage.CHINESE -> "已保存至：$p"
                StudioLanguage.URDU -> "محفوظ ہوگیا: $p"
                StudioLanguage.ENGLISH -> raw
            }
        }
        rePwdForAlias.matchEntire(raw)?.let { m ->
            val alias = m.groupValues[1]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "$alias-এর পাসওয়ার্ড"
                StudioLanguage.ARABIC -> "كلمة مرور $alias"
                StudioLanguage.CHINESE -> "$alias 的密码"
                StudioLanguage.URDU -> "$alias کا پاس ورڈ"
                StudioLanguage.ENGLISH -> raw
            }
        }
        reEditorStatus.matchEntire(raw)?.let { m ->
            val ln = m.groupValues[1]
            val lines = m.groupValues[2]
            val chars = m.groupValues[3]
            return when (StudioLanguage.fromCode(langCode)) {
                StudioLanguage.BENGALI -> "লাইন $ln • $lines লাইন • $chars অক্ষর"
                StudioLanguage.ARABIC -> "سطر $ln • $lines أسطر • $chars حرف"
                StudioLanguage.CHINESE -> "第 $ln 行 • 共 $lines 行 • $chars 字符"
                StudioLanguage.URDU -> "لائن $ln • $lines سطریں • $chars حروف"
                StudioLanguage.ENGLISH -> raw
            }
        }
        LocalizationUiPatternsExtra.translateDynamic(raw, langCode)?.let { return it }
        return null
    }
}
