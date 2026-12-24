package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** A block of the mod's hides the face of the glass beside it, and has water beside it draw its overlay. */
final class FacesCheck {
	/** Takes the vertices of a fluid, and notes whether any lies within a sprite. */
	private static final class Within implements VertexConsumer {
		private final TextureAtlasSprite sprite;
		private boolean found;

		private Within(TextureAtlasSprite sprite) {
			this.sprite = sprite;
		}

		@Override
		public VertexConsumer uv(float u, float v) {
			found |= u > sprite.getU0() && u < sprite.getU1() && v > sprite.getV0() && v < sprite.getV1();
			return this;
		}

		@Override
		public VertexConsumer vertex(double x, double y, double z) {
			return this;
		}

		@Override
		public VertexConsumer color(int red, int green, int blue, int alpha) {
			return this;
		}

		@Override
		public VertexConsumer overlayCoords(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer uv2(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer normal(float x, float y, float z) {
			return this;
		}

		@Override
		public void endVertex() {
		}

		@Override
		public void defaultColor(int red, int green, int blue, int alpha) {
		}

		@Override
		public void unsetDefaultColor() {
		}
	}

	private FacesCheck() {
	}

	static void register() {
		ClientChecks.once("faces", (minecraft, level) -> {
			BlockPos pos = ClientChecks.besideEyes(minecraft, 2);
			var porous = ClientChecks.Placed.place(level, pos.east(), Porous.BLOCK.get().defaultBlockState());
			try {
				String problem = hidden(level, pos);
				return problem != null ? problem : overlaid(minecraft, level, pos);
			} finally {
				Porous.hides = false;
				porous.undo();
			}
		});
	}

	private static @Nullable String hidden(ClientLevel level, BlockPos pos) {
		BlockState glass = Blocks.GLASS.defaultBlockState();
		var placed = ClientChecks.Placed.place(level, pos, glass);
		try {
			boolean shown = Block.shouldRenderFace(glass, level, pos, Direction.EAST, pos.east());
			Porous.hides = true;
			boolean kept = Block.shouldRenderFace(glass, level, pos, Direction.EAST, pos.east());
			return shown && !kept ? null : "the face of glass beside the block is " + (shown ? "drawn" : "not drawn")
					+ " when the block says nothing and " + (kept ? "drawn" : "not drawn") + " when it hides it";
		} finally {
			placed.undo();
		}
	}

	private static @Nullable String overlaid(Minecraft minecraft, ClientLevel level, BlockPos pos) {
		Within vertices = new Within(minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
				.apply(ResourceLocation.withDefaultNamespace("block/water_overlay")));
		var placed = ClientChecks.Placed.place(level, pos, Blocks.WATER.defaultBlockState());
		try {
			Porous.asked = false;
			BlockState water = level.getBlockState(pos);
			minecraft.getBlockRenderer().renderLiquid(pos, level, vertices, water, water.getFluidState());
		} finally {
			placed.undo();
		}
		return Porous.asked && vertices.found ? null : "water beside the block " + (Porous.asked ? "asked" : "did not ask")
				+ " for its overlay and " + (vertices.found ? "drew" : "did not draw") + " it";
	}
}
