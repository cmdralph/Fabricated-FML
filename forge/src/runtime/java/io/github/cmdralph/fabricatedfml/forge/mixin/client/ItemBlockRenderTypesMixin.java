package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.client.ChunkRenderTypeSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One answer for a block's and a fluid's render type, whichever side set it. Forge's added tables are copies of the game's,
 * taken when the class was made, so what a Fabric mod sets later is only in the game's, and what a Forge mod sets has to
 * reach the game's, which the game draws by.
 */
@Mixin(ItemBlockRenderTypes.class)
abstract class ItemBlockRenderTypesMixin {
	@Shadow
	@Final
	private static Map<Block, RenderType> TYPE_BY_BLOCK;

	@Shadow
	@Final
	private static Map<Fluid, RenderType> TYPE_BY_FLUID;

	/** The sets Forge mods gave, which may have more than the one layer the game knows. */
	@Unique
	private static final Map<Block, ChunkRenderTypeSet> ffml$sets = new ConcurrentHashMap<>();

	/** The set of each layer alone, so that asking about a block makes nothing. */
	@Unique
	private static final Map<RenderType, ChunkRenderTypeSet> ffml$single = ffml$singles();

	@Unique
	private static Map<RenderType, ChunkRenderTypeSet> ffml$singles() {
		Map<RenderType, ChunkRenderTypeSet> sets = new IdentityHashMap<>();
		for (RenderType layer : RenderType.chunkBufferLayers()) sets.put(layer, ChunkRenderTypeSet.of(layer));
		return sets;
	}

	/**
	 * The game draws a block in one layer: the last of the set in the game's order, which draws the most of what the others
	 * would, translucent before cutout before solid.
	 */
	@Inject(method = "setRenderLayer(Lnet/minecraft/world/level/block/Block;Lnet/minecraftforge/client/ChunkRenderTypeSet;)V",
			at = @At("TAIL"))
	private static void ffml$toGame(Block block, ChunkRenderTypeSet layers, CallbackInfo ci) {
		List<RenderType> list = layers.asList();
		if (list.isEmpty()) return;
		ffml$sets.put(block, layers);
		TYPE_BY_BLOCK.put(block, list.get(list.size() - 1));
	}

	@Inject(method = "setRenderLayer(Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/client/renderer/RenderType;)V",
			at = @At("TAIL"))
	private static void ffml$fluidToGame(Fluid fluid, RenderType layer, CallbackInfo ci) {
		TYPE_BY_FLUID.put(fluid, layer);
	}

	/** Leaves go by the graphics setting, which Forge's method reads from the game. */
	@Inject(method = "getRenderLayers", at = @At("HEAD"), cancellable = true)
	private static void ffml$layers(BlockState state, CallbackInfoReturnable<ChunkRenderTypeSet> cir) {
		Block block = state.getBlock();
		if (block instanceof LeavesBlock) return;
		ChunkRenderTypeSet set = ffml$sets.get(block);
		if (set == null) {
			RenderType layer = TYPE_BY_BLOCK.get(block);
			set = ffml$single.get(layer == null ? RenderType.solid() : layer);
		}
		cir.setReturnValue(set);
	}
}
