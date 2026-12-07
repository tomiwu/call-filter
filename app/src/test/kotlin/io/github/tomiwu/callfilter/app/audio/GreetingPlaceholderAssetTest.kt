package io.github.tomiwu.callfilter.app.audio

import arrow.core.right
import io.github.tomiwu.callfilter.core.greetingAssetSizeOk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class GreetingPlaceholderAssetTest {
    @Test
    fun `bundled placeholder wav stays within prd size budget`() {
        val asset = Path.of("src/main/res/raw/greeting_placeholder.wav")
        val bytes = Files.size(asset)
        assertEquals(Unit.right(), greetingAssetSizeOk(bytes))
    }
}
