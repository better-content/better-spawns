package com.bettercontent.betterspawns.respawn

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

class MarkerRetirementsTest {
    @Test fun `queue survives a save and reload without duplicating a vacated site`() {
        val queue = MarkerRetirements()
        val site = PersonalRespawnPoint("minecraft:the_nether", -5, 62, 9)
        queue.enqueue(site)
        queue.enqueue(site)
        queue.enqueue(site.copy(dim = "minecraft:overworld"))
        val saved = queue.save(CompoundTag())
        assertEquals(2, saved.getList("Pending", Tag.TAG_COMPOUND.toInt()).size)
        assertEquals(saved, MarkerRetirements.load(saved).save(CompoundTag()))
    }

    @Test fun `offline assignments and uncommitted reselections retain the old marker`() {
        val original = CompoundTag().apply {
            putString("better_spawns:respawn_dim", "minecraft:overworld")
            putInt("better_spawns:respawn_x", 10); putInt("better_spawns:respawn_y", 40); putInt("better_spawns:respawn_z", -2)
        }
        val point = PersonalRespawnPoint("minecraft:overworld", 10, 40, -2)
        assertEquals(point, PersonalRespawnService.retainedMarker(original))
        val reselecting = CompoundTag().apply { put("better_spawns:previous_marker", original) }
        assertEquals(point, PersonalRespawnService.retainedMarker(reselecting))
        assertEquals(null, PersonalRespawnService.retainedMarker(CompoundTag()))
    }
}
