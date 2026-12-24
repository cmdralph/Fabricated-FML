package io.github.cmdralph.fabricatedfml.probe;

import com.mojang.brigadier.CommandDispatcher;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import org.jspecify.annotations.Nullable;

/**
 * The probe of a server, one job after another over many ticks, so that the server never stalls: what the mods have
 * added, then each block, entity, item and menu type of theirs. "tried" says how many of each there were, so that a side
 * that stopped early can't look like one where all is well.
 */
final class ServerProbe {
	private final Findings findings;
	private final Deque<BooleanSupplier> jobs = new ArrayDeque<>();
	private @Nullable TestArea area;
	private int settle;

	ServerProbe(MinecraftServer server, @Nullable CommandDispatcher<CommandSourceStack> commands, int settle) {
		this.settle = settle;
		findings = new Findings("server", server.getServerDirectory());
		jobs.add(() -> {
			new ServerContent(server, findings).list(commands);
			return true;
		});
		if (Boolean.getBoolean("ffml.probe.list")) {
			return;
		}
		jobs.add(() -> {
			area = new TestArea(server.overworld());
			tries(area);
			return true;
		});
	}

	private void tries(TestArea area) {
		ThingProbe things = new ThingProbe(area, findings);
		jobs.add(new BlockProbe(area, findings, tried("blocks", BuiltInRegistries.BLOCK)));
		jobs.add(each(tried("entities", BuiltInRegistries.ENTITY_TYPE), 16, things::entity));
		jobs.add(each(tried("items", BuiltInRegistries.ITEM), 64, things::item));
		jobs.add(each(tried("menus", BuiltInRegistries.MENU), 16, things::menu));
	}

	private List<Identifier> tried(String name, Registry<?> registry) {
		List<Identifier> ids = registry.keySet().stream().filter(Findings::wanted).sorted().toList();
		findings.section("tried").put(name, ids.size());
		return ids;
	}

	private static BooleanSupplier each(List<Identifier> ids, int perTick, Consumer<Identifier> action) {
		Iterator<Identifier> remaining = ids.iterator();
		return () -> {
			for (int i = 0; i < perTick && remaining.hasNext(); i++) {
				action.accept(remaining.next());
			}
			return !remaining.hasNext();
		};
	}

	/** One tick's work; true once the findings are written. */
	boolean tick() {
		if (settle > 0) {
			settle--;
			return false;
		}
		BooleanSupplier job = jobs.getFirst();
		boolean[] done = {false};
		String error = findings.attempt(() -> {
			if (area != null) {
				area.load();
			}
			done[0] = job.getAsBoolean();
		});
		if (error != null) {
			Findings.LOGGER.error("PROBE stopped a job: {}", error);
			findings.section("errors").put("job with " + (jobs.size() - 1) + " after it", error);
		}
		if (done[0] || error != null) {
			jobs.removeFirst();
		}
		if (!jobs.isEmpty()) {
			return false;
		}
		if (area != null) {
			area.leave();
		}
		findings.write();
		return true;
	}
}
