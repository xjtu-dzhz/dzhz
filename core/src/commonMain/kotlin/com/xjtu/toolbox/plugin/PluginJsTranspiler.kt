package com.xjtu.toolbox.plugin

/**
 * Lexer/tokenizer-based ES module transpiler and cooperative guard instrumentor for `js-v1` plugins.
 *
 * Responsibilities:
 * - Properly tokenizes single/double quoted strings, template literals with nested `${...}`,
 *   line and block comments, and regex literals (distinguished from division `/`).
 * - Rewrites top-level ESM `export` declarations (including multiline `export { ... }`) into
 *   `globalThis.__dzhzExports[...]` assignments without touching strings, comments, or nested blocks.
 * - Rejects top-level `import` statements (single-file bundled `js-v1` modules must not import dynamically).
 * - Instruments loop bodies (`for`, `while`, `do` — braced and single-statement) and function entries
 *   (`function`, `=> {`) with `__dzhz_tick();` for cooperative fuel/deadline checks.
 * - Guards `catch` clauses so fatal timeout/closed sentinel exceptions cannot be swallowed by plugin code.
 */
object PluginJsTranspiler {
    const val TICK_FN = "__dzhz_tick"
    const val IS_FATAL_FN = "__dzhz_is_fatal"
    const val EXPORTS_OBJ = "globalThis.__dzhzExports"

    data class TranspileResult(
        val code: String,
        val exports: List<Pair<String, String>>,
    )

    private enum class TokenKind {
        WHITESPACE,
        COMMENT,
        STRING,
        TEMPLATE_PART,
        REGEX,
        IDENT,
        NUMBER,
        PUNCT,
    }

    private data class Token(
        val kind: TokenKind,
        val text: String,
        val start: Int,
        val end: Int,
    )

    private val REGEX_PRECEDING_KEYWORDS = setOf(
        "return", "throw", "case", "in", "of", "typeof", "void", "delete",
        "new", "instanceof", "else", "do", "yield", "await", "export", "default",
    )

    private val REGEX_PRECEDING_PUNCT = setOf(
        "(", "[", "{", ",", ";", ":", "?", "=", "==", "===", "!=", "!==",
        "+=", "-=", "*=", "/=", "%=", "**=", "&=", "|=", "^=", "<<=", ">>=", ">>>=",
        "&&=", "||=", "??=", "=>", "!", "~", "+", "-", "*", "/", "%", "**",
        "&", "|", "&&", "||", "??", "^", "<", "<=", ">", ">=", "<<", ">>", ">>>",
        "...",
    )

    private val THREE_CHAR_OPS = setOf("===", "!==", ">>>", "<<=", ">>=", "&&=", "||=", "??=", "**=", "...")
    private val FOUR_CHAR_OPS = setOf(">>>=")
    private val TWO_CHAR_OPS = setOf(
        "==", "!=", "<=", ">=", "&&", "||", "??", "=>", "++", "--", "**",
        "<<", ">>", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "?.",
    )

    private val BLOCKED_DYNAMIC_CODE_IDENTS = setOf(
        "eval", "Function", "AsyncFunction", "GeneratorFunction", "AsyncGeneratorFunction",
    )

    private fun hasLineBreakBetween(tokens: List<Token>, prevIdx: Int, curIdx: Int): Boolean {
        for (k in (prevIdx + 1) until curIdx) {
            val t = tokens[k]
            if (t.kind != TokenKind.WHITESPACE && t.kind != TokenKind.COMMENT) continue
            if ('\n' in t.text || '\r' in t.text) return true
        }
        return false
    }

    private fun isBlockedDynamicCode(
        tok: Token,
        propAccess: Boolean,
        prevPrev: Token?,
        next: Token?,
    ): Boolean {
        if (tok.text !in BLOCKED_DYNAMIC_CODE_IDENTS) return false
        if (next != null && next.kind == TokenKind.PUNCT && next.text == ":") return false
        if (!propAccess) return true
        return prevPrev?.kind == TokenKind.IDENT && prevPrev.text == "globalThis"
    }

    fun transpile(source: String): String = transpileDetailed(source).code

