package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The ways a mod listens besides addListener: annotated classes on both buses, an object it registers, priorities, a
 * cancelled event and an event of its own.
 */
public final class SubscriberCheck {
	private static volatile boolean setUp;
	private static boolean registered;

	private SubscriberCheck() {
	}

	/** Each listener notes on the event that it heard it, so that neither side reads what the other did. */
	@Cancelable
	public static class Knock extends Event {
		final List<String> heard = new ArrayList<>();
		final boolean refused;

		public Knock() {
			this(false);
		}

		Knock(boolean refused) {
			this.refused = refused;
		}
	}

	@Mod.EventBusSubscriber(modid = FfmlTest.ID, bus = Mod.EventBusSubscriber.Bus.MOD)
	public static final class OnModBus {
		@SubscribeEvent
		public static void setup(FMLCommonSetupEvent event) {
			setUp = true;
		}
	}

	@Mod.EventBusSubscriber(modid = FfmlTest.ID)
	public static final class OnGameBus {
		@SubscribeEvent(priority = EventPriority.HIGH)
		public static void knocked(Knock knock) {
			knock.heard.add("annotated class");
		}
	}

	/** Declared from last to first, so that the order can only come from the priorities. */
	public static final class Doorman {
		@SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
		public void last(Knock knock) {
			knock.heard.add("lowest");
		}

		@SubscribeEvent(priority = EventPriority.LOW)
		public void low(Knock knock) {
			knock.heard.add("low");
		}

		@SubscribeEvent
		public void decide(Knock knock) {
			knock.heard.add("normal");
			if (knock.refused) knock.setCanceled(true);
		}

		@SubscribeEvent(priority = EventPriority.HIGHEST)
		public void first(Knock knock) {
			knock.heard.add("highest");
		}
	}

	static void check(Level level) {
		synchronized (SubscriberCheck.class) {
			if (!registered) {
				MinecraftForge.EVENT_BUS.register(new Doorman());
				registered = true;
			}
		}
		Checks.run("subscribers", level, SubscriberCheck::problem);
	}

	private static @Nullable String problem() {
		if (!setUp) return "an annotated class on the mod's bus never heard of the common setup";
		Knock welcome = new Knock(false);
		Knock refused = new Knock(true);
		boolean welcomeCancelled = MinecraftForge.EVENT_BUS.post(welcome);
		boolean refusedCancelled = MinecraftForge.EVENT_BUS.post(refused);
		if (welcomeCancelled || !refusedCancelled) {
			return "posting said cancelled: " + welcomeCancelled + " for an event nothing cancels, " + refusedCancelled
					+ " for one a listener does";
		}
		if (!welcome.heard.equals(List.of("highest", "annotated class", "normal", "low", "lowest"))) {
			return "an event was heard by " + welcome.heard;
		}
		return refused.heard.equals(List.of("highest", "annotated class", "normal", "lowest")) ? null
				: "a cancelled event was heard by " + refused.heard;
	}
}
