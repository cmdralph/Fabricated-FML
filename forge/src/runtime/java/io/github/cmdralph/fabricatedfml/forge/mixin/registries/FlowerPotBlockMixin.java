package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import java.util.Map;
import java.util.function.Supplier;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.forge.SuppliedContent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FlowerPotBlock.class, priority = 500)
abstract class FlowerPotBlockMixin implements SuppliedContent {
	@Shadow
	@Final
	private static Map<Block, Block> POTTED_BY_CONTENT;
	@Final
	@Mutable
	@Shadow
	private Block content;
	@Final
	@Shadow(remap = false)
	private Supplier<? extends Block> flowerDelegate;

	@Shadow(remap = false)
	public abstract FlowerPotBlock getEmptyPot();

	@Override
	public void ffml$fill() {
		if (content == null && flowerDelegate != null) content = flowerDelegate.get();
	}

	/**
	 * Forge's form of the game's constructor files the pot under the plant's name, which a plant that is registered later
	 * doesn't have yet, and leaves the game's field and map empty, which Fabric mods read.
	 */
	@Inject(method = "<init>(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V",
			at = @At("TAIL"))
	private void ffml$asTheGame(Block plant, BlockBehaviour.Properties properties, CallbackInfo info) {
		content = plant;
		POTTED_BY_CONTENT.put(plant, (Block) (Object) this);
	}

	/** Where Forge's table has no pot for a plant, the game's map may, for the game's own empty pot. */
	@WrapOperation(method = "use", at = @At(value = "INVOKE",
			target = "Ljava/util/Map;getOrDefault(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object ffml$potOfTheGame(Map<?, ?> pots, Object plant, Object none, Operation<Object> original) {
		Object full = original.call(pots, plant, none);
		if (full != none || !(plant instanceof ResourceLocation name) || getEmptyPot() != Blocks.FLOWER_POT) return full;
		Block pot = POTTED_BY_CONTENT.get(BuiltInRegistries.BLOCK.get(name));
		if (pot == null) return full;
		Supplier<Block> found = () -> pot;
		return found;
	}
}
