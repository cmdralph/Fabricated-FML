package net.minecraftforge.fml.loading.moddiscovery;

import java.nio.file.Path;
import java.util.Map;

import net.minecraftforge.forgespi.locating.IModLocator;

/** Where FML gets the mod files from: jars that the launch chose, opened as Forge's locators open them. */
public final class JarProvider extends AbstractJarFileModProvider {
	@Override
	public String name() {
		return "fabricated-fml";
	}

	@Override
	public void initArguments(Map<String, ?> arguments) {
	}

	@Override
	protected String getDefaultJarModType() {
		return "MOD";
	}

	public ModFile open(Path jar) {
		IModLocator.ModFileOrException made = createMod(jar);
		if (made.file() == null) throw made.ex();
		return (ModFile) made.file();
	}
}
