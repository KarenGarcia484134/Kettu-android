package sh.kettu.kit.model

import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

class ComposerPreferencesTest {

    @Test
    fun `runningSendMode resolves safely and respects agent steering capability`() {
        assertEquals(RunningSendMode.QUEUE, RunningSendMode.resolve(null))
        assertEquals(RunningSendMode.QUEUE, RunningSendMode.resolve("unexpected"))
        assertEquals(RunningSendMode.QUEUE, RunningSendMode.resolve("queue"))
        assertEquals(RunningSendMode.STEER, RunningSendMode.resolve("steer"))

        assertEquals(RunningSendMode.QUEUE, RunningSendMode.QUEUE.effectiveMode(supportsSteering = true))
        assertEquals(RunningSendMode.QUEUE, RunningSendMode.QUEUE.effectiveMode(supportsSteering = false))
        assertEquals(RunningSendMode.STEER, RunningSendMode.STEER.effectiveMode(supportsSteering = true))
        assertEquals(RunningSendMode.QUEUE, RunningSendMode.STEER.effectiveMode(supportsSteering = false))

        assertEquals(RunningSendMode.STEER, RunningSendMode.QUEUE.alternate)
        assertEquals(RunningSendMode.QUEUE, RunningSendMode.STEER.alternate)
    }

    @Test
    fun `agent capabilities decodes steering flag and legacy omission`() {
        val steered = KettuJson.decodeFromJsonElement<AgentStatus.Capabilities>(
            KettuJson.parseToJsonElement("""{"steering":true,"forkSession":true}"""),
        )
        assertEquals(true, steered.steering)
        assertEquals(true, steered.forkSession)

        val nonSteered = KettuJson.decodeFromJsonElement<AgentStatus.Capabilities>(
            KettuJson.parseToJsonElement("""{"steering":false}"""),
        )
        assertEquals(false, nonSteered.steering)

        val legacy = KettuJson.decodeFromJsonElement<AgentStatus.Capabilities>(
            KettuJson.parseToJsonElement("""{"reports":true}"""),
        )
        assertNull(legacy.steering)
    }

    @Test
    fun `return key policy resolves hardware and soft return actions`() {
        assertEquals(
            ReturnKeyAction.SUBMIT,
            ReturnKeyPolicy.resolveHardwareReturn(true, true, false, ReturnKeyModifiers()),
        )
        assertEquals(
            ReturnKeyAction.SUBMIT,
            ReturnKeyPolicy.resolveHardwareReturn(true, true, false, ReturnKeyModifiers(meta = true)),
        )
        assertEquals(
            ReturnKeyAction.INSERT_NEWLINE,
            ReturnKeyPolicy.resolveHardwareReturn(true, true, false, ReturnKeyModifiers(shift = true)),
        )
        assertEquals(
            ReturnKeyAction.INSERT_NEWLINE,
            ReturnKeyPolicy.resolveHardwareReturn(true, true, false, ReturnKeyModifiers(alt = true)),
        )
        assertEquals(
            ReturnKeyAction.PASSTHROUGH,
            ReturnKeyPolicy.resolveHardwareReturn(true, true, false, ReturnKeyModifiers(ctrl = true)),
        )

        // When returnToSend is off, only Meta+Return submits.
        assertEquals(
            ReturnKeyAction.PASSTHROUGH,
            ReturnKeyPolicy.resolveHardwareReturn(false, true, false, ReturnKeyModifiers()),
        )
        assertEquals(
            ReturnKeyAction.SUBMIT,
            ReturnKeyPolicy.resolveHardwareReturn(false, true, false, ReturnKeyModifiers(meta = true)),
        )

        // IME composition and missing submit handler always pass through.
        assertEquals(
            ReturnKeyAction.PASSTHROUGH,
            ReturnKeyPolicy.resolveHardwareReturn(true, true, true, ReturnKeyModifiers()),
        )
        assertEquals(
            ReturnKeyAction.PASSTHROUGH,
            ReturnKeyPolicy.resolveHardwareReturn(true, false, false, ReturnKeyModifiers()),
        )

        assertTrue(
            ReturnKeyPolicy.shouldSubmitSoftReturn(true, true, false, false, false, "\n"),
        )
        assertFalse(
            ReturnKeyPolicy.shouldSubmitSoftReturn(true, true, true, false, false, "\n"),
        )
        assertFalse(
            ReturnKeyPolicy.shouldSubmitSoftReturn(true, true, false, true, false, "\n"),
        )
        assertFalse(
            ReturnKeyPolicy.shouldSubmitSoftReturn(true, true, false, false, true, "\n"),
        )
        assertFalse(
            ReturnKeyPolicy.shouldSubmitSoftReturn(false, true, false, false, false, "\n"),
        )
        assertFalse(
            ReturnKeyPolicy.shouldSubmitSoftReturn(true, true, false, false, false, "a\nb"),
        )
    }
}
