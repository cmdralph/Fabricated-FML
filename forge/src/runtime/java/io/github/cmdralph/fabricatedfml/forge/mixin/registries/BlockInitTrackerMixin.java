package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.fabricmc.fabric.impl.registry.sync.trackers.vanilla.BlockInitTracker;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fabric API asks each block for its loot table as it is registered, and the block keeps the answer. One that has the table of
 * another block, as Forge's {@code lootFrom} and {@code dropsLike} say, may come before that one: Forge asks for it only when
 * something is dropped.
 */
@Mixin(value = BlockInitTracker.class, remap = false)
abstract class BlockInitTrackerMixin {
	@WrapOperation(method = "onEntryAdded*", at = @At(value = "INVOKE", remap = true,
			target = "Lnet/minecraft/world/level/block/Block;getLootTable()Lnet/minecraft/resources/ResourceLocation;"))
	private ResourceLocation ffml$laterForAnothers(Block block, Operation<ResourceLocation> original) {
		BlockBehaviourAccess access = (BlockBehaviourAccess) block;
		boolean anothers = ((BlockPropertiesAccess) access.ffml$properties()).ffml$lootTableSupplier() != null;
		return anothers ? access.ffml$drops() : original.call(block);
	}
}
