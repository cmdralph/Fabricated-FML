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
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One answer for a block's and a fluid's render type, whichever side set it. Forge keeps tables of its own, copied from the
 * game's when the class is made, where what a Fabric mod sets later would be missing and what a Forge mod sets would not
 * reach the game. So Forge's methods read and write the game's tables, which the game draws by.
 */
@Mixin(ItemBlockRenderTypes.class)
abstract class ItemBlockRenderTypesMixin {
	@Shadow
	@Final
	private static Map<Block, RenderType> TYPE_BY_BLOCK;

	@Shadow
	@Final
	private static Map<Fluid, RenderType> TYPE_BY_FLUID;

	@Shadow
	private static boolean renderCutout;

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
			at = @At("HEAD"), cancellable = true, remap = false)
	private static void ffml$toGame(Block block, ChunkRenderTypeSet layers, CallbackInfo ci) {
		ci.cancel();
		// A block with no layer is left out by what draws Forge's sets. The game's table can't say that, so it keeps what it had.
		ffml$sets.put(block, layers);
		List<RenderType> list = layers.asList();
		if (!list.isEmpty()) TYPE_BY_BLOCK.put(block, list.get(list.size() - 1));
	}

	@Inject(method = "setRenderLayer(Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/client/renderer/RenderType;)V",
			at = @At("HEAD"), cancellable = true)
	private static void ffml$fluidToGame(Fluid fluid, RenderType layer, CallbackInfo ci) {
		ci.cancel();
		TYPE_BY_FLUID.put(fluid, layer);
	}

	/**
	 * Forge's method, which its added members put here. It is replaced whole, not cut short by an injection, as every chunk
	 * build asks it for every block.
	 *
	 * @author Fabricated-FML
	 * @reason The sets and the layers are in the tables above. Leaves go by the graphics setting, as in the game.
	 */
	@Overwrite(remap = false)
	public static ChunkRenderTypeSet getRenderLayers(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof LeavesBlock) return ffml$single.get(renderCutout ? RenderType.cutoutMipped() : RenderType.solid());
		ChunkRenderTypeSet set = ffml$sets.get(block);
		if (set != null) return set;
		RenderType layer = TYPE_BY_BLOCK.get(block);
		return ffml$single.get(layer == null ? RenderType.solid() : layer);
	}
}
