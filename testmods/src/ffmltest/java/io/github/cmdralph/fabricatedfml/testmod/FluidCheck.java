package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.reflect.Proxy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.jspecify.annotations.Nullable;

/** What the game draws of water beside {@link PorousBlock}, counted as it is handed over. */
final class FluidCheck {
	/** What one drawing of the water handed over: how much, and how much of it with the overlay's sprite. */
	private static final class Drawn {
		private final TextureAtlasSprite sprite;
		private int all;
		private int overlay;

		private Drawn(TextureAtlasSprite sprite) {
			this.sprite = sprite;
		}

		private void add(float u, float v) {
			all++;
			if (u >= sprite.getU0() && u <= sprite.getU1() && v >= sprite.getV0() && v <= sprite.getV1()) {
				overlay++;
			}
		}
	}

	private FluidCheck() {
	}

	static @Nullable String find(Level level) throws ReflectiveOperationException {
		ClientLevel world = (ClientLevel) level;
		BlockPos pos = Minecraft.getInstance().player.blockPosition().above(20);
		BlockPos north = pos.north();
		BlockPos east = pos.east();
		BlockState water = Blocks.WATER.defaultBlockState();
		BlockState porous = PorousBlock.POROUS.get().defaultBlockState();
		Drawn alone;
		Drawn hidden;
		Drawn covered;
		try {
			// The client's own world, for the length of this method.
			world.setBlock(pos, water, Block.UPDATE_CLIENTS);
			alone = draw(world, pos, water);
			world.setBlock(north, porous, Block.UPDATE_CLIENTS);
			hidden = draw(world, pos, water);
			world.setBlock(north, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
			world.setBlock(east, porous, Block.UPDATE_CLIENTS);
			covered = draw(world, pos, water);
		} finally {
			for (Direction side : new Direction[] {Direction.NORTH, Direction.EAST}) {
				world.setBlock(pos.relative(side), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
			}
			world.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		}
		if (alone.all == 0 || alone.overlay != 0) {
			return "water on its own handed over " + alone.all + ", " + alone.overlay + " of it with the overlay";
		} else if (hidden.all >= alone.all) {
			return "a block that hides the face towards it left " + hidden.all + " of " + alone.all;
		}
		return covered.overlay > 0 ? null : "a block that asks for the fluid's overlay got none";
	}

	/** The game hands over vertices up to 26.3 and whole quads from 26.4 on, so both are proxies. */
	private static Drawn draw(ClientLevel level, BlockPos pos, BlockState water) throws ReflectiveOperationException {
		FluidRenderer renderer = new FluidRenderer(Minecraft.getInstance().getModelManager().getFluidStateModelSet());
		TextureAtlasSprite overlay = Minecraft.getInstance().getModelManager().getFluidStateModelSet()
				.get(Fluids.WATER.defaultFluidState()).overlayMaterial().sprite();
		Drawn drawn = new Drawn(overlay);
		ClassLoader loader = FluidCheck.class.getClassLoader();
		Object vertices = Proxy.newProxyInstance(loader, new Class<?>[] {VertexConsumer.class}, (proxy, method, arguments) -> {
			// The vertex and all it has at once: place, colour, then where on the atlas.
			if (method.getName().equals("addVertex") && arguments.length > 5) {
				drawn.add((float) arguments[4], (float) arguments[5]);
			}
			return method.getReturnType() == VertexConsumer.class ? proxy : null;
		});
		Class<?> type = Class.forName(FluidRenderer.class.getName() + "$Output", true, loader);
		Object output = Proxy.newProxyInstance(loader, new Class<?>[] {type}, (proxy, method, arguments) -> {
			if (method.getName().equals("put")) {
				// The game gives these no material.
				long corner = ((BakedQuad) arguments[4]).packedUV0();
				drawn.add(UVPair.unpackU(corner), UVPair.unpackV(corner));
			}
			return method.getName().equals("getBuilder") ? vertices : null;
		});
		for (var method : FluidRenderer.class.getMethods()) {
			if (method.getName().equals("tesselate")) {
				method.invoke(renderer, level, pos, output, water, water.getFluidState());
			}
		}
		return drawn;
	}
}
