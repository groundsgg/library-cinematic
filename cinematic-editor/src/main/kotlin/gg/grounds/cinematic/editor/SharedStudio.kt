package gg.grounds.cinematic.editor

import com.google.gson.Gson
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.validation.assetId
import java.nio.file.*
import java.util.UUID
import java.util.function.LongSupplier

/**
 * One committed change. Revision zero is the initial draft.
 *
 * @property number Monotonic document revision.
 * @property author Stable host identity.
 * @property point Zero-based edited node or null for a whole-document change.
 * @property undoes Original revision reversed by personal undo.
 * @property restores Historical revision copied into a new head.
 */
@ConsistentCopyVisibility
public data class StudioRevision
internal constructor(
    val number: Long,
    val author: UUID,
    val point: Int?,
    val undoes: Long? = null,
    val restores: Long? = null,
)

/**
 * Shared transport anchored to synchronized host clocks. A future start allows viewers to prepare.
 *
 * @property owner Viewer controlling the transport.
 * @property position Scene seconds at the anchor.
 * @property startedAt Epoch milliseconds, or null while paused.
 */
@ConsistentCopyVisibility
public data class SharedPreview
internal constructor(val owner: UUID, val position: Double, val startedAt: Long?) {
    /** Sample the same frame on any host, independently of polling latency. */
    public fun seconds(nowMillis: Long): Double =
        position + (startedAt?.let { (nowMillis - it).coerceAtLeast(0L) / 1000.0 } ?: 0.0)
}

/**
 * Immutable poll result. Every revision change stops the shared transport.
 *
 * @property revision Current head.
 * @property draft Complete shared snapshot.
 * @property presence Viewer IDs mapped to owned point indices, null for observers.
 * @property preview Current transport, if active.
 */
public class StudioSnapshot
internal constructor(
    public val revision: Long,
    public val draft: CameraDraft,
    public val presence: Map<UUID, Int?>,
    public val preview: SharedPreview?,
)

/** Refresh before retrying a conflicting operation. No draft change was published. */
public class StudioConflict internal constructor(message: String) : IllegalStateException(message)

/**
 * Shared workspace on a trusted filesystem supporting process locks and atomic sibling renames. Use
 * the same directory and synchronized clocks on each host. Serialize calls per session on a worker
 * thread. Supply authenticated IDs and enforce editing and restore permissions in the host.
 * Snapshots are separate from personal drafts and published assets. Retain the history directory
 * with its manifest when backing up. Never remove lock files while hosts are active.
 */