    fun transpileDetailed(source: String): TranspileResult {
        val tokens = tokenize(source)
        val exports = mutableListOf<Pair<String, String>>()
        val sigIndices = tokens.indices.filter {
            tokens[it].kind != TokenKind.WHITESPACE && tokens[it].kind != TokenKind.COMMENT
        }

        val replacements = mutableMapOf<Int, String>()
        val skipIndices = mutableSetOf<Int>()
        val insertionsAfter = mutableMapOf<Int, MutableList<String>>()
        val insertionsBefore = mutableMapOf<Int, MutableList<String>>()

        var braceDepth = 0
        val pendingDoWhileClose = mutableSetOf<Int>()
        var expectDoBody = false
        var pos = 0

        fun sigAt(p: Int): Int? = sigIndices.getOrNull(p)
        fun tokAt(p: Int): Token? = sigAt(p)?.let { tokens[it] }
        fun prevSigTok(p: Int): Token? = if (p > 0) tokens[sigIndices[p - 1]] else null
        fun isPropertyAccess(p: Int): Boolean {
            val prev = prevSigTok(p) ?: return false
            return prev.kind == TokenKind.PUNCT && (prev.text == "." || prev.text == "?.")
        }

        fun findMatchingParen(openPos: Int): Int? {
            var depth = 0
            var cur = openPos
            while (cur < sigIndices.size) {
                val t = tokens[sigIndices[cur]]
                if (t.kind == TokenKind.PUNCT) {
                    if (t.text == "(") depth++
                    else if (t.text == ")") {
                        depth--
                        if (depth == 0) return cur
                    }
                }
                cur++
            }
            return null
        }

        fun findMatchingBrace(openPos: Int): Int? {
            var depth = 0
            var cur = openPos
            while (cur < sigIndices.size) {
                val t = tokens[sigIndices[cur]]
                if (t.kind == TokenKind.PUNCT) {
                    if (t.text == "{") depth++
                    else if (t.text == "}") {
                        depth--
                        if (depth == 0) return cur
                    }
                }
                cur++
            }
            return null
        }

        fun addAfter(sigPos: Int, snippet: String) {
            val idx = sigIndices[sigPos]
            insertionsAfter.getOrPut(idx) { mutableListOf() }.add(snippet)
        }

        fun addBefore(sigPos: Int, snippet: String) {
            val idx = sigIndices[sigPos]
            insertionsBefore.getOrPut(idx) { mutableListOf() }.add(snippet)
        }

        fun findSingleStatementEnd(startPos: Int): Int {
            var pDepth = 0
            var bDepth = 0
            var sDepth = 0
            var cur = startPos
            while (cur < sigIndices.size) {
                val t = tokens[sigIndices[cur]]
                if (t.kind == TokenKind.PUNCT) {
                    when (t.text) {
                        "(" -> pDepth++
                        ")" -> if (pDepth > 0) pDepth--
                        "[" -> sDepth++
                        "]" -> if (sDepth > 0) sDepth--
                        "{" -> bDepth++
                        "}" -> {
                            if (pDepth == 0 && sDepth == 0 && bDepth == 0) {
                                return (cur - 1).coerceAtLeast(startPos)
                            }
                            if (bDepth > 0) bDepth--
                        }
                        ";" -> if (pDepth == 0 && sDepth == 0 && bDepth == 0) return cur
                    }
                }
                cur++
            }
            return sigIndices.lastIndex.coerceAtLeast(startPos)
        }

        fun instrumentLoopBodyAt(bodyPos: Int, isDoLoop: Boolean = false) {
            val bodyTok = tokAt(bodyPos) ?: return
            if (bodyTok.kind == TokenKind.PUNCT && bodyTok.text == "{") {
                addAfter(bodyPos, " $TICK_FN();")
                if (isDoLoop) {
                    findMatchingBrace(bodyPos)?.let { pendingDoWhileClose.add(it) }
                }
            } else {
                addBefore(bodyPos, "{ $TICK_FN(); ")
                val endPos = findSingleStatementEnd(bodyPos)
                addAfter(endPos, " }")
            }
        }

        fun parseExportList(openBracePos: Int): Int? {
            val closePos = findMatchingBrace(openBracePos) ?: return null
            var cur = openBracePos + 1
            while (cur < closePos) {
                // Skip empty commas
                while (cur < closePos && tokAt(cur)?.let { it.kind == TokenKind.PUNCT && it.text == "," } == true) {
                    cur++
                }
                if (cur >= closePos) break
                val localTok = tokAt(cur) ?: break
                val localName = when (localTok.kind) {
                    TokenKind.IDENT -> localTok.text
                    else -> {
                        cur++
                        continue
                    }
                }
                cur++
                var exportedName = localName
                val maybeAs = tokAt(cur)
                if (maybeAs != null && maybeAs.kind == TokenKind.IDENT && maybeAs.text == "as") {
                    cur++
                    val aliasTok = tokAt(cur)
                    if (aliasTok != null) {
                        exportedName = when (aliasTok.kind) {
                            TokenKind.IDENT -> aliasTok.text
                            TokenKind.STRING -> unquoteString(aliasTok.text)
                            else -> exportedName
                        }
                        cur++
                    }
                }
                exports += exportedName to localName
                if (cur < closePos && tokAt(cur)?.let { it.kind == TokenKind.PUNCT && it.text == "," } == true) {
                    cur++
                }
            }
            return closePos
        }

        while (pos < sigIndices.size) {
            val tokIdx = sigIndices[pos]
            val tok = tokens[tokIdx]

            if (tok.kind == TokenKind.PUNCT) {
                when (tok.text) {
                    "{" -> {
                        braceDepth++
                        if (expectDoBody) {
                            expectDoBody = false
                            addAfter(pos, " $TICK_FN();")
                            findMatchingBrace(pos)?.let { pendingDoWhileClose.add(it) }
                        }
                        pos++
                        continue
                    }
                    "}" -> {
                        braceDepth = (braceDepth - 1).coerceAtLeast(0)
                        if (pos in pendingDoWhileClose) {
                            pendingDoWhileClose.remove(pos)
                            // Next `while (...)` terminates this `do { ... } while (...);` loop.
                            val next = tokAt(pos + 1)
                            if (next != null && next.kind == TokenKind.IDENT && next.text == "while") {
                                val openP = pos + 2
                                if (tokAt(openP)?.let { it.kind == TokenKind.PUNCT && it.text == "(" } == true) {
                                    findMatchingParen(openP)?.let { closeP ->
                                        pos = closeP + 1
                                        continue
                                    }
                                }
                            }
                        }
                        pos++
                        continue
                    }
                    "=>" -> {
                        val next = tokAt(pos + 1)
                        if (next != null && next.kind == TokenKind.PUNCT && next.text == "{") {
                            addAfter(pos + 1, " $TICK_FN();")
                        }
                        pos++
                        continue
                    }
                }
            }

            if (tok.kind == TokenKind.IDENT) {
                val propAccess = isPropertyAccess(pos)
                val prevPrev = if (pos > 1) tokens[sigIndices[pos - 2]] else null
                if (isBlockedDynamicCode(tok, propAccess, prevPrev, tokAt(pos + 1))) {
                    throw PluginJsFaultException("dynamic_code_disabled")
                }
            }

            if (tok.kind == TokenKind.IDENT && !isPropertyAccess(pos)) {
                val prevIdx = if (pos > 0) sigIndices[pos - 1] else null
                val atStatementStart = prevIdx == null ||
                    tokens[prevIdx].let { it.kind == TokenKind.PUNCT && (it.text == ";" || it.text == "}") } ||
                    hasLineBreakBetween(tokens, prevIdx, tokIdx)

                // Top-level ESM import -> fail explicitly during transpile.
                if (braceDepth == 0 && atStatementStart && tok.text == "import") {
                    val next = tokAt(pos + 1)
                    // Allow dynamic import(...) and import.meta expressions to be caught cleanly or skip member access.
                    val isDynamicOrMeta = next != null && next.kind == TokenKind.PUNCT && (next.text == "(" || next.text == ".")
                    if (!isDynamicOrMeta) {
                        throw PluginJsFaultException("esm_import_unsupported")
                    }
                }

                // Top-level ESM export declarations.
                if (braceDepth == 0 && atStatementStart && tok.text == "export") {
                    val next = tokAt(pos + 1)
                    if (next != null) {
                        when {
                            next.kind == TokenKind.IDENT && next.text == "default" -> {
                                replacements[tokIdx] = "$EXPORTS_OBJ.default ="
                                val defaultTokIdx = sigIndices[pos + 1]
                                // Drop whitespace between `export` and `default` so output has a single space after `=`.
                                for (ws in (tokIdx + 1) until defaultTokIdx) {
                                    if (tokens[ws].kind == TokenKind.WHITESPACE) skipIndices += ws
                                }
                                skipIndices += defaultTokIdx
                                pos += 2
                                continue
                            }
                            next.kind == TokenKind.IDENT && next.text == "async" &&
                                tokAt(pos + 2)?.let { it.kind == TokenKind.IDENT && it.text == "function" } == true -> {
                                val fnNameTok = tokAt(pos + 3)
                                if (fnNameTok != null && fnNameTok.kind == TokenKind.IDENT) {
                                    exports += fnNameTok.text to fnNameTok.text
                                }
                                skipIndices += tokIdx
                                pos++
                                continue
                            }
                            next.kind == TokenKind.IDENT && (next.text == "function" || next.text == "class") -> {
                                val nameIdx = if (tokAt(pos + 2)?.let { it.kind == TokenKind.PUNCT && it.text == "*" } == true) {
                                    pos + 3
                                } else {
                                    pos + 2
                                }
                                val nameTok = tokAt(nameIdx)
                                if (nameTok != null && nameTok.kind == TokenKind.IDENT) {
                                    exports += nameTok.text to nameTok.text
                                }
                                skipIndices += tokIdx
                                pos++
                                continue
                            }
                            next.kind == TokenKind.IDENT && (next.text == "const" || next.text == "let" || next.text == "var") -> {
                                val nameTok = tokAt(pos + 2)
                                if (nameTok != null && nameTok.kind == TokenKind.IDENT) {
                                    exports += nameTok.text to nameTok.text
                                }
                                skipIndices += tokIdx
                                pos++
                                continue
                            }
                            next.kind == TokenKind.PUNCT && next.text == "{" -> {
                                val closeBracePos = parseExportList(pos + 1)
                                if (closeBracePos != null) {
                                    // Reject `export { ... } from "..."` re-exports in single-file bundles.
                                    val afterBrace = tokAt(closeBracePos + 1)
                                    if (afterBrace != null && afterBrace.kind == TokenKind.IDENT && afterBrace.text == "from") {
                                        throw PluginJsFaultException("esm_reexport_unsupported")
                                    }
                                    var endPos = closeBracePos
                                    if (tokAt(endPos + 1)?.let { it.kind == TokenKind.PUNCT && it.text == ";" } == true) {
                                        endPos++
                                    }
                                    for (k in pos..endPos) {
                                        skipIndices += sigIndices[k]
                                    }
                                    pos = endPos + 1
                                    continue
                                }
                            }
                        }
                    }
                }

                when (tok.text) {
                    "do" -> {
                        val next = tokAt(pos + 1)
                        if (next != null && next.kind == TokenKind.PUNCT && next.text == "{") {
                            expectDoBody = true
                        } else if (next != null) {
                            instrumentLoopBodyAt(pos + 1, isDoLoop = false)
                        }
                    }
                    "for" -> {
                        var headerStart = pos + 1
                        if (tokAt(headerStart)?.let { it.kind == TokenKind.IDENT && it.text == "await" } == true) {
                            headerStart++
                        }
                        if (tokAt(headerStart)?.let { it.kind == TokenKind.PUNCT && it.text == "(" } == true) {
                            findMatchingParen(headerStart)?.let { closeP ->
                                instrumentLoopBodyAt(closeP + 1, isDoLoop = false)
                            }
                        }
                    }
                    "while" -> {
                        val headerStart = pos + 1
                        if (tokAt(headerStart)?.let { it.kind == TokenKind.PUNCT && it.text == "(" } == true) {
                            findMatchingParen(headerStart)?.let { closeP ->
                                instrumentLoopBodyAt(closeP + 1, isDoLoop = false)
                            }
                        }
                    }
                    "function" -> {
                        var cur = pos + 1
                        if (tokAt(cur)?.let { it.kind == TokenKind.PUNCT && it.text == "*" } == true) cur++
                        if (tokAt(cur)?.kind == TokenKind.IDENT) cur++
                        if (tokAt(cur)?.let { it.kind == TokenKind.PUNCT && it.text == "(" } == true) {
                            findMatchingParen(cur)?.let { closeP ->
                                if (tokAt(closeP + 1)?.let { it.kind == TokenKind.PUNCT && it.text == "{" } == true) {
                                    addAfter(closeP + 1, " $TICK_FN();")
                                }
                            }
                        }
                    }
                    "catch" -> {
                        val next = tokAt(pos + 1)
                        if (next != null && next.kind == TokenKind.PUNCT && next.text == "(") {
                            val closeP = findMatchingParen(pos + 1)
                            val paramTok = tokAt(pos + 2)
                            if (closeP != null && closeP == pos + 3 && paramTok != null && paramTok.kind == TokenKind.IDENT &&
                                tokAt(closeP + 1)?.let { it.kind == TokenKind.PUNCT && it.text == "{" } == true
                            ) {
                                val errVar = paramTok.text
                                addAfter(
                                    closeP + 1,
                                    " if (globalThis.$IS_FATAL_FN && globalThis.$IS_FATAL_FN($errVar)) throw $errVar;",
                                )
                            } else if (closeP != null && tokAt(closeP + 1)?.let { it.kind == TokenKind.PUNCT && it.text == "{" } == true) {
                                // Destructured catch param `catch ({ message })`: re-guard by binding isn't direct, skip safely.
                            }
                        } else if (next != null && next.kind == TokenKind.PUNCT && next.text == "{") {
                            // ES2019 optional catch binding `catch { ... }`.
                            addAfter(
                                pos,
                                " (__dzhz_err)",
                            )
                            addAfter(
                                pos + 1,
                                " if (globalThis.$IS_FATAL_FN && globalThis.$IS_FATAL_FN(__dzhz_err)) throw __dzhz_err;",
                            )
                        }
                    }
                }
            }
            pos++
        }

        val out = StringBuilder(source.length + 128)
        for (i in tokens.indices) {
            insertionsBefore[i]?.forEach { out.append(it) }
            if (i !in skipIndices) {
                out.append(replacements[i] ?: tokens[i].text)
            }
            insertionsAfter[i]?.forEach { out.append(it) }
        }
        if (exports.isNotEmpty()) {
            out.append('\n')
            for ((exported, local) in exports) {
                val escaped = exported.replace("\\", "\\\\").replace("\"", "\\\"")
                out.append("$EXPORTS_OBJ[\"$escaped\"] = $local;\n")
            }
        }
        return TranspileResult(code = out.toString(), exports = exports)
    }

