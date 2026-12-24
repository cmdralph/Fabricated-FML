package io.github.cmdralph.fabricatedfml.forge;

import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Module look-ups by Forge arrive here (see {@code runtime.rules}). Fabric Loader has no module layers: every class is in
 * the unnamed module of its one class loader, so each module of the empty layer that stands for the game's is that one.
 */
public final class Layers {
	private static final Module MODULE = Layers.class.getModule();

	private Layers() {
	}

	public static Optional<Module> findModule(ModuleLayer layer, String name) {
		Optional<Module> found = layer.findModule(name);
		return found.isPresent() || layer != ModuleLayer.empty() ? found : Optional.of(MODULE);
	}

	/** Like the original, answers null for a missing class instead of throwing, and does not initialise it. */
	public static Class<?> forName(Module module, String name) {
		if (module != MODULE) return Class.forName(module, name);
		try {
			return Class.forName(name, false, MODULE.getClassLoader());
		} catch (ClassNotFoundException e) {
			return null;
		}
	}

	public static <S> ServiceLoader<S> load(ModuleLayer layer, Class<S> service) {
		return layer == ModuleLayer.empty() ? ServiceLoader.load(service, MODULE.getClassLoader()) : ServiceLoader.load(layer, service);
	}

	/**
	 * Forge asks for a mod's packages to name it in a crash report. The shared module holds everything, which is nothing
	 * that tells one mod from another.
	 */
	public static Set<String> getPackages(Module module) {
		return module == MODULE ? Set.of() : module.getPackages();
	}
}
