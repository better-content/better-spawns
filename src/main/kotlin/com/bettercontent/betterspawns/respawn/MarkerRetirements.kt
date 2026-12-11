package com.bettercontent.betterspawns.respawn

import com.mojang.logging.LogUtils
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.Tag
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.storage.LevelResource
import java.nio.file.Files
import java.util.UUID

/** Only coordinates explicitly vacated by a committed relocation are candidates. */
internal class MarkerRetirements : SavedData() {
    private val pending = linkedSetOf<PersonalRespawnPoint>()
    private var retryAfter = 0L

    fun enqueue(point: PersonalRespawnPoint) { if (pending.add(point)) setDirty() }

    fun process(server: MinecraftServer) {
        if (pending.isEmpty() || server.overworld().gameTime < retryAfter) return
        val loaded = pending.mapNotNull { point ->
            val level = PersonalRespawnService.resolveLevel(server, point.dim) ?: return@mapNotNull null
            val pos = BlockPos(point.x, point.y - 1, point.z)
            if (level.chunkSource.getChunkNow(pos.x shr 4, pos.z shr 4) == null) null else Triple(point, level, pos)
        }
        if (loaded.isEmpty()) return
        // Include legacy/offline owners, not just players observed since this mod update.
        // Read player records only for a loaded retirement batch, never scan world blocks.
        val protected = try { retainedSites(server) } catch (e: Exception) {
            LogUtils.getLogger().warn("Cannot verify respawn marker ownership; leaving blocks intact", e)
            retryAfter = server.overworld().gameTime + 1200
            return
        }
        for ((point, level, pos) in loaded) {
            if (point !in protected && level.getBlockState(pos).`is`(RespawnMarker.BLOCK.get()) &&
                !level.setBlockAndUpdate(pos, Blocks.CRYING_OBSIDIAN.defaultBlockState())) continue
            pending.remove(point)
            setDirty()
        }
    }

    private fun retainedSites(server: MinecraftServer): Set<PersonalRespawnPoint> {
        val online = server.playerList.players.associateBy { it.uuid }
        val sites = online.values.mapNotNull { PersonalRespawnService.retainedMarker(it.persistentData) }.toMutableSet()
        Files.newDirectoryStream(server.getWorldPath(LevelResource.PLAYER_DATA_DIR), "*.dat").use { paths ->
            for (path in paths) {
                val id = UUID.fromString(path.fileName.toString().removeSuffix(".dat"))
                if (id in online) continue // Live assignments supersede the last disk save.
                val data = NbtIo.readCompressed(path.toFile()).getCompound("ForgeData")
                PersonalRespawnService.retainedMarker(data)?.let(sites::add)
            }
        }
        return sites
    }

    override fun save(tag: CompoundTag): CompoundTag = tag.apply {
        put("Pending", ListTag().apply {
            for (p in pending) add(CompoundTag().apply {
                putString("Dimension", p.dim); putInt("X", p.x); putInt("Y", p.y); putInt("Z", p.z)
            })
        })
    }

    companion object {
        fun get(server: MinecraftServer): MarkerRetirements = server.overworld().dataStorage.computeIfAbsent(
            ::load, ::MarkerRetirements, "better_spawns_marker_retirements")

        internal fun load(tag: CompoundTag) = MarkerRetirements().apply {
            val entries = tag.getList("Pending", Tag.TAG_COMPOUND.toInt())
            for (i in 0 until entries.size) entries.getCompound(i).let {
                pending.add(PersonalRespawnPoint(it.getString("Dimension"), it.getInt("X"), it.getInt("Y"), it.getInt("Z")))
            }
        }
    }
}