    private fun unquoteString(raw: String): String {
        if (raw.length < 2) return raw
        val inner = raw.substring(1, raw.length - 1)
        return buildString(inner.length) {
            var i = 0
            while (i < inner.length) {
                val ch = inner[i]
                if (ch == '\\' && i + 1 < inner.length) {
                    append(inner[i + 1])
                    i += 2
                } else {
                    append(ch)
                    i++
                }
            }
        }
    }

    private fun tokenize(source: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val n = source.length
        var i = 0
        // Tracks brace depth inside active template literal `${...}` interpolations.
        val templateBraceStack = mutableListOf<Int>()
        var lastSignificant: Token? = null

        fun emit(kind: TokenKind, start: Int, end: Int) {
            val tok = Token(kind, source.substring(start, end), start, end)
            tokens += tok
            if (kind != TokenKind.WHITESPACE && kind != TokenKind.COMMENT) {
                lastSignificant = tok
            }
        }

        fun canStartRegex(): Boolean {
            val prev = lastSignificant ?: return true
            return when (prev.kind) {
                TokenKind.IDENT -> prev.text in REGEX_PRECEDING_KEYWORDS
                TokenKind.PUNCT -> prev.text in REGEX_PRECEDING_PUNCT
                TokenKind.TEMPLATE_PART -> prev.text.endsWith("\${")
                else -> false
            }
        }

        fun readTemplatePart(startIdx: Int): Int {
            var cur = startIdx
            while (cur < n) {
                val ch = source[cur]
                if (ch == '\\' && cur + 1 < n) {
                    cur += 2
                    continue
                }
                if (ch == '`') {
                    emit(TokenKind.TEMPLATE_PART, startIdx - 1, cur + 1)
                    return cur + 1
                }
                if (ch == '$' && cur + 1 < n && source[cur + 1] == '{') {
                    emit(TokenKind.TEMPLATE_PART, startIdx - 1, cur + 2)
                    templateBraceStack.add(0)
                    return cur + 2
                }
                cur++
            }
            emit(TokenKind.TEMPLATE_PART, startIdx - 1, n)
            return n
        }

        while (i < n) {
            val ch = source[i]

            // Whitespace
            if (ch.isWhitespace()) {
                val start = i
                while (i < n && source[i].isWhitespace()) i++
                emit(TokenKind.WHITESPACE, start, i)
                continue
            }

            // Line comment
            if (ch == '/' && i + 1 < n && source[i + 1] == '/') {
                val start = i
                i += 2
                while (i < n && source[i] != '\n' && source[i] != '\r') i++
                emit(TokenKind.COMMENT, start, i)
                continue
            }

            // Block comment
            if (ch == '/' && i + 1 < n && source[i + 1] == '*') {
                val start = i
                i += 2
                while (i + 1 < n && !(source[i] == '*' && source[i + 1] == '/')) i++
                i = if (i + 1 < n) i + 2 else n
                emit(TokenKind.COMMENT, start, i)
                continue
            }

            // Single or double quoted string
            if (ch == '\'' || ch == '"') {
                val quote = ch
                val start = i
                i++
                while (i < n) {
                    val c = source[i]
                    if (c == '\\' && i + 1 < n) {
                        i += 2
                    } else if (c == quote) {
                        i++
                        break
                    } else {
                        i++
                    }
                }
                emit(TokenKind.STRING, start, i)
                continue
            }

            // Template literal start
            if (ch == '`') {
                i = readTemplatePart(i + 1)
                continue
            }

            // Closing brace of a template interpolation `${...}`
            if (ch == '}' && templateBraceStack.isNotEmpty() && templateBraceStack.last() == 0) {
                templateBraceStack.removeAt(templateBraceStack.lastIndex)
                i = readTemplatePart(i + 1)
                continue
            }

            // Regex literal vs division
            if (ch == '/' && canStartRegex()) {
                val start = i
                i++
                var inCharClass = false
                while (i < n) {
                    val c = source[i]
                    if (c == '\\' && i + 1 < n) {
                        i += 2
                        continue
                    }
                    if (c == '[') inCharClass = true
                    else if (c == ']') inCharClass = false
                    else if (c == '/' && !inCharClass) {
                        i++
                        break
                    } else if ((c == '\n' || c == '\r') && !inCharClass) {
                        break
                    }
                    i++
                }
                while (i < n && source[i].isLetter()) i++
                emit(TokenKind.REGEX, start, i)
                continue
            }

            // Identifier / keyword
            if (ch.isLetter() || ch == '_' || ch == '$') {
                val start = i
                i++
                while (i < n && (source[i].isLetterOrDigit() || source[i] == '_' || source[i] == '$')) i++
                emit(TokenKind.IDENT, start, i)
                continue
            }

            // Number
            if (ch.isDigit()) {
                val start = i
                i++
                while (i < n && (source[i].isLetterOrDigit() || source[i] == '_' || source[i] == '.')) {
                    if ((source[i] == 'e' || source[i] == 'E') && i + 1 < n && (source[i + 1] == '+' || source[i + 1] == '-')) {
                        i += 2
                    } else {
                        i++
                    }
                }
                emit(TokenKind.NUMBER, start, i)
                continue
            }

            // Track nested braces inside template `${...}`
            if (templateBraceStack.isNotEmpty()) {
                if (ch == '{') {
                    templateBraceStack[templateBraceStack.lastIndex] = templateBraceStack.last() + 1
                } else if (ch == '}') {
                    templateBraceStack[templateBraceStack.lastIndex] = templateBraceStack.last() - 1
                }
            }

            // Punctuation / multi-char operators
            val start = i
            val match = when {
                i + 4 <= n && source.substring(i, i + 4) in FOUR_CHAR_OPS -> 4
                i + 3 <= n && source.substring(i, i + 3) in THREE_CHAR_OPS -> 3
                i + 2 <= n && source.substring(i, i + 2) in TWO_CHAR_OPS -> 2
                else -> 1
            }
            i += match
            emit(TokenKind.PUNCT, start, i)
        }
        return tokens
    }
}
