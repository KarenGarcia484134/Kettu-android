package sh.kettu.kit.model

// Where the workflows a conversation started show in it: each card at the end of the round it was
// suggested in, and what came of it in that card while the user has said nothing since, else at
// the end, where the conversation has gone on to.

/** Where what came of a workflow shows. */
data class WorkflowPlace(
    /** The entry that tells how it ended; null while there is none. */
    val end: TaskDeliveryEntry? = null,
    /** The user wrote between its card and its end, so its result shows where that entry is. */
    val below: Boolean = false,
    /** The user wrote after it ended, and may have changed files since. */
    val past: Boolean = false,
)

/** A message the user wrote themselves, not one an agent, a workflow or Kettu put there. */
val UserEntry.isOwnMessage: Boolean
    get() = approval != true && from == null && kettu != true && kettuEvent == null

/** What one round of a conversation holds of its workflows. */
data class RoundWorkflows(
    /** Whether the round opens with the user's own message. */
    val own: Boolean = false,
    /** When the message that opens the round was written; null when that is not known. */
    val at: Double? = null,
    val marks: List<Mark> = emptyList(),
) {
    sealed interface Mark {
        /** The call that made the card [cardId]. */
        data class Card(val entryId: String, val cardId: String) : Mark

        /** The call that wrote a workflow for a card to suggest. */
        data class Draft(val entryId: String) : Mark
        data class End(val delivery: TaskDeliveryEntry) : Mark
    }

    companion object {
        /** Reads a round, which starts at a user message or at the first entry loaded. */
        fun of(
            round: List<ThreadEntry>,
            cardIdOf: (ToolEntry) -> String? = ToolEntry::workflowSuggestionCardId,
        ): RoundWorkflows {
            val opener = (round.firstOrNull() as? ThreadEntry.User)?.entry
            val marks = ArrayList<Mark>(0)
            for (entry in round) {
                when (entry) {
                    is ThreadEntry.Tool -> {
                        val cardId = cardIdOf(entry.entry)
                        if (cardId != null) {
                            marks.add(Mark.Card(entry.id, cardId))
                        } else if (entry.entry.isWorkflowDraft) {
                            marks.add(Mark.Draft(entry.id))
                        }
                    }
                    is ThreadEntry.TaskDelivery -> marks.add(Mark.End(entry.entry))
                    else -> Unit
                }
            }
            return RoundWorkflows(own = opener?.isOwnMessage == true, at = opener?.at, marks = marks)
        }
    }
}

/** A card with where what came of its workflow shows. */
data class PlacedWorkflowCard(val suggestion: WorkflowSuggestion, val place: WorkflowPlace)

/** What one round shows of the conversation's workflows. */
data class PlacedRound(
    /** The cards made in it, by the call that made each, which then takes no row of its own. */
    val cards: Map<String, PlacedWorkflowCard> = emptyMap(),
    /** The cards that belong to it though their call is not known. */
    val loose: List<PlacedWorkflowCard> = emptyList(),
    /** The ends that show a result of their own, by entry; the others are told by their card. */
    val ends: Map<String, WorkflowPlace> = emptyMap(),
    /** The calls that wrote a workflow for a card made later in the round, which stands for them. */
    val drafts: Set<String> = emptySet(),
)

data class PlacedWorkflows(
    val rounds: List<PlacedRound>,
    /** Cards of running workflows from a part of the conversation that is not loaded. */
    val trailing: List<PlacedWorkflowCard>,
)

private val WorkflowSuggestion.startedTaskId: String?
    get() = (answer as? WorkflowSuggestion.Answer.Started)?.taskId?.takeIf { it.isNotBlank() }

/**
 * Places [suggestions] and the workflows' ends in [rounds].
 *
 * @param suggestionsKnown False until the cards were read once: an end below a card not read yet
 * waits unseen, rather than showing for a moment.
 */
fun placeWorkflows(
    rounds: List<RoundWorkflows>,
    suggestions: List<WorkflowSuggestion>,
    hasOlder: Boolean = false,
    suggestionsKnown: Boolean = true,
    runningTaskIds: Set<String> = emptySet(),
): PlacedWorkflows {
    val byCard = suggestions.associateBy { it.id }
    val called = HashSet<String>()
    for (round in rounds) {
        for (mark in round.marks) if (mark is RoundWorkflows.Mark.Card) called.add(mark.cardId)
    }
    val trailing = ArrayList<WorkflowSuggestion>(0)
    val looseByRound = HashMap<Int, MutableList<WorkflowSuggestion>>()
    for (suggestion in suggestions) {
        if (suggestion.id in called) continue
        val taskId = suggestion.startedTaskId
        val round = if (taskId == null) {
            rounds.lastIndex
        } else {
            rounds.indexOfLast { it.at != null && it.at <= suggestion.createdAt }
        }
        when {
            round >= 0 -> looseByRound.getOrPut(round) { ArrayList(1) }.add(suggestion)
            taskId == null || !hasOlder || taskId in runningTaskIds -> trailing.add(suggestion)
        }
    }

    val places = LinkedHashMap<String, WorkflowPlace>()
    val shownEnds = Array(rounds.size) { ArrayList<TaskDeliveryEntry>(0) }
    var unread = false
    for ((i, round) in rounds.withIndex()) {
        if (round.own) {
            unread = false
            for ((taskId, place) in places) {
                places[taskId] = if (place.end != null) place.copy(past = true) else place.copy(below = true)
            }
        }
        looseByRound[i]?.forEach { card -> card.startedTaskId?.let { places[it] = WorkflowPlace() } }
        for (mark in round.marks) {
            when (mark) {
                is RoundWorkflows.Mark.Card -> {
                    val card = byCard[mark.cardId]
                    if (card != null) {
                        card.startedTaskId?.let { places[it] = WorkflowPlace() }
                    } else if (!suggestionsKnown) {
                        unread = true
                    }
                }
                is RoundWorkflows.Mark.Draft -> Unit
                is RoundWorkflows.Mark.End -> {
                    val taskId = mark.delivery.taskId
                    val place = places[taskId]
                    when {
                        place != null -> places[taskId] = place.copy(end = mark.delivery)
                        !unread -> places[taskId] = WorkflowPlace(end = mark.delivery, below = true)
                    }
                    if (places[taskId]?.below == true) shownEnds[i].add(mark.delivery)
                }
            }
        }
    }

    fun placed(card: WorkflowSuggestion) =
        PlacedWorkflowCard(card, card.startedTaskId?.let { places[it] } ?: WorkflowPlace())
    return PlacedWorkflows(
        rounds = rounds.mapIndexed { i, round ->
            val lastCard = round.marks.indexOfLast { it is RoundWorkflows.Mark.Card }
            PlacedRound(
                cards = buildMap {
                    for (mark in round.marks) {
                        if (mark is RoundWorkflows.Mark.Card) {
                            byCard[mark.cardId]?.let { put(mark.entryId, placed(it)) }
                        }
                    }
                },
                loose = looseByRound[i]?.map(::placed).orEmpty(),
                ends = shownEnds[i].associate { it.id to (places[it.taskId] ?: WorkflowPlace(end = it, below = true)) },
                drafts = round.marks.take(lastCard.coerceAtLeast(0))
                    .mapNotNullTo(LinkedHashSet()) { (it as? RoundWorkflows.Mark.Draft)?.entryId },
            )
        },
        trailing = trailing.map(::placed),
    )
}
