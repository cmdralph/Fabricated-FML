package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * A SERVER config whose value the server changes from its default while it runs. A client that joins it over the
 * network has no file of it and can only know the value from the server.
 */
final class SharedConfigCheck {
	static final int SERVERS = 29;
	private static final int DEFAULT = 5;
	private static final String FILE = FfmlTest.ID + "-shared.toml";

	private static final ForgeConfigSpec SPEC;
	private static final ForgeConfigSpec.IntValue NUMBER;

	static {
		var builder = new ForgeConfigSpec.Builder();
		NUMBER = builder.defineInRange("sharedNumber", DEFAULT, 0, 100);
		SPEC = builder.build();
	}

	private static volatile boolean reloaded;

	private SharedConfigCheck() {
	}

	static void register(FMLJavaModLoadingContext context) {
		context.registerConfig(ModConfig.Type.SERVER, SPEC, FILE);
		context.getModEventBus().addListener(EventPriority.NORMAL, false, ModConfigEvent.Reloading.class, event -> {
			if (event.getConfig().getFileName().equals(FILE)) reloaded = true;
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerAboutToStartEvent.class,
				event -> save(SERVERS));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppingEvent.class,
				event -> save(DEFAULT));
	}

	static int value() {
		return NUMBER.get();
	}

	/** Whether the config was loaded again, as one is that a server sends. */
	static boolean reloaded() {
		return reloaded;
	}

	/** A config that never was loaded is left alone: the client then reads its default, and the check fails. */
	private static void save(int number) {
		if (!SPEC.isLoaded()) return;
		NUMBER.set(number);
		NUMBER.save();
	}
}
