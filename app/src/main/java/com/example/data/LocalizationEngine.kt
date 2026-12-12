package com.example.data

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

enum class StudioLanguage(
    val code: String,
    val displayName: String,
    val isRtl: Boolean,
    val locale: Locale
) {
    ENGLISH("en", "English", false, Locale.ENGLISH),
    BENGALI("bn", "বাংলা (Bengali)", false, Locale.forLanguageTag("bn-BD")),
    ARABIC("ar", "العربية (Arabic)", true, Locale.forLanguageTag("ar")),
    CHINESE("zh", "简体中文 (Chinese)", false, Locale.SIMPLIFIED_CHINESE),
    URDU("ur", "اردو (Urdu)", true, Locale.forLanguageTag("ur-PK"));

    companion object {
        fun fromCode(code: String): StudioLanguage = entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

val LocalStrings = staticCompositionLocalOf { LocalizationEngine.stringsFor("en") }
val LocalLanguageCode = staticCompositionLocalOf { "en" }

@Composable
fun tr(text: String): String = LocalizationEngine.translateUi(text, LocalLanguageCode.current)


data class LocalizedStrings(
    val navHome: String,
    val navProject: String,
    val navLiveCoding: String,
    val navApkTool: String,
    val navProfile: String,
    val newProject: String,
    val importZip: String,
    val quickActions: String,
    val recentProjects: String,
    val settings: String,
    val buildCenter: String,
    val toolchain: String,
    val tutorials: String,
    val assetStudio: String,
    val utilities: String,
    val testCenter: String,
    val security: String,
    val backupRestore: String,
    val myApplications: String,
    val signingKeys: String,
    val gitAndCi: String,
    val aboutLabel: String,
    val searchPlaceholder: String,
    val backLabel: String,
    val cancelLabel: String,
    val confirmLabel: String,
    val saveLabel: String,
    val deleteLabel: String,
    val resetLabel: String,
    val applyLabel: String,
    val openLabel: String,
    val enabledLabel: String,
    val disabledLabel: String,
    val noProjectsTitle: String,
    val noProjectsDesc: String,
    val noBackupsTitle: String,
    val noBackupsDesc: String,
    val noBuildsMessage: String,
    val errorRetry: String,
    val errorDiagnostics: String,
    val stagePreparing: String,
    val stageScanning: String,
    val stageValidating: String,
    val stageCompiling: String,
    val stagePackaging: String,
    val stageSigning: String,
    val stageVerifying: String,
    val stageCompleted: String,
    val stageFailed: String,
    val stageCancelled: String,
    val tutorialsHeader: String,
    val tutorialsCheckpoints: String,
    val tutorialsResumeNext: String,
    val tutorialsOpenModule: String,
    val tutorialsExpectedResult: String,
    val tutorialsCommonError: String,
    val tutorialsCheckpointQuestion: String,
    val tutorialsSeriesAll: String,
    val tutorialsBookmark: String,
    val tutorialsSaved: String,
    val tutorialsPrerequisites: String,
    val tutorialsScopeNote: String,
    val exitConfirmTitle: String,
    val exitConfirmBody: String,
    val exitConfirmAction: String,
    val tkGitLabel: String,
    val downloadLabel: String,
    val downloadedLabel: String,
    val installLabel: String,
    val inspectLabel: String,
    val shareLabel: String,
    val buildApkLabel: String,
    val planAndBuildLabel: String,
    val permissionsLabel: String,
    val grantFolderLabel: String,
    val notificationsLabel: String
) {
    fun asMap(): Map<String, String> = linkedMapOf(
        "navHome" to navHome,
        "navProject" to navProject,
        "navLiveCoding" to navLiveCoding,
        "navApkTool" to navApkTool,
        "navProfile" to navProfile,
        "newProject" to newProject,
        "importZip" to importZip,
        "quickActions" to quickActions,
        "recentProjects" to recentProjects,
        "settings" to settings,
        "buildCenter" to buildCenter,
        "toolchain" to toolchain,
        "tutorials" to tutorials,
        "assetStudio" to assetStudio,
        "utilities" to utilities,
        "testCenter" to testCenter,
        "security" to security,
        "backupRestore" to backupRestore,
        "myApplications" to myApplications,
        "signingKeys" to signingKeys,
        "gitAndCi" to gitAndCi,
        "aboutLabel" to aboutLabel,
        "searchPlaceholder" to searchPlaceholder,
        "backLabel" to backLabel,
        "cancelLabel" to cancelLabel,
        "confirmLabel" to confirmLabel,
        "saveLabel" to saveLabel,
        "deleteLabel" to deleteLabel,
        "resetLabel" to resetLabel,
        "applyLabel" to applyLabel,
        "openLabel" to openLabel,
        "enabledLabel" to enabledLabel,
        "disabledLabel" to disabledLabel,
        "noProjectsTitle" to noProjectsTitle,
        "noProjectsDesc" to noProjectsDesc,
        "noBackupsTitle" to noBackupsTitle,
        "noBackupsDesc" to noBackupsDesc,
        "noBuildsMessage" to noBuildsMessage,
        "errorRetry" to errorRetry,
        "errorDiagnostics" to errorDiagnostics,
        "stagePreparing" to stagePreparing,
        "stageScanning" to stageScanning,
        "stageValidating" to stageValidating,
        "stageCompiling" to stageCompiling,
        "stagePackaging" to stagePackaging,
        "stageSigning" to stageSigning,
        "stageVerifying" to stageVerifying,
        "stageCompleted" to stageCompleted,
        "stageFailed" to stageFailed,
        "stageCancelled" to stageCancelled,
        "tutorialsHeader" to tutorialsHeader,
        "tutorialsCheckpoints" to tutorialsCheckpoints,
        "tutorialsResumeNext" to tutorialsResumeNext,
        "tutorialsOpenModule" to tutorialsOpenModule,
        "tutorialsExpectedResult" to tutorialsExpectedResult,
        "tutorialsCommonError" to tutorialsCommonError,
        "tutorialsCheckpointQuestion" to tutorialsCheckpointQuestion,
        "tutorialsSeriesAll" to tutorialsSeriesAll,
        "tutorialsBookmark" to tutorialsBookmark,
        "tutorialsSaved" to tutorialsSaved,
        "tutorialsPrerequisites" to tutorialsPrerequisites,
        "tutorialsScopeNote" to tutorialsScopeNote,
        "exitConfirmTitle" to exitConfirmTitle,
        "exitConfirmBody" to exitConfirmBody,
        "exitConfirmAction" to exitConfirmAction,
        "tkGitLabel" to tkGitLabel,
        "downloadLabel" to downloadLabel,
        "downloadedLabel" to downloadedLabel,
        "installLabel" to installLabel,
        "inspectLabel" to inspectLabel,
        "shareLabel" to shareLabel,
        "buildApkLabel" to buildApkLabel,
        "planAndBuildLabel" to planAndBuildLabel,
        "permissionsLabel" to permissionsLabel,
        "grantFolderLabel" to grantFolderLabel,
        "notificationsLabel" to notificationsLabel
    )
}

data class LocalizationAuditReport(
    val language: StudioLanguage,
    val totalKeys: Int,
    val translatedKeys: Int,
    val missingOrBlankKeys: List<String>
) {
    val coveragePercent: Int
        get() = if (totalKeys == 0) 100 else (translatedKeys * 100) / totalKeys
}

object LocalizationEngine {
    fun stringsFor(code: String): LocalizedStrings = when (StudioLanguage.fromCode(code)) {
        StudioLanguage.ENGLISH -> LocalizationStringsData.english()
        StudioLanguage.BENGALI -> LocalizationStringsData.bengali()
        StudioLanguage.ARABIC -> LocalizationStringsData.arabic()
        StudioLanguage.CHINESE -> LocalizationStringsData.chinese()
        StudioLanguage.URDU -> LocalizationStringsData.urdu()
    }

    fun translateUi(raw: String, languageCode: String): String =
        LocalizationUiDictionary.translate(raw, StudioLanguage.fromCode(languageCode).code)

    fun seriesTitle(seriesKey: String, languageCode: String): String {
        val lang = StudioLanguage.fromCode(languageCode)
        return when (lang) {
            StudioLanguage.ENGLISH -> seriesKey
            StudioLanguage.BENGALI -> when (seriesKey) {
                "Intro & Architecture" -> "পরিচিতি ও আর্কিটেকচার"
                "Home & Navigation" -> "হোম ও নেভিগেশন"
                "Themes & Motion" -> "থিম ও মোশন"
                "Workspace & Explorer" -> "ওয়ার্কস্পেস ও এক্সপ্লোরার"
                "ZIP Safety & Detection" -> "ZIP নিরাপত্তা ও সনাক্তকরণ"
                "Code Editor Core" -> "কোড এডিটর মূল"
                "Live Coding & Console" -> "লাইভ কোডিং ও কনসোল"
                "HTML5, CSS3 & JS" -> "HTML5, CSS3 ও JS"
                "Web-to-APK Config" -> "Web-to-APK কনফিগ"
                "Native Kotlin & Gradle" -> "নেটিভ Kotlin ও Gradle"
                "Build Center & Cache" -> "বিল্ড সেন্টার ও ক্যাশ"
                "Toolchain & Health" -> "টুলচেইন ও স্বাস্থ্য"
                "APK Inspector & Diff" -> "APK ইন্সপেক্টর ও তুলনা"
                "Signing & Key Vault" -> "সাইনিং ও কী ভল্ট"
                "My Apps & Upgrades" -> "আমার অ্যাপস ও আপগ্রেড"
                "Local Git & Merge" -> "লোকাল Git ও মার্জ"
                "GitHub OAuth & Sync" -> "GitHub অনুমোদন ও সিঙ্ক"
                "GitHub Actions CI" -> "GitHub Actions CI"
                "Asset Studio & Audit" -> "অ্যাসেট স্টুডিও ও অডিট"
                "Dev Utilities & ZIP" -> "ডেভ ইউটিলিটি ও ZIP"
                "Security & PIN Vault" -> "নিরাপত্তা ও PIN ভল্ট"
                "Backup & AES-256" -> "ব্যাকআপ ও AES-256"
                else -> "অ্যাক্সেসিবিলিটি, ভাষা ও QA"
            }
            StudioLanguage.ARABIC -> when (seriesKey) {
                "Intro & Architecture" -> "المقدمة والبنية"
                "Home & Navigation" -> "الرئيسية والتنقل"
                "Themes & Motion" -> "السمات والحركة"
                "Workspace & Explorer" -> "مساحة العمل والمستكشف"
                "ZIP Safety & Detection" -> "أمان ZIP والاكتشاف"
                "Code Editor Core" -> "أساسيات محرر الأكواد"
                "Live Coding & Console" -> "البرمجة الحية ووحدة التحكم"
                "HTML5, CSS3 & JS" -> "HTML5 و CSS3 و JS"
                "Web-to-APK Config" -> "إعدادات Web-to-APK"
                "Native Kotlin & Gradle" -> "Kotlin الأصلي و Gradle"
                "Build Center & Cache" -> "مركز البناء والذاكرة المؤقتة"
                "Toolchain & Health" -> "سلسلة الأدوات وصحة الجهاز"
                "APK Inspector & Diff" -> "فاحص APK والمقارنة"
                "Signing & Key Vault" -> "التوقيع وخزنة المفاتيح"
                "My Apps & Upgrades" -> "تطبيقاتي والترقيات"
                "Local Git & Merge" -> "Git المحلي والدمج"
                "GitHub OAuth & Sync" -> "تفويض GitHub والمزامنة"
                "GitHub Actions CI" -> "تكامل GitHub Actions CI"
                "Asset Studio & Audit" -> "استوديو الأصول والتدقيق"
                "Dev Utilities & ZIP" -> "أدوات المطور و ZIP"
                "Security & PIN Vault" -> "الأمان وخزنة PIN"
                "Backup & AES-256" -> "النسخ الاحتياطي و AES-256"
                else -> "إمكانية الوصول واللغات والاختبار"
            }
            StudioLanguage.CHINESE -> when (seriesKey) {
                "Intro & Architecture" -> "简介与架构"
                "Home & Navigation" -> "主页与导航"
                "Themes & Motion" -> "主题与动效"
                "Workspace & Explorer" -> "工作区与文件浏览"
                "ZIP Safety & Detection" -> "ZIP 安全与类型识别"
                "Code Editor Core" -> "代码编辑器核心"
                "Live Coding & Console" -> "实时编码与控制台"
                "HTML5, CSS3 & JS" -> "HTML5、CSS3 与 JS"
                "Web-to-APK Config" -> "Web-to-APK 包装配置"
                "Native Kotlin & Gradle" -> "原生 Kotlin 与 Gradle"
                "Build Center & Cache" -> "构建中心与缓存"
                "Toolchain & Health" -> "工具链与环境健康"
                "APK Inspector & Diff" -> "APK 解析与对比"
                "Signing & Key Vault" -> "签名与密钥库"
                "My Apps & Upgrades" -> "我的应用与升级"
                "Local Git & Merge" -> "本地 Git 与分支合并"
                "GitHub OAuth & Sync" -> "GitHub 授权与同步"
                "GitHub Actions CI" -> "GitHub Actions CI"
                "Asset Studio & Audit" -> "资源工坊与扫描"
                "Dev Utilities & ZIP" -> "开发工具与 ZIP 浏览"
                "Security & PIN Vault" -> "安全审计与 PIN 锁"
                "Backup & AES-256" -> "备份与 AES-256"
                else -> "无障碍、多语言与 QA"
            }
            StudioLanguage.URDU -> when (seriesKey) {
                "Intro & Architecture" -> "تعارف اور آرکیٹیکچر"
                "Home & Navigation" -> "ہوم اور نیویگیشن"
                "Themes & Motion" -> "تھیمز اور موشن"
                "Workspace & Explorer" -> "ورک اسپیس اور ایکسپلورر"
                "ZIP Safety & Detection" -> "ZIP حفاظت اور شناخت"
                "Code Editor Core" -> "کوڈ ایڈیٹر بنیادیات"
                "Live Coding & Console" -> "لائیو کوڈنگ اور کنسول"
                "HTML5, CSS3 & JS" -> "HTML5، CSS3 اور JS"
                "Web-to-APK Config" -> "Web-to-APK ترتیب"
                "Native Kotlin & Gradle" -> "نیٹو Kotlin اور Gradle"
                "Build Center & Cache" -> "بلڈ سینٹر اور کیش"
                "Toolchain & Health" -> "ٹول چین اور صحت"
                "APK Inspector & Diff" -> "APK انسپکٹر اور موازنہ"
                "Signing & Key Vault" -> "سائننگ اور کی والٹ"
                "My Apps & Upgrades" -> "میری ایپس اور اپ گریڈ"
                "Local Git & Merge" -> "مقامی Git اور مرج"
                "GitHub OAuth & Sync" -> "GitHub اجازت اور سنک"
                "GitHub Actions CI" -> "GitHub Actions CI"
                "Asset Studio & Audit" -> "ایسٹ اسٹوڈیو اور آڈٹ"
                "Dev Utilities & ZIP" -> "یوٹیلٹیز اور ZIP"
                "Security & PIN Vault" -> "سیکیورٹی اور PIN والٹ"
                "Backup & AES-256" -> "بیک اپ اور AES-256"
                else -> "رسائی، زبانیں اور QA"
            }
        }
    }

    fun auditCompleteness(): Map<StudioLanguage, LocalizationAuditReport> {
        val result = linkedMapOf<StudioLanguage, LocalizationAuditReport>()
        StudioLanguage.entries.forEach { lang ->
            val map = stringsFor(lang.code).asMap()
            val missing = map.filterValues { it.isBlank() }.keys.toList()
            result[lang] = LocalizationAuditReport(
                language = lang,
                totalKeys = map.size,
                translatedKeys = map.size - missing.size,
                missingOrBlankKeys = missing
            )
        }
        return result
    }

    fun formatNumber(languageCode: String, number: Long): String {
        val loc = StudioLanguage.fromCode(languageCode).locale
        return NumberFormat.getIntegerInstance(loc).format(number)
    }

    fun formatShortDateTime(languageCode: String, timestampMs: Long): String {
        val loc = StudioLanguage.fromCode(languageCode).locale
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, loc).format(Date(timestampMs))
    }
}

/**
 * Ensures technical spans (file paths, hashes, code, package IDs) render LTR even inside RTL locales.
 */
@Composable
fun TechnicalLtrText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text = text,
            modifier = modifier,
            color = color,
            style = style,
            maxLines = maxLines,
            overflow = overflow
        )
    }
}
