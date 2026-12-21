package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Optional;

/**
 * Module look-ups by the platform and by mods arrive here (see {@code runtime.rules}). Fabric Loader has no module layers:
 * every class is in the unnamed module of its one class loader, so each named module is that one.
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
}
