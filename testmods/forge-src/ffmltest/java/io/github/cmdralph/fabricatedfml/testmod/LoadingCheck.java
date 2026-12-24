package io.github.cmdralph.fabricatedfml.testmod;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;
import net.minecraftforge.fml.event.lifecycle.InterModProcessEvent;
import net.minecraftforge.registries.ObjectHolder;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/** The order in which Forge takes a mod through loading, and a field it fills with an entry of a registry. */
final class LoadingCheck {
	/** Forge means to remove the annotation; the mods there are still use it, so the check does. */
	@SuppressWarnings("removal")
	@ObjectHolder(registryName = "minecraft:item", value = "ffmltest:token")
	public static final Item HELD = null;

	private static final String GREETING = "greeting";
	private static final List<String> ORDER = List.of("constructor", "registries", "setup", "enqueued work",
			"messages queued", "message arrived", "complete");
	/** Mods load in parallel. */
	private static final List<String> STEPS = new CopyOnWriteArrayList<>();

	private LoadingCheck() {
	}

	static void register(IEventBus modBus) {
		step("constructor");
		on(modBus, RegisterEvent.class, event -> step("registries"));
		on(modBus, FMLCommonSetupEvent.class, event -> {
			step("setup");
			event.enqueueWork(() -> step("enqueued work"));
		});
		on(modBus, InterModEnqueueEvent.class, event -> {
			if (InterModComms.sendTo(FfmlTest.ID, GREETING, () -> "hello")) step("messages queued");
		});
		on(modBus, InterModProcessEvent.class, event -> {
			if (event.getIMCStream(GREETING::equals).anyMatch(message -> "hello".equals(message.messageSupplier().get()))) {
				step("message arrived");
			}
		});
		on(modBus, FMLLoadCompleteEvent.class, event -> step("complete"));
	}

	private static <T extends Event> void on(IEventBus bus, Class<T> type, Consumer<T> listener) {
		bus.addListener(EventPriority.NORMAL, false, type, listener);
	}

	/** Each step is noted once: one registry event comes for each registry. */
	private static void step(String step) {
		if (!STEPS.contains(step)) STEPS.add(step);
	}

	static void check(Level level) {
		Checks.run("lifecycle", level, () -> ORDER.equals(STEPS) ? null : "loading took the steps " + STEPS);
		Checks.run("holder", level, LoadingCheck::holder);
	}

	private static @Nullable String holder() {
		return HELD == FfmlTest.TOKEN.get() ? null : "the field that @ObjectHolder names ffmltest:token holds " + HELD;
	}
}
