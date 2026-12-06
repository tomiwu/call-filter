package io.github.tomiwu.callfilter.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

class NoBareReturn(
    config: Config,
) : Rule(config) {
    override val issue =
        Issue(
            javaClass.simpleName,
            Severity.CodeSmell,
            "Do not use bare return in main code.",
            Debt.FIVE_MINS,
        )

    override fun visitReturnExpression(expression: KtReturnExpression) {
        super.visitReturnExpression(expression)
        if (!expression.offAppMain()) return
        if (expression.getStrictParentOfType<KtLambdaExpression>() != null) return
        report(CodeSmell(issue, Entity.from(expression), "Use an expression body or when/fold instead of return."))
    }
}
