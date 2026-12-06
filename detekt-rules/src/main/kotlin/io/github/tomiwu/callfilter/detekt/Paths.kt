package io.github.tomiwu.callfilter.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.jetbrains.kotlin.psi.KtElement

internal fun KtElement.filePath(): String = containingKtFile.virtualFilePath.replace('\\', '/')

internal fun KtElement.offAppMain(): Boolean {
    val path = filePath()
    return path.contains("/src/main/") && !path.contains("/app/src/main/")
}

internal fun KtElement.inCoreMain(): Boolean = offAppMain() && filePath().contains("/core/")

internal fun KtElement.offAppMainOutsideDetektRules(): Boolean = offAppMain() && !filePath().contains("/detekt-rules/")

internal fun String.matchesAnyGlob(globs: List<String>): Boolean =
    globs.any { glob ->
        val pattern =
            glob
                .replace(".", "\\.")
                .replace("**", "§")
                .replace("*", "[^/]*")
                .replace("§", ".*")
        Regex(pattern).containsMatchIn(this)
    }

internal fun tryAllowList(config: Config): List<String> =
    config
        .subConfig("call-filter")
        .subConfig("NoTryOutsideAllowList")
        .valueOrDefault("tryAllowList", listOf("**/core/**/Eithers.kt", "**/app/src/main/**"))
