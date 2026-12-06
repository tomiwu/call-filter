package io.github.tomiwu.callfilter.detekt

import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.test.TestConfig
import io.gitlab.arturbosch.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class CallFilterRulesTest {
    @TempDir
    lateinit var tempDir: Path

    private val ruleConfig =
        TestConfig(
            "call-filter>NoTryOutsideAllowList>tryAllowList" to
                listOf("**/core/**/Eithers.kt", "**/app/src/main/**"),
        )

    private fun write(
        relative: String,
        body: String,
    ): Path {
        val file = tempDir.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, body)
        return file
    }

    private fun coreFile(body: String): Path =
        write(
            "core/src/main/kotlin/io/github/tomiwu/callfilter/core/Sample.kt",
            "package io.github.tomiwu.callfilter.core\n$body",
        )

    private fun appFile(body: String): Path =
        write(
            "app/src/main/kotlin/io/github/tomiwu/callfilter/app/Sample.kt",
            "package io.github.tomiwu.callfilter.app\n$body",
        )

    private fun findings(
        rule: Rule,
        file: Path,
    ) = rule.lint(file)

    @Test
    fun noVarInCore_reportsVar() {
        val rule = NoVarInCore(ruleConfig)
        assertEquals(1, findings(rule, coreFile("fun f() { var x = 1 }")).size)
    }

    @Test
    fun noVarInCore_allowsVal() {
        val rule = NoVarInCore(ruleConfig)
        assertTrue(findings(rule, coreFile("fun f() { val x = 1 }")).isEmpty())
    }

    @Test
    fun noNullLiteralInCore_reportsNull() {
        val rule = NoNullLiteralInCore(ruleConfig)
        assertEquals(1, findings(rule, coreFile("fun f(): String? = null")).size)
    }

    @Test
    fun noNullLiteralInCore_allowsNonNull() {
        val rule = NoNullLiteralInCore(ruleConfig)
        assertTrue(findings(rule, coreFile("fun f(): Int = 1")).isEmpty())
    }

    @Test
    fun noThrow_reportsThrowInCore() {
        val rule = NoThrow(ruleConfig)
        assertEquals(1, findings(rule, coreFile("fun f() { throw IllegalStateException() }")).size)
    }

    @Test
    fun noThrow_allowsAppEdge() {
        val rule = NoThrow(ruleConfig)
        assertTrue(findings(rule, appFile("fun f() { throw IllegalStateException() }")).isEmpty())
    }

    @Test
    fun noBareReturn_reportsReturnInCore() {
        val rule = NoBareReturn(ruleConfig)
        val source =
            """
            fun f(): Int {
                return 1
            }
            """.trimIndent()
        assertEquals(1, findings(rule, coreFile(source)).size)
    }

    @Test
    fun noBareReturn_allowsExpressionBody() {
        val rule = NoBareReturn(ruleConfig)
        assertTrue(findings(rule, coreFile("fun f(): Int = 1")).isEmpty())
    }

    @Test
    fun noTryOutsideAllowList_reportsTryInCore() {
        val rule = NoTryOutsideAllowList(ruleConfig)
        val source =
            """
            fun f() {
                try {
                    println(1)
                } catch (_: Exception) {
                }
            }
            """.trimIndent()
        assertEquals(1, findings(rule, coreFile(source)).size)
    }

    @Test
    fun noTryOutsideAllowList_allowsEithersPath() {
        val rule = NoTryOutsideAllowList(ruleConfig)
        val file =
            write(
                "core/src/main/kotlin/io/github/tomiwu/callfilter/core/Eithers.kt",
                """
                package io.github.tomiwu.callfilter.core
                fun wrap() {
                    try {
                        println(1)
                    } catch (_: Exception) {
                    }
                }
                """.trimIndent(),
            )
        assertTrue(findings(rule, file).isEmpty())
    }

    @Test
    fun sideEffectsAtEdge_reportsAndroidImportInCore() {
        val rule = SideEffectsAtEdge(ruleConfig)
        val source =
            """
            import android.os.Bundle
            fun f() {}
            """.trimIndent()
        assertEquals(1, findings(rule, coreFile(source)).size)
    }

    @Test
    fun sideEffectsAtEdge_allowsAndroidInApp() {
        val rule = SideEffectsAtEdge(ruleConfig)
        val source =
            """
            import android.app.Application
            class A : Application()
            """.trimIndent()
        assertTrue(findings(rule, appFile(source)).isEmpty())
    }
}
