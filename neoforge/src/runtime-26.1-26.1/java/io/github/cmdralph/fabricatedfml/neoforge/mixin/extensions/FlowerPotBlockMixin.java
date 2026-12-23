package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FlowerPotBlock;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's hooks of the constructors fill these; the generator can't give them a first value on every version. */
@Mixin(FlowerPotBlock.class)
abstract class FlowerPotBlockMixin {
	public Supplier<FlowerPotBlock> emptyPot;
	public Supplier<? extends Block> flowerDelegate;
	public Map<Identifier, Supplier<? extends Block>> fullPots;
}
