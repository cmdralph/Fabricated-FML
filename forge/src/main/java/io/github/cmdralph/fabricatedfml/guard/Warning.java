package io.github.cmdralph.fabricatedfml.guard;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.bridge.WorldGuard.Findings;
import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.config.Config;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord;
import io.github.cmdralph.fabricatedfml.core.world.WorldRecord.Missing;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** What a player or a server's owner reads when a world would lose mods. */
public final class Warning {
	/** What fits on a small screen with the lines wrapped. */
	private static final int SHOWN = 4;
	private static final int SHOWN_REASON = 60;
	private static final int MAX_REASON = 600;

	private Warning() {
	}

	/** For the console, which has English only. */
	public static String forConsole(Findings findings) {
		if (findings.damaged() != null) {
			return "Not starting: the list of mods this world was played with can't be read (" + Lines.clean(findings.damaged(), MAX_REASON)
					+ "). Restore " + WorldRecord.FILE + " in the world's folder from a backup, or delete it to go on without the check.";
		}
		StringBuilder text = new StringBuilder("Not starting: this world was last played with mods that aren't loaded now, and anything they added to it would be lost:");
		for (Missing one : findings.missing()) {
			text.append("\n  - ").append(name(one)).append(": ").append(one.reason().isEmpty() ? "not installed" : Lines.clean(one.reason(), MAX_REASON));
		}
		if (!findings.unread().isEmpty()) text.append("\nThese jars are there but can't be used, and may be why:");
		for (String jar : findings.unread()) text.append("\n  - ").append(Lines.clean(jar, MAX_REASON));
		text.append("\nInstall them again. If they are gone on purpose, back up the world and add ").append(quoted(findings.missing().stream().map(Missing::id)))
				.append(" to the list confirmedMissingMods in config/").append(Config.FILE_NAME).append('.');
		for (String problem : findings.settings()) text.append("\nA problem with that file: ").append(Lines.clean(problem, MAX_REASON));
		return text.toString();
	}

	/** What a server that does start should tell its owner, one line each. */
	public static List<String> notes(Findings findings) {
		List<String> notes = new ArrayList<>();
		for (Missing one : findings.confirmed()) {
			notes.add("Starting this world without " + name(one) + ", as config/" + Config.FILE_NAME + " confirms. Anything it added to the world is lost.");
		}
		if (!findings.spent().isEmpty()) {
			notes.add("Take " + quoted(findings.spent().stream()) + " out of confirmedMissingMods in config/" + Config.FILE_NAME
					+ ": this world doesn't miss it now, and its next loss would go unnoticed.");
		}
		return notes;
	}

	private static String quoted(Stream<String> ids) {
		return ids.map(id -> '"' + Lines.clean(id, SHOWN_REASON) + '"').collect(Collectors.joining(", "));
	}

	public static Component forScreen(Findings findings) {
		if (findings.damaged() != null) return Component.translatable("fabricated-fml.guard.damaged", WorldRecord.FILE);
		int all = findings.missing().size();
		MutableComponent text = Component.translatable("fabricated-fml.guard.missing", all).append("\n");
		for (Missing one : findings.missing().subList(0, Math.min(SHOWN, all))) {
			text.append("\n").append(one.reason().isEmpty() ? Component.translatable("fabricated-fml.guard.not_installed", plain(name(one)))
					: Component.translatable("fabricated-fml.guard.disabled", plain(name(one)), plain(Lines.clean(one.reason(), SHOWN_REASON))));
		}
		if (!findings.unread().isEmpty()) text.append("\n").append(Component.translatable("fabricated-fml.guard.unread", findings.unread().size()));
		if (all > SHOWN) text.append("\n").append(Component.translatable("fabricated-fml.guard.more", all - SHOWN));
		return text;
	}

	/** Without colour codes, which a mod's or a downloaded world's texts may hold. */
	private static String plain(String text) {
		return ChatFormatting.stripFormatting(text);
	}

	private static String name(Missing one) {
		String name = one.mod().name().isEmpty() ? one.id() : one.mod().name() + " (" + one.id() + ")";
		if (!one.mod().version().isEmpty()) name += " " + one.mod().version();
		return one.along().isEmpty() ? name : name + " with " + Lines.clean(String.join(", ", one.along()), SHOWN_REASON);
	}
}
