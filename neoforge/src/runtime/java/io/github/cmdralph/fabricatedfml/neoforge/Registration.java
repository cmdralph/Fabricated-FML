package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.ArrayList;
import java.util.List;

import com.mojang.logging.LogUtils;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.BaseMappedRegistry;
import net.neoforged.neoforge.registries.RegistryHooks;
import org.slf4j.Logger;

/**
 * Who freezes the registries. On NeoForge its mod loading does, on Fabric the registry API does, once all mods are through.
 * Until then NeoForge's requests (redirected here by {@code runtime.rules}) must leave the registries open for Fabric mods.
 */
public final class Registration {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final List<BlockState> WAITING = new ArrayList<>();
	private static volatile boolean open = true;
	private static volatile boolean registering;

	private Registration() {
	}

	public static void unfreeze(BaseMappedRegistry<?> registry, boolean clearTags) {
		if (!open) RegistryHooks.unfreeze(registry, clearTags);
	}

	public static <T> Registry<T> freeze(WritableRegistry<T> registry) {
		return open ? registry : registry.freeze();
	}

	public static <T> Registry<T> freeze(MappedRegistry<T> registry) {
		return open ? registry : registry.freeze();
	}

	static void register(Runnable events) {
		registering = true;
		try {
			events.run();
		} finally {
			registering = false;
		}
	}

	/**
	 * Block code may ask for other registered things while its cache is built, which NeoForge does only once all are there.
	 *
	 * @return whether the cache is built later
	 */
	public static synchronized boolean postponeCache(BlockState state) {
		if (!registering) return false;
		WAITING.add(state);
		return true;
	}

	/** Every mod has registered; Fabric freezes the registries next. */
	static void close() {
		List<BlockState> states;
		synchronized (Registration.class) {
			open = false;
			states = List.copyOf(WAITING);
			WAITING.clear();
		}
		for (BlockState state : states) {
			if (state.getBlock() instanceof SuppliedContent supplied) fill(supplied);
		}
		states.forEach(BlockState::initCache);
	}

	private static void fill(SuppliedContent content) {
		try {
			content.ffml$fill();
		} catch (RuntimeException missing) {
			// NeoForge asks only when the block is used, so a mod may name what isn't there.
			LOGGER.debug("The content of {} can't be told", content, missing);
		}
	}
}
