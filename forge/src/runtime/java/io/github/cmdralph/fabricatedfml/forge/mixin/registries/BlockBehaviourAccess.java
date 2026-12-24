package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockBehaviour.class)
public interface BlockBehaviourAccess {
	@Accessor("drops")
	ResourceLocation ffml$drops();

	@Accessor("properties")
	BlockBehaviour.Properties ffml$properties();
}
