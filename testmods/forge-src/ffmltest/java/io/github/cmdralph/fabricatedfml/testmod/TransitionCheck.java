package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;

/** What the client's mods see of the player: it logs in, goes to the nether and comes back. */
final class TransitionCheck {
	private static int logins;
	private static int changes;

	private TransitionCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientPlayerNetworkEvent.LoggingIn.class, event -> {
			if (event.getPlayer() != null && event.getConnection() != null) logins++;
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientPlayerNetworkEvent.Clone.class, event -> {
			if (event.getOldPlayer().level() != event.getNewPlayer().level()) changes++;
		});
		ClientChecks.atEnd("transition", () -> logins == 1 && changes == 2 ? null
				: "the player logged in " + logins + " times and " + changes + " players took another's place in another level");
	}
}
