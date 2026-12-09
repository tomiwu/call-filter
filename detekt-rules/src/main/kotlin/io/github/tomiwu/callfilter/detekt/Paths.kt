package io.github.tomiwu.callfilter.detekt

import org.jetbrains.kotlin.psi.KtElement

internal fun KtElement.filePath(): String = containingKtFile.virtualFilePath.replace('\\', '/')

internal fun KtElement.offAppMain(): Boolean {
    val path = filePath()
    return path.contains("/src/main/") && !path.contains("/app/src/main/")
}

internal fun KtElement.inCoreMain(): Boolean = offAppMain() && filePath().contains("/core/")

/** :screening is the Android library of the engine. Its imports of Android and I/O types are allowed. */
internal fun KtElement.offEdgeMain(): Boolean = offAppMain() && !filePath().contains("/screening/src/main/")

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

internal val DEFAULT_TRY_ALLOW_LIST: List<String> = listOf("**/core/**/Eithers.kt", "**/app/src/main/**")
