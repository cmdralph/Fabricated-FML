package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.cmdralph.fabricatedfml.testmod.mixin.EntityEyesAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.client.event.RenderBlockScreenEffectEvent;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** What covers the screen: a block and fire, which mods are asked about, and the overlay of the mod's fluid. */
final class OverlayCheck {
	private static final List<String> ASKED = new ArrayList<>();
	private static boolean listening;
	private static int fluidDrawn;

	private OverlayCheck() {
	}

	/** How the mod's fluid looks. */
	static IClientFluidTypeExtensions oil() {
		return new IClientFluidTypeExtensions() {
			@Override
			public ResourceLocation getStillTexture() {
				return ResourceLocation.withDefaultNamespace("block/water_still");
			}

			@Override
			public ResourceLocation getFlowingTexture() {
				return ResourceLocation.withDefaultNamespace("block/water_flow");
			}

			@Override
			public void renderOverlay(Minecraft minecraft, PoseStack poseStack) {
				fluidDrawn++;
			}
		};
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderBlockScreenEffectEvent.class, event -> {
			if (listening) {
				ASKED.add(event.getOverlayType() + " " + event.getBlockState().getBlock() + " " + event.getBlockPos());
				event.setCanceled(true); // nothing is drawn outside a frame
			}
		});
		ClientChecks.once("overlay", OverlayCheck::cover);
	}

	/** Puts stone and then the mod's fluid where the player's eyes are, and has the game cover the screen. */
	private static @Nullable String cover(Minecraft minecraft, ClientLevel level) {
		BlockPos eyes = BlockPos.containing(minecraft.player.getEyePosition());
		int fire = minecraft.player.getRemainingFireTicks();
		ASKED.clear();
		listening = true;
		try {
			minecraft.player.setRemainingFireTicks(20);
			var stone = ClientChecks.Placed.place(level, eyes, Blocks.STONE.defaultBlockState());
			try {
				ScreenEffectRenderer.renderScreenEffect(minecraft, new PoseStack());
			} finally {
				stone.undo();
			}
			minecraft.player.setRemainingFireTicks(fire);
			if (!ASKED.contains("BLOCK " + Blocks.STONE + " " + eyes)) {
				return "with stone over the eyes and the player alight, the mod was asked about " + ASKED;
			}
			if (ASKED.stream().noneMatch(line -> line.startsWith("FIRE "))) return "the mod was not asked about fire: " + ASKED;
			fluidDrawn = 0;
			var oil = Oil.BLOCK.get().defaultBlockState();
			var around = ClientChecks.Placed.place(level, eyes, oil);
			var above = ClientChecks.Placed.place(level, eyes.above(), oil);
			try {
				((EntityEyesAccess) minecraft.player).ffmltest$updateFluidOnEyes();
				ScreenEffectRenderer.renderScreenEffect(minecraft, new PoseStack());
			} finally {
				above.undo();
				around.undo();
				((EntityEyesAccess) minecraft.player).ffmltest$updateFluidOnEyes();
			}
			return fluidDrawn > 0 ? null : "the mod's fluid over the eyes was never asked for its overlay";
		} finally {
			listening = false;
			minecraft.player.setRemainingFireTicks(fire);
		}
	}
}
