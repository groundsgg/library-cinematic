package gg.grounds.cinematic.editor

import gg.grounds.cinematic.asset.DraftFiles
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.validation.assetId
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.*
import java.util.UUID

/**
 * Private workspace for one document directory. Share this path between editors of the same assets.
 * OS locks expire on process death. Never unlink the lock files while in use. Recovery snapshots
 * are per viewer and never replace exported sequences.
 */
public class StudioFiles(private val directory: Path) {
    private companion object {
        // Closing another descriptor for the same file can release process locks on Unix.
        val claimed = java.util.concurrent.ConcurrentHashMap.newKeySet<Path>()
    }

    private val drafts = DraftFiles(directory)

    private fun prepare() {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
    }

    /** Returns null when another session owns this draft. Close the lease on exit. */
    public fun claim(name: String): AutoCloseable? {
        val lease = lock(name) ?: return null
        try {
            if (!SharedStudio(directory, name).occupied()) return lease
        } catch (e: Exception) {
            lease.close()
            throw e
        }
        lease.close()
        return null
    }

    /** Access the shared draft history behind the same document lock as [claim]. */
    public fun shared(name: String): SharedStudio = SharedStudio(directory, name)

    @JvmSynthetic
    internal fun lock(name: String): AutoCloseable? {
        require(assetId.matches(name))
        prepare()
        val path = directory.toRealPath().resolve("$name.lock")
        if (!claimed.add(path)) return null
        var retained = false
        try {
            val channel =
                FileChannel.open(
                    path,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS,
                )
            try {
                val lock =
                    try {
                        channel.tryLock()
                    } catch (_: OverlappingFileLockException) {
                        null
                    }
                if (lock == null) return null
                val closed = java.util.concurrent.atomic.AtomicBoolean()
                val lease = AutoCloseable {
                    if (closed.compareAndSet(false, true)) {
                        try {
                            channel.close()
                        } finally {
                            claimed.remove(path)
                        }
                    }
                }
                retained = true
                return lease
            } finally {
                if (!retained) channel.close()
            }
        } finally {
            if (!retained) claimed.remove(path)
        }
    }

    /** Atomically save the latest unsaved revision, even if the viewer disconnects. */
    public fun checkpoint(owner: UUID, draft: CameraDraft) {
        prepare()
        drafts.save(owner.toString(), draft)
    }

    /** Read this viewer’s most recent complete snapshot. */
    public fun recover(owner: UUID): CameraDraft {
        prepare()
        return drafts.load(owner.toString())
    }

    /** Remove this viewer’s checkpoint after an explicit save. */
    public fun discard(owner: UUID) {
        prepare()
        Files.deleteIfExists(directory.resolve("$owner.json"))
    }
}
