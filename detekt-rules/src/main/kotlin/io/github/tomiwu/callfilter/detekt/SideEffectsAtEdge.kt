package io.github.tomiwu.callfilter.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtImportDirective

class SideEffectsAtEdge(
    config: Config,
) : Rule(config) {
    override val issue =
        Issue(
            javaClass.simpleName,
            Severity.CodeSmell,
            "Android, I/O, network, and println belong in app/ edges only.",
            Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val path = importDirective.filePath()
        if (!importDirective.offAppMain() || path.contains("/detekt-rules/")) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (
            imported.startsWith("android.") ||
            imported.startsWith("java.io.") ||
            imported.startsWith("java.net.")
        ) {
            report(
                CodeSmell(
                    issue,
                    Entity.from(importDirective),
                    "Import $imported only from app/ edge code.",
                ),
            )
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!expression.offAppMain() || expression.filePath().contains("/detekt-rules/")) return
        val callee = expression.calleeExpression?.text ?: return
        if (callee == "println" || callee == "print") {
            report(
                CodeSmell(
                    issue,
                    Entity.from(expression),
                    "Use logging at the app edge instead of $callee in core.",
                ),
            )
        }
    }
}