public class SharedStudio
internal constructor(
    private val directory: Path,
    private val name: String,
    private val now: LongSupplier = LongSupplier(System::currentTimeMillis),
) {
    init {
        require(assetId.matches(name))
    }

    private val files = StudioFiles(directory)
    private val root = directory.resolve("$name.shared")
    private val manifest = root.resolve("head.json")
    private val gson = Gson()
    private val lifetime = 15000L

    internal data class Member(
        val user: UUID,
        val token: UUID,
        var expires: Long,
        var point: Int? = null,
    )

    internal class State(
        val members: MutableList<Member> = mutableListOf(),
        var head: Long = 0,
        var preview: SharedPreview? = null,
        var previewDuration: Double = 0.0,
        var barrier: Long = 0,
        val changed: MutableMap<Int, Long> = mutableMapOf(),
    )

    private fun read(): State {
        require(Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
        require(Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS))
        return requireNotNull(gson.fromJson(Files.readString(manifest), State::class.java))
    }

    @JvmSynthetic
    internal fun occupied(): Boolean =
        !Files.notExists(manifest, LinkOption.NOFOLLOW_LINKS) &&
            read().members.any { it.expires > now.asLong }

    private fun atomic(path: Path, text: String) {
        val tmp = Files.createTempFile(root, "pending-", ".tmp")
        try {
            Files.writeString(tmp, text)
            Files.move(
                tmp,
                path,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private fun path(number: Long) = root.resolve("$number.rev")

    private fun write(meta: StudioRevision, draft: CameraDraft) {
        val json = draft.toJson()
        require(json.toByteArray().size <= 262144)
        atomic(path(meta.number), gson.toJson(meta) + "\n" + json)
    }

    @JvmSynthetic
    internal fun metadata(number: Long): StudioRevision =
        Files.newBufferedReader(path(number)).use {
            gson.fromJson(it.readLine(), StudioRevision::class.java).also { m ->
                require(m.number == number)
            }
        }

    @JvmSynthetic
    internal fun load(number: Long): CameraDraft =
        CameraDraft.fromJson(Files.readString(path(number)).substringAfter('\n'))

    private fun acquire(): AutoCloseable {
        repeat(100) {
            files.lock(name)?.let {
                return it
            }
            Thread.sleep(5)
        }
        throw StudioConflict("Document busy or exclusively owned")
    }

    private fun <T> transaction(initial: Pair<UUID, CameraDraft>?, action: (State, Long) -> T): T =
        acquire().use {
            val time = now.asLong
            val state =
                if (Files.notExists(manifest, LinkOption.NOFOLLOW_LINKS)) {
                    requireNotNull(initial)
                    Files.createDirectories(root)
                    require(Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
                    write(StudioRevision(0, initial.first, null), initial.second)
                    State()
                } else read()
            val before = gson.toJson(state)
            state.members.removeIf { it.expires <= time }
            state.preview?.let { transport ->
                if (
                    state.members.none { it.user == transport.owner } ||
                        (transport.startedAt != null &&
                            transport.seconds(time) >= state.previewDuration)
                )
                    state.preview = null
            }
            val result = action(state, time)
            val after = gson.toJson(state)
            if (before != after) atomic(manifest, after)
            result
        }

    /**
     * Join or create. Only the first successful join supplies the seed. Poll at least every five
     * seconds.
     */
    public fun join(user: UUID, seed: CameraDraft): StudioSession =
        transaction(user to seed) { state, time ->
            if (state.members.any { it.user == user }) throw StudioConflict("Already connected")
            val token = UUID.randomUUID()
            state.members.add(Member(user, token, time + lifetime))
            StudioSession(this, user, token)
        }

    @JvmSynthetic
    internal fun <T> access(token: UUID, action: (State, Member) -> T): T =
        transaction(null) { state, time ->
            val member =
                state.members.find { it.token == token } ?: throw StudioConflict("Session expired")
            if (member.expires - time <= lifetime * 2 / 3) member.expires = time + lifetime
            action(state, member)
        }

    @JvmSynthetic
    internal fun leave(token: UUID) =
        transaction(null) { state, _ ->
            val member = state.members.find { it.token == token } ?: return@transaction
            state.members.remove(member)
            if (state.preview?.owner == member.user) state.preview = null
        }

    @JvmSynthetic
    internal fun commit(state: State, meta: StudioRevision, draft: CameraDraft) {
        // Publish the revision before its pointer. A crash can only leave an unreferenced file.
        write(meta, draft)
        state.head = meta.number
        state.preview = null
        if (meta.point == null) {
            state.barrier = meta.number
            state.changed.clear()
            state.members.forEach { it.point = null }
        } else state.changed[meta.point] = meta.number
    }
}

/**
 * A single connection. Close on disconnect or permission loss. After 15 seconds without a heartbeat
 * a crashed host loses ownership. Expired tokens cannot modify a rejoined session.
 *
 * @property user Authenticated author ID.
 */
public class StudioSession
internal constructor(
    private val store: SharedStudio,
    public val user: UUID,
    private val token: UUID,
) : AutoCloseable {
    private var cached: Pair<Long, CameraDraft>? = null
    private var closed = false

    private fun current(state: SharedStudio.State): CameraDraft =
        cached?.takeIf { it.first == state.head }?.second
            ?: store.load(state.head).also { cached = state.head to it }

    private fun requireHead(state: SharedStudio.State, expected: Long) {
        if (expected != state.head) throw StudioConflict("Stale revision")
    }

    /** Refresh presence and receive remote edits. Unchanged drafts reuse the same snapshot. */
    public fun poll(): StudioSnapshot =
        store.access(token) { state, _ ->
            StudioSnapshot(
                state.head,
                current(state),
                java.util.Collections.unmodifiableMap(
                    state.members.associate { it.user to it.point }
                ),
                state.preview,
            )
        }

    /** Take one node, releasing the previous one only on success. Null releases ownership. */
    public fun select(expected: Long, point: Int?): Unit =
        store.access(token) { state, member ->
            requireHead(state, expected)
            if (point != null) {
                require(point in current(state).nodes.indices)
                if (state.members.any { it !== member && it.point == point })
                    throw StudioConflict("Point already owned")
            }
            member.point = point
        }

    /**
     * Merge independent edits. Reject stale changes to this point even after an intervening undo.
     */
    public fun edit(expected: Long, point: Int, node: CameraNode): Long =
        store.access(token) { state, member ->
            if (member.point != point) throw StudioConflict("Select the point first")
            if (expected !in (state.changed[point] ?: state.barrier)..state.head)
                throw StudioConflict("Point changed")
            change(state, point, node, null)
        }

    private fun change(state: SharedStudio.State, point: Int, node: CameraNode, undo: Long?): Long {
        val draft = current(state)
        require(node != draft.nodes[point]) { "Unchanged point" }
        val next = draft.withNodes(draft.nodes.toMutableList().apply { set(point, node) })
        store.commit(state, StudioRevision(state.head + 1, user, point, undo), next)
        return state.head
    }

    /** Undo the latest remaining personal edit without reverting someone else's work. */
    public fun undo(expected: Long): Long =
        store.access(token) { state, member ->
            requireHead(state, expected)
            val reversed = mutableSetOf<Long>()
            val foreign = mutableSetOf<Int>()
            for (i in state.head downTo state.barrier + 1) {
                val rev = store.metadata(i)
                val index = checkNotNull(rev.point)
                if (rev.author != user) {
                    foreign.add(index)
                    continue
                }
                if (rev.undoes != null) {
                    reversed.add(rev.undoes)
                    continue
                }
                if (i in reversed) continue
                if (index in foreign || state.members.any { it !== member && it.point == index })
                    throw StudioConflict("Point changed or owned by another editor")
                return@access change(state, index, store.load(i - 1).nodes[index], i)
            }
            throw StudioConflict("No personal edit to undo")
        }

    /** Newest first. Pass the last returned number minus one as the next [through]. */
    @JvmOverloads
    public fun history(through: Long = Long.MAX_VALUE, limit: Int = 20): List<StudioRevision> =
        store.access(token) { state, _ ->
            require(limit in 1..100)
            (minOf(through, state.head) downTo 0L).take(limit).map(store::metadata)
        }

    /**
     * Restore as a new head. Other viewers must release their nodes first. Starts a new undo
     * boundary.
     */
    public fun restore(expected: Long, number: Long): Long =
        store.access(token) { state, member ->
            requireHead(state, expected)
            require(number in 0 until state.head)
            if (state.members.any { it !== member && it.point != null })
                throw StudioConflict("Release other points first")
            store.commit(
                state,
                StudioRevision(state.head + 1, user, null, restores = number),
                store.load(number),
            )
            state.head
        }

    /** Start, pause, seek or resume. Only the active controller can replace the transport. */
    public fun preview(expected: Long, position: Double, startedAt: Long?): Unit =
        store.access(token) { state, _ ->
            requireHead(state, expected)
            val plan = current(state).compile()
            require(position in 0.0..plan.duration)
            if (state.preview?.owner?.let { it != user } == true)
                throw StudioConflict("Preview already controlled")
            state.previewDuration = plan.duration
            state.preview = SharedPreview(user, position, startedAt)
        }

    /** Stop shared playback without altering the draft. */
    public fun stop(expected: Long): Unit =
        store.access(token) { state, _ ->
            requireHead(state, expected)
            if (state.preview?.owner?.let { it != user } == true)
                throw StudioConflict("Preview already controlled")
            state.preview = null
        }

    /** Immediately release this token and its transport, even if a newer connection has joined. */
    override fun close() {
        if (!closed) {
            store.leave(token)
            closed = true
        }
    }
}
