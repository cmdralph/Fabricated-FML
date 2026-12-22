package io.github.cmdralph.fabricatedfml.guard;

import java.util.List;

import io.github.cmdralph.fabricatedfml.bridge.WorldGuard.Findings;
import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.report.Report;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord.Missing;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** What a player or a server's owner reads when a world would lose mods. */
public final class Warning {
	private static final int SHOWN = 6;
	private static final int MAX_REASON = 120;

	private Warning() {
	}

	/** For the console, which has English only. */
	public static String forConsole(Findings findings) {
		if (findings.damaged() != null) {
			return "Not starting: the list of mods this world was played with can't be read (" + findings.damaged() + "). Restore "
					+ WorldRecord.FILE + " in the world's folder from a backup, or delete it to go on without the check.";
		}
		StringBuilder text = new StringBuilder("Not starting: this world was last played with mods that aren't loaded now, and what they added to it would be lost:");
		for (Missing one : findings.missing()) {
			text.append("\n  - ").append(name(one)).append(": ").append(one.reason().isEmpty() ? "not installed" : Report.clean(one.reason(), 600));
		}
		List<String> ids = findings.missing().stream().map(one -> '"' + one.id() + '"').toList();
		return text.append("\nInstall them again, or if they are gone on purpose, back up the world and set \"confirmedMissingMods\": [")
				.append(String.join(", ", ids)).append("] in config/").append(Config.FILE_NAME).append('.').toString();
	}

	public static Component forScreen(Findings findings) {
		if (findings.damaged() != null) return Component.translatable("fabricated-fml.guard.damaged", WorldRecord.FILE);
		MutableComponent text = Component.translatable("fabricated-fml.guard.missing").append("\n");
		for (Missing one : findings.missing().subList(0, Math.min(SHOWN, findings.missing().size()))) {
			text.append("\n").append(one.reason().isEmpty() ? Component.translatable("fabricated-fml.guard.not_installed", name(one))
					: Component.translatable("fabricated-fml.guard.disabled", name(one), Report.clean(one.reason(), MAX_REASON)));
		}
		int more = findings.missing().size() - SHOWN;
		if (more > 0) text.append("\n").append(Component.translatable("fabricated-fml.guard.more", more));
		return text;
	}

	private static String name(Missing one) {
		String name = one.mod().name().isEmpty() ? one.id() : one.mod().name() + " (" + one.id() + ")";
		return one.mod().version().isEmpty() ? name : name + " " + one.mod().version();
	}
}
