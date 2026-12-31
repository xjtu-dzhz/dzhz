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

    private val CONTROL_HEAD_KEYWORDS = setOf("if", "while", "for")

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

    private class TranspileState(
        val tokens: List<Token>,
        val sigIndices: List<Int>,
    ) {
        val exports = mutableListOf<Pair<String, String>>()
        val replacements = mutableMapOf<Int, String>()
        val skipIndices = mutableSetOf<Int>()
        val insertionsAfter = mutableMapOf<Int, MutableList<String>>()
        val insertionsBefore = mutableMapOf<Int, MutableList<String>>()
        val pendingDoWhileClose = mutableSetOf<Int>()
        var braceDepth = 0
        var expectDoBody = false
        var pos = 0

        fun sigAt(p: Int): Int? = sigIndices.getOrNull(p)
        fun tokAt(p: Int): Token? = sigAt(p)?.let { tokens[it] }
        fun isPunct(p: Int, text: String): Boolean = tokAt(p)?.let { it.kind == TokenKind.PUNCT && it.text == text } == true
        fun isIdent(p: Int, text: String): Boolean = tokAt(p)?.let { it.kind == TokenKind.IDENT && it.text == text } == true
        fun isPropertyAccess(p: Int): Boolean = isPunct(p - 1, ".") || isPunct(p - 1, "?.")

        fun addAfter(sigPos: Int, snippet: String) {
            insertionsAfter.getOrPut(sigIndices[sigPos]) { mutableListOf() }.add(snippet)
        }

        fun addBefore(sigPos: Int, snippet: String) {
            insertionsBefore.getOrPut(sigIndices[sigPos]) { mutableListOf() }.add(snippet)
        }
    }

    private class Lexer(val source: String) {
        val n = source.length
        val tokens = mutableListOf<Token>()
        val templateBraceStack = mutableListOf<Int>()
        private var lastSignificant: Token? = null
        private val controlHeads = ArrayDeque<Boolean>()
        private var pendingControlHead = false
        private var closedControlHead = false
        var i = 0

        fun emit(kind: TokenKind, start: Int, end: Int) {
            val tok = Token(kind, source.substring(start, end), start, end)
            tokens += tok
            if (kind == TokenKind.WHITESPACE || kind == TokenKind.COMMENT) return
            // A statement can start after a control head, but not after a call or grouped expression.
            closedControlHead = kind == TokenKind.PUNCT && tok.text == ")" &&
                controlHeads.removeLastOrNull() == true
            if (kind == TokenKind.PUNCT && tok.text == "(") controlHeads.addLast(pendingControlHead)
            pendingControlHead = kind == TokenKind.IDENT && tok.text in CONTROL_HEAD_KEYWORDS &&
                lastSignificant?.text != "." && lastSignificant?.text != "?."
            lastSignificant = tok
        }

        fun canStartRegex(): Boolean {
            val prev = lastSignificant ?: return true
            return when (prev.kind) {
                TokenKind.IDENT -> prev.text in REGEX_PRECEDING_KEYWORDS
                TokenKind.PUNCT -> closedControlHead || prev.text in REGEX_PRECEDING_PUNCT
                TokenKind.TEMPLATE_PART -> prev.text.endsWith("\${")
                else -> false
            }
        }
    }

    private fun hasLineBreakBetween(tokens: List<Token>, prevIdx: Int, curIdx: Int): Boolean {
        for (k in prevIdx + 1 until curIdx) {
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
        val sigIndices = tokens.indices.filter {
            tokens[it].kind != TokenKind.WHITESPACE && tokens[it].kind != TokenKind.COMMENT
        }
        val state = TranspileState(tokens, sigIndices)
        while (state.pos < state.sigIndices.size) {
            processToken(state)
        }
        return renderTranspiled(source, state)
    }

    private fun processToken(state: TranspileState) {
        val tok = state.tokens[state.sigIndices[state.pos]]
        if (tok.kind == TokenKind.PUNCT && handlePunct(state, tok)) return
        if (tok.kind == TokenKind.IDENT) {
            handleIdent(state, tok)
            return
        }
        state.pos++
    }

    private fun handlePunct(state: TranspileState, tok: Token): Boolean {
        when (tok.text) {
            "{" -> handleOpenBrace(state)
            "}" -> handleCloseBrace(state)
            "=>" -> handleArrow(state)
            else -> return false
        }
        return true
    }

    private fun handleOpenBrace(state: TranspileState) {
        state.braceDepth++
        if (state.expectDoBody) {
            state.expectDoBody = false
            state.addAfter(state.pos, " $TICK_FN();")
            findMatchingDelimiter(state, state.pos, "{", "}")?.let { state.pendingDoWhileClose.add(it) }
        }
        state.pos++
    }

    private fun handleCloseBrace(state: TranspileState) {
        state.braceDepth = (state.braceDepth - 1).coerceAtLeast(0)
        if (state.pos in state.pendingDoWhileClose) {
            state.pendingDoWhileClose.remove(state.pos)
            if (skipDoWhileCondition(state)) return
        }
        state.pos++
    }

    // Skip `while (...)` terminating a `do { ... } while (...);` loop so it is not instrumented as a standalone loop.
    private fun skipDoWhileCondition(state: TranspileState): Boolean {
        if (!state.isIdent(state.pos + 1, "while")) return false
        val openP = state.pos + 2
        if (!state.isPunct(openP, "(")) return false
        val closeP = findMatchingDelimiter(state, openP, "(", ")") ?: return false
        state.pos = closeP + 1
        return true
    }

    private fun handleArrow(state: TranspileState) {
        if (state.isPunct(state.pos + 1, "{")) {
            state.addAfter(state.pos + 1, " $TICK_FN();")
        }
        state.pos++
    }

    private fun handleIdent(state: TranspileState, tok: Token) {
        val propAccess = state.isPropertyAccess(state.pos)
        val prevPrev = if (state.pos > 1) state.tokens[state.sigIndices[state.pos - 2]] else null
        if (isBlockedDynamicCode(tok, propAccess, prevPrev, state.tokAt(state.pos + 1))) {
            throw PluginJsFaultException("dynamic_code_disabled")
        }
        if (propAccess) {
            state.pos++
            return
        }
        if (state.braceDepth == 0 && isAtStatementStart(state) && handleTopLevelKeyword(state, tok)) {
            return
        }
        handleControlOrFunctionKeyword(state, tok)
        state.pos++
    }

    private fun isAtStatementStart(state: TranspileState): Boolean {
        if (state.pos == 0) return true
        val prevIdx = state.sigIndices[state.pos - 1]
        val prev = state.tokens[prevIdx]
        if (prev.kind == TokenKind.PUNCT && (prev.text == ";" || prev.text == "}")) return true
        return hasLineBreakBetween(state.tokens, prevIdx, state.sigIndices[state.pos])
    }

    private fun handleTopLevelKeyword(state: TranspileState, tok: Token): Boolean = when (tok.text) {
        "import" -> {
            validateTopLevelImport(state)
            false
        }
        "export" -> handleExport(state)
        else -> false
    }

    private fun validateTopLevelImport(state: TranspileState) {
        // Allow dynamic import(...) and import.meta expressions to pass transpilation.
        if (state.isPunct(state.pos + 1, "(") || state.isPunct(state.pos + 1, ".")) return
        throw PluginJsFaultException("esm_import_unsupported")
    }

    private fun handleExport(state: TranspileState): Boolean {
        val next = state.tokAt(state.pos + 1) ?: return false
        return when (next.kind) {
            TokenKind.IDENT -> handleIdentExport(state, next.text)
            TokenKind.PUNCT -> if (next.text == "{") rewriteExportList(state) else false
            else -> false
        }
    }

    private fun handleIdentExport(state: TranspileState, keyword: String): Boolean = when (keyword) {
        "default" -> rewriteDefaultExport(state)
        "async" -> if (state.isIdent(state.pos + 2, "function")) exportNamedDecl(state, state.pos + 3) else false
        "function", "class" -> exportFunctionOrClass(state)
        "const", "let", "var" -> exportNamedDecl(state, state.pos + 2)
        else -> false
    }

    private fun rewriteDefaultExport(state: TranspileState): Boolean {
        val tokIdx = state.sigIndices[state.pos]
        val defaultTokIdx = state.sigIndices[state.pos + 1]
        state.replacements[tokIdx] = "$EXPORTS_OBJ.default ="
        // Drop whitespace between `export` and `default` so output has a single space after `=`.
        for (ws in tokIdx + 1 until defaultTokIdx) {
            if (state.tokens[ws].kind == TokenKind.WHITESPACE) state.skipIndices += ws
        }
        state.skipIndices += defaultTokIdx
        state.pos += 2
        return true
    }

    private fun exportFunctionOrClass(state: TranspileState): Boolean {
        val nameIdx = if (state.isPunct(state.pos + 2, "*")) state.pos + 3 else state.pos + 2
        return exportNamedDecl(state, nameIdx)
    }

    private fun exportNamedDecl(state: TranspileState, namePos: Int): Boolean {
        val nameTok = state.tokAt(namePos)
        if (nameTok != null && nameTok.kind == TokenKind.IDENT) {
            state.exports += nameTok.text to nameTok.text
        }
        state.skipIndices += state.sigIndices[state.pos]
        state.pos++
        return true
    }

    private fun rewriteExportList(state: TranspileState): Boolean {
        val closeBracePos = parseExportList(state, state.pos + 1) ?: return false
        // Reject `export { ... } from "..."` re-exports in single-file bundles.
        if (state.isIdent(closeBracePos + 1, "from")) {
            throw PluginJsFaultException("esm_reexport_unsupported")
        }
        val endPos = if (state.isPunct(closeBracePos + 1, ";")) closeBracePos + 1 else closeBracePos
        for (k in state.pos..endPos) {
            state.skipIndices += state.sigIndices[k]
        }
        state.pos = endPos + 1
        return true
    }

    private fun parseExportList(state: TranspileState, openBracePos: Int): Int? {
        val closePos = findMatchingDelimiter(state, openBracePos, "{", "}") ?: return null
        var cur = openBracePos + 1
        while (cur < closePos) {
            cur = skipCommas(state, cur, closePos)
            if (cur >= closePos) break
            cur = parseExportEntry(state, cur, closePos)
            if (cur < closePos && state.isPunct(cur, ",")) cur++
        }
        return closePos
    }

    private fun skipCommas(state: TranspileState, start: Int, limit: Int): Int {
        var cur = start
        while (cur < limit && state.isPunct(cur, ",")) cur++
        return cur
    }

    private fun parseExportEntry(state: TranspileState, start: Int, closePos: Int): Int {
        val localTok = state.tokAt(start) ?: return closePos
        if (localTok.kind != TokenKind.IDENT) return start + 1
        var cur = start + 1
        var exportedName = localTok.text
        if (state.isIdent(cur, "as")) {
            cur++
            val aliasTok = state.tokAt(cur)
            if (aliasTok != null) {
                exportedName = resolveExportAlias(aliasTok, exportedName)
                cur++
            }
        }
        state.exports += exportedName to localTok.text
        return cur
    }

    private fun resolveExportAlias(aliasTok: Token, fallback: String): String = when (aliasTok.kind) {
        TokenKind.IDENT -> aliasTok.text
        TokenKind.STRING -> unquoteString(aliasTok.text)
        else -> fallback
    }

    private fun handleControlOrFunctionKeyword(state: TranspileState, tok: Token) {
        when (tok.text) {
            "do" -> handleDoKeyword(state)
            "for" -> handleForKeyword(state)
            "while" -> handleWhileKeyword(state)
            "function" -> handleFunctionKeyword(state)
            "catch" -> handleCatchKeyword(state)
        }
    }

    private fun handleDoKeyword(state: TranspileState) {
        val next = state.tokAt(state.pos + 1) ?: return
        if (next.kind == TokenKind.PUNCT && next.text == "{") {
            state.expectDoBody = true
        } else {
            instrumentLoopBodyAt(state, state.pos + 1)
        }
    }

    private fun handleForKeyword(state: TranspileState) {
        var headerStart = state.pos + 1
        if (state.isIdent(headerStart, "await")) headerStart++
        if (!state.isPunct(headerStart, "(")) return
        findMatchingDelimiter(state, headerStart, "(", ")")?.let { closeP ->
            instrumentLoopBodyAt(state, closeP + 1)
        }
    }

    private fun handleWhileKeyword(state: TranspileState) {
        val headerStart = state.pos + 1
        if (!state.isPunct(headerStart, "(")) return
        findMatchingDelimiter(state, headerStart, "(", ")")?.let { closeP ->
            instrumentLoopBodyAt(state, closeP + 1)
        }
    }

    private fun handleFunctionKeyword(state: TranspileState) {
        var cur = state.pos + 1
        if (state.isPunct(cur, "*")) cur++
        if (state.tokAt(cur)?.kind == TokenKind.IDENT) cur++
        if (!state.isPunct(cur, "(")) return
        findMatchingDelimiter(state, cur, "(", ")")?.let { closeP ->
            if (state.isPunct(closeP + 1, "{")) {
                state.addAfter(closeP + 1, " $TICK_FN();")
            }
        }
    }

    private fun handleCatchKeyword(state: TranspileState) {
        if (state.isPunct(state.pos + 1, "(")) {
            guardNamedCatch(state)
        } else if (state.isPunct(state.pos + 1, "{")) {
            // ES2019 optional catch binding `catch { ... }`.
            state.addAfter(state.pos, " (__dzhz_err)")
            state.addAfter(
                state.pos + 1,
                " if (globalThis.$IS_FATAL_FN && globalThis.$IS_FATAL_FN(__dzhz_err)) throw __dzhz_err;",
            )
        }
    }

    private fun guardNamedCatch(state: TranspileState) {
        val closeP = findMatchingDelimiter(state, state.pos + 1, "(", ")") ?: return
        val paramTok = state.tokAt(state.pos + 2) ?: return
        // Destructured catch params (closeP != pos + 3) cannot be re-guarded by a single binding; skip safely.
        if (closeP != state.pos + 3 || paramTok.kind != TokenKind.IDENT) return
        if (!state.isPunct(closeP + 1, "{")) return
        val errVar = paramTok.text
        state.addAfter(
            closeP + 1,
            " if (globalThis.$IS_FATAL_FN && globalThis.$IS_FATAL_FN($errVar)) throw $errVar;",
        )
    }

    private fun findMatchingDelimiter(
        state: TranspileState,
        openPos: Int,
        openText: String,
        closeText: String,
    ): Int? {
        var depth = 0
        var cur = openPos
        while (cur < state.sigIndices.size) {
            val t = state.tokens[state.sigIndices[cur]]
            if (t.kind == TokenKind.PUNCT) {
                if (t.text == openText) depth++
                else if (t.text == closeText && --depth == 0) return cur
            }
            cur++
        }
        return null
    }

    private class StatementDepth {
        var paren = 0
        var brace = 0
        var bracket = 0

        fun isAtRoot(): Boolean = paren == 0 && brace == 0 && bracket == 0

        fun advance(text: String) {
            when (text) {
                "(" -> paren++
                ")" -> if (paren > 0) paren--
                "[" -> bracket++
                "]" -> if (bracket > 0) bracket--
                "{" -> brace++
                "}" -> if (brace > 0) brace--
            }
        }
    }

    private fun findBalancedGroupEnd(state: TranspileState, openPos: Int, open: String, close: String): Int {
        if (!state.isPunct(openPos, open)) return openPos.coerceAtMost(state.sigIndices.lastIndex.coerceAtLeast(0))
        var depth = 0
        var cur = openPos
        while (cur < state.sigIndices.size) {
            when {
                state.isPunct(cur, open) -> depth++
                state.isPunct(cur, close) -> {
                    depth--
                    if (depth == 0) return cur
                }
            }
            cur++
        }
        return state.sigIndices.lastIndex.coerceAtLeast(openPos)
    }

    private fun findSingleStatementEnd(state: TranspileState, startPos: Int): Int {
        val last = state.sigIndices.lastIndex
        if (last < 0 || startPos > last) return last.coerceAtLeast(0)
        if (state.isPunct(startPos, "{")) return findBalancedGroupEnd(state, startPos, "{", "}")
        return findIfStatementEnd(state, startPos)
            ?: findLoopStatementEnd(state, startPos)
            ?: findDoWhileStatementEnd(state, startPos)
            ?: findTryStatementEnd(state, startPos)
            ?: findSimpleStatementEnd(state, startPos, last)
    }

    private fun findIfStatementEnd(state: TranspileState, startPos: Int): Int? {
        if (!state.isIdent(startPos, "if") || !state.isPunct(startPos + 1, "(")) return null
        val condEnd = findBalancedGroupEnd(state, startPos + 1, "(", ")")
        val thenEnd = findSingleStatementEnd(state, condEnd + 1)
        return if (state.isIdent(thenEnd + 1, "else")) {
            findSingleStatementEnd(state, thenEnd + 2)
        } else {
            thenEnd
        }
    }

    private fun findLoopStatementEnd(state: TranspileState, startPos: Int): Int? {
        val isSimpleLoop = (state.isIdent(startPos, "while") || state.isIdent(startPos, "for") || state.isIdent(startPos, "with")) &&
            state.isPunct(startPos + 1, "(")
        if (isSimpleLoop) {
            val headerEnd = findBalancedGroupEnd(state, startPos + 1, "(", ")")
            return findSingleStatementEnd(state, headerEnd + 1)
        }
        val isForAwait = state.isIdent(startPos, "for") && state.isIdent(startPos + 1, "await") && state.isPunct(startPos + 2, "(")
        if (isForAwait) {
            val headerEnd = findBalancedGroupEnd(state, startPos + 2, "(", ")")
            return findSingleStatementEnd(state, headerEnd + 1)
        }
        return null
    }

    private fun findDoWhileStatementEnd(state: TranspileState, startPos: Int): Int? {
        if (!state.isIdent(startPos, "do")) return null
        val bodyEnd = findSingleStatementEnd(state, startPos + 1)
        if (!state.isIdent(bodyEnd + 1, "while") || !state.isPunct(bodyEnd + 2, "(")) return bodyEnd
        val condEnd = findBalancedGroupEnd(state, bodyEnd + 2, "(", ")")
        return if (state.isPunct(condEnd + 1, ";")) condEnd + 1 else condEnd
    }

    private fun findTryStatementEnd(state: TranspileState, startPos: Int): Int? {
        if (!state.isIdent(startPos, "try") || !state.isPunct(startPos + 1, "{")) return null
        var end = findBalancedGroupEnd(state, startPos + 1, "{", "}")
        end = advanceCatchBlockEnd(state, end)
        if (state.isIdent(end + 1, "finally") && state.isPunct(end + 2, "{")) {
            end = findBalancedGroupEnd(state, end + 2, "{", "}")
        }
        return end
    }

    private fun advanceCatchBlockEnd(state: TranspileState, tryEnd: Int): Int {
        if (!state.isIdent(tryEnd + 1, "catch")) return tryEnd
        var catchPos = tryEnd + 2
        if (state.isPunct(catchPos, "(")) {
            catchPos = findBalancedGroupEnd(state, catchPos, "(", ")") + 1
        }
        return if (state.isPunct(catchPos, "{")) findBalancedGroupEnd(state, catchPos, "{", "}") else tryEnd
    }

    private fun findSimpleStatementEnd(state: TranspileState, startPos: Int, last: Int): Int {
        val depth = StatementDepth()
        var cur = startPos
        while (cur < state.sigIndices.size) {
            val t = state.tokens[state.sigIndices[cur]]
            if (t.kind == TokenKind.PUNCT) {
                if (depth.isAtRoot() && t.text == ";") return cur
                if (depth.isAtRoot() && t.text == "}") return (cur - 1).coerceAtLeast(startPos)
                depth.advance(t.text)
            }
            cur++
        }
        return last.coerceAtLeast(startPos)
    }

    private fun instrumentLoopBodyAt(state: TranspileState, bodyPos: Int) {
        if (state.tokAt(bodyPos) == null) return
        if (state.isPunct(bodyPos, "{")) {
            state.addAfter(bodyPos, " $TICK_FN();")
            return
        }
        state.addBefore(bodyPos, "{ $TICK_FN(); ")
        state.addAfter(findSingleStatementEnd(state, bodyPos), " }")
    }

    private fun renderTranspiled(source: String, state: TranspileState): TranspileResult {
        val out = StringBuilder(source.length + 128)
        for (i in state.tokens.indices) {
            state.insertionsBefore[i]?.forEach { out.append(it) }
            if (i !in state.skipIndices) {
                out.append(state.replacements[i] ?: state.tokens[i].text)
            }
            state.insertionsAfter[i]?.forEach { out.append(it) }
        }
        if (state.exports.isNotEmpty()) {
            out.append('\n')
            for ((exported, local) in state.exports) {
                val escaped = exported.replace("\\", "\\\\").replace("\"", "\\\"")
                out.append("$EXPORTS_OBJ[\"$escaped\"] = $local;\n")
            }
        }
        return TranspileResult(code = out.toString(), exports = state.exports)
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
        val lexer = Lexer(source)
        while (lexer.i < lexer.n) {
            scanNextToken(lexer)
        }
        return lexer.tokens
    }

    private fun scanNextToken(lexer: Lexer) {
        val ch = lexer.source[lexer.i]
        if (scanTriviaOrString(lexer, ch)) return
        when {
            ch == '/' && lexer.canStartRegex() -> scanRegex(lexer)
            isIdentStart(ch) -> scanIdent(lexer)
            ch.isDigit() -> scanNumber(lexer)
            else -> scanPunct(lexer)
        }
    }

    private fun scanTriviaOrString(lexer: Lexer, ch: Char): Boolean = when {
        ch.isWhitespace() -> {
            scanWhitespace(lexer)
            true
        }
        scanComment(lexer) -> true
        ch == '\'' || ch == '"' -> {
            scanString(lexer, ch)
            true
        }
        ch == '`' -> {
            scanTemplatePart(lexer, lexer.i + 1)
            true
        }
        isClosingTemplateBrace(lexer, ch) -> {
            lexer.templateBraceStack.removeAt(lexer.templateBraceStack.lastIndex)
            scanTemplatePart(lexer, lexer.i + 1)
            true
        }
        else -> false
    }

    private fun isClosingTemplateBrace(lexer: Lexer, ch: Char): Boolean =
        ch == '}' && lexer.templateBraceStack.isNotEmpty() && lexer.templateBraceStack.last() == 0

    private fun isIdentStart(ch: Char): Boolean = ch.isLetter() || ch == '_' || ch == '$'

    private fun scanWhitespace(lexer: Lexer) {
        val start = lexer.i
        while (lexer.i < lexer.n && lexer.source[lexer.i].isWhitespace()) lexer.i++
        lexer.emit(TokenKind.WHITESPACE, start, lexer.i)
    }

    private fun scanComment(lexer: Lexer): Boolean {
        if (lexer.source[lexer.i] != '/' || lexer.i + 1 >= lexer.n) return false
        return when (lexer.source[lexer.i + 1]) {
            '/' -> {
                scanLineComment(lexer)
                true
            }
            '*' -> {
                scanBlockComment(lexer)
                true
            }
            else -> false
        }
    }

    private fun scanLineComment(lexer: Lexer) {
        val start = lexer.i
        lexer.i += 2
        while (lexer.i < lexer.n && lexer.source[lexer.i] != '\n' && lexer.source[lexer.i] != '\r') lexer.i++
        lexer.emit(TokenKind.COMMENT, start, lexer.i)
    }

    private fun scanBlockComment(lexer: Lexer) {
        val start = lexer.i
        lexer.i += 2
        while (lexer.i + 1 < lexer.n && !(lexer.source[lexer.i] == '*' && lexer.source[lexer.i + 1] == '/')) lexer.i++
        lexer.i = if (lexer.i + 1 < lexer.n) lexer.i + 2 else lexer.n
        lexer.emit(TokenKind.COMMENT, start, lexer.i)
    }

    private fun scanString(lexer: Lexer, quote: Char) {
        val start = lexer.i
        lexer.i++
        while (lexer.i < lexer.n) {
            val c = lexer.source[lexer.i]
            if (c == '\\' && lexer.i + 1 < lexer.n) {
                lexer.i += 2
            } else {
                lexer.i++
                if (c == quote) break
            }
        }
        lexer.emit(TokenKind.STRING, start, lexer.i)
    }

    private fun scanTemplatePart(lexer: Lexer, startIdx: Int) {
        var cur = startIdx
        while (cur < lexer.n) {
            val ch = lexer.source[cur]
            if (ch == '\\' && cur + 1 < lexer.n) {
                cur += 2
                continue
            }
            if (ch == '`') {
                lexer.emit(TokenKind.TEMPLATE_PART, startIdx - 1, cur + 1)
                lexer.i = cur + 1
                return
            }
            if (ch == '$' && cur + 1 < lexer.n && lexer.source[cur + 1] == '{') {
                lexer.emit(TokenKind.TEMPLATE_PART, startIdx - 1, cur + 2)
                lexer.templateBraceStack.add(0)
                lexer.i = cur + 2
                return
            }
            cur++
        }
        lexer.emit(TokenKind.TEMPLATE_PART, startIdx - 1, lexer.n)
        lexer.i = lexer.n
    }

    private fun scanRegex(lexer: Lexer) {
        val start = lexer.i
        lexer.i++
        var inCharClass = false
        while (lexer.i < lexer.n) {
            val c = lexer.source[lexer.i]
            if (c == '\\' && lexer.i + 1 < lexer.n) {
                lexer.i += 2
                continue
            }
            if (advanceRegexChar(lexer, c, inCharClass)) break
            if (c == '[') inCharClass = true
            else if (c == ']') inCharClass = false
        }
        while (lexer.i < lexer.n && lexer.source[lexer.i].isLetter()) lexer.i++
        lexer.emit(TokenKind.REGEX, start, lexer.i)
    }

    private fun advanceRegexChar(lexer: Lexer, ch: Char, inCharClass: Boolean): Boolean {
        if (!inCharClass && ch == '/') {
            lexer.i++
            return true
        }
        if (!inCharClass && (ch == '\n' || ch == '\r')) return true
        lexer.i++
        return false
    }

    private fun scanIdent(lexer: Lexer) {
        val start = lexer.i
        lexer.i++
        while (lexer.i < lexer.n && isIdentPart(lexer.source[lexer.i])) lexer.i++
        lexer.emit(TokenKind.IDENT, start, lexer.i)
    }

    private fun isIdentPart(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_' || ch == '$'

    private fun scanNumber(lexer: Lexer) {
        val start = lexer.i
        lexer.i++
        while (lexer.i < lexer.n && isNumberPart(lexer.source[lexer.i])) {
            lexer.i += if (isExponentSign(lexer.source, lexer.i)) 2 else 1
        }
        lexer.emit(TokenKind.NUMBER, start, lexer.i)
    }

    private fun isNumberPart(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_' || ch == '.'

    private fun isExponentSign(source: String, idx: Int): Boolean {
        if (idx + 1 >= source.length) return false
        val ch = source[idx]
        val next = source[idx + 1]
        return (ch == 'e' || ch == 'E') && (next == '+' || next == '-')
    }

    private fun scanPunct(lexer: Lexer) {
        val ch = lexer.source[lexer.i]
        if (lexer.templateBraceStack.isNotEmpty()) {
            val top = lexer.templateBraceStack.lastIndex
            if (ch == '{') lexer.templateBraceStack[top]++
            else if (ch == '}') lexer.templateBraceStack[top]--
        }
        val start = lexer.i
        val width = matchOperatorWidth(lexer.source, start)
        lexer.i += width
        lexer.emit(TokenKind.PUNCT, start, lexer.i)
    }

    private fun matchOperatorWidth(source: String, start: Int): Int {
        val n = source.length
        return when {
            start + 4 <= n && source.substring(start, start + 4) in FOUR_CHAR_OPS -> 4
            start + 3 <= n && source.substring(start, start + 3) in THREE_CHAR_OPS -> 3
            start + 2 <= n && source.substring(start, start + 2) in TWO_CHAR_OPS -> 2
            else -> 1
        }
    }
}
