package com.example.data

import com.example.model.TutorialLesson
import com.example.model.TutorialStep

internal data class TutL10n(
    val bnTitle: String,
    val bnSummary: String,
    val arTitle: String,
    val arSummary: String,
    val zhTitle: String,
    val zhSummary: String,
    val urTitle: String,
    val urSummary: String
) {
    fun titleFor(langCode: String): String = when (StudioLanguage.fromCode(langCode)) {
        StudioLanguage.BENGALI -> bnTitle
        StudioLanguage.ARABIC -> arTitle
        StudioLanguage.CHINESE -> zhTitle
        StudioLanguage.URDU -> urTitle
        StudioLanguage.ENGLISH -> bnTitle
    }

    fun summaryFor(langCode: String): String = when (StudioLanguage.fromCode(langCode)) {
        StudioLanguage.BENGALI -> bnSummary
        StudioLanguage.ARABIC -> arSummary
        StudioLanguage.CHINESE -> zhSummary
        StudioLanguage.URDU -> urSummary
        StudioLanguage.ENGLISH -> bnSummary
    }
}

internal data class SeriesL10n(
    val hint: UiTrRow,
    val expected: UiTrRow,
    val error: UiTrRow,
    val safety: UiTrRow? = null
)

internal object TutorialLocalizationHelper {
    private val seriesMeta: Map<Int, SeriesL10n> = mapOf(
        1 to SeriesL10n(
            UiTrRow("হোম / প্রোফাইল", "الرئيسية / الملف", "主页 / 个人中心", "ہوم / پروفائل"),
            UiTrRow("ওয়ার্কস্পেস স্বাস্থ্য, পরিচয় ও অফলাইন মডিউল নেটওয়ার্ক ছাড়াই লোড হয়।", "تُحمّل حالة مساحة العمل والهوية والوحدات المحلية دون توقف.", "无需网络即可加载工作区健康状态、身份与离线模块。", "ورک اسپیس صحت، شناخت اور آف لائن ماڈیولز نیٹ ورک کے بغیر لوڈ ہوتے ہیں۔"),
            UiTrRow("ক্রিডেনশিয়াল সেট না করেই রিমোট GitHub/CI কাজ করবে ধরে নেওয়া।", "افتراض عمل GitHub/CI قبل إعداد بيانات الاعتماد.", "在配置凭据前误以为远程 GitHub/CI 可直接运行。", "اسناد ترتیب دینے سے پہلے ریموٹ GitHub/CI چلنے کا فرض کرنا۔")
        ),
        2 to SeriesL10n(
            UiTrRow("৫-ট্যাব শেল", "شريط 5 تبويبات", "5 标签主界面", "5 ٹیب شیل"),
            UiTrRow("ট্যাবগুলো অবস্থা সংরক্ষণ করে এবং Back বোতামে ডায়ালগ ও সাবস্ক্রিন সঠিকভাবে বন্ধ হয়।", "تحفظ التبويبات حالتها ويغلق زر الرجوع النوافذ بسلاسة.", "标签页保留状态，返回键可稳定退出弹窗与子页面。", "ٹیبز اپنی حالت محفوظ رکھتے ہیں اور بیک بٹن سے ڈائیلاگز درست بند ہوتے ہیں۔"),
            UiTrRow("গভীর ফ্লোতে Back নিশ্চিত না করে সাবস্ক্রিন খোলা রাখা।", "ترك الشاشات الفرعية مفتوحة دون تأكيد الرجوع.", "在深层流程中未确认返回而停留在子页面。", "گہرے فلو میں واپسی کی تصدیق کے بغیر ذیلی اسکرین کھلی چھوڑنا۔")
        ),
        3 to SeriesL10n(
            UiTrRow("সেটিংস -> চেহারা", "الإعدادات -> المظهر", "设置 -> 外观", "ترتیبات -> ظاہری شکل"),
            UiTrRow("নির্বাচিত Cyber/Glass থিম এবং মোশন কার্ভ রিস্টার্টের পরও অক্ষত থাকে।", "يستمر المظهر المختار وإعدادات الحركة بعد إعادة التشغيل.", "所选 Cyber/Glass 主题与动效曲线在重启后保持生效。", "منتخب Cyber/Glass تھیم اور موشن ری اسٹارٹ کے بعد بھی برقرار رہتے ہیں۔"),
            UiTrRow("রোদে খুব কম স্বচ্ছতায় গ্লাস কার্ড পরীক্ষা করা।", "اختبار البطاقات بشفافية منخفضة جدًا تحت الشمس.", "在强光下将玻璃卡片透明度调得过低。", "تیز دھوپ میں گلاس کارڈز کو بہت کم شفافیت پر ٹیسٹ کرنا۔")
        ),
        4 to SeriesL10n(
            UiTrRow("প্রজেক্ট -> এক্সপ্লোরার", "المشروع -> المستكشف", "项目 -> 文件浏览器", "پروجیکٹ -> ایکسپلورر"),
            UiTrRow("ফাইল, ফোল্ডার, ব্রেডক্রাম্ব এবং প্রকৃত বাইট সংখ্যা নিরাপদে আপডেট হয়।", "تُحدَّث الملفات والمجلدات ومسارات التنقل والأحجام الفعلية بأمان.", "文件、文件夹、面包屑导航及实际字节统计均安全更新。", "فائلیں، فولڈرز، بریڈ کرمبس اور اصل بائٹس محفوظ طریقے سے اپ ڈیٹ ہوتے ہیں۔"),
            UiTrRow("ব্রেডক্রাম্ব যাচাই না করে ভুল সাবফোল্ডারে এডিট বা ডিলিট করা।", "التعديل أو الحذف في مجلد فرعي خاطئ دون مراجعة المسار.", "未核对面包屑路径就在错误子目录中修改或删除。", "بریڈ کرمب چیک کیے بغیر غلط سب فولڈر میں ترمیم یا حذف کرنا۔")
        ),
        5 to SeriesL10n(
            UiTrRow("প্রজেক্ট -> ZIP ইম্পোর্ট", "المشروع -> استيراد ZIP", "项目 -> 导入 ZIP", "پروجیکٹ -> ZIP امپورٹ"),
            UiTrRow("আর্কাইভ প্রজেক্ট রুটে এক্সট্র্যাক্ট হয় এবং '..' ও জিপ বম্ব বাতিল হয়।", "تُستخرج الملفات بأمان مع رفض مسارات '..' وقنابل الضغط.", "压缩包仅解压至项目根目录，自动拦截 '..' 穿越与 ZIP 炸弹。", "آرکائیو پروجیکٹ روٹ میں نکلتا ہے اور '..' یا زپ بم مسترد ہو جاتے ہیں۔"),
            UiTrRow("অবিশ্বস্ত থার্ড-পার্টি আর্কাইভে ZIP-Slip সুরক্ষা বন্ধ রাখা।", "تعطيل الحماية عند فتح أرشيفات خارجية غير موثوقة.", "打开不受信任的第三方压缩包时绕过 ZIP-Slip 校验。", "غیر معتبر آرکائیو کھولتے وقت ZIP-Slip تحفظ نظرانداز کرنا۔"),
            UiTrRow("বাহ্যিক আর্কাইভের জন্য কখনোই ZIP-Slip যাচাই বাইপাস করবেন না।", "لا تتجاوز أبدًا فحص ZIP-Slip للأرشيفات الخارجية.", "切勿对外部压缩包跳过 ZIP-Slip 路径穿越验证。", "بیرونی آرکائیوز کے لیے کبھی بھی ZIP-Slip جانچ نظرانداز نہ کریں۔")
        ),
        6 to SeriesL10n(
            UiTrRow("লাইভ কোডিং -> এডিটর", "البرمجة الحية -> المحرر", "实时编码 -> 编辑器", "لائیو کوڈنگ -> ایڈیٹر"),
            UiTrRow("ট্যাব, + File তৈরি, আনডু/রিডু স্ট্যাক ও সিনট্যাক্স হাইলাইটিং মসৃণভাবে কাজ করে।", "تعمل التبويبات وإضافة الملفات والتراجع وتلوين الشيفرة بسلاسة.", "标签页、+ File 新建文件、撤销/重做与语法高亮均流畅响应。", "ٹیبز، + File بنانا، ان ڈو/ری ڈو اور سنٹیکس ہائی لائٹنگ ہموار چلتے ہیں۔"),
            UiTrRow("সংরক্ষণ না করে ট্যাব বন্ধ করা বা সুরক্ষিত ফোল্ডারে ডুপ্লিকেট ফাইল তৈরি করা।", "إغلاق تبويب غير محفوظ أو إنشاء ملفات مكررة.", "未保存直接关闭标签页或创建重名文件。", "غیر محفوظ ٹیب بند کرنا یا ڈپلیکیٹ فائل بنانا۔")
        ),
        7 to SeriesL10n(
            UiTrRow("লাইভ কোডিং -> প্রিভিউ", "البرمجة الحية -> المعاينة", "实时编码 -> 预览", "لائیو کوڈنگ -> پیش نظارہ"),
            UiTrRow("লাইভ প্রিভিউ HTML5, Next.js, Kotlin/Java UI-AST, Python input() দেখায় এবং প্রিভিউ এডিট কোডে সিঙ্ক করে।", "تعرض المعاينة HTML5 وNext.js وKotlin/Java AST وPython input() مع مزامنة التعديل للكود.", "实时预览支持 HTML5、Next.js、Kotlin/Java UI-AST、Python input() 及预览改字回写代码。", "لائیو پیش نظارہ HTML5، Next.js، Kotlin/Java UI-AST، Python input() دکھاتا ہے اور ترمیم کوڈ میں سنک کرتا ہے۔"),
            UiTrRow("কনসোল ত্রুটি ঠিক করার আগেই ভাঙা সিনট্যাক্স থেকে উইজেট রেন্ডার আশা করা।", "توقع عرض عناصر صالحة قبل إصلاح أخطاء الصياغة.", "在修复控制台语法错误前就期望渲染完整交互组件。", "کنسول خرابیاں ٹھیک کیے بغیر ٹوٹے کوڈ سے ویجیٹس کی توقع کرنا۔"),
            UiTrRow("অবিশ্বস্ত HTML/JS স্নিপেটের জন্য WebView সেফ মোড চালু রাখুন।", "أبقِ وضع الأمان في WebView مفعّلًا للأكواد غير الموثوقة.", "调试不受信任的 HTML/JS 片段时请保持 WebView 安全模式开启。", "غیر معتبر HTML/JS اسنیپٹس کے لیے WebView سیف موڈ فعال رکھیں۔")
        ),
        8 to SeriesL10n(
            UiTrRow("লাইভ কোডিং -> ভিউপোর্ট", "البرمجة الحية -> منفذ العرض", "实时编码 -> 视口", "لائیو کوڈنگ -> ویو پورٹ"),
            UiTrRow("HTML5, JSX মন্তব্য, অ্যারো/memo এক্সপোর্ট এবং TSX হুক 360dp/768dp-তে নিখুঁত চলে।", "يعمل HTML5 وتعليقات JSX وتصدير الدوال السهمية وTSX بسلاسة على 360dp/768dp.", "HTML5、JSX 注释、箭头/memo 导出与 TSX Hooks 在 360dp/768dp 视口下流畅执行。", "HTML5، JSX تبصرے، ایرو/memo ایکسپورٹس اور TSX ہکس 360dp/768dp پر درست چلتے ہیں۔"),
            UiTrRow("ভুল রিলেটিভ পাথ বা অসম্পূর্ণ JSX মন্তব্য ব্লক ব্যবহার করা।", "استخدام مسارات نسبية خاطئة أو تعليقات JSX غير مغلقة.", "使用错误的相对路径或未闭合的 JSX 注释块。", "غلط ریلیٹو پاتھ یا کھلے JSX کمنٹس استعمال کرنا۔")
        ),
        9 to SeriesL10n(
            UiTrRow("বিল্ড সেন্টার -> ওয়েব র‍্যাপার", "مركز البناء -> مغلف الويب", "构建中心 -> 应用包装器", "بلڈ سینٹر -> ویب ریپر"),
            UiTrRow("র‍্যাপার কনফিগ, Next.js/Python এন্ট্রি শনাক্তকরণ ও অ্যাসেট যাচাই হয়ে APK বা AAB তৈরি হয়।", "تُكتشف ملفات Next.js وPython وتُبنى حزم APK أو AAB بنجاح.", "自动识别 Next.js/Python 入口并完成资源校验，打包生成 APK 或 AAB。", "ریپر کنفگ، Next.js/Python اینٹری شناخت اور اثاثے تصدیق ہو کر APK یا AAB بنتے ہیں۔"),
            UiTrRow("বাহ্যিক নেভিগেশন উন্মুক্ত রাখা বা এন্ট্রি ফাইল বাদ দেওয়া।", "ترك التنقل الخارجي مفتوحًا أو إغفال ملف البداية.", "未限制外部跳转域名或遗漏入口文件。", "بیرونی نیویگیشن کھلا چھوڑنا یا اینٹری فائل چھوڑ دینا۔")
        ),
        10 to SeriesL10n(
            UiTrRow("বিল্ড সেন্টার -> নেটিভ যাচাই", "مركز البناء -> التوافق الأصلي", "构建中心 -> 原生兼容", "بلڈ سینٹر -> نیٹو مطابقت"),
            UiTrRow("Java/Kotlin UI-AST মডিউল, DEX/ARSC প্যাকেজিং ও ম্যানিফেস্ট ফ্ল্যাগ সঠিকভাবে যাচাই হয়।", "يتم فحص وحدات Java/Kotlin وحزم DEX/ARSC والبيان بدقة.", "Java/Kotlin UI-AST 模块、DEX/ARSC 打包与清单标志均准确校验。", "Java/Kotlin UI-AST ماڈیولز، DEX/ARSC پیکجنگ اور مینی فیسٹ درست چیک ہوتے ہیں۔"),
            UiTrRow("হোস্ট JDK/CI ছাড়া পূর্ণ বাহ্যিক AGP Gradle স্ক্রিপ্ট লোকালি চলবে ধরে নেওয়া।", "افتراض تشغيل Gradle الخارجي بالكامل دون CI.", "在缺少主机 JDK/CI 的情况下误以为完整 AGP Gradle 脚本可本地运行。", "ہوسٹ JDK/CI کے بغیر مکمل بیرونی AGP Gradle مقامی طور پر چلنے کا فرض کرنا۔")
        ),
        11 to SeriesL10n(
            UiTrRow("বিল্ড সেন্টার / TK গিট", "مركز البناء / TK Git", "构建中心 / TK Git", "بلڈ سینٹر / TK Git"),
            UiTrRow("স্বয়ংক্রিয় ও ম্যানুয়াল TK গিট বিল্ডে স্বাক্ষরিত .apk, .aab বা APK+AAB আউটপুট তৈরি হয়।", "تنتج أوضاع TK Git التلقائية واليدوية حزم .apk و .aab موقّعة.", "自动与手动 TK Git 构建均可输出经签名的 .apk、.aab 或组合产物。", "خودکار اور دستی TK Git بلڈز سے دستخط شدہ .apk، .aab یا APK+AAB بنتے ہیں۔"),
            UiTrRow("ভিন্ন রিলিজ সিগনেচারের ওপর অসমঞ্জস ডিবাগ বান্ডল ইনস্টল করার চেষ্টা।", "محاولة تثبيت حزمة بتوقيع مختلف فوق تطبيق مثبت.", "尝试覆盖安装签名密钥不一致的调试安装包。", "مختلف ریلیز سگنیچر پر غیر مطابقت رکھنے والا ڈیبگ بنڈل انسٹال کرنا۔")
        ),
        12 to SeriesL10n(
            UiTrRow("টুলচেইন ইন্সপেক্টর", "فاحص سلسلة الأدوات", "工具链检查器", "ٹول چین انسپکٹر"),
            UiTrRow("ডিভাইস ABI, ART সংস্করণ, হিপ সীমা ও স্ব-পরীক্ষা প্রকৃত তথ্য প্রদর্শন করে।", "تعرض معماريات الجهاز وإصدار ART والذاكرة والاختبارات نتائج حقيقية.", "设备 ABI、ART 版本、堆内存上限与自检探针均反馈真实状态。", "ڈیوائس ABIs، ART ورژن، ہیپ حد اور سیلف ٹیسٹ حقیقی حالت دکھاتے ہیں۔"),
            UiTrRow("কম RAM ডিভাইসে অতিরিক্ত সমান্তরাল ওয়ার্কার চালানো।", "تشغيل عمال بناء متوازيين فوق سعة الذاكرة.", "在低内存设备上开启超过 RAM 容量的并发工作线程。", "کم ریم والی ڈیوائس پر حد سے زیادہ ورکرز چلانا۔")
        ),
        13 to SeriesL10n(
            UiTrRow("APK টুল ট্যাব", "تبويب أداة APK", "APK 工具标签页", "APK ٹول ٹیب"),
            UiTrRow("বাইনারি AndroidManifest ট্যাগ, হ্যাশ, সার্টিফিকেট এবং দুটি APK-এর তুলনা লোড হয়।", "تُفك بيانات AndroidManifest الثنائية وبصمات التوقيع ومقارنة حزمتين.", "离线解析二进制 AndroidManifest 标签、摘要哈希、证书及双包对比。", "بائنری AndroidManifest ٹیگز، ہیشز، سرٹیفکیٹس اور دو APKs کا موازنہ لوڈ ہوتا ہے۔"),
            UiTrRow("APK তুলনায় নতুন অনুমতি বা versionCode হ্রাস উপেক্ষা করা।", "تجاهل الأذونات الجديدة أو انخفاض versionCode عند المقارنة.", "对比 APK 时忽略新增权限或 versionCode 降级。", "موازنہ کرتے وقت نئی اجازتوں یا versionCode کی کمی کو نظرانداز کرنا۔")
        ),
        14 to SeriesL10n(
            UiTrRow("প্রোফাইল -> সাইনিং কী", "الملف -> مفاتيح التوقيع", "个人中心 -> 签名密钥", "پروفائل -> سائننگ کلیدیں"),
            UiTrRow("RSA/EC কীস্টোর PBKDF2/AES-256-GCM-এ এনক্রিপ্ট ও পাসওয়ার্ড যাচাই করে।", "تُشفَّر مفاتيح RSA/EC عبر PBKDF2 وAES-256-GCM مع التحقق الفوري.", "RSA/EC 密钥库使用 PBKDF2/AES-256-GCM 加密并实时校验密码。", "RSA/EC کی اسٹورز PBKDF2/AES-256-GCM سے انکرپٹ اور پاس ورڈ تصدیق ہوتے ہیں۔"),
            UiTrRow("রিলিজ কীস্টোরের পাসওয়ার্ড ভুলে যাওয়া বা আপগ্রেডে ডিবাগ কী ব্যবহার করা।", "نسيان كلمة مرور مفتاح الإصدار أو استخدام مفتاح التصحيح.", "遗忘发布密钥库密码或复用调试密钥发布更新。", "ریلیز کی اسٹور پاس ورڈ بھول جانا یا اپ گریڈ میں ڈیبگ کلید استعمال کرنا۔"),
            UiTrRow("কখনোই প্রাইভেট সাইনিং কী প্লেইনটেক্সটে বা রিমোট কমিটে রাখবেন না।", "لا تشارك أبدًا مادة المفتاح الخاص كنص عادي أو في المستودع.", "切勿以明文或远程提交形式泄露私钥材料。", "کبھی بھی پرائیویٹ سائننگ کلید سادہ متن یا ریموٹ کمٹ میں نہ رکھیں۔")
        ),
        15 to SeriesL10n(
            UiTrRow("প্রোফাইল -> আমার অ্যাপস", "الملف -> تطبيقاتي", "个人中心 -> 我的应用", "پروفائل -> میری ایپس"),
            UiTrRow("তৈরি APK/AAB আউটপুট সোর্স প্রজেক্টের সাথে যুক্ত থাকে ও ইনস্টলের আগে সাইনিং যাচাই হয়।", "ترتبط مخرجات APK/AAB بمشاريعها مع فحص استمرارية التوقيع قبل التثبيت.", "已构建的 APK/AAB 产物自动关联源项目，并在安装前验证签名连续性。", "تیار شدہ APK/AAB آؤٹ پٹس سورس پروجیکٹ سے جڑے رہتے ہیں اور انسٹال سے پہلے سائننگ چیک ہوتی ہے۔"),
            UiTrRow("ভিন্ন সাইনিং কী দিয়ে আপগ্রেড করা বা Unknown App Sources অনুমতি না থাকা।", "التحديث بمفتاح مختلف أو غياب إذن تثبيت التطبيقات.", "使用不匹配的签名密钥升级，或缺少安装未知应用权限。", "مختلف سائننگ کلید سے اپ گریڈ کرنا یا Unknown App Sources اجازت نہ ہونا۔")
        ),
        16 to SeriesL10n(
            UiTrRow("প্রোফাইল -> গিট ও গিটহাব", "الملف -> Git و GitHub", "个人中心 -> Git 与 GitHub", "پروفائل -> Git اور GitHub"),
            UiTrRow("স্টেজিং, কমিট, স্ট্যাশ এবং ৩-মুখী মার্জ দ্বন্দ্ব সমাধান পরিষ্কার ইতিহাস রাখে।", "يحفظ التجهيز والاعتماد وحل التعارضات الثلاثية سجلًا نظيفًا.", "暂存、提交、贮藏和三路分支冲突解决保持提交历史整洁。", "اسٹیجنگ، کمٹس، اسٹیش اور 3 طرفہ مرج تنازع حل تاریخ صاف رکھتے ہیں۔"),
            UiTrRow("নিশ্চিত না হয়ে অসংরক্ষিত পরিবর্তনসহ ব্রাঞ্চ বদল বা রিসেট করা।", "تبديل الفروع أو إعادة التعيين دون حفظ التعديلات.", "在未确认的情况下携未提交更改切换分支或重置。", "تصدیق کے بغیر غیر محفوظ تبدیلیوں کے ساتھ برانچ بدلنا یا ری سیٹ کرنا۔")
        ),
        17 to SeriesL10n(
            UiTrRow("GitHub কনফিগ ও ডিভাইস অনুমোদন", "إعدادات GitHub والمصادقة", "GitHub 配置与设备授权", "GitHub کنفگ اور ڈیوائس اجازت"),
            UiTrRow("OAuth/PAT লগ ছাড়াই Keystore-এ প্রমাণীকরণ করে ও রেট সীমা লাইভ দেখায়।", "تعمل المصادقة عبر Keystore دون تسجيل الرموز مع عرض حد الطلبات.", "OAuth/PAT 通过 Keystore 安全认证且不记录令牌，并实时显示 API 配额。", "OAuth/PAT لاگز کے بغیر Keystore سے تصدیق کرتا ہے اور ریٹ حد لائیو دکھاتا ہے۔"),
            UiTrRow("অতিরিক্ত অ্যাডমিন টোকেন দেওয়া বা সোর্স ফাইলে ক্রেডেনশিয়াল লেখা।", "لصق رموز بصلاحيات مفرطة أو كتابتها داخل الكود.", "粘贴权限过大的管理员令牌或将凭据写入源文件。", "زیادہ اختیارات والا ٹوکن لگانا یا سورس فائلوں میں اسناد لکھنا۔"),
            UiTrRow("UI-তে টোকেন মাস্ক থাকে এবং সব লগ থেকে রিডাক্ট করা হয়।", "تظل الرموز مخفية في الواجهة ومنقّحة من السجلات.", "令牌在界面中掩码显示，并从所有日志中自动脱敏。", "UI میں ٹوکنز چھپے رہتے ہیں اور تمام لاگز سے صاف کیے جاتے ہیں۔")
        ),
        18 to SeriesL10n(
            UiTrRow("ওয়ার্কফ্লো বিল্ডার ও CI রান", "منشئ سير العمل وتشغيلات CI", "工作流构建器与 CI 运行", "ورک فلو بلڈر اور CI رنز"),
            UiTrRow("YAML পিন করা অ্যাকশন যাচাই করে, ডিসপ্যাচ চালায় ও CI APK হ্যাশ পরীক্ষা করে।", "يتحقق YAML من الإجراءات ويشغّل البناء ويفحص بصمة APK المنزّل.", "YAML 校验固定版本 Actions、触发调度并验证下载 CI APK 的哈希值。", "YAML پن شدہ ایکشنز چیک کرتا ہے، ڈسپیچ چلاتا اور ڈاؤن لوڈ CI APK ہیش تصدیق کرتا ہے۔"),
            UiTrRow("অবিশ্বস্ত pull_request ওয়ার্কফ্লোতে রিপোজিটরি সিক্রেট পাঠানো।", "تمرير الأسرار إلى مسارات pull_request غير موثوقة.", "将仓库密钥暴露给不受信任的 pull_request 工作流。", "غیر معتبر pull_request ورک فلوز کو ریپوزٹری سیکرٹس دینا۔"),
            UiTrRow("ওয়ার্কফ্লো অনুমতি সর্বনিম্ন রাখুন এবং push ট্রিগার স্পষ্টভাবে নিয়ন্ত্রণ করুন।", "أبقِ أذونات سير العمل عند الحد الأدنى واجعل push اختياريًا.", "保持工作流权限最小化，并明确控制 push 触发开关。", "ورک فلو اجازتیں کم سے کم رکھیں اور push ٹریگر واضح طور پر کنٹرول کریں۔")
        ),
        19 to SeriesL10n(
            UiTrRow("অ্যাসেট স্টুডিও", "استوديو الأصول", "资源工坊", "ایسٹ اسٹوڈیو"),
            UiTrRow("Photo Picker ছবি রিসাইজ করে এবং ডুপ্লিকেট বা বড় অ্যাসেট শনাক্ত হয়।", "يتم تغيير حجم الصور بسلاسة واكتشاف الأصول المكررة أو الكبيرة.", "Photo Picker 图片缩放整洁，并可自动标记重复与超大资源。", "Photo Picker تصاویر کا سائز بدلتا ہے اور ڈپلیکیٹ یا بڑی فائلیں پکڑتا ہے۔"),
            UiTrRow(">250KB অপ্রস্তুত ছবি বা বড় হাতের অক্ষরের রিসোর্স নাম রাখা।", "ترك صور كبيرة غير محسّنة أو أسماء موارد بأحرف كبيرة.", "打包未经优化的 >250KB 大图或包含大写字母的资源名。", ">250KB غیر بہتر تصاویر یا بڑے حروف والے ریسورس نام رکھنا۔")
        ),
        20 to SeriesL10n(
            UiTrRow("ডেভ ইউটিলিটিজ", "أدوات المطور", "开发工具集", "ڈیو یوٹیلیٹیز"),
            UiTrRow("JSON/XML ফরম্যাটার, হ্যাশ, Regex, Diff ও ZIP স্ক্যানার অফলাইনে চলে।", "تعمل أدوات JSON/XML والتجزئة وRegex والمقارنة وفحص ZIP محليًا.", "JSON/XML 格式化、哈希、正则、文本对比与 ZIP 扫描均可离线运行。", "JSON/XML فارمیٹر، ہیشز، Regex، Diff اور ZIP اسکینر آف لائن چلتے ہیں۔"),
            UiTrRow("প্রোডাকশনে অপরীক্ষিত JSON/XML কনফিগ ব্যবহার করা।", "استخدام إعدادات JSON/XML غير مفحوصة في الإنتاج.", "在正式构建中使用未经校验的 JSON/XML 配置文件。", "پروڈکشن میں غیر تصدیق شدہ JSON/XML کنفگ استعمال کرنا۔")
        ),
        21 to SeriesL10n(
            UiTrRow("নিরাপত্তা ও গোপনীয়তা", "الخصوصية والأمان", "隐私与安全中心", "پرائیویسی اور سیکیورٹی"),
            UiTrRow("সিক্রেট স্ক্যানার ফাঁস হওয়া তথ্য গোপন করে, HTTP লিংক ঠিক করে ও PIN লক কার্যকর করে।", "ينقّح ماسح الأسرار التسريبات ويصلح روابط HTTP ويفعّل قفل PIN.", "密钥扫描器可脱敏泄露文本、安全修复 HTTP 链接并强制 PIN 锁定。", "سیکرٹ اسکینر لیکس چھپاتا ہے، HTTP لنکس مرمت کرتا اور PIN لاک نافذ کرتا ہے۔"),
            UiTrRow("রিডাকশন না করেই ডিবাগ লগ শেয়ার করা বা HTTP URL রেখে দেওয়া।", "مشاركة السجلات قبل التنقيح أو ترك روابط HTTP غير آمنة.", "未先脱敏就分享调试日志，或遗留明文 HTTP 链接。", "ریڈیکشن کے بغیر ڈیبگ لاگز شیئر کرنا یا HTTP URLs چھوڑنا۔")
        ),
        22 to SeriesL10n(
            UiTrRow("ব্যাকআপ ও রিভিশন", "النسخ الاحتياطي والمراجعات", "备份与版本回滚", "بیک اپ اور ریویژنز"),
            UiTrRow("স্ন্যাপশট SHA-256 যাচাই করে ও রোলব্যাকের আগে স্বয়ংক্রিয় ব্যাকআপ রাখে।", "تتحقق اللقطات من SHA-256 وتحفظ نسخة تلقائية قبل الاستعادة.", "快照验证 SHA-256 校验和，并在回滚前自动保存安全备份。", "اسنیپ شاٹس SHA-256 تصدیق کرتے ہیں اور رول بیک سے پہلے خودکار بیک اپ رکھتے ہیں۔"),
            UiTrRow("রোলব্যাক ডিফ প্রিভিউ না দেখে পরিবর্তিত ফাইলের ওপর আর্কাইভ রিস্টোর করা।", "استعادة أرشيف فوق ملفات معدلة دون معاينة الفروقات.", "未查看回滚差异预览就直接覆盖已修改的文件。", "رول بیک فرق دیکھے بغیر تبدیل شدہ فائلوں پر آرکائیو بحال کرنا۔")
        ),
        23 to SeriesL10n(
            UiTrRow("টেস্ট সেন্টার ও সেটিংস", "مركز الاختبار والإعدادات", "测试中心与设置", "ٹیسٹ سینٹر اور ترتیبات"),
            UiTrRow("৫টি ভাষা, RTL মিররিং, কোড-অঙ্কিত Canvas ডায়াগ্রাম, 48dp লক্ষ্য ও Test QA সফল হয়।", "تعمل اللغات الخمس وRTL ورسومات Canvas وأهداف 48dp واختبارات QA بدقة.", "全部 5 种语言、RTL 镜像、代码绘制 Canvas 图解、48dp 触控与 QA 检查全部通过。", "تمام 5 زبانیں، RTL مررنگ، Canvas ڈایاگرامز، 48dp اہداف اور Test QA درست پاس ہوتے ہیں۔"),
            UiTrRow("অনূদিত লেখা কেটে যাওয়া বা পাথ/হ্যাশে LTR বিচ্ছিন্নতা বাদ পড়া।", "اقتطاع النصوص المترجمة أو إهمال عزل LTR للمسارات.", "翻译文本被截断，或在路径与哈希值上遗漏 LTR 隔离。", "ترجمہ شدہ متن کٹ جانا یا پاتھ/ہیش پر LTR تنہائی چھوڑ دینا۔")
        )
    )

