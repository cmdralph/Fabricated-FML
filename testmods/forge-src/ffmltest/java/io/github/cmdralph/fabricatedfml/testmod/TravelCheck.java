package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/** What the server's mods hear of a player that goes to the nether and comes back, which needs a client. */
final class TravelCheck {
	private static volatile boolean went;

	private TravelCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.PlayerChangedDimensionEvent.class, event -> {
			if (event.getFrom() == Level.OVERWORLD && event.getTo() == Level.NETHER) {
				went = true;
			} else if (went && event.getFrom() == Level.NETHER && event.getTo() == Level.OVERWORLD) {
				Checks.report("travel", event.getEntity().level(), null);
			}
		});
	}
}
