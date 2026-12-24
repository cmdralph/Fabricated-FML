package io.github.cmdralph.fabricatedfml.forge;

import java.io.File;
import java.util.Objects;

import io.github.cmdralph.fabricatedfml.bridge.LateFailures;
import net.minecraftforge.logging.CrashReportExtender;
import net.minecraftforge.fml.LoadingFailedException;
import net.minecraftforge.fml.ModLoadingException;
import net.minecraftforge.forgespi.language.IModInfo;
import org.apache.logging.log4j.Logger;

/**
 * What Forge gives up loading for, which ends the launch or stops at its error screen, as it does there. The report,
 * written before, and the world guard are told which mods it was.
 */
public final class LoadingFailures {
	private LoadingFailures() {
	}

	public static void add(IModInfo mod, Object problem) {
		LateFailures.add(mod.getModId(), "it failed while Forge loaded it: " + problem);
	}

	/**
	 * Forge writes this report as it gives up, on both sides, for what failed while mods were made or set up; its calls
	 * are redirected here (see {@code runtime.rules}).
	 */
	public static File dumpModLoadingCrashReport(Logger logger, LoadingFailedException failed, File gameDir) {
		for (ModLoadingException error : failed.getErrors()) {
			if (error.getModInfo() != null) add(error.getModInfo(), Objects.requireNonNullElse(error.getCause(), error.getMessage()));
		}
		return CrashReportExtender.dumpModLoadingCrashReport(logger, failed, gameDir);
	}
}
