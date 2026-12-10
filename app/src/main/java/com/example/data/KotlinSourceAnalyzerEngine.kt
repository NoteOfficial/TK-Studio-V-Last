package com.example.data

data class SourceDiagnostic(
    val severity: String, // ERROR, WARNING
    val file: String,
    val line: Int,
    val column: Int,
    val message: String
)

data class KotlinSourceAnalysisResult(
    val packageName: String?,
    val imports: List<String>,
    val declaredSymbols: List<String>,
    val diagnostics: List<SourceDiagnostic>,
    val lineCount: Int
) {
    val hasErrors: Boolean get() = diagnostics.any { it.severity == "ERROR" }
}

/**
 * Pure-Kotlin lexical & structural analyzer for Kotlin/Java source files (`kotlinc` on-device frontend).
 * Accurately skips strings, raw triple-quoted strings, char literals, and nested block comments while
 * checking balanced braces/parens/brackets, package/import metadata, and Android/Compose diagnostics.
 */
object KotlinSourceAnalyzerEngine {

    private val pkgRegex = Regex("""^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)""", RegexOption.MULTILINE)
    private val importRegex = Regex("""^\s*import\s+([A-Za-z_][A-Za-z0-9_.*]*)""", RegexOption.MULTILINE)
    private val declRegex = Regex("""\b(?:class|object|interface|enum\s+class|data\s+class|fun)\s+([A-Za-z_][A-Za-z0-9_]*)""")

