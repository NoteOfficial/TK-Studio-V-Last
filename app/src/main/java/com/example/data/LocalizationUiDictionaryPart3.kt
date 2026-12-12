package com.example.data

internal object LocalizationUiDictionaryPart3 {
    val phrases: Map<String, UiTrRow> = mapOf(
        // Language & Live Coding enums/dialogs
        "HTML5 / Web" to UiTrRow("HTML5 / ওয়েব", "HTML5 / ويب", "HTML5 / 网页", "HTML5 / ویب"),
        "Kotlin / Compose" to UiTrRow("Kotlin / Compose", "Kotlin / Compose", "Kotlin / Compose", "Kotlin / Compose"),
        "Java / Android" to UiTrRow("Java / Android", "Java / Android", "Java / Android", "Java / Android"),
        "Python" to UiTrRow("Python", "Python", "Python", "Python"),
        "Browser WebView + offline CSS/JS" to UiTrRow(
            "ব্রাউজার WebView + অফলাইন CSS/JS",
            "عرض ويب مع CSS/JS دون إنترنت",
            "浏览器 WebView 与离线 CSS/JS",
            "براؤزر WebView اور آف لائن CSS/JS"
        ),
        "Offline JSX/TSX compiler + React hooks" to UiTrRow(
            "অফলাইন JSX/TSX কম্পাইলার + React hooks",
            "مترجم JSX/TSX دون إنترنت + React hooks",
            "离线 JSX/TSX 编译器与 React Hooks",
            "آف لائن JSX/TSX کمپائلر اور React hooks"
        ),
        "Android Compose UI AST + Kotlin analyzer" to UiTrRow(
            "Android Compose UI AST + Kotlin বিশ্লেষক",
            "تحليل Kotlin وبنية واجهة Compose",
            "Android Compose UI AST 与 Kotlin 分析器",
            "Android Compose UI AST اور Kotlin تجزیہ کار"
        ),
        "Live Java main() runner + Android UI AST" to UiTrRow(
            "লাইভ Java main() রানার + Android UI AST",
            "تشغيل Java main() الحي مع واجهة Android",
            "实时 Java main() 运行器与 Android UI AST",
            "لائیو Java main() رنر اور Android UI AST"
        ),
        "On-device Python interpreter + console" to UiTrRow(
            "ডিভাইসে Python ইন্টারপ্রেটার + কনসোল",
            "مفسر Python محلي مع وحدة التحكم",
            "本地 Python 解释器与控制台",
            "ڈیوائس پر Python انٹرپریٹر اور کنسول"
        ),
        "1. Pick Language" to UiTrRow("১. ভাষা নির্বাচন করুন", "1. اختر اللغة", "1. 选择编程语言", "1. زبان منتخب کریں"),
        "5-Lang Live" to UiTrRow("৫-ভাষা লাইভ", "معاينة 5 لغات", "5 语言实时", "5 زبانیں لائیو"),
        "Select Coding Language & Project" to UiTrRow("কোডিং ভাষা ও প্রজেক্ট বাছুন", "اختر لغة البرمجة والمشروع", "选择编程语言与项目", "کوڈنگ زبان اور پروجیکٹ منتخب کریں"),
        "Pick HTML5, Next.js, Kotlin, Java, or Python to code with live instant preview and error diagnostics." to UiTrRow(
            "লাইভ প্রিভিউ ও ত্রুটি নির্ণয়সহ কোড করতে HTML5, Next.js, Kotlin, Java বা Python বেছে নিন।",
            "اختر HTML5 أو Next.js أو Kotlin أو Java أو Python للبرمجة مع معاينة فورية.",
            "选择 HTML5、Next.js、Kotlin、Java 或 Python，享受实时预览与错误诊断。",
            "لائیو پیش نظارہ اور غلطی کی جانچ کے لیے HTML5، Next.js، Kotlin، Java یا Python منتخب کریں۔"
        ),
        "Create & Code" to UiTrRow("তৈরি ও কোড করুন", "إنشاء وبرمجة", "创建并编码", "بنائیں اور کوڈ کریں"),
        "Or Open Existing Project" to UiTrRow("অথবা বিদ্যমান প্রজেক্ট খুলুন", "أو افتح مشروعًا حاليًا", "或打开现有项目", "یا موجودہ پروجیکٹ کھولیں"),
        "New Project Name" to UiTrRow("নতুন প্রজেক্টের নাম", "اسم المشروع الجديد", "新项目名称", "نئے پروجیکٹ کا نام"),
        "Add Project Source File" to UiTrRow("প্রজেক্ট সোর্স ফাইল যোগ করুন", "إضافة ملف مصدري للمشروع", "添加项目源文件", "پروجیکٹ سورس فائل شامل کریں"),
        "Relative File Path" to UiTrRow("রিলেটিভ ফাইল পাথ", "مسار الملف النسبي", "相对文件路径", "متعلقہ فائل پاتھ"),
        "Enter file name or nested path (for example src/components/Header.tsx)." to UiTrRow(
            "ফাইলের নাম বা নেস্টেড পাথ লিখুন (যেমন src/components/Header.tsx)।",
            "أدخل اسم الملف أو مسارًا متداخلاً (مثل src/components/Header.tsx).",
            "输入文件名或嵌套路径（例如 src/components/Header.tsx）。",
            "فائل کا نام یا پاتھ درج کریں (مثلاً src/components/Header.tsx)۔"
        ),
        "Quick Edit UI Copy" to UiTrRow("দ্রুত UI টেক্সট এডিট", "تعديل نصوص الواجهة سريعًا", "快速编辑界面文案", "فوری UI متن ترمیم"),
        "No inline JSX/HTML text literals detected in this file." to UiTrRow(
            "এই ফাইলে কোনো ইনলাইন JSX/HTML টেক্সট লিটারেল পাওয়া যায়নি।",
            "لم يتم العثور على نصوص JSX/HTML مضمنة في هذا الملف.",
            "此文件中未检测到内联 JSX/HTML 文本字面量。",
            "اس فائل میں کوئی ان لائن JSX/HTML متن نہیں ملا۔"
        ),
        "Source Literal" to UiTrRow("সোর্স টেক্সট", "النص المصدري", "源码字面量", "سورس متن"),
        "New Visible Text" to UiTrRow("নতুন দৃশ্যমান লেখা", "النص الظاهر الجديد", "新的显示文本", "نیا ظاہری متن"),
        "Save to Code" to UiTrRow("কোডে সংরক্ষণ", "حفظ في الكود", "保存到代码", "کوڈ میں محفوظ کریں"),
        "Inspect Code" to UiTrRow("কোড পরীক্ষা করুন", "فحص الكود", "检查代码", "کوڈ معائنہ"),
        "Syntax Note:" to UiTrRow("সিনট্যাক্স নোট:", "ملاحظة الصيغة:", "语法提示：", "سنٹیکس نوٹ:"),
        "Code" to UiTrRow("কোড", "الكود", "代码", "کوڈ"),
        "HTML Bundle" to UiTrRow("HTML বান্ডিল", "حزمة HTML", "HTML 包", "HTML بنڈل"),
        "Kotlin / Java" to UiTrRow("Kotlin / Java", "Kotlin / Java", "Kotlin / Java", "Kotlin / Java"),
        "Add Compose/XML/View elements or Button/Text statements to inspect interactive Android UI widgets." to UiTrRow(
            "ইন্টারেক্টিভ Android UI উইজেট দেখতে Compose/XML/View বা Button/Text যোগ করুন।",
            "أضف عناصر Compose أو XML أو Button/Text لمعاينة واجهة Android التفاعلية.",
            "添加 Compose/XML/View 组件或 Button/Text 语句以查看交互式 Android 界面控件。",
            "انٹرایکٹو Android UI ویجیٹس دیکھنے کے لیے Compose/XML/View یا Button/Text شامل کریں۔"
        ),

        // Build Mode & Profile descriptions
        "Analyzes project and proposes verified config diff before building" to UiTrRow(
            "প্রজেক্ট বিশ্লেষণ করে বিল্ডের আগে যাচাইকৃত কনফিগ পার্থক্য দেখায়",
            "يحلل المشروع ويقترح إعدادات موثقة قبل البناء",
            "分析项目并在构建前提供经校验的配置差异",
            "پروجیکٹ کا تجزیہ کر کے بلڈ سے پہلے تصدیق شدہ کنفگ تجویز کرتا ہے"
        ),
        "Full control over app ID, SDK targets, permissions, and signing" to UiTrRow(
            "অ্যাপ আইডি, SDK টার্গেট, অনুমতি ও সাইনিংয়ে সম্পূর্ণ নিয়ন্ত্রণ",
            "تحكم كامل بمعرّف التطبيق وإصدارات SDK والأذونات والتوقيع",
            "完全掌控应用 ID、SDK 目标版本、权限与签名",
            "ایپ ID، SDK ٹارگٹس، اجازتوں اور سائننگ پر مکمل کنٹرول"
        ),
        "Advanced compiler flags, archive compression, and step controls" to UiTrRow(
            "উন্নত কম্পাইলার ফ্ল্যাগ, আর্কাইভ কম্প্রেশন ও ধাপ নিয়ন্ত্রণ",
            "خيارات مترجم متقدمة وضغط الأرشيف والتحكم بالخطوات",
            "高级编译器参数、压缩级别与构建步骤控制",
            "ایڈوانسڈ کمپائلر فلیگز، کمپریشن اور مراحل کا کنٹرول"
        ),
        "Automatically matches project type and balanced 2-worker cache" to UiTrRow(
            "প্রজেক্টের ধরন অনুযায়ী ২-ওয়ার্কার ক্যাশে স্বয়ংক্রিয়ভাবে মেলায়",
            "يطابق نوع المشروع تلقائيًا مع ذاكرة تخزين مؤقت لعاملين",
            "自动匹配项目类型并使用均衡的双线程缓存",
            "پروجیکٹ کی قسم کے مطابق 2 ورکر کیش خودکار ترتیب دیتا ہے"
        ),
        "Step-by-step confirmation with explicit packaging flags" to UiTrRow(
            "সুস্পষ্ট প্যাকেজিং ফ্ল্যাগসহ ধাপে ধাপে নিশ্চিতকরণ",
            "تأكيد خطوة بخطوة مع خيارات تحزيم صريحة",
            "逐步确认并使用显式打包参数",
            "واضح پیکیجنگ فلیگز کے ساتھ مرحلہ وار تصدیق"
        ),
        "Uses user compiler, compression, and signing overrides" to UiTrRow(
            "ব্যবহারকারীর কম্পাইলার, কম্প্রেশন ও সাইনিং সেটিংস ব্যবহার করে",
            "يستخدم إعدادات المترجم والضغط والتوقيع المخصصة",
            "应用自定义的编译器、压缩与签名设置",
            "صارف کی کمپائلر، کمپریشن اور سائننگ ترجیحات استعمال کرتا ہے"
        ),
        "Max 4 workers with incremental SHA-256 cache reuse" to UiTrRow(
            "SHA-256 ইনক্রিমেন্টাল ক্যাশসহ সর্বোচ্চ ৪টি ওয়ার্কার",
            "حتى 4 عمال مع إعادة استخدام ذاكرة SHA-256 التزايدية",
            "最多 4 线程并复用增量 SHA-256 缓存",
            "SHA-256 انکریمینٹل کیش کے ساتھ زیادہ سے زیادہ 4 ورکرز"
        ),
        "Strict schema/syntax verification with balanced workers" to UiTrRow(
            "সুষম ওয়ার্কারসহ কঠোর স্কিমা ও সিনট্যাক্স যাচাই",
            "تحقق صارم من الصيغة والبنية مع عمال متوازنين",
            "严格校验语法与架构并保持线程均衡",
            "متوازن ورکرز کے ساتھ سخت اسکیما اور سنٹیکس تصدیق"
        ),
        "Purges incremental cache before full clean re-verification" to UiTrRow(
            "সম্পূর্ণ পুনরায় যাচাইয়ের আগে ইনক্রিমেন্টাল ক্যাশ পরিষ্কার করে",
            "يمسح الذاكرة المؤقتة التزايدية قبل التحقق الكامل النظيف",
            "清理增量缓存后再进行完整重新校验",
            "مکمل نئی تصدیق سے پہلے انکریمینٹل کیش صاف کرتا ہے"
        ),
        "Single-worker throttled I/O for memory-constrained devices" to UiTrRow(
            "কম মেমরি ডিভাইসের জন্য এক-ওয়ার্কার নিয়ন্ত্রিত I/O",
            "عامل واحد محدود للأجهزة ذات الذاكرة المنخفضة",
            "面向低内存设备的单线程限速 I/O 模式",
            "کم ریم والے ڈیوائسز کے لیے سنگل ورکر موڈ"
        ),
        "Includes diagnostic manifest checks and fast bundle metadata" to UiTrRow(
            "ডায়াগনস্টিক ম্যানিফেস্ট যাচাই ও দ্রুত বান্ডিল মেটাডাটা অন্তর্ভুক্ত",
            "يتضمن فحوصات البيان التشخيصية وبيانات الحزمة السريعة",
            "包含诊断清单检查与快速打包元数据",
            "تشخیصی مینی فیسٹ جانچ اور تیز بنڈل میٹاڈیٹا شامل ہے"
        ),
        "Strict security/manifest checks and signing verification" to UiTrRow(
            "কঠোর নিরাপত্তা/ম্যানিফেস্ট যাচাই এবং স্বাক্ষর পরীক্ষা",
            "فحوصات أمان وبيان صارمة والتحقق من التوقيع",
            "执行严格的安全、清单及签名验证",
            "سخت سیکیورٹی، مینی فیسٹ جانچ اور دستخط کی تصدیق"
        ),
        "Packages HTML/CSS/JS + Kotlin WebView wrapper project" to UiTrRow(
            "HTML/CSS/JS + Kotlin WebView র‍্যাপার প্রজেক্ট প্যাকেজ করে",
            "يحزّم مشروع HTML/CSS/JS مع غلاف Kotlin WebView",
            "打包 HTML/CSS/JS 与 Kotlin WebView 包装项目",
            "HTML/CSS/JS اور Kotlin WebView ریپر پیکیج کرتا ہے"
        ),
        "Runs Kotlin/Gradle compatibility audit & verified source check" to UiTrRow(
            "Kotlin/Gradle সামঞ্জস্যতা অডিট ও সোর্স যাচাই চালায়",
            "يشغّل تدقيق توافق Kotlin/Gradle وفحص المصدر",
            "运行 Kotlin/Gradle 兼容性审计与源码校验",
            "Kotlin/Gradle مطابقت آڈٹ اور سورس جانچ چلاتا ہے"
        ),

        // Build Center & Dialogs
        "18-Step Pipeline • Web-to-APK • Compatibility" to UiTrRow(
            "১৮-ধাপের পাইপলাইন • Web-to-APK • সামঞ্জস্যতা",
            "مسار 18 خطوة • Web-to-APK • التوافق",
            "18 步构建流水线 • Web-to-APK • 兼容性",
            "18 مرحلوں کی پائپ لائن • Web-to-APK • مطابقت"
        ),
        "Target Project" to UiTrRow("লক্ষ্য প্রজেক্ট", "المشروع المستهدف", "目标项目", "ہدف پروجیکٹ"),
        "Build Mode" to UiTrRow("বিল্ড মোড", "وضع البناء", "构建模式", "بلڈ موڈ"),
        "Build Profile" to UiTrRow("বিল্ড প্রোফাইল", "ملف البناء", "构建配置", "بلڈ پروفائل"),
        "Output Format" to UiTrRow("আউটপুট ফরম্যাট", "تنسيق المخرجات", "输出格式", "آؤٹ پٹ فارمیٹ"),
        "Auto Build Analysis" to UiTrRow("অটো বিল্ড বিশ্লেষণ", "تحليل البناء التلقائي", "自动构建分析", "آٹو بلڈ تجزیہ"),
        "Apply Config" to UiTrRow("কনফিগ প্রয়োগ", "تطبيق الإعدادات", "应用配置", "کنفگ لاگو کریں"),
        "Configuration" to UiTrRow("কনফিগারেশন", "الإعدادات", "配置参数", "ترتیبات"),
        "Application Name" to UiTrRow("অ্যাপ্লিকেশন নাম", "اسم التطبيق", "应用名称", "ایپلیکیشن کا نام"),
        "Android Package ID" to UiTrRow("Android প্যাকেজ আইডি", "معرّف حزمة Android", "Android 包名 (ID)", "Android پیکیج ID"),
        "minSdk (21–36)" to UiTrRow("minSdk (21–36)", "minSdk (21–36)", "minSdk (21–36)", "minSdk (21–36)"),
        "targetSdk (24–36)" to UiTrRow("targetSdk (24–36)", "targetSdk (24–36)", "targetSdk (24–36)", "targetSdk (24–36)"),
        "Orientation" to UiTrRow("ওরিয়েন্টেশন", "الاتجاه", "屏幕方向", "اورینٹیشن"),
        "Signing Key Identity" to UiTrRow("সাইনিং কী পরিচয়", "هوية مفتاح التوقيع", "签名密钥身份", "سائننگ کی شناخت"),
        "TK Studio Debug Key" to UiTrRow("TK Studio ডিবাগ কী", "مفتاح تصحيح TK Studio", "TK Studio 调试密钥", "TK Studio ڈیبگ کی"),
        "Key Alias (optional)" to UiTrRow("কী অ্যালিয়াস (ঐচ্ছিক)", "الاسم المستعار للمفتاح (اختياري)", "密钥别名（可选）", "کی ایلیس (اختیاری)"),
        "WebView JavaScript & DOM Storage" to UiTrRow("WebView JavaScript ও DOM স্টোরেজ", "WebView JavaScript وتخزين DOM", "WebView JavaScript 与 DOM 存储", "WebView JavaScript اور DOM اسٹوریج"),
        "HTTPS Allowlist Domains (comma-separated)" to UiTrRow("HTTPS অনুমোদিত ডোমেইন (কমা দিয়ে)", "نطاقات HTTPS المسموحة (مفصولة بفاصلة)", "HTTPS 允许域名列表（逗号分隔）", "HTTPS اجازت یافتہ ڈومینز (کوما سے الگ)"),
        "ZIP Compression Level" to UiTrRow("ZIP কম্প্রেশন মাত্রা", "مستوى ضغط ZIP", "ZIP 压缩级别", "ZIP کمپریشن لیول"),
        "Compiler / Validator Flags" to UiTrRow("কম্পাইলার / ভ্যালিডেটর ফ্ল্যাগ", "علامات المترجم والمدقق", "编译器 / 校验器参数", "کمپائلر / ویلیڈیٹر فلیگز"),
        "Custom Output Filename (optional)" to UiTrRow("কাস্টম আউটপুট ফাইল নাম (ঐচ্ছিক)", "اسم ملف الإخراج المخصص (اختياري)", "自定义输出文件名（可选）", "کسٹم آؤٹপٹ فائل کا نام (اختیاری)"),
        "Preflight Checklist" to UiTrRow("প্রি-ফ্লাইট চেকলিস্ট", "قائمة فحص ما قبل البناء", "构建前检查清单", "پری فلائٹ چیک لسٹ"),
        "Native Build" to UiTrRow("নেটিভ বিল্ড", "بناء أصلي", "原生构建", "نیٹو بلڈ"),
        "Pipeline" to UiTrRow("পাইপলাইন", "مسار البناء", "构建流水线", "پائپ لائن"),
        "Pipeline:" to UiTrRow("পাইপলাইন:", "مسار البناء:", "流水线：", "پائپ لائن:"),
        "Setup GitHub Actions APK Build" to UiTrRow("GitHub Actions APK বিল্ড সেটআপ", "إعداد بناء APK عبر GitHub Actions", "配置 GitHub Actions APK 构建", "GitHub Actions APK بلڈ سیٹ اپ"),
        "Continue to Android Installer" to UiTrRow("Android ইনস্টলারে এগিয়ে যান", "المتابعة إلى مثبّت أندرويد", "继续前往 Android 安装器", "Android انسٹالر پر جاری رکھیں"),
        "Web-to-APK Compiler Ready" to UiTrRow("Web-to-APK কম্পাইলার প্রস্তুত", "مترجم Web-to-APK جاهز", "Web-to-APK 编译器就绪", "Web-to-APK کمپائلر تیار"),
        "Native Android & UI AST Compiler" to UiTrRow("নেটিভ Android ও UI AST কম্পাইলার", "مترجم Android الأصلي و UI AST", "原生 Android 与 UI AST 编译器", "نیٹو Android اور UI AST کمپائلر"),
        "Enter keystore password in memory for this build only. Password is never saved to build logs or reports." to UiTrRow(
            "শুধুমাত্র এই বিল্ডের জন্য মেমরিতে কীস্টোর পাসওয়ার্ড দিন। পাসওয়ার্ড কখনো লগে সংরক্ষণ হয় না।",
            "أدخل كلمة مرور مخزن المفاتيح في الذاكرة لهذا البناء فقط. لن يتم حفظها في السجلات.",
            "仅在内存中为本次构建输入密钥库密码，密码绝不会保存到日志或报告中。",
            "صرف اس بلڈ کے لیے میموری میں کی اسٹور پاس ورڈ درج کریں۔ پاس ورڈ لاگز میں محفوظ نہیں ہوتا۔"
        ),
        "Package:" to UiTrRow("প্যাকেজ:", "الحزمة:", "包名：", "پیکیج:"),
        "Version:" to UiTrRow("সংস্করণ:", "الإصدار:", "版本:", "ورژن:"),
        "Signing status:" to UiTrRow("সাইনিং অবস্থা:", "حالة التوقيع:", "签名状态：", "سائننگ صورتحال:"),
        "Saved to" to UiTrRow("সংরক্ষিত হয়েছে", "تم الحفظ في", "已保存至", "محفوظ کیا گیا"),
        "Saved to device storage:" to UiTrRow("ডিভাইস স্টোরেজে সংরক্ষিত:", "تم الحفظ في تخزين الجهاز:", "已保存到设备存储：", "ڈیوائس اسٹوریج میں محفوظ:"),
        "Download error" to UiTrRow("ডাউনলোড ত্রুটি", "خطأ التنزيل", "下载错误", "ڈاؤن لوڈ کی خرابی"),
        "Error:" to UiTrRow("ত্রুটি:", "خطأ:", "错误：", "غلطی:"),
        "Fix:" to UiTrRow("সমাধান:", "الإصلاح:", "修复方案：", "حل:"),
        "Package ID:" to UiTrRow("প্যাকেজ আইডি:", "معرّف الحزمة:", "包名 ID：", "پیکیج ID:")
    )
}
