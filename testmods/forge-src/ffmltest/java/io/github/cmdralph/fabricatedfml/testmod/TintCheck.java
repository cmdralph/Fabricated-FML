package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.client.extensions.common.IClientBlockExtensions;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/** The tints of the mod's block and item, whether what is left of the block when it breaks has it too, and the pixels of its block's texture as the game keeps them. */
final class TintCheck {
	private static final int BLOCK_TINT = 0x123456;
	private static final int ITEM_TINT = 0x654321;

	/** What a block's particles have without a tint. */
	private static final float GREY = 0.6F;

	private static boolean dustIsTinted = true;

	private static final class Dust extends TerrainParticle {
		private Dust(ClientLevel level, BlockPos pos) {
			super(level, pos.getX(), pos.getY(), pos.getZ(), 0, 0, 0, FfmlTest.PROBE.get().defaultBlockState(), pos);
		}

		private boolean isRed(float red) {
			return Math.abs(rCol - red) < 0.001F;
		}
	}

	private TintCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterColorHandlersEvent.Block.class,
				event -> event.register((state, level, pos, index) -> BLOCK_TINT, FfmlTest.PROBE.get()));
		modBus.addListener(EventPriority.NORMAL, false, RegisterColorHandlersEvent.Item.class,
				event -> event.register((stack, index) -> ITEM_TINT, FfmlTest.TOKEN.get()));
		ClientChecks.once("tint", TintCheck::tints);
		ClientChecks.once("pixel", (minecraft, level) -> pixels(minecraft));
	}

	/** What the block says of itself on a client. */
	static IClientBlockExtensions probe() {
		return new IClientBlockExtensions() {
			@Override
			public boolean areBreakingParticlesTinted(BlockState state, ClientLevel level, BlockPos pos) {
				return dustIsTinted;
			}
		};
	}

	private static @Nullable String dust(ClientLevel level, BlockPos pos) {
		boolean tinted = new Dust(level, pos).isRed(GREY * (BLOCK_TINT >> 16) / 255);
		dustIsTinted = false;
		boolean plain = new Dust(level, pos).isRed(GREY);
		dustIsTinted = true;
		return tinted && plain ? null : tinted ? "the block's particles are tinted although it says no" : "the block's particles aren't tinted";
	}

	private static @Nullable String tints(Minecraft minecraft, ClientLevel level) {
		BlockPos pos = minecraft.player.blockPosition();
		int block = minecraft.getBlockColors().getColor(FfmlTest.PROBE.get().defaultBlockState(), level, pos, 0);
		int item = minecraft.getItemColors().getColor(new ItemStack(FfmlTest.TOKEN.get()), 0);
		int water = minecraft.getBlockColors().getColor(Blocks.WATER.defaultBlockState(), level, pos, 0);
		if (block != BLOCK_TINT || item != ITEM_TINT) {
			return "the mod's block is tinted " + Integer.toHexString(block) + " and its item " + Integer.toHexString(item);
		}
		return water == BiomeColors.getAverageWaterColor(level, pos) ? dust(level, pos)
				: "the game's water is tinted " + Integer.toHexString(water) + ", not as its biome says";
	}

	/** Two pixels of the texture, whose colour the game keeps with red in the low byte. */
	private static @Nullable String pixels(Minecraft minecraft) {
		TextureAtlasSprite sprite = minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(FfmlTest.id("block/probe"));
		int first = sprite.getPixelRGBA(0, 0, 0);
		int second = sprite.getPixelRGBA(0, 1, 0);
		return first == 0xFF1E140A && second == 0xFF3C3228 ? null
				: "the texture's first two pixels read " + Integer.toHexString(first) + " and " + Integer.toHexString(second);
	}
}
