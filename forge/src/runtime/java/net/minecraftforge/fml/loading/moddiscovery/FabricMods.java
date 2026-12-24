package net.minecraftforge.fml.loading.moddiscovery;

import java.util.Map;
import java.util.TreeMap;

import com.electronwill.nightconfig.core.Config;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;

/**
 * Installed Fabric mods as one mod file, so that a mod finds those it depends on, or asks for, in FML's list. It holds no
 * classes: Fabric Loader runs them.
 */
public final class FabricMods {
	private FabricMods() {
	}

	/** @param versions by id, both as FML accepts them */
	public static ModFile create(LaunchState state, Map<String, String> versions) {
		String first = new TreeMap<>(versions).firstKey();
		return ClasslessFile.create(state, "fabric-mods-" + first, "lowcodefml", "Each mod's own", new TreeMap<>(versions).entrySet().stream().map(mod -> {
			Config entry = Config.inMemory();
			entry.set("modId", mod.getKey());
			entry.set("version", mod.getValue());
			entry.set("displayName", mod.getKey());
			entry.set("description", "A Fabric mod");
			// The other side of a connection need not have it: Forge's handshake would turn the player away.
			entry.set("displayTest", "IGNORE_ALL_VERSION");
			return entry;
		}).toList());
	}
}
