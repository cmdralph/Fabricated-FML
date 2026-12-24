/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from the class of the same name in Forge (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.minecraftforge.fml.loading;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;

import com.mojang.logging.LogUtils;
import cpw.mods.modlauncher.Launcher;
import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.INameMappingService;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.moddiscovery.BackgroundScanHandler;
import net.minecraftforge.fml.loading.moddiscovery.FabricMods;
import net.minecraftforge.fml.loading.moddiscovery.JarProvider;
import net.minecraftforge.fml.loading.moddiscovery.MinecraftFile;
import net.minecraftforge.fml.loading.moddiscovery.ModFile;
import net.minecraftforge.fml.loading.targets.CommonLaunchHandler;
import net.minecraftforge.fml.loading.targets.ForgeClientLaunchHandler;
import net.minecraftforge.fml.loading.targets.ForgeServerLaunchHandler;
import net.minecraftforge.forgespi.locating.IModFile;
import net.minecraftforge.forgespi.locating.ModFileLoadingException;
import org.slf4j.Logger;

/**
 * Stands in for FML's loader: Fabric Loader has the classes, and Fabricated-FML has chosen, checked and translated the
 * mods, so this only builds the mod list and what mods ask it for. The list is built at the first question about it, since
 * a mixin plugin may ask before the game runs; the rest is answered from what the launch decided.
 */
public class FMLLoader {
	private static final Logger LOGGER = LogUtils.getLogger();
	/** Of the Forge that the mods are translated for, which its installer is told on the command line. */
	private static final String MCP_VERSION = "20230612.114412";
	private static final String FORGE_GROUP = "net.minecraftforge";

	public static Runnable progressWindowTick = () -> { };
	public static BackgroundScanHandler backgroundScanHandler;
	private static LanguageLoadingProvider languageLoadingProvider;
	private static boolean starting;

	private static final class Versions {
		private static final VersionInfo INFO = new VersionInfo(LaunchState.get().platformVersion(), LaunchState.get().minecraft(), MCP_VERSION,
				FORGE_GROUP);
	}

	private static final class Handler {
		private static final CommonLaunchHandler HANDLER = LaunchState.get().client() ? new ForgeClientLaunchHandler()
				: new ForgeServerLaunchHandler();
	}

	/**
	 * Builds the mod list as FML does once it has found the mods. Those who ask on other threads wait until it is there; the
	 * building itself may ask.
	 */
	static synchronized void start() {
		if (starting) return;
		starting = true;
		LaunchState state = LaunchState.get();
		// Asking for the launcher sets it up, with what mods read of the environment.
		LOGGER.info("Forge Mod Loader on Fabric, Forge {}, ModLauncher {}", state.platformVersion(), getLauncherInfo());
		FMLPaths.GAMEDIR.get();
		JarProvider provider = new JarProvider();
		List<ModFile> files = new ArrayList<>();
		List<EarlyLoadingException.ExceptionData> errors = new ArrayList<>();
		state.mods().forEach((id, jar) -> {
			if (id.equals(LaunchState.GAME)) files.add(MinecraftFile.create(state));
			else if (state.standIns().containsKey(id)) files.add(FabricMods.create(state, state.standIns().get(id)));
			else {
				try {
					// The platform's own entry has no jar of a mod's: its mods.toml is in the runtime library.
					files.add(provider.open(jar == null ? state.runtime() : jar));
				} catch (ModFileLoadingException e) {
					// Forge tells the player on its error screen and loads no mod.
					LOGGER.error("The mod file of {} can't be read", id, e);
					errors.add(new EarlyLoadingException.ExceptionData(e.getMessage()));
				}
			}
		});
		if (!state.fabricMods().isEmpty()) files.add(FabricMods.create(state, state.fabricMods()));
		languageLoadingProvider = new LanguageLoadingProvider();
		List<ModFile> valid = new ArrayList<>();
		List<IModFile> broken = new ArrayList<>();
		for (ModFile file : files) {
			if (!file.identifyMods()) {
				broken.add(file);
				continue;
			}
			try {
				file.identifyLanguage();
				valid.add(file);
			} catch (EarlyLoadingException e) {
				errors.addAll(e.getAllData());
			}
		}
		LoadingModList list = ModSorter.sort(valid, errors);
		list.setBrokenFiles(broken);
		backgroundScanHandler = new BackgroundScanHandler(valid);
		list.addForScanning(backgroundScanHandler);
	}

	public static LanguageLoadingProvider getLanguageLoadingProvider() {
		start();
		return languageLoadingProvider;
	}

	public static CommonLaunchHandler getLaunchHandler() {
		return Handler.HANDLER;
	}

	public static Dist getDist() {
		return LaunchState.get().client() ? Dist.CLIENT : Dist.DEDICATED_SERVER;
	}

	public static void beforeStart(ModuleLayer gameLayer) {
		progressWindowTick.run();
	}

	public static LoadingModList getLoadingModList() {
		return LoadingModList.get();
	}

	public static Path getGamePath() {
		return LaunchState.get().gameDir();
	}

	public static String getNaming() {
		return "srg";
	}

	public static Optional<BiFunction<INameMappingService.Domain, String, String>> getNameFunction(String naming) {
		return Launcher.INSTANCE.environment().findNameMapping(naming);
	}

	public static String getLauncherInfo() {
		return Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.MLIMPL_VERSION.get()).orElse("MISSING");
	}

	public static List<Map<String, String>> modLauncherModList() {
		return Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.MODLIST.get()).orElseGet(List::of);
	}

	public static String launcherHandlerName() {
		return Handler.HANDLER.name();
	}

	public static boolean isProduction() {
		return true;
	}

	public static boolean isSecureJarEnabled() {
		return true;
	}

	/** Fabric Loader has no module layers: every class is in its class loader's unnamed module. */
	public static ModuleLayer getGameLayer() {
		return ModuleLayer.empty();
	}

	public static VersionInfo versionInfo() {
		return Versions.INFO;
	}
}
