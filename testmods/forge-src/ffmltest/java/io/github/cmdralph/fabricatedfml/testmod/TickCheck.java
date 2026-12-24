package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** The events of a tick of the server, of its overworld and of a player, each at its start and at its end. */
final class TickCheck {
	private static final List<String> NOW = new ArrayList<>();
	private static List<String> last = List.of();
	private static @Nullable FakePlayer watched;
	private static final List<TickEvent.Phase> PLAYER = new ArrayList<>();

	private TickCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ServerTickEvent.class, event -> {
			if (event.phase == TickEvent.Phase.START) NOW.clear();
			NOW.add("server " + event.phase);
			if (event.phase == TickEvent.Phase.END) last = List.copyOf(NOW);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.LevelTickEvent.class, event -> {
			if (!event.level.isClientSide() && event.level.dimension() == Level.OVERWORLD) NOW.add("level " + event.phase);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.PlayerTickEvent.class, event -> {
			if (event.player == watched) PLAYER.add(event.phase);
		});
	}

	static void check(ServerLevel level) {
		Checks.run("ticks", level, () -> problem(level));
	}

	private static @Nullable String problem(ServerLevel level) {
		// Asked after a tick of the server, so that the last tick is a whole one.
		if (!last.equals(List.of("server START", "level START", "level END", "server END"))) {
			return "a tick of the server brought the events " + last;
		}
		FakePlayer player = Players.fake(level, "ticker");
		watched = player;
		try {
			player.doTick();
		} finally {
			watched = null;
		}
		return PLAYER.equals(List.of(TickEvent.Phase.START, TickEvent.Phase.END)) ? null
				: "a player's tick brought the phases " + PLAYER;
	}
}
