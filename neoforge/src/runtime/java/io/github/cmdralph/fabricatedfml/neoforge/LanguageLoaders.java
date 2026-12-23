package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.stream.Stream;

import com.mojang.logging.LogUtils;
import io.github.cmdralph.fabricatedfml.bridge.LanguageInstances;
import io.github.cmdralph.fabricatedfml.bridge.LateFailures;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModLoader;
import net.neoforged.fml.ModLoadingException;
import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.fml.javafmlmod.FMLJavaModLanguageProvider;
import net.neoforged.fml.mclanguageprovider.MinecraftModLanguageProvider;
import net.neoforged.neoforgespi.IIssueReporting;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforgespi.language.IModLanguageLoader;
import net.neoforged.neoforgespi.language.ModFileScanData;
import net.neoforged.neoforgespi.locating.IModFile;
import org.slf4j.Logger;

/**
 * FML's two language loaders and those Fabricated-FML chose among the jars' own, instead of all that the class path lists:
 * two jars may bring the same language, and FML would not see one that a mod's jar lists. One of a jar's own that fails
 * costs only the mods written in it. FML's calls of {@code loadMod} and {@code validate} are redirected here for that.
 * A {@link ModLoadingException} is how a mod's own failure ends the launch on NeoForge, and does so here.
 */
public final class LanguageLoaders {
	private static final Logger LOGGER = LogUtils.getLogger();

	private record Made<T>(T get) implements ServiceLoader.Provider<T> {
		@Override
		@SuppressWarnings("unchecked")
		public Class<? extends T> type() {
			return (Class<? extends T>) get.getClass();
		}
	}

	/** Takes the place of a jar's language loader that can't be used: FML finds the language, whose mods do nothing. */
	private record StandIn(LaunchState.Language language, Throwable problem) implements IModLanguageLoader {
		@Override
		public String name() {
			return language.name();
		}

		@Override
		public String version() {
			return language.version();
		}

		@Override
		public ModContainer loadMod(IModInfo info, ModFileScanData scanData, ModuleLayer layer) {
			return without(info, language.name(), problem);
		}
	}

	private LanguageLoaders() {
	}

	/** @param chosen the jars' languages, whose classes were checked */
	public static <T> Stream<ServiceLoader.Provider<T>> of(Class<T> service, List<LaunchState.Language> chosen, ClassLoader loader) {
		Stream<IModLanguageLoader> own = Stream.of(new FMLJavaModLanguageProvider(), new MinecraftModLanguageProvider());
		Stream<IModLanguageLoader> theirs = chosen.stream().map(language -> LanguageInstances.make(language, IModLanguageLoader.class, loader,
				IModLanguageLoader::name, IModLanguageLoader::version, problem -> {
					LOGGER.error("The language loader {} can't be used", language.provider(), problem);
					return new StandIn(language, problem);
				}));
		return Stream.concat(own, theirs).map(one -> new Made<>(service.cast(one)));
	}

	public static ModContainer loadMod(IModLanguageLoader loader, IModInfo info, ModFileScanData scanData, ModuleLayer layer) {
		if (isOwn(loader)) return loader.loadMod(info, scanData, layer);
		try {
			return LanguageInstances.call(() -> Objects.requireNonNull(loader.loadMod(info, scanData, layer), "it gave no mod"), ModLoadingException.class,
					problem -> without(info, loader.name(), problem));
		} catch (ModLoadingException e) {
			// Its issues need not name the mod.
			LoadingFailures.add(info, e);
			throw e;
		}
	}

	public static void validate(IModLanguageLoader loader, IModFile file, Collection<ModContainer> containers, IIssueReporting reporter) {
		if (isOwn(loader)) {
			loader.validate(file, containers, reporter);
			return;
		}
		try {
			LanguageInstances.call(() -> {
				loader.validate(file, containers, reporter);
				return null;
			}, ModLoadingException.class, problem -> {
				LOGGER.error("The language loader {} failed to check {}", loader.name(), file.getFileName(), problem);
				return null;
			});
		} catch (ModLoadingException e) {
			containers.forEach(container -> LoadingFailures.add(container.getModInfo(), e));
			throw e;
		}
	}

	/** FML's own fail the way they do on NeoForge. */
	private static boolean isOwn(IModLanguageLoader loader) {
		return loader.getClass() == FMLJavaModLanguageProvider.class || loader.getClass() == MinecraftModLanguageProvider.class;
	}

	/** A mod without what its language would have made of it: it is listed, as others may wait for it, and does nothing. */
	private static ModContainer without(IModInfo info, String language, Throwable problem) {
		String reason = "its language loader " + language + " failed: " + problem;
		LOGGER.error("The mod {} isn't there: {}", info.getModId(), reason, problem);
		ModLoader.addLoadingIssue(ModLoadingIssue.warning("fml.modloadingissue.technical_error", info.getModId() + " isn't there: " + reason));
		LateFailures.add(info.getModId(), reason);
		return new ModContainer(info) {
			@Override
			public IEventBus getEventBus() {
				return null;
			}
		};
	}
}
