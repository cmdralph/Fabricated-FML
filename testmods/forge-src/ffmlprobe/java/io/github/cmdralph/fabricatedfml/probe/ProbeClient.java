package io.github.cmdralph.fabricatedfml.probe;

import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/**
 * The probe of a client: once, a few seconds into a world, what the mods have added to it, and then the {@link Looks} the
 * run asks for. The mods' GUI overlays are those that were drawn until then. With {@code -Dffml.probe.stop=true} it closes
 * the game after that, as a player would.
 */
final class ProbeClient {
	private static final int WORLD_TICKS = 60;
	/** How long it waits for the HUD, which a slow client draws late and a mod may leave out altogether. */
	private static final int HUD_TICKS = 200;

	private final Set<String> overlays = new TreeSet<>();
	/** The overlay that a frame of the HUD began with; once it comes again, all of them have been drawn. */
	private @Nullable ResourceLocation first;
	private boolean drawn;
	private int ticks;
	private boolean done;
	private @Nullable AbstractButton open;

	private ProbeClient() {
	}

	/** Listens for what the client does; called once, by the mod's constructor. */
	static void start() {
		ProbeClient client = new ProbeClient();
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, client::tick);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ScreenEvent.Init.Post.class, client::asked);
		// Before anyone cancels one, which keeps it from being drawn but not from being there.
		MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, RenderGuiOverlayEvent.Pre.class,
				event -> client.seen(event.getOverlay().id()));
	}

	private void seen(ResourceLocation overlay) {
		if (done) {
			return;
		}
		if (first == null) {
			first = overlay;
		} else if (first.equals(overlay)) {
			drawn = true;
		}
		if (Findings.wanted(overlay)) {
			overlays.add(overlay.toString());
		}
	}

	/** The client asks before it opens a world with a mod's dimension, and nobody is there to answer. */
	private void asked(ScreenEvent.Init.Post event) {
		if (event.getScreen() instanceof BackupConfirmScreen) {
			String label = Component.translatable("selectWorld.backupJoinSkipButton").getString();
			for (GuiEventListener one : event.getListenersList()) {
				if (one instanceof AbstractButton button && button.getMessage().getString().equals(label)) {
					open = button;
				}
			}
		}
	}

	private void tick(TickEvent.ClientTickEvent event) {
		if (event.phase != TickEvent.Phase.END) {
			return;
		}
		if (open != null) {
			AbstractButton button = open;
			open = null;
			button.onPress();
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (done || minecraft.level == null || minecraft.player == null || ++ticks < (drawn ? WORLD_TICKS : HUD_TICKS)) {
			return;
		}
		done = true;
		Findings findings = new Findings("client", minecraft.gameDirectory.toPath());
		findings.guard("client content", () -> new ClientContent(minecraft, findings).list());
		findings.list("gui_layers", overlays.stream().toList());
		new Looks(minecraft, findings).run();
		findings.write();
		if (Boolean.getBoolean("ffml.probe.stop")) {
			minecraft.stop();
		}
	}
}
