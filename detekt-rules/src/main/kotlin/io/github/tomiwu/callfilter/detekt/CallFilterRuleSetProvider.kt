package io.github.tomiwu.callfilter.detekt

import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.RuleSet
import io.gitlab.arturbosch.detekt.api.RuleSetProvider

class CallFilterRuleSetProvider : RuleSetProvider {
    override val ruleSetId = "call-filter"

    override fun instance(config: Config): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                NoVarInCore(config),
                NoNullLiteralInCore(config),
                NoThrow(config),
                NoBareReturn(config),
                NoTryOutsideAllowList(config),
                SideEffectsAtEdge(config),
            ),
        )
}
