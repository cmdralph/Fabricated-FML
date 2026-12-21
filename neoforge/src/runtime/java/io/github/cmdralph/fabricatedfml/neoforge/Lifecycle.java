package io.github.cmdralph.fabricatedfml.neoforge;

import net.fabricmc.api.ModInitializer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.internal.CommonModLoader;
import net.neoforged.neoforge.registries.RegistryHooks;
import net.neoforged.neoforge.server.LanguageHook;

/**
 * NeoForge's own mod loading, in the two halves it has on a client: construction and registration while Fabric's mods
 * start, setup once the registries are frozen.
 */
public final class Lifecycle extends CommonModLoader implements ModInitializer {
	@Override
	public void onInitialize() {
		Registration.register(() -> {
			if (FMLEnvironment.getDist().isClient()) {
				ClientLifecycle.begin();
			} else {
				LanguageHook.loadBuiltinLanguages();
				begin(() -> { }, false);
			}
		});
	}

	/** The last moment before Fabric freezes the registries. */
	public static void beforeFreeze() {
		Registration.close();
	}

	/** The second half on a dedicated server. */
	public static void finishServer() {
		RegistryHooks.takeFrozenSnapshot();
		load(() -> { });
	}
}
