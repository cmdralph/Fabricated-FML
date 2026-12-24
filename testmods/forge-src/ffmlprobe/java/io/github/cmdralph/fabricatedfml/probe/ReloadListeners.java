package io.github.cmdralph.fabricatedfml.probe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/** The reload listeners that mods give a server, and how the ones of either side are written down. */
final class ReloadListeners {
	/** Of the game's, the platform's, Fabric API's and ours: what they add is no mod's, and ours lists them otherwise. */
	private static final String[] NOT_MODS = {"net.minecraft.", "com.mojang.", "net.minecraftforge.", "net.fabricmc.",
			"io.github.cmdralph.fabricatedfml."};

	private final List<PreparableReloadListener> server = new ArrayList<>();

	/** The last to hear the event, which by then holds what every mod has added. */
	void watchServer() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, AddReloadListenerEvent.class, event -> {
			server.clear();
			server.addAll(event.getListeners());
		});
	}

	void list(Findings findings) {
		write(findings, server);
	}

	/** Each mod's listeners by class, so that one a mod adds twice is there twice. */
	static void write(Findings findings, Collection<?> listeners) {
		findings.list("reload_listeners", listeners.stream().map(Object::getClass).map(Class::getName)
				.filter(ReloadListeners::ofAMod).map(findings::clean).toList());
	}

	private static boolean ofAMod(String name) {
		for (String prefix : NOT_MODS) {
			if (name.startsWith(prefix)) {
				return false;
			}
		}
		return true;
	}
}
