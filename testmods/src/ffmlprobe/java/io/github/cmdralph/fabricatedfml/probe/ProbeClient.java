package io.github.cmdralph.fabricatedfml.probe;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jspecify.annotations.Nullable;

/**
 * The probe of a client: once, a few seconds into a world, what the mods have added to it, and then the {@link Looks} the
 * run asks for. The mods' GUI layers are those that were drawn until then. With {@code -Dffml.probe.stop=true} it closes
 * the game after that, as a player would.
 */
@Mod(value = FfmlProbe.ID, dist = Dist.CLIENT)
public final class ProbeClient {
	private static final int WORLD_TICKS = 60;
	/** How long it waits for the HUD, which a slow client draws late and a mod may leave out altogether. */
	private static final int HUD_TICKS = 200;
	/** The event that comes for each layer, under the name it has up to Minecraft 26.3 and since 26.4. */
	private static final String[] LAYER_EVENTS = {"net.neoforged.neoforge.client.event.RenderGuiLayerEvent$Pre",
			"net.neoforged.neoforge.client.event.RenderHudLayerEvent$Pre"};

	private final Set<String> layers = new TreeSet<>();
	/** The layer that a frame of the HUD began with; once it comes again, all layers have been drawn. */
	private @Nullable Identifier first;
	private boolean drawn;
	private int ticks;
	private boolean done;
	private @Nullable AbstractButton open;

	public ProbeClient() {
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, this::tick);
		NeoForge.EVENT_BUS.addListener(ScreenEvent.Init.Post.class, this::asked);
		for (String name : LAYER_EVENTS) {
			try {
				watch(Class.forName(name).asSubclass(Event.class));
			} catch (ClassNotFoundException e) {
				// The other name's version.
			}
		}
	}

	private <T extends Event> void watch(Class<T> type) {
		try {
			Method layer = type.getMethod("getName");
			NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, type, event -> {
				try {
					if (!done && layer.invoke(event) instanceof Identifier id) {
						seen(id);
					}
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}
			});
		} catch (NoSuchMethodException e) {
			throw new IllegalStateException(e);
		}
	}

	private void seen(Identifier layer) {
		if (first == null) {
			first = layer;
		} else if (first.equals(layer)) {
			drawn = true;
		}
		if (Findings.wanted(layer)) {
			layers.add(layer.toString());
		}
	}

	/** NeoForge's client asks before it opens a world with a mod's dimension, and nobody is there to answer. */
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

	private void tick(ClientTickEvent.Post event) {
		if (open != null) {
			AbstractButton button = open;
			open = null;
			button.onPress(new MouseButtonInfo(0, 0));
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (done || minecraft.level == null || minecraft.player == null || ++ticks < (drawn ? WORLD_TICKS : HUD_TICKS)) {
			return;
		}
		done = true;
		Findings findings = new Findings("client", minecraft.gameDirectory.toPath());
		findings.guard("client content", () -> new ClientContent(minecraft, findings).list());
		findings.list("gui_layers", layers.stream().toList());
		new Looks(minecraft, findings).run();
		findings.write();
		if (Boolean.getBoolean("ffml.probe.stop")) {
			minecraft.stop();
		}
	}
}
