package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.LogicalSide;
import org.jetbrains.annotations.Nullable;

/** The client's tick and the render tick come at the start and at the end, by turns. */
final class ClientTicksCheck {
	/**
	 * One kind of tick: how often it ended, and whether each had both ends. While a world loads, the game draws and ticks
	 * from inside a frame, and the first ticks may have started before Forge posted events.
	 */
	private static final class Turns {
		private static final int NESTED = 3;
		private int open;
		private int least;
		private int most;
		private int ended;
		private @Nullable String problem;

		void see(TickEvent event) {
			boolean start = event.phase == TickEvent.Phase.START;
			open += start ? 1 : -1;
			least = Math.min(least, open);
			most = Math.max(most, open);
			if (most - least > NESTED) problem = "of " + event.type + " ticks, more " + (start ? "started than ended" : "ended than started");
			if (event.side != LogicalSide.CLIENT) problem = "a " + event.type + " tick was of the " + event.side;
			if (!start) ended++;
		}
	}

	private ClientTicksCheck() {
	}

	static void register() {
		Turns client = new Turns();
		Turns render = new Turns();
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, client::see);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.RenderTickEvent.class, render::see);
		ClientChecks.atEnd("clientticks", () -> {
			if (client.problem != null) return client.problem;
			if (render.problem != null) return render.problem;
			return client.ended >= 40 && render.ended >= 2 ? null
					: "only " + client.ended + " client ticks and " + render.ended + " frames ended";
		});
	}
}
