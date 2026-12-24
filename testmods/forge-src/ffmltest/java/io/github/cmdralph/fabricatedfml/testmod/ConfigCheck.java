package io.github.cmdralph.fabricatedfml.testmod;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

/** A config of each of two kinds: loaded, holding its defaults, on disk, and saved when the mod changes a value. */
final class ConfigCheck {
	private static final int DEFAULT = 7;
	private static final int CHANGED = 13;
	private static final Set<ModConfig.Type> LOADED = ConcurrentHashMap.newKeySet();

	private static final Kind COMMON = Kind.of(ModConfig.Type.COMMON);
	private static final Kind SERVER = Kind.of(ModConfig.Type.SERVER);

	private record Kind(ModConfig.Type type, ForgeConfigSpec spec, ForgeConfigSpec.IntValue number) {
		static Kind of(ModConfig.Type type) {
			var builder = new ForgeConfigSpec.Builder();
			var number = builder.defineInRange(type.extension() + "Number", DEFAULT, 0, 100);
			return new Kind(type, builder.build(), number);
		}

		String file() {
			return FfmlTest.ID + '-' + type.extension() + ".toml";
		}
	}

	private ConfigCheck() {
	}

	static void register(FMLJavaModLoadingContext context) {
		context.registerConfig(COMMON.type(), COMMON.spec());
		context.registerConfig(SERVER.type(), SERVER.spec());
		context.getModEventBus().addListener(EventPriority.NORMAL, false, ModConfigEvent.Loading.class,
				event -> LOADED.add(event.getConfig().getType()));
	}

	static void check(ServerLevel level) {
		Checks.run("configs", level, () -> {
			String problem = problem(COMMON, FMLPaths.CONFIGDIR.get());
			return problem != null ? problem
					: problem(SERVER, level.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig"));
		});
	}

	private static @Nullable String problem(Kind kind, Path folder) {
		Path file = folder.resolve(kind.file());
		if (!LOADED.contains(kind.type())) return "ModConfigEvent.Loading never came for " + kind.file();
		if (kind.number().get() != DEFAULT) return kind.file() + " holds " + kind.number().get() + ", not its default";
		if (!Files.isRegularFile(file)) return "there is no " + file;
		try {
			kind.number().set(CHANGED);
			kind.number().save();
			return read(file).contains("Number = " + CHANGED) && kind.number().get() == CHANGED ? null
					: "after saving " + CHANGED + " " + kind.file() + " says: " + read(file);
		} finally {
			kind.number().set(DEFAULT);
			kind.number().save();
		}
	}

	private static String read(Path file) {
		try {
			return Files.readString(file);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
