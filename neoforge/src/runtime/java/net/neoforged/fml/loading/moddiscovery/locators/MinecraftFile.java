package net.neoforged.fml.loading.moddiscovery.locators;

import java.nio.file.Path;

import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.neoforgespi.locating.IModFile;

/** The game as a mod file, in FML's package since the class that describes it isn't open outside it. */
public final class MinecraftFile {
	private MinecraftFile() {
	}

	/** Holds no classes: nothing in the game is annotated for FML to find. */
	public static IModFile create(String version) {
		return IModFile.create(JarContents.empty(Path.of("minecraft-" + version + ".jar")), new MinecraftModInfo(version)::buildMinecraftModInfo);
	}
}
