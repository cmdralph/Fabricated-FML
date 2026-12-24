/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from the class of the same name in Forge (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package net.minecraftforge.fml.loading;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import com.mojang.blaze3d.platform.Monitor;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraftforge.client.loading.NoVizFallback;
import org.slf4j.Logger;

/**
 * There is no early window: Fabric Loader starts the game itself. Every question is answered as Forge answers it with its
 * early window turned off.
 */
public class ImmediateWindowHandler {
	private static final Logger LOGGER = LogUtils.getLogger();

	public static long setupMinecraftWindow(IntSupplier width, IntSupplier height, Supplier<String> title, LongSupplier monitor) {
		return NoVizFallback.windowHandoff(width, height, title, monitor).getAsLong();
	}

	public static boolean positionWindow(Optional<Object> monitor, IntConsumer widthSetter, IntConsumer heightSetter, IntConsumer xSetter,
			IntConsumer ySetter) {
		Optional<Monitor> found = monitor.map(Monitor.class::cast);
		return NoVizFallback.windowPositioning(found, widthSetter, heightSetter, xSetter, ySetter);
	}

	public static void updateFBSize(IntConsumer width, IntConsumer height) {
	}

	@SuppressWarnings("unchecked")
	public static <T> Supplier<T> loadingOverlay(Supplier<?> minecraft, Supplier<?> reload, Consumer<Optional<Throwable>> onFinish, boolean fade) {
		Supplier<LoadingOverlay> overlay = NoVizFallback.loadingOverlay((Supplier<Minecraft>) minecraft, (Supplier<ReloadInstance>) reload, onFinish,
				fade);
		return (Supplier<T>) overlay;
	}

	public static String getGLVersion() {
		// A server has no class of the window's; Forge's answers "3.2" there too.
		return FMLLoader.getDist().isClient() ? NoVizFallback.glVersion() : "3.2";
	}

	/** Forge's draws its window while mods load; there is none. */
	public static void renderTick() {
	}

	public static void updateProgress(String message) {
		LOGGER.debug("{}", message);
	}
}
