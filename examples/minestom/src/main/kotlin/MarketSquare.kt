import net.minestom.server.instance.Instance
import net.minestom.server.instance.block.Block

/** Small original set matching the market camera and actor coordinates in the example bundle. */
fun buildMarket(world: Instance) {
    fun box(x: Int, y: Int, z: Int, w: Int, h: Int, d: Int, block: Block) {
        for (i in x until x + w) for (j in y until y + h) for (k in z until z + d) world.setBlock(
            i,
            j,
            k,
            block,
        )
    }
    box(23, 65, 21, 27, 13, 26, Block.AIR)
    box(23, 64, 21, 27, 1, 26, Block.ANDESITE)
    box(35, 64, 23, 3, 1, 24, Block.STONE_BRICKS)
    box(31, 65, 22, 11, 5, 1, Block.DARK_OAK_PLANKS)
    for (x in listOf(32, 37)) box(x, 65, 26, 4, 4, 1, Block.WHITE_TERRACOTTA)
    for (x in listOf(32, 35, 37, 40)) box(x, 65, 26, 1, 5, 1, Block.DARK_OAK_LOG)
    box(31, 69, 26, 11, 1, 1, Block.SPRUCE_LOG)
    box(36, 68, 26, 1, 1, 1, Block.LANTERN)
    for (i in 0..3) box(30 + i, 70 + i, 21, 13 - i * 2, 1, 8, Block.DEEPSLATE_TILES)
    for (x in listOf(25, 43)) {
        box(x, 65, 24, 5, 6, 15, Block.BRICKS)
        box(x - 1, 71, 23, 7, 1, 17, Block.DARK_OAK_PLANKS)
        for (z in listOf(27, 33)) {
            val start = if (x == 25) 30 else 40
            box(start, 65, z, 3, 1, 3, Block.BARREL)
            box(start + 1, 66, z, 1, 1, 1, Block.PUMPKIN)
            box(start, 68, z, 3, 1, 3, if (x == 25) Block.RED_WOOL else Block.CYAN_WOOL)
            box(start, 68, z + 1, 3, 1, 1, Block.WHITE_WOOL)
            for (k in listOf(0, 2)) box(
                if (x == 25) 32 else 40,
                66,
                z + k,
                1,
                2,
                1,
                Block.SPRUCE_FENCE,
            )
        }
    }
}
