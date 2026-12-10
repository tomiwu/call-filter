package io.github.tomiwu.callfilter.screening

import arrow.core.Either
import arrow.core.flatMap
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallerAssessment
import io.github.tomiwu.callfilter.core.CallerClassifierPort
import io.github.tomiwu.callfilter.core.NgramModel
import io.github.tomiwu.callfilter.core.NoteSlots
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.parseNgramModel
import java.io.InputStream

/**
 * Edge of the Tier A classifier (ADR 0008). It reads the model file once, at the first [classify],
 * and keeps the result, a model or an error. The scoring is pure code in `:core`.
 * [readModel] gives the bytes of `callerclf.bin`. [extractSlots] fills the note slots from the text.
 * It does nothing until the slot extractors exist.
 */
class NgramClassifierAdapter(
    private val readModel: () -> ByteArray,
    private val extractSlots: (String) -> NoteSlots = { NoteSlots.EMPTY },
) : CallerClassifierPort {
    private val model: Either<CallFilterError, NgramModel> by lazy {
        catching("read model asset", readModel).flatMap(::parseNgramModel)
    }

    override fun classify(text: String): Either<CallFilterError, CallerAssessment> =
        model.map { it.assess(text, extractSlots(text)) }

    companion object {
        /** The name of the model file in the app assets. */
        const val MODEL_ASSET: String = "callerclf.bin"

        /** The adapter for the model in the app assets. Pass `context.assets::open` as [open]. */
        fun fromAssets(
            open: (String) -> InputStream,
            extractSlots: (String) -> NoteSlots = { NoteSlots.EMPTY },
        ): NgramClassifierAdapter = NgramClassifierAdapter({ open(MODEL_ASSET).use { it.readBytes() } }, extractSlots)
    }
}
