package io.github.cmdralph.fabricatedfml.forge;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;

import java.util.function.Function;

/**
 * How a Forge mod says its fluid looks, told to Fabric API, whose renderer registry the game's fluid renderer asks. A
 * fluid that already has a handler keeps it.
 */
public final class ForgeFluidLook implements FluidRenderHandler {
	// The opacity of the tint being drawn, which the game's vertices have no place for. Chunks are built on many threads.
	private static final ThreadLocal<float[]> ALPHA = ThreadLocal.withInitial(() -> new float[] {1});

	private final IClientFluidTypeExtensions look;

	private ForgeFluidLook(IClientFluidTypeExtensions look) {
		this.look = look;
	}

	/** When the renderer reloads, by which time every mod has registered its fluids. */
	public static void registerAll() {
		for (Fluid fluid : BuiltInRegistries.FLUID) {
			if (fluid == Fluids.EMPTY || FluidRenderHandlerRegistry.INSTANCE.get(fluid) != null) continue;
			IClientFluidTypeExtensions look = IClientFluidTypeExtensions.of(fluid);
			if (look != IClientFluidTypeExtensions.DEFAULT) {
				FluidRenderHandlerRegistry.INSTANCE.register(fluid, new ForgeFluidLook(look));
			}
		}
	}

	public static float alpha() {
		return ALPHA.get()[0];
	}

	/** Fabric mods ask with no place for how a fluid looks anywhere. */
	@Override
	public TextureAtlasSprite[] getFluidSprites(BlockAndTintGetter level, BlockPos pos, FluidState state) {
		Function<ResourceLocation, TextureAtlasSprite> atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
		boolean placed = level != null && pos != null;
		ResourceLocation still = placed ? look.getStillTexture(state, level, pos) : look.getStillTexture();
		ResourceLocation flowing = placed ? look.getFlowingTexture(state, level, pos) : look.getFlowingTexture();
		ResourceLocation overlay = placed ? look.getOverlayTexture(state, level, pos) : look.getOverlayTexture();
		TextureAtlasSprite first = atlas.apply(still != null ? still : MissingTextureAtlasSprite.getLocation());
		TextureAtlasSprite second = atlas.apply(flowing != null ? flowing : MissingTextureAtlasSprite.getLocation());
		// A third sprite, even none, says there is an overlay.
		return overlay == null ? new TextureAtlasSprite[] {first, second}
				: new TextureAtlasSprite[] {first, second, atlas.apply(overlay)};
	}

	@Override
	public int getFluidColor(BlockAndTintGetter level, BlockPos pos, FluidState state) {
		return level != null && pos != null ? look.getTintColor(state, level, pos) : look.getTintColor();
	}

	@Override
	public void renderFluid(BlockPos pos, BlockAndTintGetter level, VertexConsumer consumer, BlockState block, FluidState state) {
		float[] alpha = ALPHA.get();
		alpha[0] = (look.getTintColor(state, level, pos) >>> 24) / 255F;
		try {
			FluidRenderHandler.super.renderFluid(pos, level, consumer, block, state);
		} finally {
			alpha[0] = 1;
		}
	}
}
