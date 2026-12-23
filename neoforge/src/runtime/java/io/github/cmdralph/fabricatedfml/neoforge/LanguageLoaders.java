package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.stream.Stream;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.javafmlmod.FMLJavaModLanguageProvider;
import net.neoforged.fml.mclanguageprovider.MinecraftModLanguageProvider;
import org.slf4j.Logger;

/**
 * FML's two language loaders and those Fabricated-FML chose among the jars' own, instead of all that the class path lists:
 * two jars may bring the same language, and FML would not see one that a mod's jar lists.
 */
public final class LanguageLoaders {
	private static final Logger LOGGER = LogUtils.getLogger();

	private record Named<T>(Class<? extends T> type) implements ServiceLoader.Provider<T> {
		@Override
		public T get() {
			try {
				return type.getConstructor().newInstance();
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				throw new ServiceConfigurationError("The language loader " + type.getName() + " can't be made", e);
			}
		}
	}

	private LanguageLoaders() {
	}

	/** @param chosen the classes of the jars' languages; one that can't be loaded is left out, and reported */
	public static <T> Stream<ServiceLoader.Provider<T>> of(Class<T> service, List<String> chosen, ClassLoader loader) {
		Stream<String> own = Stream.of(FMLJavaModLanguageProvider.class.getName(), MinecraftModLanguageProvider.class.getName());
		return Stream.concat(own, chosen.stream()).distinct().flatMap(name -> {
			try {
				return Stream.of(new Named<T>(Class.forName(name, false, loader).asSubclass(service)));
			} catch (ClassNotFoundException | ClassCastException | LinkageError e) {
				LOGGER.error("The language loader {} can't be loaded", name, e);
				return Stream.empty();
			}
		});
	}
}
