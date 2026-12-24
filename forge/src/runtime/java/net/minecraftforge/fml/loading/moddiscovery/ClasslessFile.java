package net.minecraftforge.fml.loading.moddiscovery;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.jar.Manifest;

import com.electronwill.nightconfig.core.Config;
import cpw.mods.jarhandling.JarMetadata;
import cpw.mods.jarhandling.SecureJar;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import net.minecraftforge.forgespi.locating.IModProvider;

/** A mod file with mods in FML's list and nothing in it: its jar is at a path where there is none. */
final class ClasslessFile implements IModProvider {
	private final String name;

	private ClasslessFile(String name) {
		this.name = name;
	}

	/**
	 * @param loader  the language whose containers construct nothing: the game's own is for the game's entry alone
	 * @param license what FML's list says of it, which must not be empty
	 * @param mods    each with its entries as a {@code mods.toml} has them
	 */
	static ModFile create(LaunchState state, String name, String loader, String license, List<Config> mods) {
		Path nothing = state.gameDir().resolve(name + ".jar");
		SecureJar jar = SecureJar.from(Manifest::new, unused -> new Metadata(name), nothing);
		return new ModFile(jar, new ClasslessFile(name), file -> {
			Config config = Config.inMemory();
			config.set("modLoader", loader);
			config.set("loaderVersion", "*");
			config.set("license", license);
			config.set("mods", mods);
			NightConfigWrapper wrapper = new NightConfigWrapper(config);
			return new ModFileInfo((ModFile) file, wrapper, wrapper::setFile, List.of());
		});
	}

	private record Metadata(String name) implements JarMetadata {
		@Override
		public String version() {
			return null;
		}

		@Override
		public java.lang.module.ModuleDescriptor descriptor() {
			return java.lang.module.ModuleDescriptor.newAutomaticModule(name).build();
		}
	}

	@Override
	public String name() {
		return name;
	}

	@Override
	public void scanFile(net.minecraftforge.forgespi.locating.IModFile file, Consumer<Path> pathConsumer) {
	}

	@Override
	public void initArguments(Map<String, ?> arguments) {
	}

	@Override
	public boolean isValid(net.minecraftforge.forgespi.locating.IModFile file) {
		return true;
	}
}
