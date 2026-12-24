package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.LogicalSide;
import org.jetbrains.annotations.Nullable;

/** The client's tick and the render tick come at the start and at the end, by turns. */
final class ClientTicksCheck {
	/** One kind of tick: how often it ended, and whether a start or an end came out of turn. */
	private static final class Turns {
		private boolean started;
		private boolean joined; // the listener may be added between a start and its end
		private int ended;
		private @Nullable String problem;

		void see(TickEvent event) {
			boolean start = event.phase == TickEvent.Phase.START;
			if (joined && start == started) problem = "two " + event.type + " ticks " + (start ? "started" : "ended") + " in a row";
			if (event.side != LogicalSide.CLIENT) problem = "a " + event.type + " tick was of the " + event.side;
			if (!start && joined) ended++;
			joined |= start;
			started = start;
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
