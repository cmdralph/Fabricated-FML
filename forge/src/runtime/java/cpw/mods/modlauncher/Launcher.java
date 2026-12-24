package cpw.mods.modlauncher;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ILaunchHandlerService;
import cpw.mods.modlauncher.api.IModuleLayerManager;
import cpw.mods.modlauncher.api.INameMappingService;
import cpw.mods.modlauncher.api.TypesafeMap;
import cpw.mods.modlauncher.serviceapi.ILaunchPluginService;
import io.github.cmdralph.fabricatedfml.bridge.LaunchState;
import io.github.cmdralph.fabricatedfml.forge.SrgReflection;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.moddiscovery.ModFile;

/**
 * ModLauncher didn't start this game, so this holds only what code asks of it at run time: the environment with the values
 * that FML and mods read, empty module layers, and the names that reflection goes by.
 */
public class Launcher {
	public static Launcher INSTANCE;

	static {
		INSTANCE = new Launcher();
		INSTANCE.describe(LaunchState.get());
	}

	private final TypesafeMap blackboard = new TypesafeMap();
	private final Environment environment = new Environment(this);

	private Launcher() {
	}

	private void describe(LaunchState state) {
		set(IEnvironment.Keys.VERSION, state.minecraft() + "-forge-" + state.platformVersion());
		set(IEnvironment.Keys.GAMEDIR, state.gameDir());
		set(IEnvironment.Keys.LAUNCHTARGET, state.client() ? "forgeclient" : "forgeserver");
		set(IEnvironment.Keys.NAMING, "srg");
		set(IEnvironment.Keys.MLIMPL_VERSION, "10.0.9");
		set(IEnvironment.Keys.MODLIST, List.<Map<String, String>>of());
		set(IEnvironment.Keys.SECURED_JARS_ENABLED, true);
		set(net.minecraftforge.forgespi.Environment.Keys.DIST, state.client() ? Dist.CLIENT : Dist.DEDICATED_SERVER);
		set(net.minecraftforge.forgespi.Environment.Keys.MODFILEFACTORY, ModFile::new);
		net.minecraftforge.forgespi.Environment.build(environment);
	}

	private <T> void set(Supplier<TypesafeMap.Key<T>> key, T value) {
		environment.computePropertyIfAbsent(key.get(), unused -> value);
	}

	public final TypesafeMap blackboard() {
		return blackboard;
	}

	public Environment environment() {
		return environment;
	}

	/** No class is changed by a launch plugin: the game is Fabric Loader's. */
	Optional<ILaunchPluginService> findLaunchPlugin(String name) {
		return Optional.empty();
	}

	Optional<ILaunchHandlerService> findLaunchHandler(String name) {
		ILaunchHandlerService handler = FMLLoader.getLaunchHandler();
		return handler.name().equals(name) ? Optional.of(handler) : Optional.empty();
	}

	Optional<BiFunction<INameMappingService.Domain, String, String>> findNameMapping(String targetMapping) {
		return targetMapping.equals("srg") ? Optional.of(SrgReflection::name) : Optional.empty();
	}

	public Optional<IModuleLayerManager> findLayerManager() {
		return Optional.of(layer -> Optional.of(ModuleLayer.empty()));
	}
}
