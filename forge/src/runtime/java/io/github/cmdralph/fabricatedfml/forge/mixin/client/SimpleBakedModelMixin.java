package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraftforge.client.ChunkRenderTypeSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** As Forge's initialiser: the layers of a model that names a render type for blocks or items but not for both. */
@Mixin(SimpleBakedModel.class)
abstract class SimpleBakedModelMixin {
	@Shadow(remap = false)
	@Final
	@Mutable
	private static ChunkRenderTypeSet SOLID_BLOCK;

	@Shadow(remap = false)
	@Final
	@Mutable
	private static List<RenderType> SOLID_BLOCK_ITEM;

	// The game's class has no initialiser to inject into; this one is merged into it.
	static {
		SOLID_BLOCK = ChunkRenderTypeSet.of(RenderType.solid());
		SOLID_BLOCK_ITEM = List.of(RenderType.solid());
	}
}
