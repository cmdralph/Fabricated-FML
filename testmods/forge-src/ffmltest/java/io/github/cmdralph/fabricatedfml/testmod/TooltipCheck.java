package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.datafixers.util.Either;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.minecraftforge.client.event.RenderTooltipEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/** A line and a picture that a mod adds to an item's tooltip, the picture drawn by a component the mod registers. */
final class TooltipCheck {
	private static final String LINE = "a line of ffmltest";

	/** What the mod adds to the tooltip's elements. */
	private record Note() implements TooltipComponent {
	}

	/** How it is drawn. */
	private static final class Picture implements ClientTooltipComponent {
		private static int drawn;

		@Override
		public int getHeight() {
			return 8;
		}

		@Override
		public int getWidth(Font font) {
			return 8;
		}

		@Override
		public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
			drawn++;
		}
	}

	private static boolean gathered;
	private static boolean drawnWith;

	private TooltipCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterClientTooltipComponentFactoriesEvent.class,
				event -> event.register(Note.class, note -> new Picture()));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ItemTooltipEvent.class, event -> {
			if (event.getItemStack().is(Content.STICKY.get())) event.getToolTip().add(Component.literal(LINE));
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderTooltipEvent.GatherComponents.class, event -> {
			if (!event.getItemStack().is(Content.STICKY.get())) return;
			gathered = event.getTooltipElements().stream()
					.anyMatch(element -> element.left().filter(text -> text.getString().equals(LINE)).isPresent());
			event.getTooltipElements().add(Either.right(new Note()));
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderTooltipEvent.Pre.class, event -> {
			if (event.getItemStack().is(Content.STICKY.get())) {
				drawnWith = event.getComponents().stream().anyMatch(Picture.class::isInstance);
			}
		});
		ClientChecks.once("tooltip", (minecraft, level) -> draw(minecraft));
	}

	private static @Nullable String draw(Minecraft minecraft) {
		GuiGraphics graphics = new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
		graphics.renderTooltip(minecraft.font, new ItemStack(Content.STICKY.get()), 10, 20);
		graphics.flush();
		if (!gathered) return "the line added by ItemTooltipEvent was not among the elements gathered";
		if (!drawnWith) return "RenderTooltipEvent.Pre did not come with the mod's picture";
		return Picture.drawn > 0 ? null : "the mod's picture was never drawn";
	}
}
