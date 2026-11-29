package sh.kettu.android.system

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Full access picked again while its prompt is up waits for that prompt instead of asking twice. */
class SharedPromptTest {

    @Test
    fun `picks made while the prompt is up share its answer`() = runBlocking {
        val answer = CompletableDeferred<Boolean>()
        var asked = 0
        val prompt = SharedPrompt { asked++; answer.await() }

        val first = async(start = CoroutineStart.UNDISPATCHED) { prompt.answer() }
        val second = async(start = CoroutineStart.UNDISPATCHED) { prompt.answer() }
        answer.complete(true)

        assertTrue(first.await())
        assertTrue(second.await())
        assertEquals(1, asked)
    }

    @Test
    fun `a declined prompt declines every pick that waited on it`() = runBlocking {
        val answer = CompletableDeferred<Boolean>()
        val prompt = SharedPrompt { answer.await() }

        val first = async(start = CoroutineStart.UNDISPATCHED) { prompt.answer() }
        val second = async(start = CoroutineStart.UNDISPATCHED) { prompt.answer() }
        answer.complete(false)

        assertFalse(first.await())
        assertFalse(second.await())
    }

    @Test
    fun `a prompt cut short grants nothing`() = runBlocking {
        val answer = CompletableDeferred<Boolean>()
        val prompt = SharedPrompt { answer.await() }

        val first = async(start = CoroutineStart.UNDISPATCHED) { prompt.answer() }
        val second = async(start = CoroutineStart.UNDISPATCHED) { prompt.answer() }
        first.cancel()

        assertFalse(second.await())
    }

    @Test
    fun `a pick after the prompt has answered asks again`() = runBlocking {
        var asked = 0
        val prompt = SharedPrompt { asked++; true }

        assertTrue(prompt.answer())
        assertTrue(prompt.answer())
        assertEquals(2, asked)
    }
}
