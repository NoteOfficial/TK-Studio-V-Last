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
    val executionMs: Long = 0L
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

        // Collect all project CSS files
        val cssFiles = projectDir.walkTopDown()
            .onEnter { dir -> dir.name !in setOf("node_modules", ".next", ".git", ".tkstudio_git", "build", "builds", ".gradle") }
            .filter { it.isFile && it.extension.equals("css", true) }
            .sortedBy { it.name }
            .toList()
        val cssBundle = buildString {
            cssFiles.forEach { cssFile ->
                val raw = unsavedTabsByCanonicalPath[runCatching { cssFile.canonicalPath }.getOrNull()]
                    ?: runCatching { cssFile.readText() }.getOrDefault("")
                // Strip Tailwind @tailwind directives that aren't valid raw CSS outside PostCSS
                val cleaned = raw.lines()
                    .filterNot { it.trim().startsWith("@tailwind") || it.trim().startsWith("@import") }
                    .joinToString("\n")
                if (cleaned.isNotBlank()) {
                    appendLine("/* ${cssFile.name} */")
                    appendLine(cleaned)
                }
            }
        }

        val entryFile = preferredSourceFile?.takeIf { it.isFile && it.extension.lowercase() in setOf("tsx", "jsx", "js", "ts") }
            ?: resolveNextJsOrReactEntry(projectDir)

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

        val rawSource = unsavedTabsByCanonicalPath[runCatching { entryFile.canonicalPath }.getOrNull()]
            ?: runCatching { entryFile.readText() }.getOrDefault("")

        // Basic bracket/brace sanity check for immediate feedback
        checkBalancedDelimiters(rawSource).forEach { diagnostics.add(it) }

        val preparedJsSource = preprocessTypeScriptReactSource(rawSource)
        val escapedCode = preparedJsSource
            .replace("\\", "\\\\")
            .replace("`", "\\`")
            .replace("\${", "\\\${")
            .replace("</script>", "<\\/script>")

        val escapedTitle = appTitle.replace("<", "&lt;").replace(">", "&gt;")

        val html = """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>$escapedTitle</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    body { margin: 0; font-family: system-ui, -apple-system, sans-serif; background: #07131d; color: #eaf4ff; min-height: 100vh; }
    .min-h-screen { min-height: 100vh; }
    .flex { display: flex; }
    .flex-col { flex-direction: column; }
    .items-center { align-items: center; }
    .justify-center { justify-content: center; }
    .justify-between { justify-content: space-between; }
    .gap-2 { gap: 8px; } .gap-3 { gap: 12px; } .gap-4 { gap: 16px; }
    .p-4 { padding: 16px; } .p-6 { padding: 24px; } .px-4 { padding-left: 16px; padding-right: 16px; } .py-2 { padding-top: 8px; padding-bottom: 8px; }
    .rounded-xl { border-radius: 14px; } .rounded-2xl { border-radius: 18px; } .rounded-full { border-radius: 9999px; }
    .text-xl { font-size: 20px; } .text-2xl { font-size: 24px; font-weight: 700; } .text-sm { font-size: 13px; }
    .font-bold { font-weight: 700; } .font-semibold { font-weight: 600; }
    button { cursor: pointer; font: inherit; border: 1px solid rgba(56,189,248,0.45); background: #0284c7; color: #fff; padding: 9px 16px; border-radius: 12px; }
    button:active { opacity: 0.85; }
    input, textarea, select { font: inherit; padding: 9px 12px; border-radius: 10px; border: 1px solid rgba(148,163,184,0.35); background: rgba(15,23,42,0.85); color: #f8fafc; }
    .tk-next-card { background: rgba(15,28,46,0.92); border: 1px solid rgba(56,189,248,0.28); border-radius: 18px; padding: 18px; margin: 14px; box-shadow: 0 12px 30px rgba(0,0,0,0.35); }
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

    var Fragment = function(props) { return props && props.children ? props.children : []; };
    var Link = function(props) {
      return __h('a', Object.assign({}, props || {}, { href: (props && props.href) || '#' }), props && props.children);
    };
    var Image = function(props) {
      return __h('img', Object.assign({ alt: (props && props.alt) || 'image' }, props || {}));
    };
    var Head = function() { return null; };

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
      return { tag: type, props: props || {}, children: children };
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
      var el = document.createElement(vnode.tag);
      var props = vnode.props || {};
      Object.keys(props).forEach(function(k) {
        if (k === 'children' || k === 'key' || k === 'ref') return;
        var val = props[k];
        if (k === 'className') { el.setAttribute('class', val); return; }
        if (k === 'style' && val && typeof val === 'object') {
          Object.keys(val).forEach(function(sk) { el.style[sk] = val[sk]; });
          return;
        }
        if (k.indexOf('on') === 0 && typeof val === 'function') {
          var evt = k.slice(2).toLowerCase();
          if (evt === 'change' && (vnode.tag === 'input' || vnode.tag === 'textarea')) evt = 'input';
          el.addEventListener(evt, val);
          return;
        }
        if (k === 'value' && ('value' in el)) { el.value = val == null ? '' : String(val); return; }
        if (k === 'checked' && ('checked' in el)) { el.checked = Boolean(val); return; }
        if (typeof val === 'boolean') { if (val) el.setAttribute(k, ''); return; }
        if (val != null) el.setAttribute(k, String(val));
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
          while (i < n && /[A-Za-z0-9_-]/.test(src[i])) attr += src[i++];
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
            if (ex && ex.indexOf('/*') !== 0) ch.push(ex);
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

    function __mountRoot() {
      if (!__rootComponent) return;
      __stateCursor = 0;
      __effectCursor = 0;
      var rootEl = document.getElementById('root');
      var tree = __rootComponent({});
      rootEl.innerHTML = '';
      rootEl.appendChild(__toDom(tree));
    }

    try {
      var __rawSource = `$escapedCode`;
      var __jsCode = __transpileJsx(__rawSource);
      var React = { createElement: __h, Fragment: Fragment, useState: useState, useEffect: useEffect, useRef: useRef, useMemo: useMemo, useCallback: useCallback };
      var __fn = new Function(
        'React', 'useState', 'useEffect', 'useRef', 'useMemo', 'useCallback', 'Fragment', 'Link', 'Image', 'Head', '__h',
        'var exports = {}; var module = { exports: exports };\n' + __jsCode + '\nreturn (typeof __TK_DEFAULT_COMPONENT !== "undefined" ? __TK_DEFAULT_COMPONENT : (module.exports.default || module.exports || null));'
      );
      __rootComponent = __fn(React, useState, useEffect, useRef, useMemo, useCallback, Fragment, Link, Image, Head, __h);
      if (typeof __rootComponent === 'function') {
        __mountRoot();
      } else {
        document.getElementById('root').innerHTML = '<div class="tk-next-card"><h3>Next.js / React Bundle Loaded</h3><p>Add an <code>export default function Page()</code> component to render live UI.</p></div>';
      }
    } catch (err) {
      console.error('Next.js runtime error: ' + err.message);
      document.getElementById('root').innerHTML = '<div class="tk-next-card" style="border-color:#ef4444"><h3>Preview Runtime Notice</h3><pre style="white-space:pre-wrap;color:#fca5a5">' + String(err.stack || err.message || err) + '</pre></div>';
    }
  })();
  </script>
</body>
</html>
""".trimIndent()

        return LanguageExecutionResult(
            language = LiveCodingLanguage.NEXT_JS,
            success = diagnostics.none { it.severity == "ERROR" },
            outputLines = listOf("Bundled Next.js/React entry '${entryFile.name}' (${cssFiles.size} CSS file(s))"),
            diagnostics = diagnostics,
            generatedHtml = html,
            executionMs = System.currentTimeMillis() - started
        )
    }

    internal fun preprocessTypeScriptReactSource(raw: String): String {
        val out = StringBuilder()
        var defaultExportName: String? = null
        raw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed == "'use client';" || trimmed == "\"use client\";" ||
                trimmed == "'use client'" || trimmed == "\"use client\""
            ) {
                return@forEach
            }
            if (trimmed.startsWith("import ") && trimmed.contains(" from ")) {
                return@forEach
            }
            if (trimmed.startsWith("interface ") || trimmed.startsWith("export interface ") ||
                trimmed.startsWith("type ") || trimmed.startsWith("export type ")
            ) {
                return@forEach
            }
            var processed = line
            val exportFnMatch = Regex("""^\s*export\s+default\s+(?:async\s+)?function\s+([A-Za-z0-9_]+)""").find(processed)
            if (exportFnMatch != null) {
                defaultExportName = exportFnMatch.groupValues[1]
                processed = processed.replace(Regex("""export\s+default\s+(?:async\s+)?"""), "")
            } else if (trimmed.startsWith("export default function")) {
                defaultExportName = "__TKDefaultPage"
                processed = processed.replace(Regex("""export\s+default\s+function"""), "function __TKDefaultPage")
            } else {
                val exportIdMatch = Regex("""^\s*export\s+default\s+([A-Za-z0-9_]+)\s*;?\s*$""").find(trimmed)
                if (exportIdMatch != null) {
                    defaultExportName = exportIdMatch.groupValues[1]
                    return@forEach
                }
                processed = processed.replace(Regex("""^\s*export\s+"""), "")
            }
            // Remove simple TS parameter & hook generic annotations cleanly
            processed = processed
                .replace(Regex("""useState<[^>]+>\("""), "useState(")
                .replace(Regex("""useRef<[^>]+>\("""), "useRef(")
                .replace(Regex("""\(\{\s*([^}]+)\s*\}\s*:\s*[^)]+\)"""), "({ $1 })")
                .replace(Regex("""\b([A-Za-z_][A-Za-z0-9_]*)\s*:\s*(?:string|number|boolean|any|void|React\.[A-Za-z0-9_<>.]+)(?=\s*[,)=])"""), "$1")
                .replace(Regex("""\)\s*:\s*(?:JSX\.Element|React\.ReactNode|Promise<[^>]+>|void|string|number|boolean)\s*\{"""), ") {")
            out.appendLine(processed)
        }
        if (defaultExportName != null) {
            out.appendLine("var __TK_DEFAULT_COMPONENT = $defaultExportName;")
        }
        return out.toString()
    }

    private fun buildErrorFallbackHtml(title: String, msg: String): String = """
        <!DOCTYPE html><html><body style="background:#07131d;color:#fca5a5;font-family:sans-serif;padding:20px;">
        <h2>$title</h2><p>$msg</p></body></html>
    """.trimIndent()

    // -------------------------------------------------------------------------
    // 2. ON-DEVICE JAVA ANALYZER & EXECUTION ENGINE
    // -------------------------------------------------------------------------

    fun executeJava(
        source: String,
        projectDir: File? = null,
        appName: String = "Java App",
        packageId: String = "com.tkofficial.javaapp"
    ): LanguageExecutionResult {
        val started = System.currentTimeMillis()
        val diagnostics = checkBalancedDelimiters(source).toMutableList()
        val outputs = mutableListOf<String>()
        val uiNodes = mutableListOf<NativeUiNode>()

        if (source.isBlank()) {
            diagnostics.add(LanguageDiagnostic(1, "ERROR", "Java source file is empty."))
        } else {
            // Check simple missing semicolon on obvious statements
            source.lines().forEachIndexed { idx, raw ->
                val line = raw.substringBefore("//").trim()
                if (line.isEmpty() || line.startsWith("/*") || line.startsWith("*") || line.startsWith("@") || line.startsWith("package ") || line.startsWith("import ")) {
                    return@forEachIndexed
                }
                val isBlockHeader = line.endsWith("{") || line.endsWith("}") || line.endsWith(";") ||
                    line.startsWith("if") || line.startsWith("else") || line.startsWith("for") ||
                    line.startsWith("while") || line.startsWith("public class") || line.startsWith("class ")
                if (!isBlockHeader && (line.startsWith("System.out.") || line.startsWith("return "))) {
                    diagnostics.add(LanguageDiagnostic(idx + 1, "ERROR", "Missing ';' at end of statement"))
                }
            }

            if (diagnostics.none { it.severity == "ERROR" }) {
                runCatching {
                    interpretJavaStatements(source, outputs)
                }.onFailure { err ->
                    diagnostics.add(LanguageDiagnostic(1, "WARN", err.message ?: "Java execution note"))
                }
            }
        }

        // Also compile Android Java UI/XML layout nodes for interactive Android preview
        if (projectDir != null && projectDir.isDirectory) {
            runCatching {
                val ast = KotlinUiAstCompilerEngine.compileSourceTextToNodes(
                    relPath = "MainActivity.java",
                    code = source,
                    fallbackTitle = appName
                )
                uiNodes.addAll(ast)
            }
        } else {
            uiNodes.addAll(KotlinUiAstCompilerEngine.compileSourceTextToNodes("MainActivity.java", source, appName))
        }

        return LanguageExecutionResult(
            language = LiveCodingLanguage.JAVA,
            success = diagnostics.none { it.severity == "ERROR" },
            outputLines = outputs.ifEmpty {
                listOf("Java diagnostics clean (${source.lines().size} lines, package $packageId)")
            },
            diagnostics = diagnostics,
            uiNodes = uiNodes,
            executionMs = System.currentTimeMillis() - started
        )
    }

    private fun interpretJavaStatements(source: String, out: MutableList<String>) {
        // Extract body of main(...) if present, otherwise scan printable statements
        val mainRegex = Regex("""static\s+void\s+main\s*\([^)]*\)\s*\{""")
        val mainMatch = mainRegex.find(source)
        val body = if (mainMatch != null) {
            extractBraceBlock(source, mainMatch.range.last)
        } else source

        val env = linkedMapOf<String, Any?>()
        val statements = body
            .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .lines()
            .map { it.substringBefore("//").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        for (stmt in statements) {
            val printlnMatch = Regex("""^System\.out\.println\s*\(([\s\S]*)\)$""").find(stmt)
            if (printlnMatch != null) {
                val value = evalSimpleExpr(printlnMatch.groupValues[1], env)
                out.add(value?.toString() ?: "null")
                continue
            }
            val printMatch = Regex("""^System\.out\.print\s*\(([\s\S]*)\)$""").find(stmt)
            if (printMatch != null) {
                val value = evalSimpleExpr(printMatch.groupValues[1], env)
                if (out.isEmpty()) out.add(value?.toString() ?: "null")
                else out[out.lastIndex] = out.last() + (value?.toString() ?: "null")
                continue
            }
            // Local variable declaration: int x = 5 / String name = "TK" / var x = ...
            val declMatch = Regex("""^(?:final\s+)?(?:int|long|double|float|boolean|String|var)\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*([\s\S]+)$""").find(stmt)
            if (declMatch != null) {
                env[declMatch.groupValues[1]] = evalSimpleExpr(declMatch.groupValues[2], env)
                continue
            }
            val assignMatch = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*=\s*([\s\S]+)$""").find(stmt)
            if (assignMatch != null && env.containsKey(assignMatch.groupValues[1])) {
                env[assignMatch.groupValues[1]] = evalSimpleExpr(assignMatch.groupValues[2], env)
            }
        }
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

    fun executePython(source: String): LanguageExecutionResult {
        val started = System.currentTimeMillis()
        val diagnostics = checkBalancedDelimiters(source).toMutableList()
        val output = mutableListOf<String>()

        if (source.isBlank()) {
            diagnostics.add(LanguageDiagnostic(1, "ERROR", "Python script is empty."))
            return LanguageExecutionResult(LiveCodingLanguage.PYTHON, false, emptyList(), diagnostics)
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
                        val retVal = if (expr.isEmpty()) null else evalPythonExpr(expr, env, functions, output)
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
                            if (cond == null || isPyTruthy(evalPythonExpr(cond, env, functions, output))) {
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
                        val iterVal = evalPythonExpr(forMatch.groupValues[2].trim(), env, functions, output)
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
                        while (isPyTruthy(evalPythonExpr(condExpr, env, functions, output))) {
                            if (--stepsRemaining <= 0) error("Execution limit reached (while loop)")
                            executeBlock(body, env)
                        }
                        i = nextIdx
                    }
                    stmt.startsWith("import ") || stmt.startsWith("from ") || stmt == "pass" -> {
                        i++
                    }
                    else -> {
                        evalPythonStatement(stmt, env, functions, output, lineNum)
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
            executionMs = System.currentTimeMillis() - started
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
        lineNum: Int
    ) {
        // Augmented assignments +=, -=, *=, /=
        val augMatch = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*(\+=|-=|\*=|/=)\s*([\s\S]+)$""").find(stmt)
        if (augMatch != null) {
            val name = augMatch.groupValues[1]
            val op = augMatch.groupValues[2]
            val rhs = evalPythonExpr(augMatch.groupValues[3], env, functions, output)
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
                env[target] = evalPythonExpr(expr, env, functions, output)
                return
            }
        }
        // List .append(val)
        val appendMatch = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\.append\s*\(([\s\S]+)\)$""").find(stmt)
        if (appendMatch != null) {
            val listObj = env[appendMatch.groupValues[1]] as? MutableList<Any?>
            val item = evalPythonExpr(appendMatch.groupValues[2], env, functions, output)
            listObj?.add(item)
            return
        }
        // Expression statement (e.g. print(...) or custom fn())
        evalPythonExpr(stmt, env, functions, output)
    }

    private fun evalPythonExpr(
        rawExpr: String,
        env: MutableMap<String, Any?>,
        functions: Map<String, PyFunction>,
        output: MutableList<String>
    ): Any? {
        val expr = rawExpr.trim()
        if (expr.isEmpty()) return null

        // Unwrap outer parentheses if they wrap the full expression
        if (expr.startsWith("(") && expr.endsWith(")") && matchingCloseIndex(expr, 0) == expr.lastIndex) {
            return evalPythonExpr(expr.substring(1, expr.lastIndex), env, functions, output)
        }

        // Ternary conditional: <trueExpr> if <condExpr> else <falseExpr>
        splitTopLevelKeyword(expr, " if ")?.let { (trueExpr, rest) ->
            splitTopLevelKeyword(rest, " else ")?.let { (condExpr, falseExpr) ->
                val condVal = evalPythonExpr(condExpr, env, functions, output)
                return if (isPyTruthy(condVal)) {
                    evalPythonExpr(trueExpr, env, functions, output)
                } else {
                    evalPythonExpr(falseExpr, env, functions, output)
                }
            }
        }

        // Boolean operators: or, and
        splitTopLevelKeyword(expr, " or ")?.let { (l, r) ->
            val lv = evalPythonExpr(l, env, functions, output)
            return if (isPyTruthy(lv)) lv else evalPythonExpr(r, env, functions, output)
        }
        splitTopLevelKeyword(expr, " and ")?.let { (l, r) ->
            val lv = evalPythonExpr(l, env, functions, output)
            return if (!isPyTruthy(lv)) lv else evalPythonExpr(r, env, functions, output)
        }
        if (expr.startsWith("not ")) {
            return !isPyTruthy(evalPythonExpr(expr.removePrefix("not "), env, functions, output))
        }

        // Comparisons == != <= >= < >
        for (op in listOf("==", "!=", "<=", ">=", "<", ">", " in ")) {
            splitTopLevelKeyword(expr, op)?.let { (l, r) ->
                val lv = evalPythonExpr(l, env, functions, output)
                val rv = evalPythonExpr(r, env, functions, output)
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
                val lv = evalPythonExpr(l, env, functions, output)
                val rv = evalPythonExpr(r, env, functions, output)
                return if (op == '+') pyAdd(lv, rv) else pySub(lv, rv)
            }
        }
        // Binary *, //, /, %
        splitTopLevelSlashOrMul(expr)?.let { (l, op, r) ->
            val lv = evalPythonExpr(l, env, functions, output)
            val rv = evalPythonExpr(r, env, functions, output)
            return when (op) {
                "*" -> pyMul(lv, rv)
                "//" -> (toPyDouble(lv) / toPyDouble(rv)).toLong()
                "/" -> pyDiv(lv, rv)
                else -> (toPyDouble(lv).toLong() % toPyDouble(rv).toLong())
            }
        }
        // Power **
        splitTopLevelKeyword(expr, "**")?.let { (l, r) ->
            return toPyDouble(evalPythonExpr(l, env, functions, output))
                .pow(toPyDouble(evalPythonExpr(r, env, functions, output)))
        }

        // List literal [a, b, c]
        if (expr.startsWith("[") && expr.endsWith("]") && matchingCloseIndex(expr, 0) == expr.lastIndex) {
            val inner = expr.substring(1, expr.lastIndex).trim()
            if (inner.isEmpty()) return mutableListOf<Any?>()
            return splitTopLevelArgs(inner).map { evalPythonExpr(it, env, functions, output) }.toMutableList()
        }
        // Dict literal {"a": 1}
        if (expr.startsWith("{") && expr.endsWith("}") && matchingCloseIndex(expr, 0) == expr.lastIndex) {
            val inner = expr.substring(1, expr.lastIndex).trim()
            val map = linkedMapOf<Any?, Any?>()
            if (inner.isNotEmpty()) {
                splitTopLevelArgs(inner).forEach { pairStr ->
                    val colonIdx = findTopLevelChar(pairStr, ':')
                    if (colonIdx > 0) {
                        val k = evalPythonExpr(pairStr.substring(0, colonIdx), env, functions, output)
                        val v = evalPythonExpr(pairStr.substring(colonIdx + 1), env, functions, output)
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
                formatPyValue(evalPythonExpr(m.groupValues[1], env, functions, output))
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
            val key = evalPythonExpr(idxMatch.groupValues[2], env, functions, output)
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
            val args = argStrings.map { evalPythonExpr(it, env, functions, output) }
            return invokePythonFunction(fnName, args, functions, output)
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
        output: MutableList<String>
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
                if (prompt.isNotBlank()) output.add("$prompt [offline input]")
                return "TK User"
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
            val nestedRes = executePythonWithEnv(fnSource, localEnv, functions, output)
            nestedRes
        } catch (ret: PythonReturnSignal) {
            ret.value
        }
    }

    private fun executePythonWithEnv(
        source: String,
        env: MutableMap<String, Any?>,
        functions: Map<String, PyFunction>,
        output: MutableList<String>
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
            val (ind, stmt, lineNum) = lines[i]
            if (stmt.startsWith("return")) {
                val expr = stmt.removePrefix("return").trim()
                return if (expr.isEmpty()) null else evalPythonExpr(expr, env, functions, output)
            }
            if (stmt.startsWith("if ")) {
                val cond = evalPythonExpr(stmt.removePrefix("if ").removeSuffix(":").trim(), env, functions, output)
                var j = i + 1
                val body = mutableListOf<String>()
                if (j < lines.size && lines[j].first > ind) {
                    val bInd = lines[j].first
                    while (j < lines.size && lines[j].first >= bInd) {
                        body.add(" ".repeat(lines[j].first - bInd) + lines[j].second)
                        j++
                    }
                }
                if (isPyTruthy(cond)) {
                    val sub = executePythonWithEnv(body.joinToString("\n"), env, functions, output)
                    if (sub != Unit) return sub
                }
                i = j
            } else {
                evalPythonStatement(stmt, env, functions, output, lineNum)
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

    private fun checkBalancedDelimiters(source: String): List<LanguageDiagnostic> {
        val issues = mutableListOf<LanguageDiagnostic>()
        val stack = ArrayDeque<Pair<Char, Int>>()
        val pairs = mapOf(')' to '(', '}' to '{', ']' to '[')
        source.lines().forEachIndexed { lineIdx, line ->
            var inS = false
            var inD = false
            var esc = false
            for (c in line) {
                if (esc) { esc = false; continue }
                if (c == '\\') { esc = true; continue }
                if (c == '\'' && !inD) inS = !inS
                else if (c == '"' && !inS) inD = !inD
                else if (!inS && !inD) {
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
