package gg.grounds.cinematic.minestom

import gg.grounds.cinematic.core.*
import java.net.InetSocketAddress
import java.util.UUID
import kotlin.test.*
import net.kyori.adventure.key.Key
import net.minestom.server.MinecraftServer
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.GameMode
import net.minestom.server.entity.Player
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
}
