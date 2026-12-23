package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Objects;

import io.github.cmdralph.fabricatedfml.bridge.LateFailures;
import net.neoforged.fml.ModLoader;
import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.fml.loading.progress.StartupNotificationManager;
import net.neoforged.neoforgespi.language.IModInfo;

/**
 * What NeoForge gives up loading for, which ends the launch as it does there. The report, written before, and the world
 * guard are told which mods it was.
 */
public final class LoadingFailures {
	private LoadingFailures() {
	}

	/** FML says so as it gives up on what failed while mods were made or set up; its call is redirected here. */
	public static void modLoaderMessage(String message) {
		StartupNotificationManager.modLoaderMessage(message);
		for (ModLoadingIssue issue : ModLoader.getLoadingErrors()) {
			if (issue.affectedMod() != null) add(issue.affectedMod(), Objects.requireNonNullElse(issue.cause(), issue.translationKey()));
		}
	}

	static void add(IModInfo mod, Object problem) {
		LateFailures.add(mod.getModId(), "NeoForge ends the launch because it failed: " + problem);
	}
}
