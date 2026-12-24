package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import java.util.Map;
import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.neoforge.SuppliedContent;
import net.minecraft.world.level.block.Block;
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
	private Block potted;
	@Final
	@Shadow
	private Supplier<? extends Block> flowerDelegate;

	@Override
	public void ffml$fill() {
		if (potted == null && flowerDelegate != null) potted = flowerDelegate.get();
	}

	/** NeoForge's form of the game's constructor leaves the game's field and map empty, which Fabric mods read. */
	@Inject(method = "<init>(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V",
			at = @At("TAIL"))
	private void ffml$asTheGame(Block plant, BlockBehaviour.Properties properties, CallbackInfo info) {
		potted = plant;
		POTTED_BY_CONTENT.put(plant, (Block) (Object) this);
	}
}
