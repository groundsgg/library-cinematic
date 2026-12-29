package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.asset.DraftFiles
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.minestom.editor.EditorSession
import gg.grounds.cinematic.minestom.editor.EditorTools
import gg.grounds.cinematic.minestom.editor.RouteOverlay
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import java.net.InetSocketAddress
import java.util.UUID
import kotlin.test.*
import net.kyori.adventure.key.Key
import net.minestom.server.MinecraftServer
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.GameMode
import net.minestom.server.entity.Player
import net.minestom.server.entity.PlayerHand
import net.minestom.server.event.player.PlayerPacketEvent
import net.minestom.server.item.ItemStack
import net.minestom.server.item.Material
import net.minestom.server.network.packet.client.play.ClientUseItemPacket
import net.minestom.server.network.packet.server.SendablePacket
import net.minestom.server.network.packet.server.common.PostEffectsPacket
import net.minestom.server.network.packet.server.play.*
import net.minestom.server.network.player.GameProfile
import net.minestom.server.network.player.PlayerConnection

class PresentationTest {
    companion object {
        init {
            MinecraftServer.init()
        }
    }

    private val packets = mutableListOf<SendablePacket>()
    private val viewer =
        Player(
            object : PlayerConnection() {
                override fun sendPacket(packet: SendablePacket) {
                    packets.add(packet)
                }

                override fun getRemoteAddress() = InetSocketAddress(0)
            },
            GameProfile(UUID.randomUUID(), "Viewer"),
        )
    private val terrain =
        object : DisplayCamera.Terrain {
            override fun ready(position: Pos) = true

            override fun close() {}
        }

    @Test
    fun modeOnlyChangesForTheClient() {
        packets.clear()
        val camera = DisplayCamera(viewer, terrain)
        camera.show(Pos.ZERO)
        assertEquals(GameMode.SURVIVAL, viewer.gameMode)
        camera.close()
        camera.close()
        assertEquals(
            listOf(3f, 0f),
            packets.filterIsInstance<ChangeGameStatePacket>().map { it.value },
        )
        assertEquals(
            listOf(GameMode.SPECTATOR, GameMode.SURVIVAL),
            packets.filterIsInstance<PlayerInfoUpdatePacket>().map {
                it.entries().single().gameMode()
            },
        )
        assertEquals(1, packets.filterIsInstance<PlayerAbilitiesPacket>().size)
        assertTrue(packets.none { it is PostEffectsPacket })
    }

    @Test
    fun restoresCurrentHostEffectsAfterClip() {
        packets.clear()
        val effects = listOf(Key.key("cinematic:warm"), Key.key("cinematic:vignette"))
        var host = emptyList<Key>()
        val camera = DisplayCamera(viewer, terrain, Presentation(false, effects) { host })
        camera.show(Pos.ZERO)
        repeat(480) { camera.advance(it / 20.0) }
        host = listOf(Key.key("demo:active"))
        camera.close()
        assertEquals(
            listOf(effects, host),
            packets.filterIsInstance<PostEffectsPacket>().map { it.postEffects() },
        )
        assertTrue(packets.none { it is ChangeGameStatePacket })
    }

    @Test
    fun onlyChangedLevelsAreSentAndSkipRestoresHost() {
        val key = EffectKey(0.0, 1.0)
        val timeline =
            EffectTimeline(
                EffectTrack(Effect.FADE, listOf(key, EffectKey(1.0, 0.0))),
                EffectTrack(Effect.BLOOM, listOf(key)),
            )
        val host = listOf(Key.key("test:prior"))
        packets.clear()
        val camera = DisplayCamera(viewer, terrain, Presentation(false) { host }, timeline)
        camera.show(Pos.ZERO)
        camera.advance(0.001)
        camera.advance(0.5)
        camera.advance(1.0)
        camera.close()
        camera.advance(0.0)
        camera.close()
        val bloom = Key.key("cinematic:bloom_20")
        assertEquals(
            listOf(
                listOf(bloom, Key.key("cinematic:fade_20")),
                listOf(bloom, Key.key("cinematic:fade_10")),
                listOf(bloom),
                host,
            ),
            packets.filterIsInstance<PostEffectsPacket>().map { it.postEffects() },
        )
    }

    @Test
    fun routeDisplaysStayUntilSelectionOrExit() {
        val draft =
            CameraDraft(
                listOf(0.0, 4.0, 8.0).map { x ->
                    CameraNode(Point(Vec3(x, 0.0, 0.0), Vec3(x, 0.0, 6.0)))
                }
            )
        val overlay = RouteOverlay()
        packets.clear()
        overlay.draw(viewer, draft, null)
        fun spawned() = packets.filterIsInstance<SpawnEntityPacket>().map { it.entityId() }.toSet()
        fun removed() =
            packets.filterIsInstance<DestroyEntitiesPacket>().flatMap { it.entityIds() }.toSet()
        val overview = spawned()
        assertTrue(overview.size >= 8)
        assertTrue(packets.none { it is ParticlePacket })
        packets.clear()
        overlay.draw(viewer, draft, null)
        assertTrue(packets.isEmpty())
        overlay.draw(viewer, draft, 1)
        assertEquals(overview, removed())
        val focus = spawned()
        assertTrue(focus.size > overview.size)
        packets.clear()
        overlay.clear(viewer)
        assertEquals(focus, removed())
        packets.clear()
        overlay.clear(viewer)
        assertTrue(packets.isEmpty())
    }

    @Test
    fun hotbarIsVirtualAndRestoresCurrentInventory() {
        val session = EditorSession(DraftFiles(java.nio.file.Path.of("unused")))
        val original = ItemStack.of(Material.DIAMOND)
        viewer.inventory.setItemStack(0, original)
        viewer.setHeldItemSlot(3)
        val bar = EditorTools(viewer, session, { fail("unexpected preview") }, {})
        packets.clear()
        bar.refresh()
        assertEquals(
            (0..8).toList(),
            packets.filterIsInstance<SetPlayerInventorySlotPacket>().map { it.slot() },
        )
        assertEquals(original, viewer.inventory.getItemStack(0))
        viewer.setHeldItemSlot(0)
        fun use(hand: PlayerHand, playing: Boolean = false) {
            val event = PlayerPacketEvent(viewer, ClientUseItemPacket(hand, 1, 0f, 0f))
            bar.packet(event, playing)
            assertTrue(event.isCancelled)
        }
        use(PlayerHand.OFF)
        use(PlayerHand.MAIN, true)
        assertTrue(session.draft.nodes.isEmpty())
        use(PlayerHand.MAIN)
        assertEquals(1, session.draft.nodes.size)
        val replacement = ItemStack.of(Material.EMERALD)
        viewer.inventory.setItemStack(0, replacement)
        packets.clear()
        bar.close()
        assertEquals(3, viewer.heldSlot.toInt())
        assertEquals(replacement, viewer.inventory.getItemStack(0))
        assertEquals(replacement, packets.filterIsInstance<WindowItemsPacket>().last().items()[36])
    }
}