    fun localizeLesson(
        base: TutorialLesson,
        series: TutorialSeriesRange,
        num: Int,
        langCode: String
    ): TutorialLesson {
        val t = TutorialTranslationsPart1.map[base.id]
            ?: TutorialTranslationsPart2.map[base.id]
        val meta = seriesMeta[series.seriesNumber]
        val localizedCategory = "${series.rangeLabel} ${LocalizationEngine.seriesTitle(series.categoryKey, langCode)}"
        val titleBody = t?.titleFor(langCode) ?: base.title.substringAfter(". ")
        val localizedSummary = t?.summaryFor(langCode) ?: base.summary
        val hint = meta?.hint?.get(langCode) ?: series.targetHint
        val expected = meta?.expected?.get(langCode) ?: base.expectedResult
        val error = meta?.error?.get(langCode) ?: base.commonError
        val safety = meta?.safety?.get(langCode) ?: base.safetyNote
        val lang = StudioLanguage.fromCode(langCode)

        val prereq = if (num == 1) {
            when (lang) {
                StudioLanguage.BENGALI -> listOf("কোনো পূর্বশর্ত নেই")
                StudioLanguage.ARABIC -> listOf("لا يوجد")
                StudioLanguage.CHINESE -> listOf("无前置要求")
                StudioLanguage.URDU -> listOf("کوئی پیشگی شرط نہیں")
                StudioLanguage.ENGLISH -> base.prerequisites
            }
        } else {
            val prev = num - 1
            when (lang) {
                StudioLanguage.BENGALI -> listOf("পাঠ #$prev")
                StudioLanguage.ARABIC -> listOf("الدرس #$prev")
                StudioLanguage.CHINESE -> listOf("第 $prev 课")
                StudioLanguage.URDU -> listOf("سبق #$prev")
                StudioLanguage.ENGLISH -> base.prerequisites
            }
        }

        val step1Title = when (lang) {
            StudioLanguage.BENGALI -> "$hint খুলুন"
            StudioLanguage.ARABIC -> "افتح $hint"
            StudioLanguage.CHINESE -> "打开 $hint"
            StudioLanguage.URDU -> "$hint کھولیں"
            StudioLanguage.ENGLISH -> "Open $hint"
        }
        val step1Inst = when (lang) {
            StudioLanguage.BENGALI -> "হোম বা প্রোফাইল শর্টকাট থেকে সরাসরি $hint চালু করুন।"
            StudioLanguage.ARABIC -> "شغّل $hint مباشرة أو عبر اختصارات الملف الشخصي."
            StudioLanguage.CHINESE -> "直接或通过个人中心快捷入口打开 $hint。"
            StudioLanguage.URDU -> "براہ راست یا پروفائل شارٹ کٹس کے ذریعے $hint کھولیں۔"
            StudioLanguage.ENGLISH -> base.steps.getOrNull(0)?.instruction.orEmpty()
        }
        val step2Title = when (lang) {
            StudioLanguage.BENGALI -> "অনুশীলন: $titleBody"
            StudioLanguage.ARABIC -> "تطبيق: $titleBody"
            StudioLanguage.CHINESE -> "实践：$titleBody"
            StudioLanguage.URDU -> "مشق: $titleBody"
            StudioLanguage.ENGLISH -> "Practice: $titleBody"
        }
        val step3Title = when (lang) {
            StudioLanguage.BENGALI -> "প্রত্যাশিত ফলাফল নিশ্চিত করুন"
            StudioLanguage.ARABIC -> "تأكيد النتيجة المتوقعة"
            StudioLanguage.CHINESE -> "确认预期结果"
            StudioLanguage.URDU -> "متوقع نتیجہ کی تصدیق کریں"
            StudioLanguage.ENGLISH -> "Confirm Expected Result"
        }
        val checkpointQ = when (lang) {
            StudioLanguage.BENGALI -> "আপনি কি $hint-এর ভেতরে '$titleBody' যাচাই করেছেন?"
            StudioLanguage.ARABIC -> "هل تحققت من '$titleBody' داخل ${hint}؟"
            StudioLanguage.CHINESE -> "您是否在 $hint 中验证了“$titleBody”？"
            StudioLanguage.URDU -> "کیا آپ نے $hint کے اندر '$titleBody' کی تصدیق کی؟"
            StudioLanguage.ENGLISH -> base.checkpointQuestion
        }

        return base.copy(
            title = "$num. $titleBody",
            category = localizedCategory,
            summary = localizedSummary,
            prerequisites = prereq,
            expectedResult = expected,
            commonError = error,
            safetyNote = safety,
            checkpointQuestion = checkpointQ,
            checkpointAnswerHint = expected,
            steps = listOf(
                TutorialStep(step1Title, step1Inst, hint),
                TutorialStep(step2Title, localizedSummary, hint),
                TutorialStep(step3Title, expected, hint)
            )
        )
    }
}
