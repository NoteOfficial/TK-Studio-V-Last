package com.example.data

internal data class UiTrRow(
    val bn: String,
    val ar: String,
    val zh: String,
    val ur: String
) {
    fun get(code: String): String = when (StudioLanguage.fromCode(code)) {
        StudioLanguage.BENGALI -> bn
        StudioLanguage.ARABIC -> ar
        StudioLanguage.CHINESE -> zh
        StudioLanguage.URDU -> ur
        StudioLanguage.ENGLISH -> ""
    }
}

internal object LocalizationUiDictionary {
    fun lookupExact(raw: String, langCode: String): String? {
        val exact = corePhrases[raw]
            ?: LocalizationUiDictionaryPart2.extraPhrases[raw]
            ?: LocalizationUiDictionaryPart3.phrases[raw]
            ?: LocalizationUiDictionaryPart4.phrases[raw]
            ?: LocalizationUiDictionaryPart5.phrases[raw]
        if (exact != null) return exact.get(langCode)
        val trimmed = raw.trim()
        if (trimmed != raw) {
            val found = corePhrases[trimmed]
                ?: LocalizationUiDictionaryPart2.extraPhrases[trimmed]
                ?: LocalizationUiDictionaryPart3.phrases[trimmed]
                ?: LocalizationUiDictionaryPart4.phrases[trimmed]
                ?: LocalizationUiDictionaryPart5.phrases[trimmed]
            if (found != null) return raw.replace(trimmed, found.get(langCode))
        }
        return null
    }

    fun translate(raw: String, langCode: String): String {
        if (langCode == "en" || raw.isBlank()) return raw
        lookupExact(raw, langCode)?.let { return it }
        LocalizationUiPatterns.translateDynamic(raw, langCode)?.let { return it }
        return raw
    }

