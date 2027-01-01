package sh.kettu.android.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the folds of workflow cards are kept across app restarts, oldest first. */
interface WorkflowCardFoldBackend {
    fun read(): Map<String, Boolean>
    fun write(folds: Map<String, Boolean>)
}

/**
 * Which workflow cards the user folded or opened on this device. A card without a choice of its own
 * is not listed, and no progress of its workflow changes one that is.
 */
class WorkflowCardFolds(private val backend: WorkflowCardFoldBackend) {
    private val _shut = MutableStateFlow(backend.read())

    /** By [key]: true for a folded card, false for an opened one. */
    val shut: StateFlow<Map<String, Boolean>> = _shut.asStateFlow()

    @Synchronized
    fun set(key: String, shut: Boolean) {
        if (_shut.value[key] == shut) return
        val next = LinkedHashMap(_shut.value)
        next.remove(key)
        next[key] = shut
        while (next.size > MAX_KEPT) next.remove(next.keys.first())
        _shut.value = next
        backend.write(next)
    }

    companion object {
        /** Far more cards than anyone goes back to. */
        private const val MAX_KEPT = 300

        /** Once a result shows further down, the two cards of a workflow fold on their own. */
        enum class Part(val suffix: String) { WHOLE(""), ABOVE(":above"), BELOW(":below") }

        fun key(hostId: String, taskId: String, part: Part): String = "$hostId/$taskId${part.suffix}"

        internal fun encode(folds: Map<String, Boolean>): String =
            folds.entries.joinToString("\n") { (key, shut) -> (if (shut) "-" else "+") + key }

        internal fun decode(raw: String?): Map<String, Boolean> {
            val folds = LinkedHashMap<String, Boolean>()
            raw?.lineSequence()?.forEach { line ->
                if (line.length > 1 && (line[0] == '-' || line[0] == '+')) folds[line.substring(1)] = line[0] == '-'
            }
            return folds
        }
    }
}
