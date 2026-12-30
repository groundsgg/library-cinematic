package gg.grounds.cinematic.editor

import com.google.gson.Gson
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import java.io.File
import java.nio.file.*
import java.util.UUID
import java.util.concurrent.*
import kotlin.test.*

private fun node(x: Double) = CameraNode(Point(Vec3(x, 65.0, 0.0), Vec3(0.0, 66.0, 2.0)))

private val seed = CameraDraft(listOf(node(0.0), node(10.0)))

/** A second host that exits without releasing its document or transport. */
object RemoteStudio {
    @JvmStatic
    fun main(args: Array<String>) {
        val studio = SharedStudio(Path.of(args[0]), "test") { 1000L }
        val session = studio.join(UUID.fromString(args[1]), seed)
        session.select(0, 1)
        session.edit(0, 1, node(12.0))
        session.preview(1, 0.5, 1200L)
        println("ready")
        check(readln() == "finish")
        check(session.poll().revision == 2L)
        check(session.poll().draft.nodes.first() == node(1.0))
    }
}

class SharedStudioTest {
    private val a = UUID.randomUUID()
    private val b = UUID.randomUUID()

    private fun workspace(test: (Path) -> Unit) {
        val root = Files.createTempDirectory("shared-studio")
        try {
            test(root)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun concurrentEditorsMergeDisjointNodesAndUndoPersonally() = workspace { root ->
        val files = StudioFiles(root)
        val studio = files.shared("test")
        val alice = studio.join(a, seed)
        val bob = files.shared("test").join(b, CameraDraft())
        assertNull(files.claim("test"))
        alice.select(0, 0)
        assertFailsWith<StudioConflict> { bob.select(0, 0) }
        bob.select(0, 1)
        assertEquals(mapOf(a to 0, b to 1), alice.poll().presence)
        Executors.newFixedThreadPool(2).use { pool ->
            val start = CyclicBarrier(2)
            val one =
                pool.submit<Long> {
                    start.await()
                    alice.edit(0, 0, node(1.0))
                }
            val two =
                pool.submit<Long> {
                    start.await()
                    bob.edit(0, 1, node(11.0))
                }
            assertEquals(setOf(1L, 2L), setOf(one.get(), two.get()))
        }
        assertEquals(listOf(node(1.0), node(11.0)), alice.poll().draft.nodes)
        assertFailsWith<StudioConflict> { alice.edit(0, 0, node(3.0)) }
        assertFailsWith<StudioConflict> { alice.restore(2, 0) }
        alice.undo(2)
        assertEquals(listOf(node(0.0), node(11.0)), bob.poll().draft.nodes)
        assertFailsWith<StudioConflict> { alice.undo(3) }
        bob.close()
        alice.restore(3, 0)
        assertEquals(0L, alice.history().first().restores)
        assertEquals(4L, alice.poll().revision)
        assertEquals(seed.nodes, alice.poll().draft.nodes)
        assertFailsWith<StudioConflict> { alice.undo(4) }
        alice.close()
        assertNotNull(files.claim("test")).close()
    }

    @Test
    fun rejectConflictingUndoAndUnpublishedRevision() = workspace { root ->
        val studio = StudioFiles(root).shared("test")
        val alice = studio.join(a, seed)
        alice.select(0, 0)
        alice.edit(0, 0, node(1.0))
        alice.select(1, null)
        studio.join(b, seed).use { bob ->
            bob.select(1, 0)
            bob.edit(1, 0, node(2.0))
            assertFailsWith<IllegalArgumentException> { bob.edit(2, 0, node(10.0)) }
        }
        assertFailsWith<StudioConflict> { alice.undo(2) }
        Files.writeString(root.resolve("test.shared/3.rev"), "partial")
        assertFailsWith<IllegalArgumentException> { alice.restore(2, 3) }
        assertEquals(node(2.0), alice.poll().draft.nodes.first())
        alice.restore(2, 1)
        assertEquals(node(1.0), alice.poll().draft.nodes.first())
        alice.close()
    }

    @Test
    fun expiredTokenCannotReclaimReconnectedIdentity() = workspace { root ->
        var now = 1000L
        val studio = SharedStudio(root, "test") { now }
        val lost = studio.join(a, seed)
        lost.select(0, 0)
        lost.preview(0, 0.0, now)
        now += 16000
        val replacement = studio.join(a, seed)
        assertNull(replacement.poll().preview)
        replacement.select(0, 0)
        lost.close()
        assertFailsWith<StudioConflict> { lost.edit(0, 0, node(2.0)) }
        replacement.edit(0, 0, node(3.0))
        replacement.close()
    }

    @Test
    fun secondJvmPublishesEditsAndTransportThenDropsConnection() = workspace { root ->
        var now = 1000L
        val studio = SharedStudio(root, "test") { now }
        val alice = studio.join(a, seed)
        alice.select(0, 0)
        val cp =
            listOf(
                    RemoteStudio::class.java,
                    SharedStudio::class.java,
                    gg.grounds.cinematic.asset.DraftFiles::class.java,
                    gg.grounds.cinematic.dialogue.DialogueLine::class.java,
                    CameraDraft::class.java,
                    Vec3::class.java,
                    Gson::class.java,
                    Unit::class.java,
                )
                .map { Path.of(it.protectionDomain.codeSource.location.toURI()) }
                .distinct()
                .joinToString(File.pathSeparator)
        val process =
            ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-cp",
                    cp,
                    RemoteStudio::class.java.name,
                    root.toString(),
                    b.toString(),
                )
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start()
        try {
            val ready = CompletableFuture.supplyAsync { process.inputReader().readLine() }
            assertEquals("ready", ready.get(20, TimeUnit.SECONDS))
            val view = alice.poll()
            assertEquals(node(12.0), view.draft.nodes.last())
            assertEquals(1.0, view.preview!!.seconds(1700))
            assertFailsWith<StudioConflict> { alice.stop(1) }
            alice.edit(0, 0, node(1.0))
            assertNull(alice.poll().preview)
            process.outputStream.bufferedWriter().use { it.write("finish\n") }
            assertTrue(process.waitFor(20, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue())
            now += 9000
            alice.poll()
            now += 7000
            assertEquals(setOf(a), alice.poll().presence.keys)
            alice.select(2, 1)
            alice.close()
            studio.join(b, seed).use { recovered ->
                assertEquals(2L, recovered.poll().revision)
                recovered.undo(2)
                assertEquals(listOf(node(1.0), node(10.0)), recovered.poll().draft.nodes)
            }
        } finally {
            process.destroyForcibly()
        }
    }

    @Test
    fun delayedPreviewPauseSeekAndCompletion() = workspace { root ->
        var now = 1000L
        val studio = SharedStudio(root, "test") { now }
        val alice = studio.join(a, seed)
        val bob = studio.join(b, seed)
        alice.preview(0, 0.0, 1500L)
        assertEquals(0.0, bob.poll().preview!!.seconds(now))
        now = 2000L
        alice.preview(0, .5, null)
        now = 2600L
        assertEquals(.5, bob.poll().preview!!.seconds(now))
        alice.preview(0, 1.75, now)
        now = 2900L
        assertNull(bob.poll().preview)
        bob.preview(0, 0.0, now)
        bob.close()
        assertNull(alice.poll().preview)
        alice.close()
    }
}