    internal val corePhrases: Map<String, UiTrRow> = mapOf(
        // Common Actions & Navigation
        "Back" to UiTrRow("ফিরে যান", "رجوع", "返回", "واپس"),
        "Cancel" to UiTrRow("বাতিল", "إلغاء", "取消", "منسوخ"),
        "Close" to UiTrRow("বন্ধ করুন", "إغلاق", "关闭", "بند کریں"),
        "Confirm" to UiTrRow("নিশ্চিত করুন", "تأكيد", "确认", "تصدیق"),
        "Save" to UiTrRow("সংরক্ষণ", "حفظ", "保存", "محفوظ کریں"),
        "Save As" to UiTrRow("ভিন্ন নামে সংরক্ষণ", "حفظ باسم", "另存为", "بطور محفوظ کریں"),
        "Save As..." to UiTrRow("ভিন্ন নামে সংরক্ষণ...", "حفظ باسم...", "另存为...", "بطور محفوظ کریں..."),
        "Saving..." to UiTrRow("সংরক্ষণ হচ্ছে...", "جارٍ الحفظ...", "正在保存...", "محفوظ ہو رہا ہے..."),
        "Done" to UiTrRow("সম্পন্ন", "تم", "完成", "مکمل"),
        "OK" to UiTrRow("ঠিক আছে", "موافق", "确定", "ٹھیک ہے"),
        "NO" to UiTrRow("না", "لا", "否", "نہیں"),
        "Later" to UiTrRow("পরে", "لاحقًا", "稍后", "بعد میں"),
        "Allow" to UiTrRow("অনুমতি দিন", "سماح", "允许", "اجازت دیں"),
        "Granted" to UiTrRow("অনুমতি প্রাপ্ত", "ممنوح", "已授权", "منظور شدہ"),
        "Active" to UiTrRow("সক্রিয়", "نشط", "已启用", "فعال"),
        "Off" to UiTrRow("বন্ধ", "متوقف", "关闭", "بند"),
        "Enabled" to UiTrRow("সক্রিয়", "مفعّل", "已启用", "فعال"),
        "Disabled" to UiTrRow("নিষ্ক্রিয়", "معطّل", "已禁用", "غیر فعال"),
        "Retry" to UiTrRow("আবার চেষ্টা", "إعادة المحاولة", "重试", "دوبارہ کوشش"),
        "Diagnostics" to UiTrRow("ডায়াগনস্টিকস", "التشخيص", "诊断", "تشخیص"),
        "Cancel Task" to UiTrRow("কাজ বাতিল করুন", "إلغاء المهمة", "取消任务", "کام منسوخ کریں"),
        "Create" to UiTrRow("তৈরি করুন", "إنشاء", "创建", "بنائیں"),
        "Delete" to UiTrRow("মুছুন", "حذف", "删除", "حذف کریں"),
        "Rename" to UiTrRow("নাম বদলান", "إعادة تسمية", "重命名", "نام تبدیل کریں"),
        "Duplicate" to UiTrRow("কপি তৈরি", "تكرار", "复制", "نقل بنائیں"),
        "Archive" to UiTrRow("আর্কাইভ", "أرشفة", "归档", "آرکائیو"),
        "Unarchive" to UiTrRow("আর্কাইভ সরান", "إلغاء الأرشفة", "取消归档", "آرکائیو ختم کریں"),
        "Backup" to UiTrRow("ব্যাকআপ", "نسخ احتياطي", "备份", "بیک اپ"),
        "Restore" to UiTrRow("রিস্টোর", "استعادة", "恢复", "بحال کریں"),
        "Dismiss" to UiTrRow("বাতিল", "تجاهل", "忽略", "نظرانداز کریں"),
        "Scan" to UiTrRow("স্ক্যান", "فحص", "扫描", "اسکین"),
        "Verify" to UiTrRow("যাচাই", "تحقق", "验证", "تصدیق"),
        "Inspect" to UiTrRow("পরীক্ষা", "فحص", "检查", "معائنہ"),
        "Share" to UiTrRow("শেয়ার", "مشاركة", "分享", "شیئر"),
        "Copy" to UiTrRow("কপি", "نسخ", "复制", "کاپی"),
        "Export" to UiTrRow("এক্সপোর্ট", "تصدير", "导出", "ایکسپورٹ"),
        "Import" to UiTrRow("ইম্পোর্ট", "استيراد", "导入", "امپورٹ"),
        "Download" to UiTrRow("ডাউনলোড", "تنزيل", "下载", "ڈاؤن لوڈ"),
        "Downloaded" to UiTrRow("ডাউনলোড সম্পন্ন", "تم التنزيل", "已下载", "ڈاؤن لوڈ ہو گیا"),
        "Install" to UiTrRow("ইনস্টল", "تثبيت", "安装", "انسٹال"),
        "Next" to UiTrRow("পরবর্তী", "التالي", "下一步", "اگلا"),
        "Clear" to UiTrRow("মুছুন", "مسح", "清空", "صاف کریں"),
        "Apply" to UiTrRow("প্রয়োগ করুন", "تطبيق", "应用", "لاگو کریں"),
        "Open" to UiTrRow("খুলুন", "فتح", "打开", "کھولیں"),
        "Ready" to UiTrRow("প্রস্তুত", "جاهز", "就绪", "تیار"),
        "Missing" to UiTrRow("অনুপস্থিত", "مفقود", "缺失", "غائب"),
        "Add" to UiTrRow("যোগ করুন", "إضافة", "添加", "شامل کریں"),
        "Remove" to UiTrRow("সরান", "إزالة", "移除", "ہٹائیں"),
        "Edit" to UiTrRow("এডিট", "تحرير", "编辑", "ترمیم"),
        "Generate" to UiTrRow("তৈরি করুন", "توليد", "生成", "بنائیں"),
        "Search" to UiTrRow("খুঁজুন", "بحث", "搜索", "تلاش"),
        "Clear search" to UiTrRow("খোঁজা মুছুন", "مسح البحث", "清除搜索", "تلاش صاف کریں"),
        "Stopped" to UiTrRow("বন্ধ", "متوقف", "已停止", "رکا ہوا"),
        "Idle" to UiTrRow("নিষ্ক্রিয়", "خامل", "空闲", "غیر فعال"),
        "All" to UiTrRow("সব", "الكل", "全部", "تمام"),
        "Recent" to UiTrRow("সাম্প্রতিক", "الأخيرة", "最近", "حالیہ"),
        "Favorite" to UiTrRow("পছন্দ", "المفضلة", "收藏", "پسندیدہ"),
        "Archived" to UiTrRow("আর্কাইভড", "المؤرشفة", "已归档", "آرکائیو شدہ"),
        "All Types" to UiTrRow("সব ধরন", "جميع الأنواع", "全部类型", "تمام اقسام"),

        // Project Types & Enums
        "Web App" to UiTrRow("ওয়েব অ্যাপ", "تطبيق ويب", "Web 应用", "ویب ایپ"),
        "Web-to-APK" to UiTrRow("Web-to-APK", "Web-to-APK", "Web 转 APK", "Web-to-APK"),
        "Android Kotlin" to UiTrRow("Android Kotlin", "Android Kotlin", "Android Kotlin", "Android Kotlin"),
        "Next.js / React" to UiTrRow("Next.js / React", "Next.js / React", "Next.js / React", "Next.js / React"),
        "Java Android" to UiTrRow("Java Android", "Java Android", "Java Android", "Java Android"),
        "Python App" to UiTrRow("Python অ্যাপ", "تطبيق Python", "Python 应用", "Python ایپ"),
        "Blank Workspace" to UiTrRow("ফাঁকা ওয়ার্কস্পেস", "مساحة فارغة", "空白工作区", "خالی ورک اسپیس"),
        "Name (A-Z)" to UiTrRow("নাম (A-Z)", "الاسم (A-Z)", "名称 (A-Z)", "نام (A-Z)"),
        "Size (Largest)" to UiTrRow("আকার (বড়)", "الحجم (الأكبر)", "大小 (从大到小)", "سائز (بڑا)"),
        "Recently Modified" to UiTrRow("সাম্প্রতিক পরিবর্তিত", "المعدلة مؤخرًا", "最近修改", "حالیہ ترمیم شدہ"),
        "File Type" to UiTrRow("ফাইলের ধরন", "نوع الملف", "文件类型", "فائل کی قسم"),
        "Mobile 360dp" to UiTrRow("মোবাইল 360dp", "جوال 360dp", "手机 360dp", "موبائل 360dp"),
        "Tablet 768dp" to UiTrRow("ট্যাবলেট 768dp", "لوحي 768dp", "平板 768dp", "ٹیبلٹ 768dp"),
        "Full Width" to UiTrRow("সম্পূর্ণ প্রস্থ", "عرض كامل", "全宽", "مکمل چوڑائی"),
        "Split" to UiTrRow("স্প্লিট", "مقسم", "分屏", "اسپلٹ"),
        "Editor" to UiTrRow("এডিটর", "المحرر", "编辑器", "ایڈیٹر"),
        "Preview" to UiTrRow("প্রিভিউ", "معاينة", "预览", "پیش نظارہ"),
        "Auto Build" to UiTrRow("অটো বিল্ড", "بناء تلقائي", "自动构建", "آٹو بلڈ"),
        "Manual Build" to UiTrRow("ম্যানুয়াল বিল্ড", "بناء يدوي", "手动构建", "دستی بلڈ"),
        "Custom Build" to UiTrRow("কাস্টম বিল্ড", "بناء مخصص", "自定义构建", "حسب ضرورت بلڈ"),
        "Auto" to UiTrRow("অটো", "تلقائي", "自动", "آٹو"),
        "Manual" to UiTrRow("ম্যানুয়াল", "يدوي", "手动", "دستی"),
        "Custom" to UiTrRow("কাস্টম", "مخصص", "自定义", "کسٹم"),
        "Fast" to UiTrRow("দ্রুত", "سريع", "快速", "تیز"),
        "Stable" to UiTrRow("স্থিতিশীল", "مستقر", "稳定", "مستحکم"),
        "Clean" to UiTrRow("ক্লিন", "نظيف", "清理", "کلین"),
        "Low RAM" to UiTrRow("কম RAM", "ذاكرة منخفضة", "低内存", "کم RAM"),
        "Debug" to UiTrRow("ডিবাগ", "تصحيح", "调试版", "ڈیبگ"),
        "Release" to UiTrRow("রিলিজ", "إصدار", "发布版", "ریلیز"),
        "Web-to-APK Bundle" to UiTrRow("Web-to-APK বান্ডিল", "حزمة Web-to-APK", "Web-to-APK 包", "Web-to-APK بنڈل"),
        "Native Android" to UiTrRow("নেটিভ Android", "Android أصلي", "原生 Android", "نیٹو Android"),
        "Signed APK (.apk)" to UiTrRow("সাইনড APK (.apk)", "APK موقّع (.apk)", "已签名 APK (.apk)", "سائنڈ APK (.apk)"),
        "App Bundle (.aab)" to UiTrRow("অ্যাপ বান্ডিল (.aab)", "حزمة التطبيق (.aab)", "应用包 (.aab)", "ایپ بنڈل (.aab)"),
        "APK + AAB Both" to UiTrRow("APK ও AAB উভয়", "APK و AAB معًا", "同时生成 APK + AAB", "APK اور AAB دونوں"),
        "Plain Text (.txt)" to UiTrRow("প্লেইন টেক্সট (.txt)", "نص عادي (.txt)", "纯文本 (.txt)", "سادہ متن (.txt)"),
        "JSON (.json)" to UiTrRow("JSON (.json)", "JSON (.json)", "JSON (.json)", "JSON (.json)"),
        "HTML Report (.html)" to UiTrRow("HTML রিপোর্ট (.html)", "تقرير HTML (.html)", "HTML 报告 (.html)", "HTML رپورٹ (.html)"),
        "High Risk" to UiTrRow("উচ্চ ঝুঁকি", "خطر مرتفع", "高风险", "زیادہ خطرہ"),
        "Advisory" to UiTrRow("সতর্কতা", "تحذير", "建议", "انتباہ"),
        "Info" to UiTrRow("তথ্য", "معلومات", "信息", "معلومات"),
        "Verified" to UiTrRow("যাচাইকৃত", "موثّق", "已验证", "تصدیق شدہ"),
        "Key Verified" to UiTrRow("কী যাচাইকৃত", "تم التحقق من المفتاح", "密钥已验证", "کلید تصدیق شدہ"),
        "Signing Key Changed" to UiTrRow("সাইনিং কী পরিবর্তিত", "تغيّر مفتاح التوقيع", "签名密钥已更改", "سائننگ کی تبدیل ہوگئی"),
        "Key Unavailable" to UiTrRow("কী অনুপলব্ধ", "المفتاح غير متوفر", "密钥不可用", "کلید دستیاب نہیں"),
        "Unsigned" to UiTrRow("স্বাক্ষরবিহীন", "غير موقّع", "未签名", "بغیر دستخط"),
        "Artifact Missing" to UiTrRow("ফাইল অনুপস্থিত", "الملف مفقود", "构建产物缺失", "فائل غائب ہے"),
        "Automatic" to UiTrRow("অটোমেটিক", "تلقائي", "自动模式", "خودکار"),
        "READY FOR OFFLINE BUILD" to UiTrRow("অফলাইন বিল্ডের জন্য প্রস্তুত", "جاهز للبناء دون إنترنت", "可离线构建", "آف لائن بلڈ کے لیے تیار"),
        "PARTIALLY READY" to UiTrRow("আংশিক প্রস্তুত", "جاهز جزئيًا", "部分就绪", "جزوی طور پر تیار"),
        "MISSING REQUIRED COMPONENTS" to UiTrRow("প্রয়োজনীয় উপাদান নেই", "مكونات مطلوبة مفقودة", "缺少必要组件", "مطلوبہ اجزاء غائب ہیں"),
        "INCOMPATIBLE TOOLCHAIN" to UiTrRow("অসামঞ্জস্যপূর্ণ টুলচেইন", "سلسلة أدوات غير متوافقة", "工具链不兼容", "غیر مطابقت پذیر ٹول چین"),
        "Safe Auto Fix" to UiTrRow("নিরাপদ অটো ফিক্স", "إصلاح تلقائي آمن", "安全自动修复", "محفوظ آٹو فکس"),
        "Approval Required" to UiTrRow("অনুমোদন প্রয়োজন", "يتطلب موافقة", "需要确认", "منظوری درکار"),
        "Manual Repair" to UiTrRow("ম্যানুয়াল মেরামত", "إصلاح يدوي", "手动修复", "دستی مرمت"),
        "Preparing" to UiTrRow("প্রস্তুতি", "التحضير", "准备中", "تیاری"),
        "Scanning" to UiTrRow("স্ক্যানিং", "الفحص", "扫描中", "اسکیننگ"),
        "Validating" to UiTrRow("যাচাই", "التحقق", "校验中", "تصدیق"),
        "Compiling" to UiTrRow("কম্পাইলিং", "الترجمة", "编译中", "کمپائلنگ"),
        "Packaging" to UiTrRow("প্যাকেজিং", "التحزيم", "打包中", "پیکیجنگ"),
        "Signing" to UiTrRow("সাইনিং", "التوقيع", "签名中", "سائننگ"),
        "Verifying" to UiTrRow("যাচাই সম্পন্ন", "التدقيق", "验证中", "جائزہ"),
        "Completed" to UiTrRow("সম্পন্ন", "مكتمل", "已完成", "مکمل"),
        "Failed" to UiTrRow("ব্যর্থ", "فشل", "失败", "ناکام"),
        "Cancelled" to UiTrRow("বাতিল", "ملغى", "已取消", "منسوخ"),

        // Home & Permissions
        "Build, Inspect & Ship From Your Device" to UiTrRow(
            "আপনার ডিভাইস থেকেই তৈরি, পরীক্ষা ও শিপ করুন",
            "ابنِ وافحص وانشر مباشرة من جهازك",
            "直接在您的设备上构建、检查与发布",
            "اپنے ڈیوائس سے ہی بلڈ، معائنہ اور شپ کریں"
        ),
        "Search projects, commands, tools..." to UiTrRow(
            "প্রজেক্ট, কমান্ড, টুলস খুঁজুন...",
            "ابحث في المشاريع والأوامر والأدوات...",
            "搜索项目、命令、工具...",
            "پروجیکٹس، کمانڈز، ٹولز تلاش کریں..."
        ),
        "Command Matches" to UiTrRow("কমান্ড ফলাফল", "نتائج الأوامر", "匹配命令", "کمانڈ نتائج"),
        "Device Permissions" to UiTrRow("ডিভাইস অনুমতিসমূহ", "أذونات الجهاز", "设备权限", "ڈیوائس کی اجازتیں"),
        "Allow Alerts" to UiTrRow("বিজ্ঞপ্তি চালু", "سماح بالإشعارات", "允许通知", "اطلاعات کی اجازت"),
        "Alerts Ready" to UiTrRow("বিজ্ঞপ্তি প্রস্তুত", "الإشعارات جاهزة", "通知已就绪", "اطلاعات تیار ہیں"),
        "Grant Folder" to UiTrRow("ফোল্ডার অনুমতি", "منح مجلد", "授权文件夹", "فولڈر اجازت"),
        "Folder Ready" to UiTrRow("ফোল্ডার প্রস্তুত", "المجلد جاهز", "文件夹已授权", "فولڈر تیار ہے"),
        "Allow Installs" to UiTrRow("ইনস্টল অনুমতি", "السماح بالتثبيت", "允许安装", "انسٹال کی اجازت"),
        "Installs Ready" to UiTrRow("ইনস্টল প্রস্তুত", "التثبيت جاهز", "安装权限就绪", "انسٹال تیار ہے"),
        "Build Queue & History" to UiTrRow("বিল্ড কিউ ও ইতিহাস", "طابور وسجل البناء", "构建队列与历史", "بلڈ قطار اور تاریخ"),
        "Install APK" to UiTrRow("APK ইনস্টল করুন", "تثبيت APK", "安装 APK", "APK انسٹال کریں"),
        "Download APK" to UiTrRow("APK ডাউনলোড", "تنزيل APK", "下载 APK", "APK ڈاؤن لوڈ کریں"),
        "Download AAB" to UiTrRow("AAB ডাউনলোড", "تنزيل AAB", "下载 AAB", "AAB ڈاؤن لوڈ کریں"),
        "Storage & Health" to UiTrRow("স্টোরেজ ও স্বাস্থ্য", "التخزين والصحة", "存储与健康", "اسٹوریج اور صحت"),
        "Task Notifications" to UiTrRow("কাজের বিজ্ঞপ্তি", "إشعارات المهام", "任务通知", "ٹاسک اطلاعات"),
        "No recent task alerts." to UiTrRow("সাম্প্রতিক কোনো কাজের সতর্কতা নেই।", "لا توجد تنبيهات مهام حديثة.", "暂无近期任务通知。", "حالیہ کوئی ٹاسک الرٹ نہیں۔"),
        "Environment Health & First-Run Checks" to UiTrRow("পরিবেশ স্বাস্থ্য ও প্রাথমিক পরীক্ষা", "فحص صحة البيئة والتشغيل الأول", "环境健康与首次运行检查", "ماحول کی صحت اور ابتدائی جانچ"),
        "Open QA Suite" to UiTrRow("QA স্যুইট খুলুন", "فتح مجموعة الاختبار", "打开 QA 套件", "QA سوئٹ کھولیں"),
        "Inspecting device environment..." to UiTrRow("ডিভাইস পরিবেশ পরীক্ষা করা হচ্ছে...", "جارٍ فحص بيئة الجهاز...", "正在检查设备环境...", "ڈیوائس کے ماحول کا معائنہ جاری ہے..."),
        "Create Workspace Project" to UiTrRow("নতুন ওয়ার্কস্পেস প্রজেক্ট", "إنشاء مشروع جديد", "创建工作区项目", "نیا ورک اسپیس پروجیکٹ بنائیں"),
        "Project Name" to UiTrRow("প্রজেক্টের নাম", "اسم المشروع", "项目名称", "پروجیکٹ کا نام"),
        "Project Template" to UiTrRow("প্রজেক্ট টেমপ্লেট", "قالب المشروع", "项目模板", "پروجیکٹ ٹیمپلیٹ"),
        "Package ID" to UiTrRow("প্যাকেজ আইডি", "معرّف الحزمة", "包名 (Package ID)", "پیکیج ID"),
        "APK & AAB Builder" to UiTrRow("APK ও AAB বিল্ডার", "منشئ APK و AAB", "APK 与 AAB 构建器", "APK اور AAB بلڈر"),
        "Create App" to UiTrRow("অ্যাপ তৈরি করুন", "إنشاء تطبيق", "创建应用", "ایپ بنائیں"),
        "New Project" to UiTrRow("নতুন প্রজেক্ট", "مشروع جديد", "新建项目", "نیا پروجیکٹ"),
        "Import ZIP" to UiTrRow("ZIP ইম্পোর্ট", "استيراد ZIP", "导入 ZIP", "ZIP امپورٹ"),
        "Quick Build" to UiTrRow("দ্রুত বিল্ড", "بناء سريع", "快速构建", "فوری بلڈ"),
        "Resume Editor" to UiTrRow("এডিটর পুনরায় খুলুন", "استئناف المحرر", "继续编辑", "ایڈیٹر جاری رکھیں"),
        "TK Git Builder" to UiTrRow("TK গিট বিল্ডার", "منشئ TK Git", "TK Git 构建器", "TK Git بلڈر"),
        "Build Center" to UiTrRow("বিল্ড সেন্টার", "مركز البناء", "构建中心", "بلڈ سینٹر"),
        "Live Coding" to UiTrRow("লাইভ কোডিং", "البرمجة الحية", "实时编码", "لائیو کوڈنگ"),
        "My Apps" to UiTrRow("আমার অ্যাপস", "تطبيقاتي", "我的应用", "میری ایپس"),
        "My Applications" to UiTrRow("আমার অ্যাপস", "تطبيقاتي", "我的应用", "میری ایپس"),
        "APK Tool" to UiTrRow("এপিকে টুল", "أداة APK", "APK 工具", "APK ٹول"),
        "Toolchain" to UiTrRow("টুলচেইন", "سلسلة الأدوات", "工具链", "ٹول چین"),
        "Signing Keys" to UiTrRow("সাইনিং কী", "مفاتيح التوقيع", "签名密钥", "سائننگ کیز"),
        "Signing" to UiTrRow("সাইনিং", "التوقيع", "签名", "سائننگ"),
        "Git & CI" to UiTrRow("গিট ও CI", "Git و CI", "Git 与 CI", "Git اور CI"),
        "Git & GitHub" to UiTrRow("গিট ও গিটহাব", "Git و GitHub", "Git 与 GitHub", "Git اور GitHub"),
        "Security" to UiTrRow("নিরাপত্তা", "الأمان", "安全中心", "سیکیورٹی"),
        "Backups" to UiTrRow("ব্যাকআপ", "النسخ", "备份", "بیک اپس"),
        "Utilities" to UiTrRow("ইউটিলিটিজ", "الأدوات", "实用工具", "یوٹیلٹیز"),
        "Test QA" to UiTrRow("টেস্ট QA", "اختبار QA", "测试 QA", "ٹیسٹ QA"),
        "Tutorials" to UiTrRow("টিউটোরিয়াল", "الدروس", "教程", "سبق"),

        // MainActivity lock & install prompt
        "TK Studio Locked" to UiTrRow("TK Studio লক করা আছে", "TK Studio مقفل", "TK Studio 已锁定", "TK Studio مقفل ہے"),
        "Enter your App Lock PIN to unlock workspace" to UiTrRow(
            "ওয়ার্কস্পেস খুলতে আপনার অ্যাপ লক PIN লিখুন",
            "أدخل رمز PIN لفتح مساحة العمل",
            "请输入应用锁 PIN 以解锁工作区",
            "ورک اسپیس کھولنے کے لیے اپنا ایپ لاک PIN درج کریں"
        ),
        "Unlock" to UiTrRow("আনলক", "فتح القفل", "解锁", "ان لاک کریں"),
        "Allow APK Installation" to UiTrRow("APK ইনস্টলের অনুমতি দিন", "السماح بتثبيت APK", "允许安装 APK", "APK انسٹالیشن کی اجازت دیں"),
        "Allow in Settings" to UiTrRow("সেটিংসে অনুমতি দিন", "السماح من الإعدادات", "前往设置允许", "ترتیبات میں اجازت دیں"),

        // Profile
        "Apps" to UiTrRow("অ্যাপস", "التطبيقات", "应用", "ایپس"),
        "Builds" to UiTrRow("বিল্ড", "البناء", "构建", "بلڈز"),
        "Storage" to UiTrRow("স্টোরেজ", "التخزين", "存储", "اسٹوریج"),
        "Studio Shortcuts" to UiTrRow("স্টুডিও শর্টকাট", "اختصارات الاستوديو", "工作室快捷方式", "اسٹوڈیو شارٹ کٹس"),
        "Code Map" to UiTrRow("কোড ম্যাপ", "خريطة الكود", "代码地图", "کوڈ میپ"),
        "Workflows" to UiTrRow("ওয়ার্কফ্লো", "سير العمل", "工作流", "ورک فلوز"),
        "Artifacts" to UiTrRow("আর্টিফ্যাক্টস", "المخرجات", "构建产物", "آرٹیفیکٹس"),
        "Releases" to UiTrRow("রিলিজসমূহ", "الإصدارات", "发布版本", "ریلیزز"),
        "Developer: TK OFFICIAL" to UiTrRow("ডেভেলপার: TK OFFICIAL", "المطور: TK OFFICIAL", "开发者：TK OFFICIAL", "ڈویلپر: TK OFFICIAL"),
        "Offline Android IDE, APK Tool & Git/CI Studio." to UiTrRow(
            "অফলাইন Android IDE, APK টুল এবং Git/CI স্টুডিও।",
            "بيئة تطوير Android دون إنترنت وأداة APK واستوديو Git/CI.",
            "离线 Android IDE、APK 工具与 Git/CI 工作室。",
            "آف لائن Android IDE، APK ٹول اور Git/CI اسٹوڈیو۔"
        ),

        // Project Screen & Explorer
        "No Matching Projects" to UiTrRow("কোনো প্রজেক্ট পাওয়া যায়নি", "لا توجد مشاريع مطابقة", "没有匹配的项目", "کوئی مماثل پروجیکٹ نہیں ملا"),
        "Create a new workspace project or import a ZIP archive to manage files and builds." to UiTrRow(
            "ফাইল ও বিল্ড পরিচালনা করতে নতুন ওয়ার্কস্পেস প্রজেক্ট তৈরি করুন বা ZIP ইম্পোর্ট করুন।",
            "أنشئ مشروعًا جديدًا أو استورد أرشيف ZIP لإدارة الملفات والبناء.",
            "新建工作区项目或导入 ZIP 压缩包以管理文件和构建。",
            "فائلز اور بلڈز کے نظم کے لیے نیا پروجیکٹ بنائیں یا ZIP آرکائیو امپورٹ کریں۔"
        ),
        "Rename Project" to UiTrRow("প্রজেক্টের নাম বদলান", "إعادة تسمية المشروع", "重命名项目", "پروجیکٹ کا نام تبدیل کریں"),
        "APK Built" to UiTrRow("APK নির্মিত", "تم بناء APK", "已构建 APK", "APK تیار"),
        "Build APK" to UiTrRow("APK বিল্ড করুন", "بناء APK", "构建 APK", "APK بلڈ کریں"),
        "Open Explorer" to UiTrRow("এক্সপ্লোরার খুলুন", "فتح المستكشف", "打开文件浏览", "ایکسپلورر کھولیں"),
        "Export ZIP" to UiTrRow("ZIP এক্সপোর্ট", "تصدير ZIP", "导出 ZIP", "ZIP ایکسپورٹ"),
        "Create Backup" to UiTrRow("ব্যাকআপ তৈরি", "إنشاء نسخة احتياطية", "创建备份", "بیک اپ بنائیں"),
        "New File" to UiTrRow("নতুন ফাইল", "ملف جديد", "新建文件", "نئی فائل"),
        "New Folder" to UiTrRow("নতুন ফোল্ডার", "مجلد جديد", "新建文件夹", "نیا فولڈر"),
        "Import File" to UiTrRow("ফাইল ইম্পোর্ট", "استيراد ملف", "导入文件", "فائل امپورٹ"),
        "Filter files in folder..." to UiTrRow("ফোল্ডারের ফাইল খুঁজুন...", "تصفية الملفات في المجلد...", "筛选文件夹内的文件...", "فولڈر میں فائلیں فلٹر کریں..."),
        "Empty Folder" to UiTrRow("খালি ফোল্ডার", "مجلد فارغ", "空文件夹", "خالی فولڈر"),
        "Create a new file, subfolder, or import an asset into this directory." to UiTrRow(
            "এই ডিরেক্টরিতে নতুন ফাইল, ফোল্ডার বা অ্যাসেট যোগ করুন।",
            "أنشئ ملفًا أو مجلدًا فرعيًا أو استورد ملفًا في هذا المجلد.",
            "在此目录中新建文件、子文件夹或导入资源。",
            "اس ڈائریکٹری میں نئی فائل، ذیلی فولڈر بنائیں یا کوئی فائل امپورٹ کریں۔"
        ),
        "Create File" to UiTrRow("ফাইল তৈরি করুন", "إنشاء ملف", "创建文件", "فائل بنائیں"),
        "Folder Name" to UiTrRow("ফোল্ডারের নাম", "اسم المجلد", "文件夹名称", "فولڈر کا نام"),
        "File Name (e.g. script.js)" to UiTrRow("ফাইলের নাম (যেমন script.js)", "اسم الملف (مثل script.js)", "文件名（如 script.js）", "فائل کا نام (مثلاً script.js)"),
        "New Name" to UiTrRow("নতুন নাম", "الاسم الجديد", "新名称", "نیا نام"),

        // Live Coding Screen
        "Choose Coding Language & Project" to UiTrRow("কোডিং ভাষা ও প্রজেক্ট নির্বাচন করুন", "اختر لغة البرمجة والمشروع", "选择编程语言与项目", "کوڈنگ زبان اور پروجیکٹ منتخب کریں"),
        "Select Language / Project" to UiTrRow("ভাষা / প্রজেক্ট নির্বাচন", "اختر اللغة / المشروع", "选择语言 / 项目", "زبان / پروجیکٹ منتخب کریں"),
        "Open File" to UiTrRow("ফাইল খুলুন", "فتح ملف", "打开文件", "فائل کھولیں"),
        "+ File" to UiTrRow("+ ফাইল", "+ ملف", "+ 新建文件", "+ فائل"),
        "+ New Project File..." to UiTrRow("+ নতুন প্রজেক্ট ফাইল...", "+ ملف مشروع جديد...", "+ 新建项目文件...", "+ نئی پروجیکٹ فائل..."),
        "Create New Project File" to UiTrRow("নতুন প্রজেক্ট ফাইল তৈরি", "إنشاء ملف مشروع جديد", "新建项目文件", "نئی پروجیکٹ فائل بنائیں"),
        "Relative Path / Filename" to UiTrRow("রিলেটিভ পাথ / ফাইলের নাম", "المسار النسبي / اسم الملف", "相对路径 / 文件名", "متعلقہ پاتھ / فائل کا نام"),
        "Run" to UiTrRow("চালান", "تشغيل", "运行", "چلائیں"),
        "Undo" to UiTrRow("পূর্বাবস্থায়", "تراجع", "撤销", "واپس کریں"),
        "Redo" to UiTrRow("আবার করুন", "إعادة", "重做", "دوبارہ کریں"),
        "Find" to UiTrRow("খুঁজুন", "بحث", "查找", "تلاش"),
        "Replace" to UiTrRow("প্রতিস্থাপন", "استبدال", "替换", "تبدیل کریں"),
        "Replace 1" to UiTrRow("১টি প্রতিস্থাপন", "استبدال ١", "替换 1 处", "1 تبدیل کریں"),
        "Replace All" to UiTrRow("সব প্রতিস্থাপন", "استبدال الكل", "全部替换", "سب تبدیل کریں"),
        "Refresh" to UiTrRow("রিফ্রেশ", "تحديث", "刷新", "ریفریش"),
        "Full" to UiTrRow("পূর্ণ পর্দা", "ملء", "全屏", "مکمل"),
        "Exit Full" to UiTrRow("পূর্ণ পর্দা বন্ধ", "إنهاء ملء الشاشة", "退出全屏", "فل اسکرین بند"),
        "Autosave" to UiTrRow("অটো-সেভ", "حفظ تلقائي", "自动保存", "آٹو سیو"),
        "No console output yet." to UiTrRow("এখনও কোনো কনসোল আউটপুট নেই।", "لا يوجد مخرجات وحدة التحكم بعد.", "暂无控制台输出。", "ابھی تک کوئی کنسول آؤٹ پٹ نہیں۔"),
        "Unsaved Changes" to UiTrRow("অসংরক্ষিত পরিবর্তন", "تغييرات غير محفوظة", "未保存的更改", "غیر محفوظ تبدیلیاں"),
        "Save & Close" to UiTrRow("সংরক্ষণ ও বন্ধ", "حفظ وإغلاق", "保存并关闭", "محفوظ اور بند کریں"),
        "Discard Changes & Close" to UiTrRow("পরিবর্তন বাদ দিয়ে বন্ধ", "تجاهل وإغلاق", "放弃更改并关闭", "تبدیلیاں مسترد کر کے بند کریں"),
        "Select a file to begin editing." to UiTrRow("সম্পাদনা শুরু করতে একটি ফাইল নির্বাচন করুন।", "اختر ملفًا لبدء التحرير.", "选择一个文件开始编辑。", "ترمیم شروع کرنے کے لیے کوئی فائل منتخب کریں۔"),
        "Edit UI" to UiTrRow("UI এডিট", "تعديل الواجهة", "编辑界面", "UI ترمیم"),
        "Edit On" to UiTrRow("এডিট চালু", "التعديل مفعّل", "编辑已开", "ترمیم آن"),
        "Quick Edit" to UiTrRow("দ্রুত এডিট", "تعديل سريع", "快速编辑", "فوری ترمیم"),
        "Copy Out" to UiTrRow("আউটপুট কপি", "نسخ المخرج", "复制输出", "آؤٹ پٹ کاپی"),
        "Interactive input() values" to UiTrRow("ইন্টার‍্যাক্টিভ input() মান", "قيم input() التفاعلية", "交互式 input() 输入值", "انٹرایکٹو input() اقدار"),
        "Run with Inputs" to UiTrRow("ইনপুটসহ চালান", "تشغيل مع المدخلات", "带输入运行", "ان پٹ کے ساتھ چلائیں"),
        "STDOUT / TERMINAL" to UiTrRow("টার্মিনাল আউটপুট", "مخرجات الطرفية", "标准输出 / 终端", "ٹرمینل آؤٹ پٹ"),
        "(No print output)" to UiTrRow("(কোনো প্রিন্ট আউটপুট নেই)", "(لا توجد مخرجات طباعة)", "（无打印输出）", "(کوئی پرنٹ آؤٹ پٹ نہیں)"),
        "Build Installable APK / AAB" to UiTrRow("ইনস্টলযোগ্য APK / AAB বিল্ড করুন", "بناء APK / AAB قابل للتثبيت", "构建可安装 APK / AAB", "انسٹال ایبل APK / AAB بلڈ کریں"),
        "Combined" to UiTrRow("সম্মিলিত", "مجمع", "综合视图", "مشترکہ"),
        "Console" to UiTrRow("কনসোল", "وحدة التحكم", "控制台", "کنسول"),
        "Android UI" to UiTrRow("Android UI", "واجهة Android", "Android 界面", "Android UI"),
        "Java App" to UiTrRow("Java অ্যাপ", "تطبيق Java", "Java 应用", "Java ایپ"),
        "Run main()" to UiTrRow("main() চালান", "تشغيل main()", "运行 main()", "main() چلائیں"),
        "JAVA OUTPUT" to UiTrRow("Java আউটপুট", "مخرجات Java", "Java 输出", "Java آؤٹ پٹ"),
        "New Visible Text" to UiTrRow("নতুন দৃশ্যমান লেখা", "النص الظاهر الجديد", "新的显示文本", "نیا ظاہری متن"),
        "Source Literal" to UiTrRow("সোর্স টেক্সট", "النص المصدري", "源码字面量", "سورس ٹیکسٹ"),
        "Editable UI Items in Source" to UiTrRow("সোর্সে সম্পাদনাযোগ্য UI আইটেম", "عناصر واجهة قابلة للتعديل", "源码中可编辑的界面元素", "سورس میں قابل ترمیم UI آئٹمز"),
        "Save to Code" to UiTrRow("কোডে সংরক্ষণ", "حفظ في الكود", "保存到代码", "کوڈ میں محفوظ کریں"),

        // Tutorials Empty State
        "No Matching Lessons" to UiTrRow("কোনো মিলিত পাঠ নেই", "لا توجد دروس مطابقة", "没有匹配的课程", "کوئی مماثل سبق نہیں ملا"),
        "Clear filters or search terms to view all 266 TK Studio guided walkthroughs." to UiTrRow(
            "সকল ২৬৬টি TK Studio গাইডেড টিউটোরিয়াল দেখতে ফিল্টার বা খোঁজা পরিষ্কার করুন।",
            "امسح الفلاتر أو كلمات البحث لعرض جميع الدروس الإرشادية الـ266 في TK Studio.",
            "清除筛选或搜索词以查看全部 266 节 TK Studio 教程。",
            "تمام 266 TK Studio گائیڈڈ اسباق دیکھنے کے لیے فلٹر یا تلاش صاف کریں۔"
        )
    )
}