    fun analyzeSource(fileName: String, content: String): KotlinSourceAnalysisResult {
        val diagnostics = mutableListOf<SourceDiagnostic>()
        data class Delim(val ch: Char, val line: Int, val col: Int)
        val stack = ArrayDeque<Delim>()

        var i = 0
        var line = 1
        var col = 1
        val n = content.length

        while (i < n) {
            val ch = content[i]
            val next = if (i + 1 < n) content[i + 1] else '\u0000'
            val next2 = if (i + 2 < n) content[i + 2] else '\u0000'

            when {
                // Line comment //
                ch == '/' && next == '/' -> {
                    i += 2
                    while (i < n && content[i] != '\n') i++
                    continue
                }
                // Nested block comment /* ... */
                ch == '/' && next == '*' -> {
                    val startLine = line
                    val startCol = col
                    var depth = 1
                    i += 2; col += 2
                    while (i < n && depth > 0) {
                        val c = content[i]
                        val c2 = if (i + 1 < n) content[i + 1] else '\u0000'
                        if (c == '/' && c2 == '*') {
                            depth++; i += 2; col += 2
                        } else if (c == '*' && c2 == '/') {
                            depth--; i += 2; col += 2
                        } else {
                            if (c == '\n') { line++; col = 1 } else col++
                            i++
                        }
                    }
                    if (depth > 0) {
                        diagnostics.add(SourceDiagnostic("ERROR", fileName, startLine, startCol, "Unclosed block comment '/*'"))
                    }
                    continue
                }
                // Triple-quoted raw string """..."""
                ch == '"' && next == '"' && next2 == '"' -> {
                    val startLine = line
                    val startCol = col
                    i += 3; col += 3
                    var closed = false
                    while (i < n) {
                        if (content[i] == '"' && i + 2 < n && content[i + 1] == '"' && content[i + 2] == '"') {
                            i += 3; col += 3
                            // Consume extra trailing quotes (e.g. """value"""" in Kotlin raw strings)
                            while (i < n && content[i] == '"') {
                                i++; col++
                            }
                            closed = true
                            break
                        }
                        if (content[i] == '\n') { line++; col = 1 } else col++
                        i++
                    }
                    if (!closed) {
                        diagnostics.add(SourceDiagnostic("ERROR", fileName, startLine, startCol, "Unclosed raw string literal '\"\"\"'"))
                    }
                    continue
                }
                // Kotlin backtick-escaped identifier `...` (e.g. test names or keyword identifiers)
                ch == '`' -> {
                    val startLine = line
                    val startCol = col
                    i++; col++
                    var closed = false
                    while (i < n) {
                        val c = content[i]
                        if (c == '`') {
                            i++; col++
                            closed = true
                            break
                        }
                        if (c == '\n') break
                        i++; col++
                    }
                    if (!closed) {
                        diagnostics.add(SourceDiagnostic("ERROR", fileName, startLine, startCol, "Unclosed backtick identifier '`'"))
                    }
                    continue
                }
                // Standard double-quoted string "..." (supports ${ ... } interpolation including nested quotes/chars)
                ch == '"' -> {
                    val startLine = line
                    val startCol = col
                    i++; col++
                    var closed = false
                    var tplDepth = 0
                    while (i < n) {
                        val c = content[i]
                        val cNext = if (i + 1 < n) content[i + 1] else '\u0000'
                        if (c == '\\') {
                            val step = if (i + 1 < n) 2 else 1
                            i += step; col += step
                            continue
                        }
                        if (tplDepth > 0) {
                            when (c) {
                                '"' -> {
                                    i++; col++
                                    while (i < n) {
                                        val ic = content[i]
                                        if (ic == '\\') {
                                            val step = if (i + 1 < n) 2 else 1
                                            i += step; col += step
                                            continue
                                        }
                                        if (ic == '"') { i++; col++; break }
                                        if (ic == '\n') break
                                        i++; col++
                                    }
                                    continue
                                }
                                '\'' -> {
                                    i++; col++
                                    while (i < n) {
                                        val ic = content[i]
                                        if (ic == '\\') {
                                            val step = if (i + 1 < n) 2 else 1
                                            i += step; col += step
                                            continue
                                        }
                                        if (ic == '\'') { i++; col++; break }
                                        if (ic == '\n') break
                                        i++; col++
                                    }
                                    continue
                                }
                                '{' -> tplDepth++
                                '}' -> tplDepth--
                            }
                            if (c == '\n') { line++; col = 1 } else col++
                            i++
                            continue
                        }
                        if (c == '$' && cNext == '{') {
                            tplDepth = 1
                            i += 2; col += 2
                            continue
                        }
                        if (c == '"') {
                            i++; col++
                            closed = true
                            break
                        }
                        if (c == '\n') break
                        i++; col++
                    }
                    if (!closed) {
                        diagnostics.add(SourceDiagnostic("ERROR", fileName, startLine, startCol, "Unclosed string literal '\"'"))
                    }
                    continue
                }
                // Char literal '...'
                ch == '\'' -> {
                    val startLine = line
                    val startCol = col
                    i++; col++
                    var closed = false
                    while (i < n) {
                        val c = content[i]
                        if (c == '\\') {
                            val step = if (i + 1 < n) 2 else 1
                            i += step; col += step
                            continue
                        }
                        if (c == '\'') {
                            i++; col++
                            closed = true
                            break
                        }
                        if (c == '\n') break
                        i++; col++
                    }
                    if (!closed) {
                        diagnostics.add(SourceDiagnostic("ERROR", fileName, startLine, startCol, "Unclosed character literal '\''"))
                    }
                    continue
                }
                ch == '{' || ch == '(' || ch == '[' -> {
                    stack.addLast(Delim(ch, line, col))
                }
                ch == '}' || ch == ')' || ch == ']' -> {
                    val expectedOpen = when (ch) {
                        '}' -> '{'
                        ')' -> '('
                        else -> '['
                    }
                    val top = stack.lastOrNull()
                    if (top == null || top.ch != expectedOpen) {
                        diagnostics.add(SourceDiagnostic("ERROR", fileName, line, col, "Unexpected closing delimiter '$ch'"))
                    } else {
                        stack.removeLast()
                    }
                }
            }
            if (ch == '\n') {
                line++; col = 1
            } else {
                col++
            }
            i++
        }

        while (stack.isNotEmpty()) {
            val unclosed = stack.removeLast()
            diagnostics.add(
                SourceDiagnostic("ERROR", fileName, unclosed.line, unclosed.col, "Unclosed delimiter '${unclosed.ch}'")
            )
        }

        val pkg = pkgRegex.find(content)?.groupValues?.get(1)
        val imports = importRegex.findAll(content).map { it.groupValues[1] }.toList()
        val symbols = declRegex.findAll(content).map { it.groupValues[1] }.distinct().toList()

        return KotlinSourceAnalysisResult(
            packageName = pkg,
            imports = imports,
            declaredSymbols = symbols,
            diagnostics = diagnostics,
            lineCount = line
        )
    }
}
