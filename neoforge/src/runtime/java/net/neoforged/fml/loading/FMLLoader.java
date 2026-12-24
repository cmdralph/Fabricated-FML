/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from the class of the same name in FancyModLoader (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.neoforged.fml.loading;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import com.mojang.logging.LogUtils;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import io.github.cmdralph.fabricatedfml.neoforge.LanguageLoaders;
import io.github.cmdralph.fabricatedfml.neoforge.MixinAudit;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.FMLVersion;
import net.neoforged.fml.IBindingsProvider;
import net.neoforged.fml.classloading.transformation.ClassProcessorAuditSource;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.moddiscovery.FabricMods;
import net.neoforged.fml.loading.moddiscovery.ModFile;
import net.neoforged.fml.loading.moddiscovery.locators.MinecraftFile;
import net.neoforged.fml.loading.moddiscovery.readers.JarModsDotTomlModFileReader;
import net.neoforged.fml.loading.modscan.BackgroundScanHandler;
import net.neoforged.neoforgespi.ILaunchContext;
import net.neoforged.neoforgespi.language.IModLanguageLoader;
import net.neoforged.neoforgespi.locating.IModFile;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;
import org.slf4j.Logger;

/**
 * Stands in for FML's loader: Fabric Loader has the classes, and Fabricated-FML has chosen, checked and translated the
 * mods, so this only builds the mod list and what mods ask it for. It starts at the first question, since a mixin
 * plugin may ask before the game runs.
 */
public final class FMLLoader implements AutoCloseable {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static FMLLoader current;
	private static boolean prepared;

	public BackgroundScanHandler backgroundScanHandler;
	private final LaunchState state = LaunchState.get();
	private final ProgramArgs programArgs = ProgramArgs.from();
	private final VersionInfo versionInfo = new VersionInfo(state.platformVersion(), state.minecraft(), null);
	private final VersionSupportMatrix versionSupportMatrix = new VersionSupportMatrix(versionInfo);
	private final List<AutoCloseable> closeCallbacks = new CopyOnWriteArrayList<>();
	private LanguageProviderLoader languageProviderLoader;
	private LoadingModList loadingModList;
	private IBindingsProvider bindings;

	private FMLLoader() {
	}

	/** What the first mixin plugin may ask FML's classes for without asking the loader: the folders and FML's settings. */
	public static synchronized void prepare() {
		if (prepared) return;
		prepared = true;
		FMLPaths.loadAbsolutePaths(LaunchState.get().gameDir());
		FMLConfig.load();
	}

	private void start() {
		LOGGER.info("FancyModLoader {} on Fabric, NeoForge {}", FMLVersion.getVersion(), versionInfo.neoForgeVersion());
		prepare();
		List<ModFile> files = new ArrayList<>();
		state.mods().forEach((id, jar) -> {
			if (id.equals(LaunchState.GAME)) files.add((ModFile) MinecraftFile.create(state.minecraft()));
			else if (state.standIns().containsKey(id)) files.add((ModFile) FabricMods.create(state.standIns().get(id)));
			else files.add(read(jar == null ? state.runtime() : jar));
		});
		if (!state.fabricMods().isEmpty()) files.add((ModFile) FabricMods.create(state.fabricMods()));
		loadingModList = ModSorter.sort(files, new ArrayList<>());
		languageProviderLoader = new LanguageProviderLoader(new LaunchContext());
		for (var file : loadingModList.getModFiles()) file.getFile().identifyLanguage();
		backgroundScanHandler = new BackgroundScanHandler(loadingModList.getAllModFiles());
	}

	private static ModFile read(Path jar) {
		try {
			return (ModFile) Objects.requireNonNull(JarModsDotTomlModFileReader.createModFile(JarContents.ofPath(jar), ModFileDiscoveryAttributes.DEFAULT),
					() -> jar + " is no mod");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	public static synchronized FMLLoader getCurrentOrNull() {
		if (current == null) {
			current = new FMLLoader(); // set first: starting asks for it
			current.start();
		}
		return current;
	}

	public static FMLLoader getCurrent() {
		return getCurrentOrNull();
	}

	public static LanguageProviderLoader getLanguageLoadingProvider() {
		return getCurrent().languageProviderLoader;
	}

	public IModFile getModFileByClass(Class<?> type) {
		return type.getPackageName().isEmpty() ? null : loadingModList.getPackageIndex().get(type.getPackageName());
	}

	public ClassLoader getCurrentClassLoader() {
		return FMLLoader.class.getClassLoader();
	}

	public ClassProcessorAuditSource getClassTransformerAuditLog() {
		return new MixinAudit();
	}

	public ProgramArgs getProgramArgs() {
		return programArgs;
	}

	public synchronized IBindingsProvider getBindings() {
		if (bindings == null) bindings = ServiceLoader.load(IBindingsProvider.class, getCurrentClassLoader()).findFirst().orElseThrow();
		return bindings;
	}

	public Dist getDist() {
		return state.client() ? Dist.CLIENT : Dist.DEDICATED_SERVER;
	}

	public LoadingModList getLoadingModList() {
		if (loadingModList == null) throw new IllegalStateException("The loading mod list isn't built yet.");
		return loadingModList;
	}

	public Path getGameDir() {
		return state.gameDir();
	}

	public boolean isProduction() {
		return true;
	}

	/** Fabric Loader has no module layers: every class is in its class loader's unnamed module. */
	public ModuleLayer getGameLayer() {
		return ModuleLayer.empty();
	}

	public VersionInfo getVersionInfo() {
		return versionInfo;
	}

	VersionSupportMatrix getVersionSupportMatrix() {
		return versionSupportMatrix;
	}

	public void addCloseCallback(AutoCloseable callback) {
		closeCallbacks.add(callback);
	}

	@Override
	public void close() {
		for (AutoCloseable callback : closeCallbacks) {
			try {
				callback.close();
			} catch (Exception e) {
				LOGGER.error("A mod's close callback failed", e);
			}
		}
		closeCallbacks.clear();
	}

	private final class LaunchContext implements ILaunchContext {
		@Override
		public Dist getRequiredDistribution() {
			return getDist();
		}

		@Override
		public Path gameDirectory() {
			return getGameDir();
		}

		@Override
		public <T> Stream<ServiceLoader.Provider<T>> loadServices(Class<T> service) {
			if (service == IModLanguageLoader.class) return LanguageLoaders.of(service, state.languages(), getCurrentClassLoader());
			return ServiceLoader.load(service, getCurrentClassLoader()).stream();
		}

		@Override
		public boolean isLocated(Path path) {
			return false;
		}

		@Override
		public boolean addLocated(Path path) {
			return true;
		}

		@Override
		public VersionInfo getVersions() {
			return versionInfo;
		}
	}
}
