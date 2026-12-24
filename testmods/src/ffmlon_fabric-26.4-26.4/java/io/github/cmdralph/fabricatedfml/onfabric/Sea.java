package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fluids as a Fabric mod has them: of no NeoForge mod's name, and without a word to NeoForge. The game's tags make brine
 * water and tar lava, foam and syrup are neither, only Fabric API is told that foam carries boats and how one moves in
 * syrup, which has a current, and brass has a sound, so that it isn't silent, and an answer from an interface.
 * On NeoForge itself all of them would be what it takes a silent fluid for, so that nothing of this holds there. Mud is this mod's own.
 */
@EventBusSubscriber(modid = OnFabric.ID)
public final class Sea {
	private static final Logger LOGGER = LoggerFactory.getLogger(OnFabric.ID);
	private static final String SILENT = OnFabric.ID + "_sea";
	private static final int HEIGHT = 250;

	private Sea() {
	}

	@FunctionalInterface
	interface Check {
		@Nullable String problem(ServerLevel level, BlockPos pos) throws ReflectiveOperationException;
	}

	@SubscribeEvent
	public static void register(RegisterEvent event) {
		register(event, "brine", BaseFlowingFluid::new, Fluid.Properties::pathfindable);
		register(event, "tar", BaseFlowingFluid::new, properties -> properties);
		register(event, "foam", BaseFlowingFluid::new, properties -> carryingBoats(properties.pathfindable()));
		register(event, "syrup", Syrup::new, properties -> properties);
		register(event, "brass", Brass::new, properties -> properties.sound(SoundActions.FLUID_VAPORIZE, SoundEvents.BELL_BLOCK));
		register(event, "mud", Mud::new, Fluid.Properties::pathfindable);
	}

	private static void register(RegisterEvent event, String name, BiFunction<Fluid.Properties, Supplier<LiquidBlock>, BaseFlowingFluid> made,
			UnaryOperator<Fluid.Properties> properties) {
		Identifier id = id(name);
		event.register(Registries.FLUID, id, () -> made.apply(properties.apply(Fluid.Properties.of()), () -> (LiquidBlock) block(name)));
		event.register(Registries.BLOCK, id, () -> new LiquidBlock((BaseFlowingFluid) BuiltInRegistries.FLUID.getValue(id),
				BlockBehaviour.Properties.ofFullCopy(Blocks.WATER).setId(ResourceKey.create(Registries.BLOCK, id))));
	}

	/** Fabric API's own property, which this mod isn't compiled against. */
	private static Fluid.Properties carryingBoats(Fluid.Properties properties) {
		try {
			return (Fluid.Properties) Fluid.Properties.class.getMethod("supportsBoats").invoke(properties);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath(name.equals("mud") ? OnFabric.ID : SILENT, name);
	}

	static Block block(String name) {
		return BuiltInRegistries.BLOCK.getValue(id(name));
	}

	@SubscribeEvent
	public static void started(ServerStartedEvent event) {
		ServerLevel level = event.getServer().overworld();
		BlockPos pos = level.getRespawnData().pos().atY(HEIGHT);
		for (int x = -1; x <= 1; x++) {
			for (int z = -1; z <= 1; z++) level.getChunk(pos.offset(x * 16, 0, z * 16));
		}
		report("boat", BoatCheck::floats, level, pos);
		report("falling-boat", BoatCheck::falls, level, pos);
		report("dispensed-boat", BoatCheck::dispensed, level, pos);
		report("silent-fluid", SilentFluidCheck::find, level, pos);
		report("current", SilentFluidCheck::current, level, pos.south(16));
		report("fluid-travel", SilentFluidCheck::travel, level, pos.south(16));
		report("fluid-paths", SilentFluidCheck::paths, level, pos.north(16));
		report("fluid-sound", SilentFluidCheck::sound, level, pos);
		report("shared-answer", SilentFluidCheck::shared, level, pos);
	}

	private static void report(String name, Check check, ServerLevel level, BlockPos pos) {
		String problem;
		try {
			problem = check.problem(level, pos);
		} catch (ReflectiveOperationException | RuntimeException e) {
			problem = e.toString();
		}
		if (problem == null) LOGGER.info("[{}] PASS {}", OnFabric.ID, name);
		else LOGGER.error("[{}] FAIL {}: {}", OnFabric.ID, name, problem);
	}

	/** Fills a pool with a block, or empties it; nothing flows before the server's next tick. */
	static void fill(ServerLevel level, BlockPos top, int radius, int depth, Block block) {
		for (BlockPos pos : BlockPos.betweenClosed(top.offset(-radius, 1 - depth, -radius), top.offset(radius, 0, radius))) {
			level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
		}
	}
}
