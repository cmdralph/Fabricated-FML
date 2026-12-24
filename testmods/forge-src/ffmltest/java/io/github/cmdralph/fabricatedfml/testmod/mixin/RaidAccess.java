package io.github.cmdralph.fabricatedfml.testmod.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.raid.Raid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Sends a raid its next wave at once. */
@Mixin(Raid.class)
public interface RaidAccess {
	@Invoker("spawnGroup")
	void ffmltest$spawnGroup(BlockPos pos);
}
