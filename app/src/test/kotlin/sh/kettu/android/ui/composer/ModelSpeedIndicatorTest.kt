package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.ActiveSpeed

/**
 * Unit tests for composer model accessibility labels with active speed tiers in English and Chinese.
 */
class ModelSpeedIndicatorTest {

    @Test
    fun `formats model accessibility label with speed tier and effort in English and Chinese`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            assertEquals(
                "Model, GPT-5.4",
                formatModelAccessibilityLabel("GPT-5.4"),
            )
            assertEquals(
                "Model, GPT-5.4, Ultrafast, High",
                formatModelAccessibilityLabel(
                    modelName = "GPT-5.4",
                    activeSpeed = ActiveSpeed(ActiveSpeed.Tier.ULTRAFAST, "Ultrafast", isSelect = true),
                    effortLabel = "High",
                ),
            )
            assertEquals(
                "Model, Claude Opus, Fast mode",
                formatModelAccessibilityLabel(
                    modelName = "Claude Opus",
                    activeSpeed = ActiveSpeed(ActiveSpeed.Tier.FAST, "Fast mode", isSelect = false),
                ),
            )

            KettuStrings.currentLocale = "zh-CN"
            assertEquals(
                "模型，GPT-5.4, 极速, 高",
                formatModelAccessibilityLabel(
                    modelName = "GPT-5.4",
                    activeSpeed = ActiveSpeed(ActiveSpeed.Tier.ULTRAFAST, "极速", isSelect = true),
                    effortLabel = "高",
                ),
            )
        } finally {
            KettuStrings.currentLocale = prev
        }
    }
}
