package net.neoforged.fml.loading.moddiscovery;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.electronwill.nightconfig.core.Config;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.neoforgespi.locating.IModFile;

/**
 * The installed Fabric mods as one mod file, so that a mod finds those it depends on, or asks for, in FML's list. It
 * holds no classes: Fabric Loader runs them.
 */
public final class FabricMods {
	private FabricMods() {
	}

	/** @param versions by id, both as FML accepts them */
	public static IModFile create(Map<String, String> versions) {
		return IModFile.create(JarContents.empty(Path.of("fabric-mods.jar")), file -> {
			Config config = Config.inMemory();
			// The loader of the game's own entry makes containers that construct nothing.
			config.set("modLoader", "minecraft");
			config.set("loaderVersion", "1");
			config.set("license", "Each mod's own");
			config.set("mods", new TreeMap<>(versions).entrySet().stream().map(mod -> {
				Config entry = Config.inMemory();
				entry.set("modId", mod.getKey());
				entry.set("version", mod.getValue());
				entry.set("displayName", mod.getKey());
				entry.set("description", "A Fabric mod");
				return entry;
			}).toList());
			NightConfigWrapper wrapper = new NightConfigWrapper(config);
			return new ModFileInfo((ModFile) file, wrapper, wrapper::setFile, List.of());
		});
	}
}
