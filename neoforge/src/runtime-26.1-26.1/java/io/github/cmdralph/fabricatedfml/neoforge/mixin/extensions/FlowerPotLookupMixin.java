package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Map;
import java.util.function.Supplier;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Until 26.2, NeoForge's forms of the game's constructor and of the use of a pot go by the plant's name, which a plant that
 * is registered after its pot, as Fabric mods may do it, didn't have then. The game's own map has that pot by the block.
 */
@Mixin(FlowerPotBlock.class)
abstract class FlowerPotLookupMixin {
	@Shadow
	@Final
	private static Map<Block, Block> POTTED_BY_CONTENT;

	@Shadow
	public abstract FlowerPotBlock getEmptyPot();

	/** Where NeoForge's table has no pot for a plant, the game's map may, for the game's own empty pot. */
	@WrapOperation(method = "useItemOn", at = @At(value = "INVOKE",
			target = "Ljava/util/Map;getOrDefault(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object ffml$potOfTheGame(Map<?, ?> pots, Object plant, Object none, Operation<Object> original) {
		Object full = original.call(pots, plant, none);
		if (full != none || !(plant instanceof Identifier name) || getEmptyPot() != Blocks.FLOWER_POT) return full;
		Block pot = POTTED_BY_CONTENT.get(BuiltInRegistries.BLOCK.getValue(name));
		if (pot == null) return full;
		Supplier<Block> found = () -> pot;
		return found;
	}
}
