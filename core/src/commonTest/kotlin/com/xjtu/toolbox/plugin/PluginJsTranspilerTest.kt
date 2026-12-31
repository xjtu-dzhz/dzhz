package com.xjtu.toolbox.plugin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PluginJsTranspilerTest {
    @Test
    fun ignoresExportKeywordsInsideStringsTemplatesCommentsAndRegexes() {
        val source = """
            const s1 = "export function fake1() {}";
            const s2 = 'export const fake2 = 1;';
            // export function fakeComment() {}
            /* export { fakeBlock } */
            const tpl = `before ${'$'}{(() => { const inner = "export let x = 1"; return inner; })()} export const fakeTpl = 2;`;
            const rx = /export\s+default\s+foo/gi;
            export async function render(sessionId) {
              return tpl + s1 + s2 + rx.source;
            }
        """.trimIndent()

        val result = PluginJsTranspiler.transpileDetailed(source)
        assertEquals(listOf("render" to "render"), result.exports)
        assertTrue(result.code.contains("""globalThis.__dzhzExports["render"] = render;"""))
        assertTrue(result.code.contains(""""export function fake1() {}""""))
        assertTrue(result.code.contains("""'export const fake2 = 1;'"""))
        assertTrue(result.code.contains("""// export function fakeComment() {}"""))
        assertTrue(result.code.contains("""/* export { fakeBlock } */"""))
        assertTrue(result.code.contains("""/export\s+default\s+foo/gi"""))
        assertFalse(result.code.contains("""globalThis.__dzhzExports["fake1"]"""))
        assertFalse(result.code.contains("""globalThis.__dzhzExports["fake2"]"""))
        assertFalse(result.code.contains("""globalThis.__dzhzExports["fakeBlock"]"""))
        assertFalse(result.code.contains("""globalThis.__dzhzExports["fakeTpl"]"""))
    }

    @Test
    fun rewritesMultilineExportListAndDefaultAndConst() {
        val source = """
            function helper() { return 1; }
            const value = 42;
            export {
              helper,
              value as answer,
            };
            export const version = "1.0";
            export default function main() { return helper(); }
        """.trimIndent()

        val result = PluginJsTranspiler.transpileDetailed(source)
        assertTrue(Pair("helper", "helper") in result.exports)
        assertTrue(Pair("answer", "value") in result.exports)
        assertTrue(Pair("version", "version") in result.exports)
        assertTrue(result.code.contains("""globalThis.__dzhzExports["helper"] = helper;"""))
        assertTrue(result.code.contains("""globalThis.__dzhzExports["answer"] = value;"""))
        assertTrue(result.code.contains("""globalThis.__dzhzExports["version"] = version;"""))
        assertTrue(result.code.contains("""globalThis.__dzhzExports.default = function main()"""))
    }

    @Test
    fun rejectsTopLevelImportAndReexport() {
        assertFailsWith<PluginJsFaultException> {
            PluginJsTranspiler.transpile("""
                import {
                  foo,
                  bar
                } from "./other.mjs";
                export function openPage() {}
            """.trimIndent())
        }
        assertFailsWith<PluginJsFaultException> {
            PluginJsTranspiler.transpile("""export { foo } from "./other.mjs";""")
        }
    }

    @Test
    fun instrumentsLoopsFunctionsArrowsAndGuardsCatchBlocks() {
        val source = """
            export function run() {
              for (let i = 0; i < 10; i++) {
                console.log(i);
              }
              while (cond()) singleStmt();
              do {
                step();
              } while (more());
              const fn = () => {
                try {
                  work();
                } catch (err) {
                  return null;
                }
                try {
                  work2();
                } catch {
                  return null;
                }
              };
              return fn();
            }
        """.trimIndent()

        val out = PluginJsTranspiler.transpile(source)
        // Instrumented function, for, braceless while, do, and arrow bodies.
        val tickCount = Regex("""__dzhz_tick\(\);""").findAll(out).count()
        assertEquals(5, tickCount, "Expected 5 __dzhz_tick() injections, got:\n$out")
        // Braceless while wrapped cleanly.
        assertTrue(out.contains("while (cond()) { __dzhz_tick(); singleStmt(); }"))
        // Both named and optional catch blocks guarded against swallowing fatal errors.
        assertTrue(out.contains("if (globalThis.__dzhz_is_fatal && globalThis.__dzhz_is_fatal(err)) throw err;"))
        assertTrue(out.contains("catch (__dzhz_err) { if (globalThis.__dzhz_is_fatal && globalThis.__dzhz_is_fatal(__dzhz_err)) throw __dzhz_err;"))
    }

    @Test
    fun treatsDivisionAfterIdentifiersAndNumbersAsDivisionNotRegex() {
        val source = """
            export function calc(a, b) {
              const x = a / b;
              const y = 100 / 5 / 2;
              return x + y;
            }
        """.trimIndent()

        val result = PluginJsTranspiler.transpileDetailed(source)
        assertEquals(listOf("calc" to "calc"), result.exports)
        assertTrue(result.code.contains("const x = a / b;"))
        assertTrue(result.code.contains("const y = 100 / 5 / 2;"))
    }

    @Test
    fun recognizesRegexBodiesAfterControlHeadsIncludingNestedCallsAndComments() {
        val source = """
            if (true) /eval/.test("eval");
            while /* comment */ (ready(next())) /* body */ /Function/.test(value);
            for (let n = 0; n < 2; n++) /AsyncFunction/.test(text);
        """.trimIndent()
        val out = PluginJsTranspiler.transpile(source)
        assertTrue(out.contains("""if (true) /eval/.test("eval");"""))
        assertTrue(out.contains("""{ __dzhz_tick(); /Function/.test(value); }"""))
        assertTrue(out.contains("""{ __dzhz_tick(); /AsyncFunction/.test(text); }"""))
    }

    @Test
    fun preservesDivisionAfterGroupsAndCallsIncludingMethodsNamedLikeControlKeywords() {
        val source = """
            const x = (8 + 4) / 3;
            const y = fn(a) / b / c;
            const z = obj.if(a) / b;
            const w = obj?.while(a) / b;
        """.trimIndent()
        assertEquals(source, PluginJsTranspiler.transpile(source).trim())
    }

    @Test
    fun rewritesExportAfterAsiNewline() {
        val source = "const x = 1\nexport function render() { return \"{}\"; }\nconst y = 2 /*\n*/ export const z = y\n"
        val result = PluginJsTranspiler.transpileDetailed(source)
        assertEquals(listOf("render" to "render", "z" to "z"), result.exports)
        assertTrue(result.code.contains("""globalThis.__dzhzExports["render"] = render;"""))
        assertTrue(result.code.contains("""globalThis.__dzhzExports["z"] = z;"""))
    }

    @Test
    fun rejectsEvalAndFunctionDynamicCodeExecution() {
        val cases = listOf(
            """export function run() { return eval("while (true) {}"); }""",
            """export function run() { return globalThis.eval("1+1"); }""",
            """export function run() { return new Function("while (true) {}")(); }""",
            """export function run() { return Function("return 1")(); }""",
            """export function run() { return globalThis.Function("return 1")(); }""",
        )
        for (src in cases) {
            val err = assertFailsWith<PluginJsFaultException> {
                PluginJsTranspiler.transpile(src)
            }
            assertEquals("dynamic_code_disabled", err.reason)
        }

        // Property access on regular objects, object keys, and strings remain allowed.
        val safe = """
            const meta = { eval: true, Function: "label" };
            const note = "eval('x') new Function('y')";
            export function run(obj) { return obj.eval + meta.eval + note.length; }
        """.trimIndent()
        val result = PluginJsTranspiler.transpileDetailed(safe)
        assertEquals(listOf("run" to "run"), result.exports)
    }

    @Test
    fun keepsIfElseCompoundBodyInsideBracelessLoopInstrumentation() {
        val source = """
            export function run(ready, ok, a) {
              while (ready) if (ok) work(); else stop();
              for (let i = 0; i < 3; i++) if (a) { b(); } else c();
            }
        """.trimIndent()
        val out = PluginJsTranspiler.transpile(source)
        assertTrue(
            out.contains("while (ready) { __dzhz_tick(); if (ok) work(); else stop(); }"),
            "Expected while+if/else kept intact, got:\n$out",
        )
        assertTrue(
            out.contains("for (let i = 0; i < 3; i++) { __dzhz_tick(); if (a) { b(); } else c(); }"),
            "Expected for+if/else kept intact, got:\n$out",
        )
    }
}
