package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Flower pots of mods: each knows its empty pot, and what it holds may be registered after it. */
@Mixin(FlowerPotBlock.class)
abstract class FlowerPotBlockMixin {
	public Supplier<FlowerPotBlock> emptyPot;
	public Supplier<? extends Block> flowerDelegate;
	public Map<Identifier, Supplier<? extends Block>> fullPots;

	@Inject(method = "<init>(Lnet/minecraft/world/level/block/Block;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V", at = @At("TAIL"))
	private void ffml$vanillaPot(Block potted, BlockBehaviour.Properties properties, CallbackInfo info) {
		flowerDelegate = () -> potted;
		// The empty pot is itself made with this constructor.
		emptyPot = Blocks.FLOWER_POT == null ? null : () -> (FlowerPotBlock) Blocks.FLOWER_POT;
		fullPots = emptyPot == null ? new HashMap<>() : Map.of();
		if (emptyPot != null) emptyPot.get().addPlant(BuiltInRegistries.BLOCK.getKey(potted), () -> (Block) (Object) this);
	}

	@ModifyReturnValue(method = "getPotted", at = @At("RETURN"))
	private Block ffml$potted(Block vanilla) {
		return flowerDelegate.get();
	}

	@WrapOperation(method = "useItemOn", at = @At(value = "INVOKE", target = "Ljava/util/Map;getOrDefault(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object ffml$fullPot(Map<Block, Block> pots, Object plant, Object air, Operation<Object> original) {
		Supplier<? extends Block> pot = ((FlowerPotBlock) (Object) this).getEmptyPot().getFullPotsView().get(BuiltInRegistries.BLOCK.getKey((Block) plant));
		return pot == null ? air : pot.get();
	}

	@ModifyExpressionValue(method = "useWithoutItem", at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/block/Blocks;FLOWER_POT:Lnet/minecraft/world/level/block/Block;"))
	private Block ffml$emptied(Block vanilla) {
		return ((FlowerPotBlock) (Object) this).getEmptyPot();
	}
}
