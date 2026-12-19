package com.example.data

import com.example.model.ProjectType
import java.io.File
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

enum class LiveCodingLanguage(
    val label: String,
    val badge: String,
    val projectType: ProjectType,
    val defaultExtension: String,
    val subtitle: String
) {
    HTML5("HTML5 / Web", "HTML", ProjectType.WEB_APP, "html", "Browser WebView + offline CSS/JS"),
    NEXT_JS("Next.js / React", "NEXT", ProjectType.NEXT_JS, "tsx", "Offline JSX/TSX compiler + React hooks"),
    KOTLIN("Kotlin / Compose", "KT", ProjectType.ANDROID_KOTLIN, "kt", "Android Compose UI AST + Kotlin analyzer"),
    JAVA("Java / Android", "JAVA", ProjectType.JAVA_ANDROID, "java", "Live Java main() runner + Android UI AST"),
    PYTHON("Python", "PY", ProjectType.PYTHON, "py", "On-device Python interpreter + console")
}

data class LanguageDiagnostic(
    val line: Int,
    val severity: String, // ERROR, WARN
    val message: String
)

data class LanguageExecutionResult(
    val language: LiveCodingLanguage,
    val success: Boolean,
    val outputLines: List<String>,
    val diagnostics: List<LanguageDiagnostic>,
    val uiNodes: List<NativeUiNode> = emptyList(),
    val generatedHtml: String? = null,
    val executionMs: Long = 0L,
    val sourceHash: Int = 0,
    val detectedInputPrompts: List<String> = emptyList()
)

/**
 * Unified offline live execution, syntax checking, and bundling engine for:
 * HTML5, Next.js/React (.tsx/.jsx), Kotlin/Compose, Java, and Python.
 */
object MultiLanguageLiveRuntime {

    fun detectLanguage(type: ProjectType, entryFile: String): LiveCodingLanguage {
        val ext = entryFile.substringAfterLast('.', "").lowercase()
        return when {
            type == ProjectType.PYTHON || ext == "py" -> LiveCodingLanguage.PYTHON
            type == ProjectType.NEXT_JS || ext in setOf("tsx", "jsx") -> LiveCodingLanguage.NEXT_JS
            type == ProjectType.JAVA_ANDROID || ext == "java" -> LiveCodingLanguage.JAVA
            type == ProjectType.ANDROID_KOTLIN || ext == "kt" || ext == "kts" -> LiveCodingLanguage.KOTLIN
            else -> LiveCodingLanguage.HTML5
        }
    }

    // -------------------------------------------------------------------------
    // 1. NEXT.JS / REACT OFFLINE TSX/JSX BUNDLER
    // -------------------------------------------------------------------------

    fun resolveNextJsOrReactEntry(projectDir: File): File? {
        val candidates = listOf(
            "src/app/page.tsx",
            "src/app/page.jsx",
            "app/page.tsx",
            "app/page.jsx",
            "src/pages/index.tsx",
            "src/pages/index.jsx",
            "pages/index.tsx",
            "pages/index.jsx",
            "src/App.tsx",
            "src/App.jsx",
            "App.tsx",
            "App.jsx",
            "src/index.tsx",
            "src/index.jsx",
            "index.tsx",
            "index.jsx"
        )
        candidates.forEach { rel ->
            val f = File(projectDir, rel)
            if (f.isFile) return f
        }
        return projectDir.walkTopDown()
            .onEnter { dir -> dir.name !in setOf("node_modules", ".next", ".git", ".tkstudio_git", "build", "builds", ".gradle") }
            .firstOrNull { it.isFile && it.extension.lowercase() in setOf("tsx", "jsx") }
    }

    fun compileNextJsToHtmlBundle(
        projectDir: File,
        appTitle: String,
        unsavedTabsByCanonicalPath: Map<String, String> = emptyMap(),
        preferredSourceFile: File? = null
    ): LanguageExecutionResult {
        val started = System.currentTimeMillis()
        val diagnostics = mutableListOf<LanguageDiagnostic>()
        val ignoredDirs = setOf("node_modules", ".next", ".git", ".tkstudio_git", "build", "builds", ".gradle")

        // Collect all project CSS files
        val cssFiles = projectDir.walkTopDown()
            .onEnter { dir -> dir.name !in ignoredDirs }
            .filter { it.isFile && it.extension.equals("css", true) }
            .sortedBy { it.name }
            .toList()
        val cssBundle = buildString {
            cssFiles.forEach { cssFile ->
                val raw = unsavedTabsByCanonicalPath[runCatching { cssFile.canonicalPath }.getOrNull()]
                    ?: runCatching { cssFile.readText() }.getOrDefault("")
                // Strip Tailwind @tailwind / @import directives that aren't valid raw CSS outside PostCSS
                val cleaned = raw.lines()
                    .filterNot {
                        val t = it.trim()
                        t.startsWith("@tailwind") || t.startsWith("@import") || t.startsWith("@theme")
                    }
                    .joinToString("\n")
                if (cleaned.isNotBlank()) {
                    appendLine("/* ${cssFile.name} */")
                    appendLine(cleaned)
                }
            }
        }

        val candidatePreferred = preferredSourceFile?.takeIf {
            it.isFile && it.extension.lowercase() in setOf("tsx", "jsx", "js", "ts")
        }
        val preferredIsRouteOrDefault = candidatePreferred?.let { pf ->
            val rel = runCatching { pf.relativeTo(projectDir).path.replace(File.separatorChar, '/') }.getOrDefault(pf.name)
            val nameNoExt = pf.nameWithoutExtension
            val isRoute = nameNoExt == "page" || nameNoExt == "App" || nameNoExt == "index" ||
                rel.startsWith("pages/") || rel.startsWith("src/pages/")
            val canon = runCatching { pf.canonicalPath }.getOrDefault(pf.absolutePath)
            val pfText = unsavedTabsByCanonicalPath[canon] ?: runCatching { pf.readText() }.getOrDefault("")
            isRoute || Regex("""\bexport\s+default\b""").containsMatchIn(pfText)
        } == true

        val entryFile = if (preferredIsRouteOrDefault) {
            candidatePreferred
        } else {
            resolveNextJsOrReactEntry(projectDir) ?: candidatePreferred
        }

        if (entryFile == null) {
            diagnostics.add(LanguageDiagnostic(1, "ERROR", "No Next.js/React entry component (.tsx/.jsx) found in project."))
            return LanguageExecutionResult(
                language = LiveCodingLanguage.NEXT_JS,
                success = false,
                outputLines = listOf("Missing src/app/page.tsx, pages/index.tsx, or App.tsx"),
                diagnostics = diagnostics,
                generatedHtml = buildErrorFallbackHtml(appTitle, "No .tsx or .jsx component found"),
                executionMs = System.currentTimeMillis() - started
            )
        }

        // Index all project JS/TS/JSX/TSX modules for multi-file bundling
        val allModuleFiles = projectDir.walkTopDown()
            .onEnter { dir -> dir.name !in ignoredDirs }
            .filter {
                it.isFile &&
                    it.extension.lowercase() in setOf("tsx", "ts", "jsx", "js", "mjs", "cjs") &&
                    !it.name.endsWith(".d.ts") &&
                    !it.name.startsWith("next.config.") &&
                    !it.name.startsWith("tailwind.config.") &&
                    !it.name.startsWith("postcss.config.") &&
                    !it.name.startsWith("eslint")
            }
            .associateBy {
                runCatching { it.relativeTo(projectDir).path.replace(File.separatorChar, '/') }.getOrDefault(it.name)
            }

        // Discover App Router & Pages Router routes so Link / useRouter switches pages natively offline
        val routeToModuleRel = linkedMapOf<String, String>()
        val pageExts = setOf("tsx", "jsx", "js")
        allModuleFiles.keys.sorted().forEach { rel ->
            val fileName = rel.substringAfterLast('/')
            val nameNoExt = fileName.substringBeforeLast('.')
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext !in pageExts) return@forEach
            val routePath = when {
                (rel.startsWith("src/app/") || rel.startsWith("app/")) && nameNoExt == "page" -> {
                    val mid = rel.removePrefix("src/").removePrefix("app/")
                        .removeSuffix("/$fileName").removeSuffix(fileName)
                        .split('/')
                        .filter { it.isNotBlank() && !it.startsWith("(") }
                        .joinToString("/")
                    if (mid.isEmpty()) "/" else "/$mid"
                }
                (rel.startsWith("src/pages/") || rel.startsWith("pages/")) &&
                    !nameNoExt.startsWith("_") &&
                    !rel.contains("/api/") -> {
                    val mid = rel.removePrefix("src/").removePrefix("pages/")
                        .substringBeforeLast('.')
                        .removeSuffix("/index")
                        .let { if (it == "index") "" else it }
                    if (mid.isEmpty()) "/" else "/$mid"
                }
                else -> null
            }
            if (routePath != null && !routeToModuleRel.containsKey(routePath)) {
                routeToModuleRel[routePath] = rel
            }
        }
        val entryRel = runCatching { entryFile.relativeTo(projectDir).path.replace(File.separatorChar, '/') }
            .getOrDefault(entryFile.name)
        val layoutRel = listOf("src/app/layout.tsx", "src/app/layout.jsx", "app/layout.tsx", "app/layout.jsx")
            .firstOrNull { allModuleFiles.containsKey(it) }

        // Recursively collect reachable local modules across entry, routes, and layout
        val hasSrcRoot = File(projectDir, "src").isDirectory
        val collectedModules = linkedMapOf<String, String>()
        val resolveTable = linkedMapOf<String, String>()
        val queue = ArrayDeque<String>()
        queue.addLast(entryRel)
        layoutRel?.let { if (it != entryRel) queue.addLast(it) }
        routeToModuleRel.values.forEach { if (it != entryRel) queue.addLast(it) }

        val importSpecRegex = Regex("""(?:import|export)\s+(?:[\s\S]*?\s+from\s+)?["']([^"']+)["']""")

        while (queue.isNotEmpty() && collectedModules.size < 140) {
            val curRel = queue.removeFirst()
            if (collectedModules.containsKey(curRel)) continue
            val modFile = allModuleFiles[curRel] ?: File(projectDir, curRel).takeIf { it.isFile } ?: continue
            val rawModSource = unsavedTabsByCanonicalPath[runCatching { modFile.canonicalPath }.getOrNull()]
                ?: runCatching { modFile.readText() }.getOrDefault("")
            if (curRel == entryRel) {
                checkBalancedDelimiters(rawModSource, ignoreJsxApostrophes = true).forEach { diagnostics.add(it) }
            }
            collectedModules[curRel] = preprocessTypeScriptReactSource(rawModSource, setDefaultMarker = (curRel == entryRel))

            importSpecRegex.findAll(rawModSource).forEach { m ->
                val spec = m.groupValues[1].trim()
                val resolvedRel = resolveLocalModuleRel(curRel, spec, allModuleFiles, hasSrcRoot)
                if (resolvedRel != null) {
                    resolveTable["$curRel::$spec"] = resolvedRel
                    if (!collectedModules.containsKey(resolvedRel)) {
                        queue.addLast(resolvedRel)
                    }
                }
            }
        }

        fun escapeJsTemplate(s: String): String = s
            .replace("\\", "\\\\")
            .replace("`", "\\`")
            .replace("\${", "\\\${")
            .replace("</script>", "<\\/script>")

        val modulesMapJs = buildString {
            appendLine("{")
            val entriesList = collectedModules.entries.toList()
            entriesList.forEachIndexed { idx, (relPath, code) ->
                val comma = if (idx < entriesList.lastIndex) "," else ""
                appendLine("      ${jsonQuote(relPath)}: `${escapeJsTemplate(code)}` $comma")
            }
            append("    }")
        }
        val resolveMapJs = buildString {
            append("{")
            val entriesList = resolveTable.entries.toList()
            entriesList.forEachIndexed { idx, (k, v) ->
                val comma = if (idx < entriesList.lastIndex) "," else ""
                append("${jsonQuote(k)}: ${jsonQuote(v)}$comma")
            }
            append("}")
        }
        val routesMapJs = buildString {
            append("{")
            val entriesList = routeToModuleRel.entries.toList()
            entriesList.forEachIndexed { idx, (r, m) ->
                val comma = if (idx < entriesList.lastIndex) "," else ""
                append("${jsonQuote(r)}: ${jsonQuote(m)}$comma")
            }
            append("}")
        }

        val escapedEntryRel = jsonQuote(entryRel)
        val escapedLayoutRel = layoutRel?.let { jsonQuote(it) } ?: "null"
        val escapedTitle = appTitle.replace("<", "&lt;").replace(">", "&gt;")

