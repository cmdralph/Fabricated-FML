package io.github.cmdralph.fabricatedfml.forge;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.mojang.logging.LogUtils;
import io.github.cmdralph.fabricatedfml.bridge.LanguageInstances;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModLoader;
import net.minecraftforge.fml.ModLoadingException;
import net.minecraftforge.fml.ModLoadingStage;
import net.minecraftforge.fml.ModLoadingWarning;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLanguageProvider;
import net.minecraftforge.fml.lowcodemod.LowCodeModLanguageProvider;
import net.minecraftforge.fml.mclanguageprovider.MinecraftModLanguageProvider;
import net.minecraftforge.forgespi.language.ILifecycleEvent;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.forgespi.language.IModLanguageProvider;
import net.minecraftforge.forgespi.language.IModLanguageProvider.IModLanguageLoader;
import net.minecraftforge.forgespi.language.ModFileScanData;
import org.slf4j.Logger;

/**
 * The mod languages: FML's three and those Fabricated-FML chose among the jars'. One of a jar's own that fails costs only
 * the mods written in it, which are listed, as others may wait for them, and do nothing. A {@link ModLoadingException} is
 * how a mod's own failure reaches the player on Forge, and does so here.
 */
public final class Languages {
	private static final Logger LOGGER = LogUtils.getLogger();

	private Languages() {
	}

	/** Each with its version, in the order in which they see a mod file. */
	public static Map<IModLanguageProvider, String> all() {
		LaunchState state = LaunchState.get();
		String forge = state.platformVersion().substring(0, state.platformVersion().indexOf('.'));
		Map<IModLanguageProvider, String> all = new LinkedHashMap<>();
		all.put(new FMLJavaModLanguageProvider(), forge);
		all.put(new LowCodeModLanguageProvider(), forge);
		all.put(new MinecraftModLanguageProvider(), "1.0");
		for (LaunchState.Language language : state.languages()) {
			IModLanguageProvider made = LanguageInstances.make(language, IModLanguageProvider.class, Languages.class.getClassLoader(),
					IModLanguageProvider::name, unused -> language.version(), problem -> {
						LOGGER.error("The language loader {} can't be used", language.provider(), problem);
						return new StandIn(language.name(), problem);
					});
			all.put(made instanceof StandIn ? made : new Guarded(made), language.version());
		}
		return all;
	}

	/** A jar's language provider, with what it gives for a mod file guarded. */
	private record Guarded(IModLanguageProvider theirs) implements IModLanguageProvider {
		@Override
		public String name() {
			return theirs.name();
		}

		@Override
		@SuppressWarnings("unchecked")
		public Consumer<ModFileScanData> getFileVisitor() {
			return data -> {
				try {
					theirs.getFileVisitor().accept(data);
				} catch (Throwable e) {
					LOGGER.error("The language loader {} failed to read a mod file", theirs.name(), e);
					new StandIn(theirs.name(), e).getFileVisitor().accept(data);
					return;
				}
				// Those of the languages before are guarded or FML's own already.
				((Map<String, IModLanguageLoader>) data.getTargets()).replaceAll((id, loader) -> isOwn(loader) ? loader : new GuardedLoader(name(), loader));
			};
		}

		@Override
		public <R extends ILifecycleEvent<R>> void consumeLifecycleEvent(Supplier<R> event) {
			theirs.consumeLifecycleEvent(event);
		}
	}

	private static boolean isOwn(IModLanguageLoader loader) {
		String type = loader.getClass().getName();
		return loader instanceof GuardedLoader || type.startsWith("net.minecraftforge.fml.javafmlmod.")
				|| type.startsWith("net.minecraftforge.fml.lowcodemod.") || type.startsWith("net.minecraftforge.fml.mclanguageprovider.");
	}

	private record GuardedLoader(String language, IModLanguageLoader theirs) implements IModLanguageLoader {
		@Override
		@SuppressWarnings("unchecked")
		public <T> T loadMod(IModInfo info, ModFileScanData data, ModuleLayer layer) {
			try {
				return LanguageInstances.call(() -> {
					T made = theirs.loadMod(info, data, layer);
					if (made == null) throw new IllegalStateException("it gave no mod");
					return made;
				}, ModLoadingException.class, problem -> (T) without(info, language, problem));
			} catch (ModLoadingException e) {
				LoadingFailures.add(info, e);
				throw e;
			}
		}
	}

	/** Takes the place of a jar's language that can't be used: FML finds it, and its mods do nothing. */
	private record StandIn(String name, Throwable problem) implements IModLanguageProvider {
		@Override
		public Consumer<ModFileScanData> getFileVisitor() {
			return data -> {
				Map<String, IModLanguageLoader> loaders = new LinkedHashMap<>();
				data.getIModInfoData().forEach(file -> file.getMods().forEach(mod -> loaders.put(mod.getModId(), new IModLanguageLoader() {
					@Override
					@SuppressWarnings("unchecked")
					public <T> T loadMod(IModInfo info, ModFileScanData scan, ModuleLayer layer) {
						return (T) without(info, name, problem);
					}
				})));
				data.addLanguageLoader(loaders);
			};
		}

		@Override
		public <R extends ILifecycleEvent<R>> void consumeLifecycleEvent(Supplier<R> event) {
		}
	}

	/** A mod without what its language would have made of it. */
	private static ModContainer without(IModInfo info, String language, Throwable problem) {
		Throwable reason = new IllegalStateException("its language loader " + language + " failed: " + problem, problem);
		LOGGER.error("The mod {} isn't there", info.getModId(), reason);
		ModLoader.get().addWarning(new ModLoadingWarning(info, ModLoadingStage.CONSTRUCT, "fml.modloading.failedtoloadmod", reason));
		LoadingFailures.add(info, reason.getMessage());
		return new ModContainer(info) {
			@Override
			public boolean matches(Object mod) {
				return false;
			}

			@Override
			public Object getMod() {
				return null;
			}
		};
	}
}
