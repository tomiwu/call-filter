package io.github.tomiwu.callfilter.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtTryExpression

class NoTryOutsideAllowList(
    config: Config,
) : Rule(config) {
    private val allowGlobs by lazy { valueOrDefault("tryAllowList", DEFAULT_TRY_ALLOW_LIST) }

    override val issue =
        Issue(
            javaClass.simpleName,
            Severity.CodeSmell,
            "try/catch is allowed only on the try allow list.",
            Debt.FIVE_MINS,
        )

    override fun visitTryExpression(expression: KtTryExpression) {
        super.visitTryExpression(expression)
        if (expression.filePath().matchesAnyGlob(allowGlobs)) return
        report(
            CodeSmell(issue, Entity.from(expression), "Move try/catch to an allow-listed edge file or use catching()."),
        )
    }
}
