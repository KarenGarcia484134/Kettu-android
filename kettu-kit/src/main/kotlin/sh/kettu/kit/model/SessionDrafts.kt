package sh.kettu.kit.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** A passage of a reply the user commented on; it goes quoted above the next message. */
@Serializable
data class ReplyAnnotation(
    val id: String = UUID.randomUUID().toString(),
    val quote: String,
    val note: String,
)

/** A paste too long for the box, held as a block of its own and sent after the text. */
@Serializable
data class PastedText(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
)

/**
 * A message the user sent that has not reached its session: held while the computer is away, or
 * not taken, with why.
 */
@Serializable
data class UnsentMessage(
    val id: String = UUID.randomUUID().toString(),
    /** The text as it goes: comments, what was typed and long pastes. */
    val text: String,
    val content: List<UserContent>,
    /** Unix milliseconds. */
    val createdAt: Long,
    /** The agent the message hands the session to, when it was sent with a switch. */
    val switchAgentId: String? = null,
    val summarize: Boolean = true,
    /** Why it was not sent; null while it waits for the computer to be back. */
    val failure: String? = null,
)

/** A browser tab reference persisted inside a saved session draft. */
@Serializable
data class DraftPageRef(
    val tabId: String,
    val name: String,
) {
    fun toContentRef(): ContentRef.Page = ContentRef.Page(tabId = tabId, name = name)

    companion object {
        fun fromContentRef(ref: ContentRef.Page): DraftPageRef = DraftPageRef(tabId = ref.tabId, name = ref.name)
    }
}

/** What a session's composer holds and has not sent, kept on the device across restarts. */
@Serializable
data class SessionDraft(
    val text: String = "",
    val pasted: List<PastedText> = emptyList(),
    val annotations: List<ReplyAnnotation> = emptyList(),
    /** The host's records of the pictures and files added, which it keeps until sent or removed. */
    val attachments: List<Attachment> = emptyList(),
    /** Files an `@` mention or a share named, by path. */
    val files: List<String> = emptyList(),
    /** Open browser tab references staged via `@page:` mentions or the surfaces panel. */
    val pages: List<DraftPageRef> = emptyList(),
    val unsent: List<UnsentMessage> = emptyList(),
    /** The agent the next message hands the session to, as staged in the composer. */
    val switchAgentId: String? = null,
    val summarize: Boolean = true,
) {
    val isEmpty: Boolean
        get() = text.isEmpty() && pasted.isEmpty() && annotations.isEmpty() &&
            attachments.isEmpty() && files.isEmpty() && pages.isEmpty() &&
            unsent.isEmpty() && switchAgentId == null
}

/**
 * Every session's draft on this device, one file each: written on a thread of its own a moment
 * after it changes, and removed once the draft is empty.
 */
class DraftStore(
    val folder: File,
    private val delayMillis: Long = 1_000L,
) {
    @Serializable
    private data class Envelope(
        val version: Int,
        val draft: SessionDraft,
    )

    private val lock = Any()
    /** Drafts not written yet, by file; an empty one removes its file. */
    private val pending = linkedMapOf<File, SessionDraft>()
    private var scheduled = false

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "kettu-drafts").apply { isDaemon = true }
    }

    fun read(hostId: String, sessionId: String): SessionDraft? {
        val file = draftFile(hostId, sessionId)
        synchronized(lock) {
            if (pending.containsKey(file)) return pending[file]?.takeUnless { it.isEmpty }
        }
        if (!file.isFile) return null
        val saved = runCatching {
            ModelJson.decodeFromString<Envelope>(file.readText(Charsets.UTF_8))
        }.getOrNull() ?: return null
        if (saved.version != VERSION) return null
        return saved.draft.takeUnless { it.isEmpty }
    }

    fun save(hostId: String, sessionId: String, draft: SessionDraft) {
        val file = draftFile(hostId, sessionId)
        val schedule = synchronized(lock) {
            pending[file] = draft
            if (scheduled) {
                false
            } else {
                scheduled = true
                true
            }
        }
        if (schedule) {
            executor.schedule({ writePending() }, delayMillis, TimeUnit.MILLISECONDS)
        }
    }

    /** Writes what is pending now, without waiting, as the app goes to the background. */
    fun flush() {
        executor.execute { writePending() }
    }

    /** Writes what is pending and waits for it. */
    fun flushNow() {
        executor.submit { writePending() }.get()
    }

    /** Removes every draft of a host, as when the host is removed from this device. */
    fun remove(hostId: String) {
        val target = hostFolder(hostId)
        synchronized(lock) {
            pending.keys.removeAll { it.parentFile == target }
        }
        executor.submit {
            if (target.exists()) target.deleteRecursively()
        }.get()
    }

    private fun writePending() {
        val work = synchronized(lock) {
            scheduled = false
            val snapshot = pending.entries.map { it.key to it.value }
            pending.clear()
            snapshot
        }
        for ((file, draft) in work) {
            val written = runCatching { write(file, draft) }.isSuccess
            if (!written) {
                synchronized(lock) { pending.putIfAbsent(file, draft) }
            }
        }
    }

    private fun write(file: File, draft: SessionDraft) {
        if (draft.isEmpty) {
            if (file.exists() && !file.delete()) throw java.io.IOException("Could not remove ${file.name}")
            return
        }
        val parent = file.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${file.name}.tmp")
        tmp.writeText(ModelJson.encodeToString(Envelope(version = VERSION, draft = draft)), Charsets.UTF_8)
        runCatching {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.recoverCatching {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }.getOrThrow()
    }

    private fun hostFolder(hostId: String): File = File(folder, DeviceCache.hashId(hostId))

    private fun draftFile(hostId: String, sessionId: String): File =
        File(hostFolder(hostId), "${DeviceCache.hashId(sessionId)}.json")

    companion object {
        const val VERSION = 1
    }
}
