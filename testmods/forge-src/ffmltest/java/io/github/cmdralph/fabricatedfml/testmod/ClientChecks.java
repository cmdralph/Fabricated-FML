package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/**
 * The checks only a client makes; only a client loads this class. Their listeners are added while the mod loads. Those
 * that do something in the world are steps, run one after another once the player is back from the nether, and the run
 * is not over before they are. What is only watched is judged at the end.
 */
public final class ClientChecks {
	/** What a step does on a client tick, the first of them 0: true once it has reported and put back what it changed. */
	@FunctionalInterface
	interface Step {
		boolean tick(Minecraft minecraft, ClientLevel level, int tick);
	}

	private record Waiting(String check, Step step) {
	}

	private static final int TRIP_TICKS = 400; // start without a trip to the nether after this
	private static final int BACK_TICKS = 20;
	private static final int STEP_TICKS = 200;
	private static final int GIVE_UP_TICKS = 2400;

	private static final Queue<Waiting> STEPS = new ArrayDeque<>();
	private static final Map<String, Supplier<@Nullable String>> AT_END = new LinkedHashMap<>();
	private static boolean away;
	private static int overworld; // ticks in the overworld since the player was last elsewhere
	private static int tick; // of the running step
	private static int frames;

	private ClientChecks() {
	}

	static void register(IEventBus modBus) {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, event -> {
			if (event.phase == TickEvent.Phase.END) tick(Minecraft.getInstance());
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.RenderTickEvent.class, event -> {
			if (event.phase == TickEvent.Phase.END) frames++;
		});
		KeyCheck.register(modBus);
		CommandCheck.register();
		TagUpdateCheck.register();
		TransitionCheck.register();
		NumbersCheck.register();
		ClientTicksCheck.register();
		HudCheck.register(modBus);
		HudBarsCheck.register(modBus);
		HudListenersCheck.register(modBus);
		SetupCheck.register(modBus);
		SkyCheck.register(modBus);
		SearchCheck.register();
		ScreenCheck.register();
		TooltipCheck.register(modBus);
		SoundCheck.register();
		InputCheck.register();
		DiggingCheck.register();
		BakingCheck.register(modBus);
		ModelKindCheck.register(modBus);
		TintCheck.register(modBus);
		ParticleCheck.register(modBus);
		ViewCheck.register();
		OverlayCheck.register();
		FacesCheck.register();
		PickingCheck.register();
		ReachCheck.register();
		ItemRendererCheck.register();
		LayersCheck.register(modBus);
		ReloadCheck.register(modBus);
		NetworkClient.register(modBus);
	}

	/** A block put into the client's world alone, until undone. */
	record Placed(ClientLevel level, BlockPos pos, BlockState before) {
		static Placed place(ClientLevel level, BlockPos pos, BlockState state) {
			Placed placed = new Placed(level, pos, level.getBlockState(pos));
			level.setBlock(pos, state, Block.UPDATE_ALL);
			return placed;
		}

		void undo() {
			level.setBlock(pos, before, Block.UPDATE_ALL);
		}
	}

	/** A place a few blocks beside the player's eyes and in their section, which is drawn wherever the player looks. */
	static BlockPos besideEyes(Minecraft minecraft, int distance) {
		BlockPos eyes = BlockPos.containing(minecraft.player.getEyePosition());
		return eyes.offset((eyes.getX() & 15) < 8 ? distance : -distance, 0, 0);
	}

	static void step(String check, Step step) {
		STEPS.add(new Waiting(check, step));
	}

	/** A step that is done at once. */
	static void once(String check, BiFunction<Minecraft, ClientLevel, @Nullable String> work) {
		step(check, (minecraft, level, ticks) -> {
			Checks.run(check, level, () -> work.apply(minecraft, level));
			return true;
		});
	}

	/** For what is only watched: judged when the client's time in the world is over. */
	static void atEnd(String check, Supplier<@Nullable String> judge) {
		AT_END.put(check, judge);
	}

	/** How many frames the client has drawn. */
	static int frames() {
		return frames;
	}

	/** Whether the client's checks are over, asked once the run's time is; if so, all have reported. */
	public static boolean finish(ClientLevel level, int ticks) {
		if (!STEPS.isEmpty() && ticks < GIVE_UP_TICKS) return false;
		STEPS.forEach(left -> Checks.report(left.check(), level, "the client never got to it"));
		STEPS.clear();
		AT_END.forEach((check, judge) -> Checks.run(check, level, judge));
		return true;
	}

	private static void tick(Minecraft minecraft) {
		ClientLevel level = minecraft.level;
		if (level == null || minecraft.player == null) return;
		if (level.dimension() != Level.OVERWORLD) {
			away = true;
			overworld = 0;
			return;
		}
		// Only once the trip is over, so that it can't take the place of a step away under it.
		if (++overworld < (away ? BACK_TICKS : TRIP_TICKS)) return;
		Waiting running = STEPS.peek();
		if (running == null || tick == 0 && minecraft.screen != null) return;
		boolean over;
		try {
			over = running.step().tick(minecraft, level, tick++);
		} catch (RuntimeException | LinkageError e) {
			Checks.ended(running.check(), level, e);
			over = true;
		}
		if (!over && tick == STEP_TICKS) {
			Checks.report(running.check(), level, "it had not ended after " + STEP_TICKS + " ticks");
			over = true;
		}
		if (over) {
			STEPS.remove();
			tick = 0;
		}
	}
}
