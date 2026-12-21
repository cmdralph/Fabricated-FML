package io.github.cmdralph.fabricatedfml.neoforge;

import net.neoforged.neoforge.client.loading.ClientModLoader;
import net.neoforged.neoforge.registries.RegistryHooks;

/** Apart from {@link Lifecycle}, since a dedicated server has none of these classes. */
public final class ClientLifecycle {
	private ClientLifecycle() {
	}

	static void begin() {
		ClientModLoader.begin();
	}

	public static void finish() {
		RegistryHooks.takeFrozenSnapshot();
		ClientModLoader.finish();
	}
}