        val html = """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no" />
  <title>$escapedTitle</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    html, body { touch-action: pan-x pan-y; -webkit-text-size-adjust: 100%; overscroll-behavior: none; }
    body { margin: 0; font-family: system-ui, -apple-system, BlinkMacSystemFont, sans-serif; background: #07131d; color: #eaf4ff; min-height: 100vh; }
    img { max-width: 100%; height: auto; display: block; }
    a { color: inherit; text-decoration: none; }
    .min-h-screen { min-height: 100vh; }
    .w-full { width: 100%; } .h-full { height: 100%; }
    .max-w-7xl { max-width: 1280px; } .max-w-6xl { max-width: 1152px; } .max-w-5xl { max-width: 1024px; } .max-w-4xl { max-width: 896px; }
    .mx-auto { margin-left: auto; margin-right: auto; }
    .relative { position: relative; } .absolute { position: absolute; } .sticky { position: sticky; top: 0; z-index: 20; } .fixed { position: fixed; z-index: 30; }
    .inset-0 { inset: 0; }
    .block { display: block; } .inline-block { display: inline-block; } .inline-flex { display: inline-flex; }
    .flex { display: flex; } .flex-1 { flex: 1 1 0%; } .flex-wrap { flex-wrap: wrap; } .flex-col { flex-direction: column; } .flex-row { flex-direction: row; }
    .grid { display: grid; }
    .grid-cols-1 { grid-template-columns: repeat(1, minmax(0, 1fr)); }
    .grid-cols-2 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .grid-cols-3 { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    .grid-cols-4 { grid-template-columns: repeat(4, minmax(0, 1fr)); }
    @media (min-width: 640px) {
      .sm\:grid-cols-2 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
      .sm\:flex-row { flex-direction: row; }
    }
    @media (min-width: 768px) {
      .md\:grid-cols-2 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
      .md\:grid-cols-3 { grid-template-columns: repeat(3, minmax(0, 1fr)); }
      .md\:grid-cols-4 { grid-template-columns: repeat(4, minmax(0, 1fr)); }
      .md\:flex { display: flex; }
      .md\:flex-row { flex-direction: row; }
    }
    .items-center { align-items: center; } .items-start { align-items: flex-start; }
    .justify-center { justify-content: center; } .justify-between { justify-content: space-between; }
    .gap-1 { gap: 4px; } .gap-2 { gap: 8px; } .gap-3 { gap: 12px; } .gap-4 { gap: 16px; } .gap-6 { gap: 24px; } .gap-8 { gap: 32px; }
    .space-y-2 > * + * { margin-top: 8px; } .space-y-4 > * + * { margin-top: 16px; } .space-y-6 > * + * { margin-top: 24px; }
    .p-2 { padding: 8px; } .p-3 { padding: 12px; } .p-4 { padding: 16px; } .p-5 { padding: 20px; } .p-6 { padding: 24px; } .p-8 { padding: 32px; }
    .px-3 { padding-left: 12px; padding-right: 12px; } .px-4 { padding-left: 16px; padding-right: 16px; } .px-6 { padding-left: 24px; padding-right: 24px; }
    .py-1 { padding-top: 4px; padding-bottom: 4px; } .py-2 { padding-top: 8px; padding-bottom: 8px; } .py-3 { padding-top: 12px; padding-bottom: 12px; } .py-4 { padding-top: 16px; padding-bottom: 16px; } .py-8 { padding-top: 32px; padding-bottom: 32px; } .py-12 { padding-top: 48px; padding-bottom: 48px; }
    .mt-2 { margin-top: 8px; } .mt-4 { margin-top: 16px; } .mb-2 { margin-bottom: 8px; } .mb-4 { margin-bottom: 16px; }
    .rounded-lg { border-radius: 10px; } .rounded-xl { border-radius: 14px; } .rounded-2xl { border-radius: 18px; } .rounded-full { border-radius: 9999px; }
    .border { border: 1px solid rgba(148,163,184,0.22); }
    .shadow-md { box-shadow: 0 6px 18px rgba(0,0,0,0.24); } .shadow-lg { box-shadow: 0 14px 32px rgba(0,0,0,0.34); }
    .text-xs { font-size: 11px; } .text-sm { font-size: 13px; } .text-base { font-size: 15px; }
    .text-lg { font-size: 18px; } .text-xl { font-size: 20px; } .text-2xl { font-size: 24px; font-weight: 700; } .text-3xl { font-size: 30px; font-weight: 800; } .text-4xl { font-size: 36px; font-weight: 800; }
    .font-medium { font-weight: 500; } .font-semibold { font-weight: 600; } .font-bold { font-weight: 700; }
    .text-center { text-align: center; } .truncate { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; } .overflow-hidden { overflow: hidden; }
    .object-cover { object-fit: cover; } .aspect-square { aspect-ratio: 1 / 1; }
    .text-white { color: #ffffff; } .text-slate-300 { color: #cbd5e1; } .text-slate-400 { color: #94a3b8; }
    .bg-slate-900 { background-color: #0f172a; } .bg-slate-950 { background-color: #020617; } .bg-gray-900 { background-color: #111827; }
    button { cursor: pointer; font: inherit; border: 1px solid rgba(56,189,248,0.45); background: #0284c7; color: #fff; padding: 9px 16px; border-radius: 12px; }
    button:active { opacity: 0.85; }
    input, textarea, select { font: inherit; padding: 9px 12px; border-radius: 10px; border: 1px solid rgba(148,163,184,0.35); background: rgba(15,23,42,0.85); color: #f8fafc; }
    .tk-next-card { background: rgba(15,28,46,0.94); border: 1px solid rgba(56,189,248,0.28); border-radius: 18px; padding: 18px; margin: 14px; box-shadow: 0 12px 30px rgba(0,0,0,0.35); }
    $cssBundle
  </style>
</head>
<body>
  <div id="root"></div>
  <script>
  (function() {
    var __stateSlots = [];
    var __stateCursor = 0;
    var __effectSlots = [];
    var __effectCursor = 0;
    var __rootComponent = null;
    var __renderScheduled = false;
    var __SVG_TAGS = { svg:1, path:1, circle:1, rect:1, line:1, polyline:1, polygon:1, ellipse:1, g:1, defs:1, linearGradient:1, stop:1, text:1 };
    var __SVG_ATTR_MAP = { strokeWidth:'stroke-width', strokeLinecap:'stroke-linecap', strokeLinejoin:'stroke-linejoin', fillRule:'fill-rule', clipRule:'clip-rule', stopColor:'stop-color', stopOpacity:'stop-opacity', strokeDasharray:'stroke-dasharray' };

    function __rerender() {
      if (__renderScheduled) return;
      __renderScheduled = true;
      setTimeout(function() {
        __renderScheduled = false;
        __mountRoot();
      }, 0);
    }

    function useState(initial) {
      var idx = __stateCursor++;
      if (!(idx in __stateSlots)) {
        __stateSlots[idx] = typeof initial === 'function' ? initial() : initial;
      }
      var setter = function(next) {
        var val = typeof next === 'function' ? next(__stateSlots[idx]) : next;
        if (val !== __stateSlots[idx]) {
          __stateSlots[idx] = val;
          __rerender();
        }
      };
      return [__stateSlots[idx], setter];
    }

    function useEffect(fn, deps) {
      var idx = __effectCursor++;
      var prev = __effectSlots[idx];
      var changed = !prev || !deps || deps.length !== prev.length || deps.some(function(d, i) { return d !== prev[i]; });
      if (changed) {
        __effectSlots[idx] = deps ? deps.slice() : [];
        setTimeout(function() { try { fn(); } catch (e) { console.error(e); } }, 0);
      }
    }

    function useRef(init) {
      var idx = __stateCursor++;
      if (!(idx in __stateSlots)) __stateSlots[idx] = { current: init };
      return __stateSlots[idx];
    }

    function useMemo(fn) { return fn(); }
    function useCallback(fn) { return fn; }
    function useContext(ctx) { return ctx && '_val' in ctx ? ctx._val : (ctx ? ctx._defaultValue : undefined); }
    function createContext(defVal) {
      var ctx = { _defaultValue: defVal, _val: defVal };
      ctx.Provider = function(props) { ctx._val = props ? props.value : defVal; return props ? props.children : null; };
      ctx.Consumer = function(props) { return props && typeof props.children === 'function' ? props.children(ctx._val) : null; };
      return ctx;
    }

    var __currentRoute = '/';
    var __routeHistory = ['/'];
    var __tkRoutes = {};
    var __tkLayoutComp = null;

    function __navigateTo(href, replace) {
      if (!href || typeof href !== 'string') return;
      var target = href.split('?')[0].split('#')[0] || '/';
      if (target[0] !== '/') target = '/' + target;
      if (target.length > 1 && target.slice(-1) === '/') target = target.slice(0, -1);
      if (__tkRoutes[target]) {
        __currentRoute = target;
        if (!replace) __routeHistory.push(target);
        __stateSlots = [];
        __effectSlots = [];
        __rootComponent = __loadRouteComponent(target);
        __mountRoot();
        window.scrollTo(0, 0);
      }
    }

    var Fragment = function(props) { return props && props.children ? props.children : []; };
    var Link = function(props) {
      var href = (props && props.href) || '#';
      var origClick = props && props.onClick;
      return __h('a', Object.assign({}, props || {}, {
        href: href,
        onClick: function(ev) {
          if (origClick) origClick(ev);
          if (typeof href === 'string' && href.indexOf('/') === 0 && __tkRoutes[href.split('?')[0]]) {
            if (ev && ev.preventDefault) ev.preventDefault();
            __navigateTo(href, false);
          }
        }
      }), props && props.children);
    };
    var Image = function(props) {
      var src = props && props.src && typeof props.src === 'object' ? props.src.src : (props && props.src);
      return __h('img', Object.assign({ alt: (props && props.alt) || 'image' }, props || {}, { src: src || '' }));
    };
    var Head = function() { return null; };

    function __cn() {
      var out = [];
      for (var i = 0; i < arguments.length; i++) {
        var a = arguments[i];
        if (!a) continue;
        if (typeof a === 'string') out.push(a);
        else if (Array.isArray(a)) out.push(a.filter(Boolean).join(' '));
        else if (typeof a === 'object') {
          Object.keys(a).forEach(function(k) { if (a[k]) out.push(k); });
        }
      }
      return out.join(' ');
    }

    function __makeFontShim() {
      if (typeof Proxy === 'undefined') return {};
      return new Proxy({}, {
        get: function(_, prop) {
          if (prop === '__esModule') return true;
          return function() {
            return { className: 'font-sans', variable: '--font-sans', style: { fontFamily: 'system-ui, -apple-system, sans-serif' } };
          };
        }
      });
    }

    function __makeCssModuleProxy() {
      if (typeof Proxy === 'undefined') return {};
      return new Proxy({}, {
        get: function(_, prop) { return typeof prop === 'string' ? prop : ''; }
      });
    }

    function __makeIconProxy() {
      if (typeof Proxy === 'undefined') return {};
      return new Proxy({}, {
        get: function(_, prop) {
          if (prop === '__esModule') return true;
          return function(props) {
            var p = props || {};
            return __h('svg', {
              width: p.size || 18, height: p.size || 18, viewBox: '0 0 24 24',
              fill: 'none', stroke: 'currentColor', strokeWidth: '2',
              strokeLinecap: 'round', strokeLinejoin: 'round',
              className: p.className || '', style: Object.assign({ display: 'inline-block', verticalAlign: 'middle' }, p.style || {})
            }, __h('circle', { cx: 12, cy: 12, r: 9 }), __h('path', { d: 'M9 12l2 2 4-4' }));
          };
        }
      });
    }

    function __makeMotionProxy() {
      if (typeof Proxy === 'undefined') return {};
      return new Proxy({}, {
        get: function(_, tag) {
          return function(props) {
            return __h(String(tag || 'div'), props || {}, props && props.children);
          };
        }
      });
    }

    function __h(type, props) {
      var children = [];
      for (var i = 2; i < arguments.length; i++) {
        __flatten(arguments[i], children);
      }
      if (typeof type === 'function') {
        var merged = Object.assign({}, props || {});
        if (children.length === 1) merged.children = children[0];
        else if (children.length > 1) merged.children = children;
        return type(merged);
      }
      return { tag: type || 'div', props: props || {}, children: children };
    }

    function __flatten(item, out) {
      if (item === null || item === undefined || item === false || item === true) return;
      if (Array.isArray(item)) {
        for (var i = 0; i < item.length; i++) __flatten(item[i], out);
      } else {
        out.push(item);
      }
    }

    function __toDom(vnode) {
      if (vnode === null || vnode === undefined || vnode === false || vnode === true) {
        return document.createTextNode('');
      }
      if (Array.isArray(vnode)) {
        var frag = document.createDocumentFragment();
        vnode.forEach(function(ch) { frag.appendChild(__toDom(ch)); });
        return frag;
      }
      if (typeof vnode !== 'object' || !vnode.tag) {
        return document.createTextNode(String(vnode));
      }
      var rawTag = String(vnode.tag).toLowerCase();
      if (rawTag === 'html' || rawTag === 'body') rawTag = 'div';
      if (rawTag === 'head') return document.createTextNode('');
      var isSvg = Boolean(__SVG_TAGS[vnode.tag]);
      var el = isSvg
        ? document.createElementNS('http://www.w3.org/2000/svg', vnode.tag)
        : document.createElement(rawTag);
      var props = vnode.props || {};
      Object.keys(props).forEach(function(k) {
        if (k === 'children' || k === 'key' || k === 'ref') return;
        var val = props[k];
        if (k === 'dangerouslySetInnerHTML' && val && val.__html != null) {
          el.innerHTML = String(val.__html);
          return;
        }
        if (k === 'className') { el.setAttribute('class', val || ''); return; }
        if (k === 'htmlFor') { el.setAttribute('for', val || ''); return; }
        if (k === 'style' && val && typeof val === 'object') {
          Object.keys(val).forEach(function(sk) { el.style[sk] = val[sk]; });
          return;
        }
        if (k.indexOf('on') === 0 && typeof val === 'function') {
          var evt = k.slice(2).toLowerCase();
          if (evt === 'change' && (vnode.tag === 'input' || vnode.tag === 'textarea' || vnode.tag === 'select')) evt = 'input';
          el.addEventListener(evt, val);
          return;
        }
        if (!isSvg && k === 'value' && ('value' in el)) { el.value = val == null ? '' : String(val); return; }
        if (!isSvg && k === 'checked' && ('checked' in el)) { el.checked = Boolean(val); return; }
        if (typeof val === 'boolean') { if (val) el.setAttribute(k, ''); return; }
        var attrName = isSvg && __SVG_ATTR_MAP[k] ? __SVG_ATTR_MAP[k] : k;
        if (val != null) el.setAttribute(attrName, String(val));
      });
      (vnode.children || []).forEach(function(ch) { el.appendChild(__toDom(ch)); });
      return el;
    }

    // Minimal JSX -> __h(...) transpiler for offline Next.js/React execution
    function __transpileJsx(src) {
      var i = 0, n = src.length, out = '';
      function isIdent(c) { return /[A-Za-z0-9_$.]/.test(c); }
      function skipWs() { while (i < n && /\s/.test(src[i])) i++; }
      function readString(q) {
        var s = q; i++;
        while (i < n) {
          var c = src[i++]; s += c;
          if (c === '\\' && i < n) { s += src[i++]; continue; }
          if (c === q) break;
        }
        return s;
      }
      function readExpr() {
        var depth = 1, expr = '';
        while (i < n && depth > 0) {
          var c = src[i];
          if (c === '"' || c === "'" || c === '`') { expr += readString(c); continue; }
          if (src.slice(i, i + 2) === '/*') {
            i += 2;
            while (i < n && src.slice(i, i + 2) !== '*/') i++;
            if (src.slice(i, i + 2) === '*/') i += 2;
            expr += ' ';
            continue;
          }
          if (src.slice(i, i + 2) === '//') {
            while (i < n && src[i] !== '\n') i++;
            expr += '\n';
            continue;
          }
          if (c === '{') { depth++; expr += c; i++; continue; }
          if (c === '}') { depth--; if (depth === 0) { i++; break; } expr += c; i++; continue; }
          if (c === '<' && (src[i + 1] === '>' || /[A-Za-z]/.test(src[i + 1] || ''))) {
            var prevNonWs = expr.trimEnd().slice(-1);
            if (!prevNonWs || '(=?:,[!&|;'.indexOf(prevNonWs) >= 0) {
              expr += parseJsxElement();
              continue;
            }
          }
          expr += c; i++;
        }
        return expr;
      }
      function parseJsxElement() {
        i++; // skip '<'
        if (src[i] === '>') { // Fragment <>...</>
          i++;
          var fChildren = parseJsxChildren('');
          return '__h(Fragment, null' + (fChildren.length ? ', ' + fChildren.join(', ') : '') + ')';
        }
        var tag = '';
        while (i < n && isIdent(src[i])) tag += src[i++];
        var tagExpr = /^[A-Z]/.test(tag) ? tag : JSON.stringify(tag);
        var props = [];
        while (i < n) {
          skipWs();
          if (src.slice(i, i + 2) === '//') { while (i < n && src[i] !== '\n') i++; continue; }
          if (src.slice(i, i + 2) === '/*') { i += 2; while (i < n && src.slice(i, i + 2) !== '*/') i++; i += 2; continue; }
          if (src.slice(i, i + 2) === '/>') {
            i += 2;
            var pObj = props.length ? '{' + props.join(', ') + '}' : 'null';
            return '__h(' + tagExpr + ', ' + pObj + ')';
          }
          if (src[i] === '>') { i++; break; }
          if (src[i] === '{') {
            i++;
            var spread = readExpr().trim();
            if (spread.indexOf('...') === 0) props.push(spread);
            continue;
          }
          var attr = '';
          while (i < n && /[A-Za-z0-9_:-]/.test(src[i])) attr += src[i++];
          if (!attr) { i++; continue; }
          skipWs();
          if (src[i] === '=') {
            i++; skipWs();
            var aval = 'true';
            if (src[i] === '"' || src[i] === "'") aval = readString(src[i]);
            else if (src[i] === '{') { i++; aval = '(' + readExpr().trim() + ')'; }
            props.push(JSON.stringify(attr) + ': ' + aval);
          } else {
            props.push(JSON.stringify(attr) + ': true');
          }
        }
        var children = parseJsxChildren(tag);
        var propsObj = props.length ? '{' + props.join(', ') + '}' : 'null';
        return '__h(' + tagExpr + ', ' + propsObj + (children.length ? ', ' + children.join(', ') : '') + ')';
      }
      function parseJsxChildren(closeTag) {
        var ch = [], text = '';
        function flushText() {
          var clean = text.replace(/\s+/g, ' ');
          if (clean.trim()) ch.push(JSON.stringify(clean));
          text = '';
        }
        while (i < n) {
          if (src.slice(i, i + 2) === '</') {
            flushText();
            i += 2;
            while (i < n && src[i] !== '>') i++;
            if (src[i] === '>') i++;
            break;
          }
          if (src[i] === '{') {
            flushText();
            i++;
            var ex = readExpr().trim();
            if (ex && ex.indexOf('/*') !== 0 && ex.indexOf('//') !== 0) ch.push(ex);
            continue;
          }
          if (src[i] === '<' && (src[i + 1] === '>' || /[A-Za-z]/.test(src[i + 1] || ''))) {
            flushText();
            ch.push(parseJsxElement());
            continue;
          }
          text += src[i++];
        }
        return ch;
      }

      while (i < n) {
        var c = src[i];
        if (c === '"' || c === "'" || c === '`') { out += readString(c); continue; }
        if (src.slice(i, i + 2) === '//') { while (i < n && src[i] !== '\n') i++; continue; }
        if (src.slice(i, i + 2) === '/*') { i += 2; while (i < n && src.slice(i, i + 2) !== '*/') i++; i += 2; continue; }
        if (c === '<' && (src[i + 1] === '>' || /[A-Za-z]/.test(src[i + 1] || ''))) {
          var prev = out.trimEnd().slice(-1);
          var prevWordMatch = out.trimEnd().match(/([A-Za-z0-9_$]+)$/);
          var prevWord = prevWordMatch ? prevWordMatch[1] : '';
          if (!prev || '(=?:,[!&|;{'.indexOf(prev) >= 0 || prevWord === 'return' || prevWord === 'case') {
            out += parseJsxElement();
            continue;
          }
        }
        out += c; i++;
      }
      return out;
    }

    var __twStyleTag = null;
    var __twGenerated = {};
    var __twColors = {
      slate:'#64748b', gray:'#6b7280', zinc:'#71717a', neutral:'#737373', stone:'#78716c',
      red:'#ef4444', orange:'#f97316', amber:'#f59e0b', yellow:'#eab308', lime:'#84cc16',
      green:'#22c55e', emerald:'#10b981', teal:'#14b8a6', cyan:'#06b6d4', sky:'#0ea5e9',
      blue:'#3b82f6', indigo:'#6366f1', violet:'#8b5cf6', purple:'#a855f7', fuchsia:'#d946ef',
      pink:'#ec4899', rose:'#f43f5e'
    };
    var __twShades = {
      '50':0.95,'100':0.9,'200':0.78,'300':0.65,'400':0.5,'500':0.42,'600':0.34,
      '700':0.26,'800':0.18,'900':0.11,'950':0.06
    };
    function __resolveTwColor(tok) {
      if (!tok) return null;
      var parts = tok.split('/');
      var base = parts[0], alpha = parts[1] ? (parseInt(parts[1], 10) / 100) : null;
      if (base === 'white') return alpha != null ? 'rgba(255,255,255,' + alpha + ')' : '#ffffff';
      if (base === 'black') return alpha != null ? 'rgba(0,0,0,' + alpha + ')' : '#000000';
      if (base === 'transparent') return 'transparent';
      var m = base.match(/^([a-z]+)-(\d{2,3})$/);
      if (m && __twColors[m[1]]) {
        var hex = __twColors[m[1]].slice(1);
        var r = parseInt(hex.slice(0,2),16), g = parseInt(hex.slice(2,4),16), b = parseInt(hex.slice(4,6),16);
        var sh = parseInt(m[2], 10);
        if (sh < 500) {
          var t = (500 - sh) / 480;
          r = Math.round(r + (255 - r) * t); g = Math.round(g + (255 - g) * t); b = Math.round(b + (255 - b) * t);
        } else if (sh > 500) {
          var d = (sh - 500) / 520;
          r = Math.round(r * (1 - d * 0.72)); g = Math.round(g * (1 - d * 0.72)); b = Math.round(b * (1 - d * 0.72));
        }
        return alpha != null ? 'rgba(' + r + ',' + g + ',' + b + ',' + alpha + ')' : 'rgb(' + r + ',' + g + ',' + b + ')';
      }
      if (/^\[#.+\]$/.test(base)) return base.slice(1, -1);
      return null;
    }
    function __twPx(u) {
      if (u === 'px') return '1px';
      if (u === 'full') return '100%';
      if (u === 'screen') return '100vh';
      if (u === 'auto') return 'auto';
      var n = parseFloat(u);
      return isNaN(n) ? null : (n * 4) + 'px';
    }
    function __escCss(c) { return c.replace(/[^A-Za-z0-9_-]/g, function(ch){ return '\\' + ch; }); }
    function __compileTwRule(cls) {
      if (__twGenerated[cls]) return '';
      __twGenerated[cls] = 1;
      var media = '', raw = cls;
      if (raw.indexOf('sm:') === 0) { media = '@media(min-width:640px){'; raw = raw.slice(3); }
      else if (raw.indexOf('md:') === 0) { media = '@media(min-width:768px){'; raw = raw.slice(3); }
      else if (raw.indexOf('lg:') === 0) { media = '@media(min-width:1024px){'; raw = raw.slice(3); }
      else if (raw.indexOf('hover:') === 0) { raw = raw.slice(6); }
      var decl = '';
      var sp = raw.match(/^(p|px|py|pt|pb|pl|pr|m|mx|my|mt|mb|ml|mr|gap|w|h|min-h|min-w|max-w)-(\[[^\]]+\]|.+)$/);
      if (sp) {
        var k = sp[1], v = sp[2][0] === '[' ? sp[2].slice(1,-1) : __twPx(sp[2]);
        if (!v && k === 'max-w') {
          var mw = { xs:'320px',sm:'384px',md:'448px',lg:'512px',xl:'576px','2xl':'672px','3xl':'768px','4xl':'896px','5xl':'1024px','6xl':'1152px','7xl':'1280px' }[sp[2]];
          if (mw) v = mw;
        }
        if (v) {
          var map = {
            p:'padding:'+v, px:'padding-left:'+v+';padding-right:'+v, py:'padding-top:'+v+';padding-bottom:'+v,
            pt:'padding-top:'+v, pb:'padding-bottom:'+v, pl:'padding-left:'+v, pr:'padding-right:'+v,
            m:'margin:'+v, mx:'margin-left:'+v+';margin-right:'+v, my:'margin-top:'+v+';margin-bottom:'+v,
            mt:'margin-top:'+v, mb:'margin-bottom:'+v, ml:'margin-left:'+v, mr:'margin-right:'+v,
            gap:'gap:'+v, w:'width:'+v, h:'height:'+v, 'min-h':'min-height:'+v, 'min-w':'min-width:'+v, 'max-w':'max-width:'+v
          };
          decl = map[k] || '';
        }
      } else if (raw.indexOf('space-y-') === 0) {
        var sy = __twPx(raw.slice(8));
        if (sy) return (media || '') + '.' + __escCss(cls) + '> * + *{margin-top:' + sy + ';}' + (media ? '}' : '');
      } else if (raw.indexOf('grid-cols-') === 0) {
        var gc = parseInt(raw.slice(10), 10);
        if (gc > 0) decl = 'grid-template-columns:repeat(' + gc + ',minmax(0,1fr))';
      } else if (raw.indexOf('bg-gradient-to-') === 0) {
        var dir = { r:'to right', l:'to left', t:'to top', b:'to bottom', br:'to bottom right', tr:'to top right' }[raw.slice(15)] || 'to right';
        decl = 'background-image:linear-gradient(' + dir + ', var(--tw-from, #0ea5e9), var(--tw-to, #6366f1))';
      } else if (raw.indexOf('from-') === 0) {
        var fc = __resolveTwColor(raw.slice(5)); if (fc) decl = '--tw-from:' + fc;
      } else if (raw.indexOf('to-') === 0) {
        var tc = __resolveTwColor(raw.slice(3)); if (tc) decl = '--tw-to:' + tc;
      } else if (raw.indexOf('bg-') === 0) {
        var bc = __resolveTwColor(raw.slice(3)); if (bc) decl = 'background-color:' + bc;
      } else if (raw.indexOf('text-') === 0) {
        var ts = { xs:'12px', sm:'14px', base:'16px', lg:'18px', xl:'20px', '2xl':'24px', '3xl':'30px', '4xl':'36px', '5xl':'48px' }[raw.slice(5)];
        if (ts) decl = 'font-size:' + ts + ';line-height:1.35';
        else { var tcol = __resolveTwColor(raw.slice(5)); if (tcol) decl = 'color:' + tcol; }
      } else if (raw.indexOf('border-') === 0) {
        var bcol = __resolveTwColor(raw.slice(7)); if (bcol) decl = 'border-color:' + bcol;
      } else if (raw.indexOf('rounded-') === 0) {
        var rd = { sm:'4px', md:'8px', lg:'10px', xl:'14px', '2xl':'18px', '3xl':'24px', full:'9999px', none:'0' }[raw.slice(8)];
        if (rd) decl = 'border-radius:' + rd;
      } else if (raw === 'hidden') decl = 'display:none';
      else if (raw === 'shrink-0') decl = 'flex-shrink:0';
      else if (raw === 'backdrop-blur-md' || raw === 'backdrop-blur') decl = 'backdrop-filter:blur(12px)';
      if (!decl) return '';
      var rule = '.' + __escCss(cls) + '{' + decl + ';}';
      return media ? media + rule + '}' : rule;
    }
    function __applyTailwindJit() {
      if (!__twStyleTag) {
        __twStyleTag = document.createElement('style');
        __twStyleTag.id = 'tk-tw-jit';
        document.head.appendChild(__twStyleTag);
      }
      var buf = '', els = document.querySelectorAll('[class]');
      for (var i = 0; i < els.length; i++) {
        var parts = String(els[i].getAttribute('class') || '').split(/\s+/);
        for (var j = 0; j < parts.length; j++) {
          if (parts[j]) buf += __compileTwRule(parts[j]);
        }
      }
      if (buf) __twStyleTag.textContent += buf;
    }

    function __mountRoot() {
      if (!__rootComponent) return;
      __stateCursor = 0;
      __effectCursor = 0;
      var rootEl = document.getElementById('root');
      var tree = __rootComponent({});
      if (tree && typeof tree.then === 'function') {
        tree.then(function(resolved) {
          var wrapped = __tkLayoutComp ? __tkLayoutComp({ children: resolved }) : resolved;
          if (wrapped && typeof wrapped.then === 'function') {
            wrapped.then(function(w2) { rootEl.innerHTML = ''; rootEl.appendChild(__toDom(w2)); __applyTailwindJit(); });
          } else {
            rootEl.innerHTML = '';
            rootEl.appendChild(__toDom(wrapped));
            __applyTailwindJit();
          }
        }).catch(function(err) {
          rootEl.innerHTML = '';
          var errCard = document.createElement('div');
          errCard.className = 'tk-next-card';
          var errTitle = document.createElement('h3');
          errTitle.textContent = 'Async Render Error';
          var errPre = document.createElement('pre');
          errPre.textContent = String(err);
          errCard.appendChild(errTitle);
          errCard.appendChild(errPre);
          rootEl.appendChild(errCard);
        });
        return;
      }
      var finalTree = __tkLayoutComp ? __tkLayoutComp({ children: tree }) : tree;
      if (finalTree && typeof finalTree.then === 'function') {
        finalTree.then(function(w) { rootEl.innerHTML = ''; rootEl.appendChild(__toDom(w)); __applyTailwindJit(); });
        return;
      }
      rootEl.innerHTML = '';
      rootEl.appendChild(__toDom(finalTree));
      __applyTailwindJit();
    }

    try {
      var React = {
        createElement: __h, Fragment: Fragment,
        useState: useState, useEffect: useEffect, useRef: useRef,
        useMemo: useMemo, useCallback: useCallback,
        useContext: useContext, createContext: createContext
      };
      var __tkRawModules = $modulesMapJs;
      var __tkResolveMap = $resolveMapJs;
      __tkRoutes = $routesMapJs;
      var __tkModuleCache = {};
      var __iconProxy = __makeIconProxy();
      var __fontShim = __makeFontShim();
      var __cssModuleProxy = __makeCssModuleProxy();
      var __motionProxy = __makeMotionProxy();
      var __navShim = {
        useRouter: function() {
          return {
            push: function(u) { __navigateTo(u, false); },
            replace: function(u) { __navigateTo(u, true); },
            back: function() {
              if (__routeHistory.length > 1) { __routeHistory.pop(); __navigateTo(__routeHistory[__routeHistory.length - 1], true); }
            },
            refresh: function() { __mountRoot(); },
            prefetch: function() {}
          };
        },
        usePathname: function() { return __currentRoute; },
        useSearchParams: function() { return new URLSearchParams(); },
        useParams: function() { return {}; },
        redirect: function(u) { __navigateTo(u, true); },
        notFound: function() {}
      };
      function __tkDefault(m) {
        return (m && m.__esModule && ('default' in m)) ? m.default : m;
      }
      function __tkRequire(fromKey, spec) {
        if (spec === 'react') return Object.assign({ __esModule: true, default: React }, React);
        if (spec === 'react-dom' || spec === 'react-dom/client') return { __esModule: true, createRoot: function() { return { render:function(){} }; } };
        if (spec === 'next/link') return { __esModule: true, default: Link };
        if (spec === 'next/image') return { __esModule: true, default: Image };
        if (spec === 'next/head') return { __esModule: true, default: Head };
        if (spec === 'next/navigation' || spec === 'next/router') return __navShim;
        if (spec.indexOf('next/font') === 0) return __fontShim;
        if (spec === 'lucide-react' || spec.indexOf('@heroicons') === 0 || spec.indexOf('react-icons') === 0) return __iconProxy;
        if (spec === 'framer-motion') return { __esModule: true, motion: __motionProxy, AnimatePresence: Fragment };
        if (spec === 'clsx' || spec === 'tailwind-merge') return { __esModule: true, default: __cn, clsx: __cn, twMerge: __cn, cn: __cn };
        if (/\.module\.(css|scss|sass|less)$/.test(spec)) return { __esModule: true, default: __cssModuleProxy };
        if (/\.(css|scss|sass|less)$/.test(spec)) return {};
        if (/\.(png|jpg|jpeg|webp|svg|gif)$/.test(spec)) return { default: spec, src: spec };
        var targetKey = __tkResolveMap[fromKey + '::' + spec] || spec;
        if (__tkModuleCache[targetKey]) return __tkModuleCache[targetKey].exports;
        var src = __tkRawModules[targetKey];
        if (!src) return {};
        var mod = { exports: {} };
        __tkModuleCache[targetKey] = mod;
        var jsCode = __transpileJsx(src);
        var fn = new Function(
          'module', 'exports', 'require', '__tkDefault', 'React',
          'useState', 'useEffect', 'useRef', 'useMemo', 'useCallback', 'useContext', 'createContext',
          'Fragment', 'Link', 'Image', 'Head', '__h',
          jsCode + '\nif (typeof __TK_DEFAULT_COMPONENT !== "undefined" && !module.exports.default) { module.exports.__esModule = true; module.exports.default = __TK_DEFAULT_COMPONENT; }'
        );
        fn(
          mod, mod.exports, function(s) { return __tkRequire(targetKey, s); }, __tkDefault, React,
          useState, useEffect, useRef, useMemo, useCallback, useContext, createContext,
          Fragment, Link, Image, Head, __h
        );
        return mod.exports;
      }

      function __loadRouteComponent(routePath) {
        var modKey = __tkRoutes[routePath] || $escapedEntryRel;
        var ex = __tkRequire('__entry__', modKey);
        return (ex && typeof ex.default === 'function') ? ex.default : (typeof ex === 'function' ? ex : null);
      }

      var __layoutRelPath = $escapedLayoutRel;
      if (__layoutRelPath) {
        var __lex = __tkRequire('__layout__', __layoutRelPath);
        if (__lex && typeof __lex.default === 'function') __tkLayoutComp = __lex.default;
      }

      var __entryExports = __tkRequire('__entry__', $escapedEntryRel);
      __rootComponent = (__entryExports && typeof __entryExports.default === 'function')
        ? __entryExports.default
        : (typeof __entryExports === 'function' ? __entryExports : null);
      if (typeof __rootComponent === 'function') {
        __mountRoot();
      } else {
        document.getElementById('root').innerHTML = '<div class="tk-next-card"><h3>Next.js / React Bundle Loaded</h3><p>Add an <code>export default function Page()</code> component to render live UI.</p></div>';
      }
    } catch (err) {
      console.error('Next.js runtime error: ' + err.message);
      var errRoot = document.getElementById('root');
      errRoot.innerHTML = '';
      var errCard = document.createElement('div');
      errCard.className = 'tk-next-card';
      errCard.style.borderColor = '#ef4444';
      var errTitle = document.createElement('h3');
      errTitle.textContent = 'Preview Runtime Notice';
      var errPre = document.createElement('pre');
      errPre.style.whiteSpace = 'pre-wrap';
      errPre.style.color = '#fca5a5';
      errPre.textContent = String(err.stack || err.message || err);
      errCard.appendChild(errTitle);
      errCard.appendChild(errPre);
      errRoot.appendChild(errCard);
    }
    if (!window.__tkEditListenerAttached) {
      window.__tkEditListenerAttached = true;
      document.addEventListener('click', function(ev) {
        if (!window.__TK_EDIT_MODE) return;
        var target = ev.target;
        if (!target || !target.innerText) return;
        var txt = String(target.innerText || '').trim();
        if (!txt || txt.length > 180) return;
        ev.preventDefault();
        ev.stopPropagation();
        console.log('__TK_EDIT__:' + JSON.stringify({ tag: String(target.tagName || 'TEXT'), text: txt.split('\n')[0].trim() }));
      }, true);
    }
  })();
  </script>
</body>
</html>
""".trimIndent()

