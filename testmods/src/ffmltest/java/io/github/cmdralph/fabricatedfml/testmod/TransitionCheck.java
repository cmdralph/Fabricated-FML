package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionTransitionScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** What the client's mods see of a player that goes to the nether and comes back. */
public final class TransitionCheck {
	private static int screens;
	private static int players;
	private static boolean visited;

	private TransitionCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(RegisterDimensionTransitionScreenEvent.class,
				event -> event.registerConditionalEffect(Level.NETHER, Level.OVERWORLD, (tracker, reason) -> {
					screens++;
					return new LevelLoadingScreen(tracker, reason);
				}));
		NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.Clone.class, event -> {
			if (event.getOldPlayer().level() != event.getNewPlayer().level()) players++;
		});
	}

	public static void tick(ClientLevel level) {
		if (level.dimension() == Level.NETHER) {
			visited = true;
		} else if (visited) {
			// The way back has no screen of the mod's.
			Checks.report("transition", level, screens == 1 && players == 2 ? null
					: "the mod's screen was asked for " + screens + " times and " + players + " players took another's place");
		}
	}
}