        var bundleHash = cssBundle.hashCode() * 31 + entryRel.hashCode()
        collectedModules.forEach { (k, v) -> bundleHash = bundleHash * 31 + k.hashCode() + v.hashCode() }

        return LanguageExecutionResult(
            language = LiveCodingLanguage.NEXT_JS,
            success = diagnostics.none { it.severity == "ERROR" },
            outputLines = listOf("Bundled Next.js/React entry '${entryFile.name}' (${collectedModules.size} module(s), ${cssFiles.size} CSS file(s))"),
            diagnostics = diagnostics,
            generatedHtml = html,
            executionMs = System.currentTimeMillis() - started,
            sourceHash = bundleHash
        )
    }

    fun computeNextJsTabsHash(
        projectDir: File,
        tabsMap: Map<String, String>,
        preferredFileRel: String? = null
    ): Int {
        var h = preferredFileRel.orEmpty().hashCode()
        tabsMap.entries.sortedBy { it.key }.forEach { (k, v) ->
            h = h * 31 + k.hashCode() + v.hashCode()
        }
        return h * 31 + projectDir.absolutePath.hashCode()
    }

    fun extractEditableUiSnippets(source: String): List<Pair<Int, String>> {
        val out = mutableListOf<Pair<Int, String>>()
        val seen = hashSetOf<String>()
        val tagTextRegex = Regex(""">([^<>{}\n]{2,90})<""")
        val quoteAttrRegex = Regex("""(?:label|placeholder|title|aria-label|alt)\s*=\s*["']([^"'\n]{2,80})["']""")
        source.lines().forEachIndexed { idx, line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("import ") || trimmed.startsWith("//") || trimmed.startsWith("/*")) return@forEachIndexed
            tagTextRegex.findAll(line).forEach { m ->
                val txt = m.groupValues[1].trim()
                if (txt.length >= 2 && seen.add(txt)) {
                    out.add((idx + 1) to txt)
                }
            }
            quoteAttrRegex.findAll(line).forEach { m ->
                val txt = m.groupValues[1].trim()
                if (txt.length >= 2 && seen.add(txt)) {
                    out.add((idx + 1) to txt)
                }
            }
        }
        return out.take(24)
    }

    private fun resolveLocalModuleRel(
        fromRel: String,
        spec: String,
        allModules: Map<String, File>,
        hasSrcRoot: Boolean
    ): String? {
        if (!spec.startsWith("./") && !spec.startsWith("../") && !spec.startsWith("@/") && !spec.startsWith("~/")) {
            return null
        }
        val basePath = when {
            spec.startsWith("@/") -> (if (hasSrcRoot) "src/" else "") + spec.removePrefix("@/")
            spec.startsWith("~/") -> spec.removePrefix("~/")
            else -> {
                val parent = fromRel.substringBeforeLast('/', "")
                val parts = if (parent.isEmpty()) mutableListOf() else parent.split('/').toMutableList()
                spec.split('/').forEach { seg ->
                    when (seg) {
                        "", "." -> Unit
                        ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                        else -> parts.add(seg)
                    }
                }
                parts.joinToString("/")
            }
        }
        val suffixes = listOf("", ".tsx", ".ts", ".jsx", ".js", "/index.tsx", "/index.ts", "/index.jsx", "/index.js")
        for (sfx in suffixes) {
            val cand = "$basePath$sfx"
            if (allModules.containsKey(cand)) return cand
        }
        return null
    }

    private fun jsonQuote(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    internal fun preprocessTypeScriptReactSource(
        raw: String,
        setDefaultMarker: Boolean = true
    ): String {
        // 1. Remove multi-line interface/type declarations & convert multi-line imports cleanly
        val noInterfaces = stripTypeScriptDeclarations(raw)
        val out = StringBuilder()
        var defaultExportName: String? = null
        val exportedNames = mutableListOf<String>()
        val lines = noInterfaces.lines()
        var idx = 0
        var impCounter = 0

        while (idx < lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()
            if (trimmed == "'use client';" || trimmed == "\"use client\";" ||
                trimmed == "'use client'" || trimmed == "\"use client\""
            ) {
                idx++
                continue
            }
            if (trimmed.startsWith("import ")) {
                val stmtBuf = StringBuilder(line)
                while (idx + 1 < lines.size && !stmtBuf.toString().contains(" from ") && !trimmed.endsWith(";")) {
                    val cur = stmtBuf.toString().trim()
                    if ((cur.startsWith("import \"") || cur.startsWith("import '")) && (cur.endsWith("\"") || cur.endsWith("'"))) break
                    idx++
                    stmtBuf.append(' ').append(lines[idx].trim())
                }
                val stmt = stmtBuf.toString().trim().removeSuffix(";")
                convertEsImportToRequire(stmt, impCounter++)?.let { converted ->
                    out.appendLine(converted)
                }
                idx++
                continue
            }

            var processed = line
            val exportDefaultFnMatch = Regex("""^\s*export\s+default\s+(?:async\s+)?function\s+([A-Za-z0-9_]+)""").find(processed)
            val exportDefaultAnonFn = Regex("""^\s*export\s+default\s+(?:async\s+)?function\s*\(""").containsMatchIn(processed)
            val exportDefaultArrowOrExpr = Regex("""^\s*export\s+default\s+(?:async\s+)?(?:\([^)]*\)\s*=>|(?:memo|React\.memo|forwardRef)\s*\()""").containsMatchIn(processed)
            val exportDefaultIdMatch = Regex("""^\s*export\s+default\s+([A-Za-z0-9_]+)\s*;?\s*$""").find(trimmed)
            val exportNamedList = Regex("""^\s*export\s+\{([^}]+)\}\s*;?\s*$""").find(trimmed)

            when {
                exportDefaultFnMatch != null -> {
                    defaultExportName = exportDefaultFnMatch.groupValues[1]
                    processed = processed.replace(Regex("""export\s+default\s+(?:async\s+)?"""), "")
                }
                exportDefaultAnonFn -> {
                    defaultExportName = "__TKDefaultPage"
                    processed = processed.replace(Regex("""export\s+default\s+(?:async\s+)?function"""), "function __TKDefaultPage")
                }
                exportDefaultArrowOrExpr -> {
                    defaultExportName = "__TKDefaultPage"
                    processed = processed.replace(Regex("""^\s*export\s+default\s+(?:async\s+)?"""), "var __TKDefaultPage = ")
                }
                exportDefaultIdMatch != null -> {
                    defaultExportName = exportDefaultIdMatch.groupValues[1]
                    idx++
                    continue
                }
                exportNamedList != null -> {
                    exportNamedList.groupValues[1].split(',').forEach { part ->
                        val p = part.trim()
                        if (p.contains(" as ")) {
                            val srcN = p.substringBefore(" as ").trim()
                            val dstN = p.substringAfter(" as ").trim()
                            out.appendLine("module.exports.$dstN = $srcN;")
                        } else if (p.isNotEmpty()) {
                            out.appendLine("module.exports.$p = $p;")
                        }
                    }
                    idx++
                    continue
                }
                else -> {
                    val namedDeclMatch = Regex("""^\s*export\s+(?:async\s+)?(?:function|const|let|var|class)\s+([A-Za-z0-9_]+)""").find(processed)
                    if (namedDeclMatch != null) {
                        exportedNames.add(namedDeclMatch.groupValues[1])
                    }
                    processed = processed.replace(Regex("""^\s*export\s+"""), "")
                }
            }

            processed = processed
                .replace(Regex("""\basync\s+function\b"""), "function")
                .replace(Regex("""useState<[^>]+>\("""), "useState(")
                .replace(Regex("""useRef<[^>]+>\("""), "useRef(")
                .replace(Regex("""useCallback<[^>]+>\("""), "useCallback(")
                .replace(Regex("""useMemo<[^>]+>\("""), "useMemo(")
                .replace(Regex("""useReducer<[^>]+>\("""), "useReducer(")
                .replace(Regex("""\(\{\s*([^}]+)\s*\}\s*:\s*[^)]+\)"""), "({ $1 })")
                .replace(Regex("""\b([A-Za-z_][A-Za-z0-9_]*)\s*\??\s*:\s*(?:string|number|boolean|any|unknown|void|never|React\.[A-Za-z0-9_<>.]+|JSX\.Element|Record<[^>]+>)(?:\[\])?(?=\s*[,)=])"""), "$1")
                .replace(Regex("""\)\s*:\s*(?:JSX\.Element|React\.ReactNode|Promise<[^>]+>|void|string|number|boolean)\s*\{"""), ") {")
                .replace(Regex("""\b(const|let|var)\s+([A-Za-z_${'$'}][A-Za-z0-9_${'$'}]*)\s*:\s*(?:React\.[A-Za-z0-9_<>.]+|[A-Z][A-Za-z0-9_]*(?:<[^>]+>)?(?:\[\])?(?:\s*\|\s*(?:null|undefined|[A-Z][A-Za-z0-9_]*))*|string|number|boolean|any|unknown|Record<[^>]+>(?:\[\])?)\s*=(?!=)"""), "$1 $2 =")
                .replace(Regex("""\s+as\s+(?:const|any|unknown|string|number|boolean|[A-Z][A-Za-z0-9_<>.]*(?:\[\])?)\b"""), "")
            out.appendLine(processed)
            idx++
        }

        exportedNames.distinct().forEach { n ->
            out.appendLine("if (typeof $n !== 'undefined') module.exports.$n = $n;")
        }
        if (defaultExportName != null) {
            out.appendLine("module.exports.default = $defaultExportName;")
            if (setDefaultMarker) {
                out.appendLine("var __TK_DEFAULT_COMPONENT = $defaultExportName;")
            }
        }
        return out.toString()
    }

    private fun stripTypeScriptDeclarations(source: String): String {
        val sb = StringBuilder(source.length)
        var i = 0
        val n = source.length
        while (i < n) {
            val isLineStart = i == 0 || source[i - 1] == '\n'
            if (isLineStart) {
                var j = i
                while (j < n && (source[j] == ' ' || source[j] == '\t')) j++
                val rest = source.substring(j)
                if (rest.startsWith("interface ") || rest.startsWith("export interface ") ||
                    rest.startsWith("declare ") ||
                    Regex("""^(?:export\s+)?type\s+[A-Za-z_][A-Za-z0-9_]*(?:<[^>]+>)?\s*=""").containsMatchIn(rest.lineSequence().firstOrNull().orEmpty())
                ) {
                    // Skip balanced {...} block or up to semicolon/newline
                    var k = j
                    var braceDepth = 0
                    var sawBrace = false
                    while (k < n) {
                        val c = source[k]
                        if (c == '{') { braceDepth++; sawBrace = true }
                        else if (c == '}') {
                            braceDepth--
                            if (sawBrace && braceDepth <= 0) {
                                k++
                                if (k < n && source[k] == ';') k++
                                while (k < n && source[k] != '\n') k++
                                break
                            }
                        } else if (!sawBrace && c == ';') {
                            k++
                            break
                        } else if (!sawBrace && c == '\n') {
                            val nextLine = source.substring(k + 1).trimStart()
                            if (!nextLine.startsWith("|") && !nextLine.startsWith("&") && !nextLine.startsWith("{")) {
                                break
                            }
                        }
                        k++
                    }
                    i = if (k < n && source[k] == '\n') k + 1 else k
                    continue
                }
            }
            sb.append(source[i])
            i++
        }
        return sb.toString()
    }

    private fun convertEsImportToRequire(stmt: String, idx: Int): String? {
        if (Regex("""^import\s+type\b""").containsMatchIn(stmt)) return null
        val specMatch = Regex("""["']([^"']+)["']\s*$""").find(stmt) ?: return null
        val spec = specMatch.groupValues[1]
        if (spec.endsWith(".css") || spec.endsWith(".scss") || spec.endsWith(".sass")) return null
        if (!stmt.contains(" from ")) {
            // Side-effect import like import './init'
            return "require(${jsonQuote(spec)});"
        }
        val clause = stmt.substringAfter("import ").substringBeforeLast(" from ").trim()
        // import * as Ns from '...'
        Regex("""^\*\s+as\s+([A-Za-z0-9_$]+)$""").find(clause)?.let { m ->
            return "var ${m.groupValues[1]} = require(${jsonQuote(spec)});"
        }
        val tmp = "__imp_$idx"
        val out = mutableListOf("var $tmp = require(${jsonQuote(spec)});")
        val braceStart = clause.indexOf('{')
        val braceEnd = clause.lastIndexOf('}')
        if (braceStart >= 0 && braceEnd > braceStart) {
            val beforeBrace = clause.substring(0, braceStart).trim().removeSuffix(",").trim()
            if (beforeBrace.isNotEmpty() && Regex("^[A-Za-z0-9_$]+$").matches(beforeBrace)) {
                out.add("var $beforeBrace = __tkDefault($tmp);")
            }
            val named = clause.substring(braceStart + 1, braceEnd)
            named.split(',').forEach { rawItem ->
                val item = rawItem.replace(Regex("""^\s*type\s+"""), "").trim()
                if (item.isEmpty()) return@forEach
                if (item.contains(" as ")) {
                    val orig = item.substringBefore(" as ").trim()
                    val alias = item.substringAfter(" as ").trim()
                    out.add("var $alias = $tmp.$orig;")
                } else {
                    out.add("var $item = $tmp.$item;")
                }
            }
        } else if (Regex("^[A-Za-z0-9_$]+$").matches(clause)) {
            out.add("var $clause = __tkDefault($tmp);")
        }
        return out.joinToString(" ")
    }

    private fun buildErrorFallbackHtml(title: String, msg: String): String = """
        <!DOCTYPE html><html><body style="background:#07131d;color:#fca5a5;font-family:sans-serif;padding:20px;">
        <h2>$title</h2><p>$msg</p></body></html>
    """.trimIndent()

    // -------------------------------------------------------------------------
    // 2. ON-DEVICE JAVA ANALYZER & EXECUTION ENGINE
    // -------------------------------------------------------------------------

    fun inspectJavaDiagnostics(source: String, relPath: String): List<BuildDiagnosticItem> {
        val rawDiags = mutableListOf<LanguageDiagnostic>()
        rawDiags += checkBalancedDelimiters(source)
        rawDiags += checkJavaSemicolons(source)
        return rawDiags.filter { it.severity == "ERROR" }.map { d ->
            BuildDiagnosticItem(
                title = "Java Syntax Error",
                location = "$relPath:${d.line}",
                reason = d.message,
                solution = "Open $relPath at line ${d.line} and fix the Java syntax or delimiter.",
                boundary = BuildBoundaryKind.PROJECT_SYNTAX_OR_CONFIG,
                isBlocking = true
            )
        }
    }

    private fun checkJavaSemicolons(source: String): List<LanguageDiagnostic> {
        val out = mutableListOf<LanguageDiagnostic>()
        val rawLines = source.lines()
        val cleanedLines = Array(rawLines.size) { "" }
        val lineParenDepthAfter = IntArray(rawLines.size)
        val lineInTextBlockOrComment = BooleanArray(rawLines.size)

        var inBlockComment = false
        var inTextBlock = false
        var parenDepth = 0
        var braceDepth = 0

        for (lineIdx in rawLines.indices) {
            val line = rawLines[lineIdx]
            val sb = StringBuilder()
            var i = 0
            val n = line.length
            var inString = false
            var inChar = false

            if (inBlockComment || inTextBlock) {
                lineInTextBlockOrComment[lineIdx] = true
            }

            while (i < n) {
                val c = line[i]
                val next = if (i + 1 < n) line[i + 1] else '\u0000'
                val next2 = if (i + 2 < n) line[i + 2] else '\u0000'

                if (inBlockComment) {
                    if (c == '*' && next == '/') {
                        inBlockComment = false
                        i += 2
                    } else {
                        i++
                    }
                    continue
                }
                if (inTextBlock) {
                    if (c == '"' && next == '"' && next2 == '"') {
                        inTextBlock = false
                        sb.append("\"\"")
                        i += 3
                    } else {
                        i++
                    }
                    continue
                }
                if (inString) {
                    if (c == '\\' && i + 1 < n) {
                        i += 2
                    } else if (c == '"') {
                        inString = false
                        sb.append('"')
                        i++
                    } else {
                        i++
                    }
                    continue
                }
                if (inChar) {
                    if (c == '\\' && i + 1 < n) {
                        i += 2
                    } else if (c == '\'') {
                        inChar = false
                        sb.append('\'')
                        i++
                    } else {
                        i++
                    }
                    continue
                }

                if (c == '/' && next == '/') {
                    break
                }
                if (c == '/' && next == '*') {
                    inBlockComment = true
                    i += 2
                    continue
                }
                if (c == '"' && next == '"' && next2 == '"') {
                    inTextBlock = true
                    lineInTextBlockOrComment[lineIdx] = true
                    sb.append("\"\"")
                    i += 3
                    continue
                }
                if (c == '"') {
                    inString = true
                    sb.append('"')
                    i++
                    continue
                }
                if (c == '\'') {
                    inChar = true
                    sb.append('\'')
                    i++
                    continue
                }

                when (c) {
                    '(', '[' -> parenDepth++
                    ')', ']' -> if (parenDepth > 0) parenDepth--
                    '{' -> braceDepth++
                    '}' -> if (braceDepth > 0) braceDepth--
                }
                sb.append(c)
                i++
            }
            cleanedLines[lineIdx] = sb.toString().trim()
            lineParenDepthAfter[lineIdx] = parenDepth
        }

        val continuationEndTokens = listOf("->", "::", "&&", "||", "<<", ">>", "==")
        val continuationEndChars = setOf('{', '}', ';', ',', '(', '[', '+', '-', '*', '/', '%', '&', '|', '^', '.', '?', ':', '=', '<', '>', '!', '~')
        val continuationStartPrefixes = listOf(".", "?", ":", "&&", "||", "+", "-", "*", "/", "%", "->", "::", ")", "]", "{", ",", "else", "catch", "finally", "while", "extends", "implements", "throws", "=")
        val statementStarterRegex = Regex("""^(?:int|long|double|float|boolean|char|byte|short|String|var|final|return|break|continue|throw|System\.out\.|if\b|for\b|while\b|switch\b|try\b|do\b|public\b|private\b|protected\b|@|\})""")

        for (idx in cleanedLines.indices) {
            if (lineInTextBlockOrComment[idx] || lineParenDepthAfter[idx] > 0) continue
            val clean = cleanedLines[idx]
            if (clean.isEmpty() || clean.startsWith("@") || clean.startsWith("case ") || clean == "default:") continue
            val lastCh = clean.last()
            if (lastCh in continuationEndChars || continuationEndTokens.any { clean.endsWith(it) }) continue

            val isHeader = Regex("""^(?:if|else\s+if|else|for|while|switch|try|catch|finally|class|interface|enum|record|public|private|protected|package|import)\b""").containsMatchIn(clean)
            if (isHeader) continue

            val looksLikeCompleteOrAssign =
                clean.startsWith("System.out.") ||
                    clean.startsWith("return ") ||
                    clean == "return" ||
                    clean == "break" ||
                    clean == "continue" ||
                    Regex("""^(?:int|long|double|float|boolean|char|byte|short|String|var)\s+[A-Za-z_][A-Za-z0-9_]*\s*=""").containsMatchIn(clean) ||
                    Regex("""^[A-Za-z_][A-Za-z0-9_]*\s*(?:\+\+|--|[+\-*/]?=)""").containsMatchIn(clean)
            if (!looksLikeCompleteOrAssign) continue

            // Look ahead to next non-empty cleaned line to see if this expression continues across lines
            var nextClean = ""
            var j = idx + 1
            while (j < cleanedLines.size) {
                if (cleanedLines[j].isNotEmpty()) {
                    nextClean = cleanedLines[j]
                    break
                }
                j++
            }
            val nextContinues = nextClean.isNotEmpty() && (
                continuationStartPrefixes.any { prefix ->
                    if (prefix.length > 1 && prefix.all { it.isLetter() }) {
                        nextClean == prefix || nextClean.startsWith("$prefix ") || nextClean.startsWith("$prefix(") || nextClean.startsWith("$prefix{")
                    } else {
                        nextClean.startsWith(prefix)
                    }
                } ||
                    (clean == "return" && !statementStarterRegex.containsMatchIn(nextClean))
                )
            if (nextContinues) continue

            out.add(LanguageDiagnostic(idx + 1, "ERROR", "Missing ';' at end of statement"))
        }
        return out
    }

    fun executeJava(
        source: String,
        projectDir: File? = null,
        appName: String = "Java App",
        packageId: String = "com.tkofficial.javaapp",
        unsavedTabsByCanonicalPath: Map<String, String> = emptyMap(),
        preferredFileRel: String = "MainActivity.java"
    ): LanguageExecutionResult {
        val started = System.currentTimeMillis()
        val diagnostics = checkBalancedDelimiters(source).toMutableList()
        val outputs = mutableListOf<String>()
        val uiNodes = mutableListOf<NativeUiNode>()

        if (source.isBlank()) {
            diagnostics.add(LanguageDiagnostic(1, "ERROR", "Java source file is empty."))
        } else {
            diagnostics.addAll(checkJavaSemicolons(source))

            if (diagnostics.none { it.severity == "ERROR" }) {
                runCatching {
                    interpretJavaStatements(source, outputs)
                }.onFailure { err ->
                    diagnostics.add(LanguageDiagnostic(1, "WARN", err.message ?: "Java execution note"))
                }
            }
        }

        // Compile Android Java UI & XML layout nodes with unsaved tab overlays
        if (projectDir != null && projectDir.isDirectory) {
            runCatching {
                val syntheticMeta = com.example.model.ProjectMetadata(
                    id = "java_preview",
                    name = appName,
                    directoryPath = projectDir.absolutePath,
                    type = ProjectType.JAVA_ANDROID,
                    createdAt = 0L,
                    updatedAt = 0L,
                    sizeBytes = 0L,
                    fileCount = 0,
                    entryFile = preferredFileRel
                )
                val compiled = KotlinUiAstCompilerEngine.compileProject(
                    projectDir = projectDir,
                    project = syntheticMeta,
                    config = com.example.model.BuildConfigSpec(appName = appName, packageId = packageId),
                    unsavedTabsByCanonicalPath = unsavedTabsByCanonicalPath,
                    preferredFileRel = preferredFileRel
                )
                uiNodes.addAll(compiled.nodes)
            }.onFailure {
                uiNodes.addAll(KotlinUiAstCompilerEngine.compileSourceTextToNodes(preferredFileRel, source, appName))
            }
        } else {
            uiNodes.addAll(KotlinUiAstCompilerEngine.compileSourceTextToNodes(preferredFileRel, source, appName))
        }

        var hash = source.hashCode() * 31 + preferredFileRel.hashCode()
        unsavedTabsByCanonicalPath.entries.sortedBy { it.key }.forEach { (k, v) ->
            hash = hash * 31 + k.hashCode() + v.hashCode()
        }

        return LanguageExecutionResult(
            language = LiveCodingLanguage.JAVA,
            success = diagnostics.none { it.severity == "ERROR" },
            outputLines = outputs.ifEmpty {
                listOf("Java diagnostics clean (${source.lines().size} lines, package $packageId)")
            },
            diagnostics = diagnostics,
            uiNodes = uiNodes,
            executionMs = System.currentTimeMillis() - started,
            sourceHash = hash
        )
    }

    private data class JavaMethodDef(val params: List<String>, val body: String)
    private class JavaReturnSignal(val value: Any?) : Throwable()
    private class JavaBreakSignal : Throwable()

    private fun stripJavaComments(source: String): String {
        val sb = StringBuilder(source.length)
        var i = 0; var inS = false; var inD = false; var esc = false
        while (i < source.length) {
            val c = source[i]
            val next = source.getOrNull(i + 1) ?: '\u0000'
            if (esc) { sb.append(c); esc = false; i++; continue }
            if ((inS || inD) && c == '\\') { sb.append(c); esc = true; i++; continue }
            if (!inD && c == '\'') { inS = !inS; sb.append(c); i++; continue }
            if (!inS && c == '"') { inD = !inD; sb.append(c); i++; continue }
            if (!inS && !inD && c == '/' && next == '/') {
                while (i < source.length && source[i] != '\n') i++
                continue
            }
            if (!inS && !inD && c == '/' && next == '*') {
                i += 2
                while (i + 1 < source.length && !(source[i] == '*' && source[i + 1] == '/')) i++
                i += 2
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun interpretJavaStatements(source: String, out: MutableList<String>) {
        val clean = stripJavaComments(source)
        val methods = linkedMapOf<String, JavaMethodDef>()
        val methodSigRegex = Regex("""(?:public|private|protected)?\s*(?:static\s+)?(?:final\s+)?[A-Za-z_][A-Za-z0-9_<>\[\]]*\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(([^)]*)\)\s*\{""")
        methodSigRegex.findAll(clean).forEach { m ->
            val name = m.groupValues[1]
            if (name !in setOf("if", "for", "while", "switch", "catch")) {
                val params = m.groupValues[2].split(',')
                    .map { it.trim().substringAfterLast(' ').trim() }
                    .filter { it.isNotEmpty() }
                val body = extractBraceBlock(clean, m.range.last)
                methods[name] = JavaMethodDef(params, body)
            }
        }

        val entryBody = methods["main"]?.body
            ?: methods["onCreate"]?.body
            ?: clean

        val env = linkedMapOf<String, Any?>()
        try {
            executeJavaBlock(entryBody, env, methods, out)
        } catch (_: JavaReturnSignal) {
        } catch (_: JavaBreakSignal) {
        }
    }

    private fun executeJavaBlock(
        block: String,
        env: MutableMap<String, Any?>,
        methods: Map<String, JavaMethodDef>,
        out: MutableList<String>
    ) {
        var i = 0
        val n = block.length
        while (i < n) {
            while (i < n && (block[i].isWhitespace() || block[i] == ';')) i++
            if (i >= n) break

            val rest = block.substring(i)
            when {
                rest.startsWith("if") && (rest.getOrNull(2)?.let { !it.isLetterOrDigit() && it != '_' } == true) -> {
                    val openParen = block.indexOf('(', i)
                    val closeParen = if (openParen >= 0) matchingCloseIndex(block, openParen) else -1
                    if (closeParen < 0) break
                    val condStr = block.substring(openParen + 1, closeParen)
                    var bodyStart = closeParen + 1
                    while (bodyStart < n && block[bodyStart].isWhitespace()) bodyStart++
                    val (ifBody, afterIf) = readJavaStatementOrBlock(block, bodyStart)
                    var cursor = afterIf
                    val branches = mutableListOf(condStr to ifBody)
                    var elseBody: String? = null
                    while (true) {
                        while (cursor < n && block[cursor].isWhitespace()) cursor++
                        if (!block.startsWith("else", cursor)) break
                        var nextPos = cursor + 4
                        while (nextPos < n && block[nextPos].isWhitespace()) nextPos++
                        if (block.startsWith("if", nextPos) && block.getOrNull(nextPos + 2)?.let { !it.isLetterOrDigit() } == true) {
                            val ep = block.indexOf('(', nextPos)
                            val cp = if (ep >= 0) matchingCloseIndex(block, ep) else -1
                            if (cp < 0) break
                            val eCond = block.substring(ep + 1, cp)
                            var bs = cp + 1
                            while (bs < n && block[bs].isWhitespace()) bs++
                            val (bTxt, afterB) = readJavaStatementOrBlock(block, bs)
                            branches += eCond to bTxt
                            cursor = afterB
                        } else {
                            val (bTxt, afterB) = readJavaStatementOrBlock(block, nextPos)
                            elseBody = bTxt
                            cursor = afterB
                            break
                        }
                    }
                    var matched = false
                    for ((cStr, bTxt) in branches) {
                        if (isPyTruthy(evalJavaExpr(cStr, env, methods, out))) {
                            executeJavaBlock(bTxt, env, methods, out)
                            matched = true
                            break
                        }
                    }
                    if (!matched && elseBody != null) {
                        executeJavaBlock(elseBody, env, methods, out)
                    }
                    i = cursor
                }
                rest.startsWith("for") && (rest.getOrNull(3)?.let { !it.isLetterOrDigit() && it != '_' } == true) -> {
                    val openParen = block.indexOf('(', i)
                    val closeParen = if (openParen >= 0) matchingCloseIndex(block, openParen) else -1
                    if (closeParen < 0) break
                    val header = block.substring(openParen + 1, closeParen)
                    var bodyStart = closeParen + 1
                    while (bodyStart < n && block[bodyStart].isWhitespace()) bodyStart++
                    val (loopBody, afterLoop) = readJavaStatementOrBlock(block, bodyStart)
                    val parts = header.split(';')
                    if (parts.size == 3) {
                        val initStmt = parts[0].trim()
                        val condStr = parts[1].trim()
                        val stepStmt = parts[2].trim()
                        if (initStmt.isNotEmpty()) executeJavaSingleStatement(initStmt, env, methods, out)
                        var guard = 0
                        while (guard++ < 2000 && (condStr.isEmpty() || isPyTruthy(evalJavaExpr(condStr, env, methods, out)))) {
                            try {
                                executeJavaBlock(loopBody, env, methods, out)
                            } catch (_: JavaBreakSignal) {
                                break
                            }
                            if (stepStmt.isNotEmpty()) executeJavaSingleStatement(stepStmt, env, methods, out)
                        }
                    }
                    i = afterLoop
                }
                rest.startsWith("while") && (rest.getOrNull(5)?.let { !it.isLetterOrDigit() && it != '_' } == true) -> {
                    val openParen = block.indexOf('(', i)
                    val closeParen = if (openParen >= 0) matchingCloseIndex(block, openParen) else -1
                    if (closeParen < 0) break
                    val condStr = block.substring(openParen + 1, closeParen)
                    var bodyStart = closeParen + 1
                    while (bodyStart < n && block[bodyStart].isWhitespace()) bodyStart++
                    val (loopBody, afterLoop) = readJavaStatementOrBlock(block, bodyStart)
                    var guard = 0
                    while (guard++ < 2000 && isPyTruthy(evalJavaExpr(condStr, env, methods, out))) {
                        try {
                            executeJavaBlock(loopBody, env, methods, out)
                        } catch (_: JavaBreakSignal) {
                            break
                        }
                    }
                    i = afterLoop
                }
                block[i] == '{' -> {
                    val close = matchingCloseIndex(block, i)
                    if (close < 0) break
                    executeJavaBlock(block.substring(i + 1, close), env, methods, out)
                    i = close + 1
                }
                else -> {
                    val semi = findJavaStatementEnd(block, i)
                    val stmt = block.substring(i, semi).trim()
                    if (stmt.isNotEmpty()) {
                        executeJavaSingleStatement(stmt, env, methods, out)
                    }
                    i = semi + 1
                }
            }
        }
    }

    private fun readJavaStatementOrBlock(block: String, start: Int): Pair<String, Int> {
        if (start >= block.length) return "" to start
        return if (block[start] == '{') {
            val close = matchingCloseIndex(block, start)
            if (close < 0) block.substring(start + 1) to block.length
            else block.substring(start + 1, close) to (close + 1)
        } else {
            val semi = findJavaStatementEnd(block, start)
            block.substring(start, semi) to (semi + 1).coerceAtMost(block.length)
        }
    }

    private fun findJavaStatementEnd(s: String, start: Int): Int {
        var pDepth = 0; var inS = false; var inD = false; var esc = false
        for (idx in start until s.length) {
            val c = s[idx]
            if (esc) { esc = false; continue }
            if (c == '\\') { esc = true; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[' -> pDepth++
                    ')', ']' -> pDepth--
                    ';' -> if (pDepth == 0) return idx
                }
            }
        }
        return s.length
    }

    private fun executeJavaSingleStatement(
        stmt: String,
        env: MutableMap<String, Any?>,
        methods: Map<String, JavaMethodDef>,
        out: MutableList<String>
    ) {
        if (stmt == "break") throw JavaBreakSignal()
        if (stmt == "return") throw JavaReturnSignal(null)
        if (stmt.startsWith("return ")) {
            throw JavaReturnSignal(evalJavaExpr(stmt.removePrefix("return ").trim(), env, methods, out))
        }
        Regex("""^System\.out\.println\s*\(([\s\S]*)\)$""").find(stmt)?.let { m ->
            val arg = m.groupValues[1].trim()
            val value = if (arg.isEmpty()) "" else evalJavaExpr(arg, env, methods, out)
            out.add(value?.toString() ?: "null")
            return
        }
        Regex("""^System\.out\.print\s*\(([\s\S]*)\)$""").find(stmt)?.let { m ->
            val value = evalJavaExpr(m.groupValues[1], env, methods, out)?.toString() ?: "null"
            if (out.isEmpty()) out.add(value) else out[out.lastIndex] = out.last() + value
            return
        }
        Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*(\+\+|--)$""").find(stmt)?.let { m ->
            val name = m.groupValues[1]
            val cur = toPyDouble(env[name]).toLong()
            env[name] = if (m.groupValues[2] == "++") cur + 1L else cur - 1L
            return
        }
        Regex("""^(\+\+|--)\s*([A-Za-z_][A-Za-z0-9_]*)$""").find(stmt)?.let { m ->
            val name = m.groupValues[2]
            val cur = toPyDouble(env[name]).toLong()
            env[name] = if (m.groupValues[1] == "++") cur + 1L else cur - 1L
            return
        }
        Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*\.append\s*\(""").find(stmt)?.let { m ->
            val name = m.groupValues[1]
            var pos = m.range.last // index of '('
            val acc = StringBuilder(env[name]?.toString().orEmpty())
            var ok = true
            while (ok && pos < stmt.length && stmt[pos] == '(') {
                val close = matchingCloseIndex(stmt, pos)
                if (close < 0) {
                    ok = false
                    break
                }
                val argExpr = stmt.substring(pos + 1, close)
                val addVal = evalJavaExpr(argExpr, env, methods, out)?.toString() ?: "null"
                acc.append(addVal)
                var nextPos = close + 1
                while (nextPos < stmt.length && stmt[nextPos].isWhitespace()) nextPos++
                if (stmt.startsWith(".append", nextPos)) {
                    var parenPos = nextPos + 7
                    while (parenPos < stmt.length && stmt[parenPos].isWhitespace()) parenPos++
                    pos = parenPos
                } else {
                    break
                }
            }
            if (ok) {
                env[name] = acc.toString()
                return
            }
        }
        Regex("""^(?:final\s+)?(?:int|long|double|float|boolean|String|StringBuilder|var)\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*([\s\S]+)$""").find(stmt)?.let { m ->
            env[m.groupValues[1]] = evalJavaExpr(m.groupValues[2], env, methods, out)
            return
        }
        Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*([+\-*/])=\s*([\s\S]+)$""").find(stmt)?.let { m ->
            val name = m.groupValues[1]
            val rhs = evalJavaExpr(m.groupValues[3], env, methods, out)
            val lhs = env[name]
            env[name] = when (m.groupValues[2]) {
                "+" -> if (lhs is String || rhs is String) "${lhs ?: ""}${rhs ?: ""}" else pyAdd(lhs, rhs)
                "-" -> pySub(lhs, rhs)
                "*" -> pyMul(lhs, rhs)
                "/" -> pyDiv(lhs, rhs)
                else -> rhs
            }
            return
        }
        Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*=\s*([\s\S]+)$""").find(stmt)?.let { m ->
            env[m.groupValues[1]] = evalJavaExpr(m.groupValues[2], env, methods, out)
            return
        }
        // Standalone helper method call
        Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*\(([\s\S]*)\)$""").find(stmt)?.let { m ->
            val fn = methods[m.groupValues[1]]
            if (fn != null) {
                invokeJavaMethod(fn, m.groupValues[2], env, methods, out)
            }
        }
    }

    private fun invokeJavaMethod(
        fn: JavaMethodDef,
        rawArgs: String,
        callerEnv: Map<String, Any?>,
        methods: Map<String, JavaMethodDef>,
        out: MutableList<String>
    ): Any? {
        val localEnv = LinkedHashMap<String, Any?>()
        val args = if (rawArgs.isBlank()) emptyList() else splitTopLevelArgs(rawArgs)
        fn.params.forEachIndexed { idx, pName ->
            localEnv[pName] = args.getOrNull(idx)?.let { evalJavaExpr(it, callerEnv, methods, out) }
        }
        return try {
            executeJavaBlock(fn.body, localEnv, methods, out)
            null
        } catch (ret: JavaReturnSignal) {
            ret.value
        } catch (_: JavaBreakSignal) {
            null
        }
    }

    private fun evalJavaExpr(
        raw: String,
        env: Map<String, Any?>,
        methods: Map<String, JavaMethodDef>,
        out: MutableList<String>
    ): Any? {
        var expr = raw.trim()
        while (expr.startsWith("(") && matchingCloseIndex(expr, 0) == expr.lastIndex) {
            expr = expr.substring(1, expr.lastIndex).trim()
        }
        if (expr.isEmpty()) return ""
        if ((expr.startsWith("\"") && expr.endsWith("\"")) || (expr.startsWith("'") && expr.endsWith("'"))) {
            return expr.substring(1, expr.length - 1)
                .replace("\\n", "\n")
                .replace("\\t", "\t")
        }
        if (expr == "true") return true
        if (expr == "false") return false
        if (expr == "null") return null
        if (expr.startsWith("new StringBuilder")) {
            val inner = expr.substringAfter('(').substringBeforeLast(')').trim()
            return if (inner.isEmpty()) "" else evalJavaExpr(inner, env, methods, out)?.toString() ?: ""
        }
        expr.toLongOrNull()?.let { return it }
        expr.toDoubleOrNull()?.let { return it }
        if (env.containsKey(expr)) return env[expr]

        if (expr.startsWith("!")) {
            return !isPyTruthy(evalJavaExpr(expr.drop(1), env, methods, out))
        }

        splitTopLevelKeyword(expr, "||")?.let { (l, r) ->
            return isPyTruthy(evalJavaExpr(l, env, methods, out)) || isPyTruthy(evalJavaExpr(r, env, methods, out))
        }
        splitTopLevelKeyword(expr, "&&")?.let { (l, r) ->
            return isPyTruthy(evalJavaExpr(l, env, methods, out)) && isPyTruthy(evalJavaExpr(r, env, methods, out))
        }
        for (op in listOf("==", "!=", "<=", ">=", "<", ">")) {
            splitTopLevelKeyword(expr, op)?.let { (l, r) ->
                if (l.isNotEmpty() && r.isNotEmpty()) {
                    val lv = evalJavaExpr(l, env, methods, out)
                    val rv = evalJavaExpr(r, env, methods, out)
                    return when (op) {
                        "==" -> lv == rv || (lv is Number && rv is Number && lv.toDouble() == rv.toDouble())
                        "!=" -> !(lv == rv || (lv is Number && rv is Number && lv.toDouble() == rv.toDouble()))
                        "<=" -> pyCompare(lv, rv) <= 0
                        ">=" -> pyCompare(lv, rv) >= 0
                        "<" -> pyCompare(lv, rv) < 0
                        ">" -> pyCompare(lv, rv) > 0
                        else -> false
                    }
                }
            }
        }
        splitTopLevelBinaryOp(expr, charArrayOf('+', '-'))?.let { (l, op, r) ->
            if (l.isNotBlank()) {
                val lv = evalJavaExpr(l, env, methods, out)
                val rv = evalJavaExpr(r, env, methods, out)
                return if (op == '+') {
                    if (lv is String || rv is String) "${lv ?: "null"}${rv ?: "null"}"
                    else pyAdd(lv, rv)
                } else pySub(lv, rv)
            }
        }
        splitTopLevelSlashOrMul(expr)?.let { (l, op, r) ->
            val lv = evalJavaExpr(l, env, methods, out)
            val rv = evalJavaExpr(r, env, methods, out)
            return when (op) {
                "*" -> pyMul(lv, rv)
                "/" -> if (lv is Long && rv is Long && rv != 0L) lv / rv else pyDiv(lv, rv)
                "%" -> toPyDouble(lv).toLong() % toPyDouble(rv).toLong().coerceAtLeast(1L)
                else -> lv
            }
        }
        Regex("""^Math\.(max|min|abs|sqrt|pow)\s*\(([\s\S]*)\)$""").find(expr)?.let { m ->
            val evaluated = splitTopLevelArgs(m.groupValues[2]).map { evalJavaExpr(it, env, methods, out) }
            val allInts = evaluated.isNotEmpty() && evaluated.all { it is Long || it is Int }
            val args = evaluated.map { toPyDouble(it) }
            return when (m.groupValues[1]) {
                "max" -> {
                    val v = kotlin.math.max(args.getOrElse(0) { 0.0 }, args.getOrElse(1) { 0.0 })
                    if (allInts) v.toLong() else v
                }
                "min" -> {
                    val v = kotlin.math.min(args.getOrElse(0) { 0.0 }, args.getOrElse(1) { 0.0 })
                    if (allInts) v.toLong() else v
                }
                "abs" -> {
                    val v = kotlin.math.abs(args.getOrElse(0) { 0.0 })
                    if (allInts) v.toLong() else v
                }
                "sqrt" -> kotlin.math.sqrt(args.getOrElse(0) { 0.0 })
                "pow" -> Math.pow(args.getOrElse(0) { 0.0 }, args.getOrElse(1) { 1.0 })
                else -> 0.0
            }
        }
        Regex("""^([A-Za-z_][A-Za-z0-9_]*)\.(length|toUpperCase|toLowerCase|toString)\s*\(\s*\)$""").find(expr)?.let { m ->
            val v = env[m.groupValues[1]]?.toString().orEmpty()
            return when (m.groupValues[2]) {
                "length" -> v.length.toLong()
                "toUpperCase" -> v.uppercase()
                "toLowerCase" -> v.lowercase()
                "toString" -> v
                else -> v
            }
        }
        Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*\(([\s\S]*)\)$""").find(expr)?.let { m ->
            val fn = methods[m.groupValues[1]]
            if (fn != null) {
                return invokeJavaMethod(fn, m.groupValues[2], env, methods, out)
            }
        }
        return expr
    }

    private fun extractBraceBlock(text: String, openBraceIdx: Int): String {
        var depth = 0
        val start = openBraceIdx + 1
        for (idx in openBraceIdx until text.length) {
            when (text[idx]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, idx)
                }
            }
        }
        return text.substring(start)
    }

    // -------------------------------------------------------------------------
    // 3. ON-DEVICE PYTHON INTERPRETER
    // -------------------------------------------------------------------------

    private class PythonReturnSignal(val value: Any?) : Throwable()

    private data class PyFunction(val params: List<String>, val body: List<Pair<Int, String>>)

    private class PyInputFeed(private val values: List<String>) {
        var cursor: Int = 0
        fun nextValue(): String? = values.getOrNull(cursor++)?.takeIf { it.isNotEmpty() }
    }

    fun executePython(
        source: String,
        inputs: List<String> = emptyList()
    ): LanguageExecutionResult {
        val started = System.currentTimeMillis()
        val diagnostics = checkBalancedDelimiters(source).toMutableList()
        val output = mutableListOf<String>()
        val inputPrompts = Regex("""\binput\s*\(\s*(?:["']([^"']*)["'])?\s*\)""")
            .findAll(source)
            .mapIndexed { idx, m -> m.groupValues[1].ifBlank { "Input #${idx + 1}" } }
            .toList()
        val inputFeed = PyInputFeed(inputs)
        val sourceHash = source.hashCode() * 31 + inputs.hashCode()

        if (source.isBlank()) {
            diagnostics.add(LanguageDiagnostic(1, "ERROR", "Python script is empty."))
            return LanguageExecutionResult(
                language = LiveCodingLanguage.PYTHON,
                success = false,
                outputLines = emptyList(),
                diagnostics = diagnostics,
                sourceHash = sourceHash,
                detectedInputPrompts = inputPrompts
            )
        }

        val parsedLines = mutableListOf<Pair<Int, String>>() // pair(indent, rawTrimmedWithLineNum encoded or line table)
        val lineNumbers = mutableListOf<Int>()
        source.lines().forEachIndexed { idx, raw ->
            val strippedComment = stripPythonComment(raw)
            if (strippedComment.isBlank()) return@forEachIndexed
            val indent = strippedComment.indexOfFirst { it != ' ' && it != '\t' }.let { if (it < 0) 0 else it }
            val trimmed = strippedComment.trim()
            if (trimmed.startsWith("if ") || trimmed.startsWith("elif ") || trimmed == "else:" ||
                trimmed.startsWith("for ") || trimmed.startsWith("while ") || trimmed.startsWith("def ")
            ) {
                if (!trimmed.endsWith(":")) {
                    diagnostics.add(LanguageDiagnostic(idx + 1, "ERROR", "SyntaxError: expected ':' at end of '$trimmed'"))
                }
            }
            parsedLines.add(indent to trimmed)
            lineNumbers.add(idx + 1)
        }

        if (diagnostics.any { it.severity == "ERROR" }) {
            return LanguageExecutionResult(
                language = LiveCodingLanguage.PYTHON,
                success = false,
                outputLines = output,
                diagnostics = diagnostics,
                executionMs = System.currentTimeMillis() - started
            )
        }

        val globalEnv = linkedMapOf<String, Any?>()
        val functions = linkedMapOf<String, PyFunction>()
        var stepsRemaining = 10_000

        fun executeBlock(lines: List<Triple<Int, String, Int>>, env: MutableMap<String, Any?>) {
            var i = 0
            while (i < lines.size) {
                if (--stepsRemaining <= 0) error("Execution limit reached (possible infinite loop)")
                val (indent, stmt, lineNum) = lines[i]

                fun collectIndentedChildren(startIdx: Int): Pair<List<Triple<Int, String, Int>>, Int> {
                    val childLines = mutableListOf<Triple<Int, String, Int>>()
                    var j = startIdx
                    if (j < lines.size && lines[j].first > indent) {
                        val blockIndent = lines[j].first
                        while (j < lines.size && lines[j].first >= blockIndent) {
                            childLines.add(lines[j])
                            j++
                        }
                    } else {
                        error("IndentationError on line $lineNum: expected an indented block")
                    }
                    return childLines to j
                }

                when {
                    stmt.startsWith("def ") -> {
                        val sigMatch = Regex("""^def\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(([^)]*)\)\s*:$""").find(stmt)
                            ?: error("SyntaxError on line $lineNum: invalid function definition")
                        val fnName = sigMatch.groupValues[1]
                        val params = sigMatch.groupValues[2].split(',').map { it.trim() }.filter { it.isNotEmpty() }
                        val (bodyTriples, nextIdx) = collectIndentedChildren(i + 1)
                        functions[fnName] = PyFunction(params, bodyTriples.map { it.first to it.second })
                        i = nextIdx
                    }
                    stmt.startsWith("return") -> {
                        val expr = stmt.removePrefix("return").trim()
                        val retVal = if (expr.isEmpty()) null else evalPythonExpr(expr, env, functions, output, inputFeed)
                        throw PythonReturnSignal(retVal)
                    }
                    stmt.startsWith("if ") -> {
                        val condExpr = stmt.removePrefix("if ").removeSuffix(":").trim()
                        val (ifBody, afterIf) = collectIndentedChildren(i + 1)
                        val branches = mutableListOf<Pair<String?, List<Triple<Int, String, Int>>>>()
                        branches.add(condExpr to ifBody)
                        var cursor = afterIf
                        while (cursor < lines.size && lines[cursor].first == indent) {
                            val nextStmt = lines[cursor].second
                            if (nextStmt.startsWith("elif ")) {
                                val elifCond = nextStmt.removePrefix("elif ").removeSuffix(":").trim()
                                val (elifBody, afterElif) = collectIndentedChildren(cursor + 1)
                                branches.add(elifCond to elifBody)
                                cursor = afterElif
                            } else if (nextStmt == "else:") {
                                val (elseBody, afterElse) = collectIndentedChildren(cursor + 1)
                                branches.add(null to elseBody)
                                cursor = afterElse
                                break
                            } else break
                        }
                        for ((cond, body) in branches) {
                            if (cond == null || isPyTruthy(evalPythonExpr(cond, env, functions, output, inputFeed))) {
                                executeBlock(body, env)
                                break
                            }
                        }
                        i = cursor
                    }
                    stmt.startsWith("for ") -> {
                        val forMatch = Regex("""^for\s+([A-Za-z_][A-Za-z0-9_]*)\s+in\s+([\s\S]+):$""").find(stmt)
                            ?: error("SyntaxError on line $lineNum: invalid for-loop")
                        val varName = forMatch.groupValues[1]
                        val iterVal = evalPythonExpr(forMatch.groupValues[2].trim(), env, functions, output, inputFeed)
                        val (body, nextIdx) = collectIndentedChildren(i + 1)
                        val items = toIterableList(iterVal)
                        for (item in items) {
                            env[varName] = item
                            executeBlock(body, env)
                        }
                        i = nextIdx
                    }
                    stmt.startsWith("while ") -> {
                        val condExpr = stmt.removePrefix("while ").removeSuffix(":").trim()
                        val (body, nextIdx) = collectIndentedChildren(i + 1)
                        while (isPyTruthy(evalPythonExpr(condExpr, env, functions, output, inputFeed))) {
                            if (--stepsRemaining <= 0) error("Execution limit reached (while loop)")
                            executeBlock(body, env)
                        }
                        i = nextIdx
                    }
                    stmt.startsWith("import ") || stmt.startsWith("from ") || stmt == "pass" -> {
                        i++
                    }
                    else -> {
                        evalPythonStatement(stmt, env, functions, output, lineNum, inputFeed)
                        i++
                    }
                }
            }
        }

        val triples = parsedLines.mapIndexed { idx, (ind, text) -> Triple(ind, text, lineNumbers[idx]) }
        val ok = runCatching {
            executeBlock(triples, globalEnv)
        }.onFailure { err ->
            if (err !is PythonReturnSignal) {
                diagnostics.add(LanguageDiagnostic(1, "ERROR", err.message ?: "Python runtime error"))
            }
        }.isSuccess

        return LanguageExecutionResult(
            language = LiveCodingLanguage.PYTHON,
            success = ok && diagnostics.none { it.severity == "ERROR" },
            outputLines = output,
            diagnostics = diagnostics,
            executionMs = System.currentTimeMillis() - started,
            sourceHash = sourceHash,
            detectedInputPrompts = inputPrompts
        )
    }

    private fun stripPythonComment(raw: String): String {
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (i in raw.indices) {
            val c = raw[i]
            if (escaped) { escaped = false; continue }
            if (c == '\\') { escaped = true; continue }
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (c == '#' && !inSingle && !inDouble) return raw.substring(0, i)
        }
        return raw
    }

    private fun evalPythonStatement(
        stmt: String,
        env: MutableMap<String, Any?>,
        functions: Map<String, PyFunction>,
        output: MutableList<String>,
        lineNum: Int,
        inputFeed: PyInputFeed? = null
    ) {
        // Augmented assignments +=, -=, *=, /=
        val augMatch = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*(\+=|-=|\*=|/=)\s*([\s\S]+)$""").find(stmt)
        if (augMatch != null) {
            val name = augMatch.groupValues[1]
            val op = augMatch.groupValues[2]
            val rhs = evalPythonExpr(augMatch.groupValues[3], env, functions, output, inputFeed)
            val lhs = env[name] ?: error("NameError on line $lineNum: '$name' is not defined")
            env[name] = when (op) {
                "+=" -> pyAdd(lhs, rhs)
                "-=" -> pySub(lhs, rhs)
                "*=" -> pyMul(lhs, rhs)
                else -> pyDiv(lhs, rhs)
            }
            return
        }
        // Standard assignment a = expr (make sure not == or <= or >= or !=)
        val eqIdx = findTopLevelChar(stmt, '=')
        if (eqIdx > 0 && stmt[eqIdx - 1] !in setOf('=', '!', '<', '>') &&
            stmt.getOrNull(eqIdx + 1) != '='
        ) {
            val target = stmt.substring(0, eqIdx).trim()
            val expr = stmt.substring(eqIdx + 1).trim()
            if (Regex("""^[A-Za-z_][A-Za-z0-9_]*$""").matches(target)) {
                env[target] = evalPythonExpr(expr, env, functions, output, inputFeed)
                return
            }
        }
        // List .append(val)
        val appendMatch = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\.append\s*\(([\s\S]+)\)$""").find(stmt)
        if (appendMatch != null) {
            val listObj = env[appendMatch.groupValues[1]] as? MutableList<Any?>
            val item = evalPythonExpr(appendMatch.groupValues[2], env, functions, output, inputFeed)
            listObj?.add(item)
            return
        }
        // Expression statement (e.g. print(...) or custom fn())
        evalPythonExpr(stmt, env, functions, output, inputFeed)
    }

    private fun evalPythonExpr(
        rawExpr: String,
        env: MutableMap<String, Any?>,
        functions: Map<String, PyFunction>,
        output: MutableList<String>,
        inputFeed: PyInputFeed? = null
    ): Any? {
        val expr = rawExpr.trim()
        if (expr.isEmpty()) return null

        // Unwrap outer parentheses if they wrap the full expression
        if (expr.startsWith("(") && expr.endsWith(")") && matchingCloseIndex(expr, 0) == expr.lastIndex) {
            return evalPythonExpr(expr.substring(1, expr.lastIndex), env, functions, output, inputFeed)
        }

        // Ternary conditional: <trueExpr> if <condExpr> else <falseExpr>
        splitTopLevelKeyword(expr, " if ")?.let { (trueExpr, rest) ->
            splitTopLevelKeyword(rest, " else ")?.let { (condExpr, falseExpr) ->
                val condVal = evalPythonExpr(condExpr, env, functions, output, inputFeed)
                return if (isPyTruthy(condVal)) {
                    evalPythonExpr(trueExpr, env, functions, output, inputFeed)
                } else {
                    evalPythonExpr(falseExpr, env, functions, output, inputFeed)
                }
            }
        }

        // Boolean operators: or, and
        splitTopLevelKeyword(expr, " or ")?.let { (l, r) ->
            val lv = evalPythonExpr(l, env, functions, output, inputFeed)
            return if (isPyTruthy(lv)) lv else evalPythonExpr(r, env, functions, output, inputFeed)
        }
        splitTopLevelKeyword(expr, " and ")?.let { (l, r) ->
            val lv = evalPythonExpr(l, env, functions, output, inputFeed)
            return if (!isPyTruthy(lv)) lv else evalPythonExpr(r, env, functions, output, inputFeed)
        }
        if (expr.startsWith("not ")) {
            return !isPyTruthy(evalPythonExpr(expr.removePrefix("not "), env, functions, output, inputFeed))
        }

        // Comparisons == != <= >= < >
        for (op in listOf("==", "!=", "<=", ">=", "<", ">", " in ")) {
            splitTopLevelKeyword(expr, op)?.let { (l, r) ->
                val lv = evalPythonExpr(l, env, functions, output, inputFeed)
                val rv = evalPythonExpr(r, env, functions, output, inputFeed)
                return when (op) {
                    "==" -> lv == rv || (lv is Number && rv is Number && lv.toDouble() == rv.toDouble())
                    "!=" -> !(lv == rv || (lv is Number && rv is Number && lv.toDouble() == rv.toDouble()))
                    "<=" -> pyCompare(lv, rv) <= 0
                    ">=" -> pyCompare(lv, rv) >= 0
                    "<" -> pyCompare(lv, rv) < 0
                    ">" -> pyCompare(lv, rv) > 0
                    else -> toIterableList(rv).contains(lv)
                }
            }
        }

        // Binary +, - (lowest arithmetic precedence)
        splitTopLevelBinaryOp(expr, charArrayOf('+', '-'))?.let { (l, op, r) ->
            if (l.isNotBlank()) {
                val lv = evalPythonExpr(l, env, functions, output, inputFeed)
                val rv = evalPythonExpr(r, env, functions, output, inputFeed)
                return if (op == '+') pyAdd(lv, rv) else pySub(lv, rv)
            }
        }
        // Binary *, //, /, %
        splitTopLevelSlashOrMul(expr)?.let { (l, op, r) ->
            val lv = evalPythonExpr(l, env, functions, output, inputFeed)
            val rv = evalPythonExpr(r, env, functions, output, inputFeed)
            return when (op) {
                "*" -> pyMul(lv, rv)
                "//" -> (toPyDouble(lv) / toPyDouble(rv)).toLong()
                "/" -> pyDiv(lv, rv)
                else -> (toPyDouble(lv).toLong() % toPyDouble(rv).toLong())
            }
        }
        // Power **
        splitTopLevelKeyword(expr, "**")?.let { (l, r) ->
            return toPyDouble(evalPythonExpr(l, env, functions, output, inputFeed))
                .pow(toPyDouble(evalPythonExpr(r, env, functions, output, inputFeed)))
        }

        // List literal [a, b, c]
        if (expr.startsWith("[") && expr.endsWith("]") && matchingCloseIndex(expr, 0) == expr.lastIndex) {
            val inner = expr.substring(1, expr.lastIndex).trim()
            if (inner.isEmpty()) return mutableListOf<Any?>()
            return splitTopLevelArgs(inner).map { evalPythonExpr(it, env, functions, output, inputFeed) }.toMutableList()
        }
        // Dict literal {"a": 1}
        if (expr.startsWith("{") && expr.endsWith("}") && matchingCloseIndex(expr, 0) == expr.lastIndex) {
            val inner = expr.substring(1, expr.lastIndex).trim()
            val map = linkedMapOf<Any?, Any?>()
            if (inner.isNotEmpty()) {
                splitTopLevelArgs(inner).forEach { pairStr ->
                    val colonIdx = findTopLevelChar(pairStr, ':')
                    if (colonIdx > 0) {
                        val k = evalPythonExpr(pairStr.substring(0, colonIdx), env, functions, output, inputFeed)
                        val v = evalPythonExpr(pairStr.substring(colonIdx + 1), env, functions, output, inputFeed)
                        map[k] = v
                    }
                }
            }
            return map
        }

        // f-string: f"hello {name}"
        if ((expr.startsWith("f\"") && expr.endsWith("\"")) || (expr.startsWith("f'") && expr.endsWith("'"))) {
            val inner = expr.substring(2, expr.lastIndex)
            return Regex("""\{([^}]+)\}""").replace(inner) { m ->
                formatPyValue(evalPythonExpr(m.groupValues[1], env, functions, output, inputFeed))
            }
        }
        // Regular string literal
        if ((expr.startsWith("\"") && expr.endsWith("\"") && expr.length >= 2) ||
            (expr.startsWith("'") && expr.endsWith("'") && expr.length >= 2)
        ) {
            return expr.substring(1, expr.lastIndex)
                .replace("\\n", "\n")
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\'", "'")
        }

        // Literals
        when (expr) {
            "True" -> return true
            "False" -> return false
            "None" -> return null
        }
        expr.toLongOrNull()?.let { return it }
        expr.toDoubleOrNull()?.let { return it }

        // Indexing obj[idx]
        val idxMatch = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\[(.+)]$""").find(expr)
        if (idxMatch != null) {
            val container = env[idxMatch.groupValues[1]]
            val key = evalPythonExpr(idxMatch.groupValues[2], env, functions, output, inputFeed)
            return when (container) {
                is List<*> -> {
                    val idx = (key as? Number)?.toInt() ?: 0
                    val realIdx = if (idx < 0) container.size + idx else idx
                    container.getOrNull(realIdx)
                }
                is Map<*, *> -> container[key]
                is String -> {
                    val idx = (key as? Number)?.toInt() ?: 0
                    val realIdx = if (idx < 0) container.length + idx else idx
                    container.getOrNull(realIdx)?.toString()
                }
                else -> null
            }
        }

        // Function calls fn(a, b)
        val callMatch = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*\(([\s\S]*)\)$""").find(expr)
        if (callMatch != null && matchingCloseIndex(expr, expr.indexOf('(')) == expr.lastIndex) {
            val fnName = callMatch.groupValues[1]
            val argStrings = if (callMatch.groupValues[2].isBlank()) emptyList() else splitTopLevelArgs(callMatch.groupValues[2])
            val args = argStrings.map { evalPythonExpr(it, env, functions, output, inputFeed) }
            return invokePythonFunction(fnName, args, functions, output, inputFeed)
        }

        // Variable lookup
        if (env.containsKey(expr)) return env[expr]
        if (Regex("""^[A-Za-z_][A-Za-z0-9_]*$""").matches(expr)) {
            error("NameError: name '$expr' is not defined")
        }
        return evalSimpleExpr(expr, env)
    }

    private fun invokePythonFunction(
        name: String,
        args: List<Any?>,
        functions: Map<String, PyFunction>,
        output: MutableList<String>,
        inputFeed: PyInputFeed? = null
    ): Any? {
        when (name) {
            "print" -> {
                output.add(args.joinToString(" ") { formatPyValue(it) })
                return null
            }
            "len" -> {
                return when (val v = args.firstOrNull()) {
                    is Collection<*> -> v.size.toLong()
                    is Map<*, *> -> v.size.toLong()
                    is String -> v.length.toLong()
                    else -> 0L
                }
            }
            "range" -> {
                return when (args.size) {
                    1 -> (0L until toPyDouble(args[0]).toLong()).toList()
                    2 -> (toPyDouble(args[0]).toLong() until toPyDouble(args[1]).toLong()).toList()
                    else -> {
                        val start = toPyDouble(args[0]).toLong()
                        val stop = toPyDouble(args[1]).toLong()
                        val step = toPyDouble(args[2]).toLong().takeIf { it != 0L } ?: 1L
                        val list = mutableListOf<Long>()
                        var c = start
                        while ((step > 0 && c < stop) || (step < 0 && c > stop)) {
                            list.add(c)
                            c += step
                            if (list.size > 5000) break
                        }
                        list
                    }
                }
            }
            "sum" -> return toIterableList(args.firstOrNull()).sumOf { toPyDouble(it) }
            "min" -> return toIterableList(args.firstOrNull()).minOfOrNull { toPyDouble(it) }
            "max" -> return toIterableList(args.firstOrNull()).maxOfOrNull { toPyDouble(it) }
            "abs" -> {
                val n = args.firstOrNull()
                return if (n is Long) abs(n) else abs(toPyDouble(n))
            }
            "round" -> return toPyDouble(args.firstOrNull()).roundToLong()
            "int" -> return when (val v = args.firstOrNull()) {
                is Number -> v.toLong()
                is String -> v.trim().toLongOrNull() ?: 0L
                is Boolean -> if (v) 1L else 0L
                else -> 0L
            }
            "float" -> return toPyDouble(args.firstOrNull())
            "str" -> return formatPyValue(args.firstOrNull())
            "bool" -> return isPyTruthy(args.firstOrNull())
            "list" -> return toIterableList(args.firstOrNull()).toMutableList()
            "sorted" -> return toIterableList(args.firstOrNull()).sortedBy { toPyDouble(it) }
            "input" -> {
                val prompt = args.firstOrNull()?.let { formatPyValue(it) } ?: ""
                val supplied = inputFeed?.nextValue() ?: "TK User"
                if (prompt.isNotBlank()) output.add("$prompt $supplied")
                return supplied
            }
        }
        val userFn = functions[name] ?: error("NameError: function '$name' is not defined")
        val localEnv = linkedMapOf<String, Any?>()
        userFn.params.forEachIndexed { idx, p ->
            localEnv[p] = args.getOrNull(idx)
        }
        // Simple block run via temporary indented source
        return try {
            val minIndent = userFn.body.minOfOrNull { it.first } ?: 0
            val fnSource = userFn.body.joinToString("\n") { (ind, line) ->
                " ".repeat((ind - minIndent).coerceAtLeast(0)) + line
            }
            val nestedRes = executePythonWithEnv(fnSource, localEnv, functions, output, inputFeed)
            nestedRes
        } catch (ret: PythonReturnSignal) {
            ret.value
        }
    }

    private fun executePythonWithEnv(
        source: String,
        env: MutableMap<String, Any?>,
        functions: Map<String, PyFunction>,
        output: MutableList<String>,
        inputFeed: PyInputFeed? = null
    ): Any? {
        val lines = source.lines().mapIndexedNotNull { idx, raw ->
            val clean = stripPythonComment(raw)
            if (clean.isBlank()) null else {
                val ind = clean.indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0)
                Triple(ind, clean.trim(), idx + 1)
            }
        }
        var i = 0
        while (i < lines.size) {
            val (indent, stmt, lineNum) = lines[i]
            if (stmt.startsWith("return")) {
                val expr = stmt.removePrefix("return").trim()
                return if (expr.isEmpty()) null else evalPythonExpr(expr, env, functions, output, inputFeed)
            }
            if (stmt.startsWith("if ")) {
                val cond = evalPythonExpr(stmt.removePrefix("if ").removeSuffix(":").trim(), env, functions, output, inputFeed)
                var j = i + 1
                val body = mutableListOf<String>()
                if (j < lines.size && lines[j].first > indent) {
                    val bInd = lines[j].first
                    while (j < lines.size && lines[j].first >= bInd) {
                        body.add(" ".repeat(lines[j].first - bInd) + lines[j].second)
                        j++
                    }
                }
                if (isPyTruthy(cond)) {
                    val sub = executePythonWithEnv(body.joinToString("\n"), env, functions, output, inputFeed)
                    if (sub != Unit) return sub
                }
                i = j
            } else {
                evalPythonStatement(stmt, env, functions, output, lineNum, inputFeed)
                i++
            }
        }
        return null
    }

    // -------------------------------------------------------------------------
    // SHARED HELPERS
    // -------------------------------------------------------------------------

    private fun evalSimpleExpr(raw: String, env: Map<String, Any?>): Any? {
        val expr = raw.trim()
        if ((expr.startsWith("\"") && expr.endsWith("\"")) || (expr.startsWith("'") && expr.endsWith("'"))) {
            return expr.substring(1, expr.length - 1)
        }
        if (expr == "true") return true
        if (expr == "false") return false
        expr.toLongOrNull()?.let { return it }
        expr.toDoubleOrNull()?.let { return it }
        if (env.containsKey(expr)) return env[expr]

        splitTopLevelBinaryOp(expr, charArrayOf('+', '-'))?.let { (l, op, r) ->
            if (l.isNotBlank()) {
                val lv = evalSimpleExpr(l, env)
                val rv = evalSimpleExpr(r, env)
                return if (op == '+') {
                    if (lv is String || rv is String) "${lv ?: "null"}${rv ?: "null"}"
                    else pyAdd(lv, rv)
                } else pySub(lv, rv)
            }
        }
        return expr
    }

    private fun checkBalancedDelimiters(
        source: String,
        ignoreJsxApostrophes: Boolean = false
    ): List<LanguageDiagnostic> {
        val issues = mutableListOf<LanguageDiagnostic>()
        val stack = ArrayDeque<Pair<Char, Int>>()
        val pairs = mapOf(')' to '(', '}' to '{', ']' to '[')
        var inBlockComment = false
        var inTemplate = false

        source.lines().forEachIndexed { lineIdx, line ->
            var inS = false
            var inD = false
            var esc = false
            var i = 0
            while (i < line.length) {
                val c = line[i]
                val next = if (i + 1 < line.length) line[i + 1] else '\u0000'
                if (esc) { esc = false; i++; continue }
                if (inBlockComment) {
                    if (c == '*' && next == '/') { inBlockComment = false; i += 2 } else i++
                    continue
                }
                if (!inS && !inD && !inTemplate) {
                    if (c == '/' && next == '/') break
                    if (c == '/' && next == '*') { inBlockComment = true; i += 2; continue }
                }
                if (c == '\\') { esc = true; i++; continue }
                if (c == '`' && !inS && !inD) { inTemplate = !inTemplate; i++; continue }
                if (inTemplate) {
                    if (c == '$' && next == '{') {
                        stack.addLast('{' to (lineIdx + 1))
                        i += 2
                        continue
                    }
                    i++; continue
                }
                if (c == '\'' && !inD) {
                    val isWordApostrophe = ignoreJsxApostrophes && !inS && i > 0 && line[i - 1].isLetterOrDigit()
                    if (!isWordApostrophe) inS = !inS
                } else if (c == '"' && !inS) {
                    inD = !inD
                } else if (!inS && !inD) {
                    if (c in setOf('(', '{', '[')) stack.addLast(c to (lineIdx + 1))
                    else if (c in pairs.keys) {
                        val expected = pairs[c]
                        if (stack.isEmpty() || stack.last().first != expected) {
                            issues.add(LanguageDiagnostic(lineIdx + 1, "ERROR", "Unmatched '$c'"))
                        } else {
                            stack.removeLast()
                        }
                    }
                }
                i++
            }
        }
        stack.forEach { (ch, ln) ->
            issues.add(LanguageDiagnostic(ln, "ERROR", "Unclosed '$ch' opened on line $ln"))
        }
        return issues
    }

    private fun formatPyValue(v: Any?): String = when (v) {
        null -> "None"
        true -> "True"
        false -> "False"
        is List<*> -> "[${v.joinToString(", ") { formatPyValue(it) }}]"
        is Map<*, *> -> "{${v.entries.joinToString(", ") { "${formatPyValue(it.key)}: ${formatPyValue(it.value)}" }}}"
        else -> v.toString()
    }

    private fun isPyTruthy(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty()
        is Collection<*> -> v.isNotEmpty()
        is Map<*, *> -> v.isNotEmpty()
        else -> true
    }

    private fun toIterableList(v: Any?): List<Any?> = when (v) {
        is List<*> -> v
        is Iterable<*> -> v.toList()
        is String -> v.map { it.toString() }
        is Map<*, *> -> v.keys.toList()
        else -> emptyList()
    }

    private fun toPyDouble(v: Any?): Double = when (v) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull() ?: 0.0
        is Boolean -> if (v) 1.0 else 0.0
        else -> 0.0
    }

    private fun pyCompare(a: Any?, b: Any?): Int {
        return if (a is Number && b is Number) a.toDouble().compareTo(b.toDouble())
        else a.toString().compareTo(b.toString())
    }

    private fun pyAdd(a: Any?, b: Any?): Any? {
        if (a is String || b is String) return "${formatPyValue(a)}${formatPyValue(b)}"
        if (a is List<*> && b is List<*>) return (a + b).toMutableList()
        return if (a is Long && b is Long) a + b else toPyDouble(a) + toPyDouble(b)
    }

    private fun pySub(a: Any?, b: Any?): Any? =
        if (a is Long && b is Long) a - b else toPyDouble(a) - toPyDouble(b)

    private fun pyMul(a: Any?, b: Any?): Any? {
        if (a is String && b is Number) return a.repeat(b.toInt().coerceIn(0, 500))
        return if (a is Long && b is Long) a * b else toPyDouble(a) * toPyDouble(b)
    }

    private fun pyDiv(a: Any?, b: Any?): Double {
        val denom = toPyDouble(b)
        require(denom != 0.0) { "ZeroDivisionError: division by zero" }
        return toPyDouble(a) / denom
    }

    private fun findTopLevelChar(s: String, target: Char): Int {
        var depth = 0; var inS = false; var inD = false; var esc = false
        for (i in s.indices) {
            val c = s[i]
            if (esc) { esc = false; continue }
            if (c == '\\') { esc = true; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    target -> if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun matchingCloseIndex(s: String, openIdx: Int): Int {
        if (openIdx !in s.indices) return -1
        val open = s[openIdx]
        val close = when (open) {
            '(' -> ')'
            '[' -> ']'
            '{' -> '}'
            else -> return -1
        }
        var depth = 0; var inS = false; var inD = false; var esc = false
        for (i in openIdx until s.length) {
            val c = s[i]
            if (esc) { esc = false; continue }
            if (c == '\\') { esc = true; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c == open) depth++
                else if (c == close) {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun splitTopLevelArgs(inner: String): List<String> {
        val out = mutableListOf<String>()
        var depth = 0; var inS = false; var inD = false; var esc = false; var start = 0
        for (i in inner.indices) {
            val c = inner[i]
            if (esc) { esc = false; continue }
            if (c == '\\') { esc = true; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    ',' -> if (depth == 0) {
                        out.add(inner.substring(start, i).trim())
                        start = i + 1
                    }
                }
            }
        }
        val tail = inner.substring(start).trim()
        if (tail.isNotEmpty()) out.add(tail)
        return out
    }

    private fun splitTopLevelKeyword(s: String, kw: String): Pair<String, String>? {
        var depth = 0; var inS = false; var inD = false; var esc = false
        for (i in s.indices) {
            val c = s[i]
            if (esc) { esc = false; continue }
            if (c == '\\') { esc = true; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    else -> if (depth == 0 && s.startsWith(kw, i)) {
                        return s.substring(0, i).trim() to s.substring(i + kw.length).trim()
                    }
                }
            }
        }
        return null
    }

    private fun splitTopLevelBinaryOp(s: String, ops: CharArray): Triple<String, Char, String>? {
        var depth = 0; var inS = false; var inD = false; var esc = false
        var lastHit = -1
        for (i in s.indices) {
            val c = s[i]
            if (esc) { esc = false; continue }
            if (c == '\\') { esc = true; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    else -> if (depth == 0 && c in ops && i > 0) {
                        // Avoid splitting scientific notation 1e-3 or unary signs after operators
                        val prev = s.substring(0, i).trimEnd().lastOrNull()
                        if (prev != null && prev !in setOf('+', '-', '*', '/', '%', '=', '(', ',', '[')) {
                            lastHit = i
                        }
                    }
                }
            }
        }
        return if (lastHit > 0) {
            Triple(s.substring(0, lastHit).trim(), s[lastHit], s.substring(lastHit + 1).trim())
        } else null
    }

    private fun splitTopLevelSlashOrMul(s: String): Triple<String, String, String>? {
        var depth = 0; var inS = false; var inD = false; var esc = false
        var hitPos = -1; var hitOp = ""
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (esc) { esc = false; i++; continue }
            if (c == '\\') { esc = true; i++; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    '*' -> if (depth == 0) {
                        if (s.getOrNull(i + 1) == '*') { i += 2; continue }
                        hitPos = i; hitOp = "*"
                    }
                    '/' -> if (depth == 0) {
                        if (s.getOrNull(i + 1) == '/') { hitPos = i; hitOp = "//"; i += 2; continue }
                        hitPos = i; hitOp = "/"
                    }
                    '%' -> if (depth == 0) { hitPos = i; hitOp = "%" }
                }
            }
            i++
        }
        return if (hitPos > 0) {
            Triple(s.substring(0, hitPos).trim(), hitOp, s.substring(hitPos + hitOp.length).trim())
        } else null
    }
}
