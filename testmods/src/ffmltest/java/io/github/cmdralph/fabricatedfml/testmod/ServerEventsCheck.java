package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.player.UseItemOnBlockEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

/** What a mod decides about a mob that spawns and about blocks a player breaks, places and uses. */
final class ServerEventsCheck {
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FfmlTest.ID);
	/** A pot of the game's with a plant of the mod's, both named by what gives them. */
	private static final DeferredBlock<FlowerPotBlock> POTTED = BLOCKS.registerBlock("potted_probe",
			properties -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, FfmlTest.PROBE, properties),
			() -> BlockBehaviour.Properties.ofFullCopy(Blocks.FLOWER_POT));

	private static boolean running;
	private static @Nullable BlockPos kept;
	private static int asked;

	private ServerEventsCheck() {
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		NeoForge.EVENT_BUS.addListener(FinalizeSpawnEvent.class, event -> {
			if (running) event.setSpawnCancelled(true);
		});
		NeoForge.EVENT_BUS.addListener(BreakBlockEvent.class, event -> {
			if (event.getPos().equals(kept)) event.setCanceled(true);
		});
		NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, event -> {
			if (event.getPos().equals(kept)) event.setCanceled(true);
		});
		NeoForge.EVENT_BUS.addListener(UseItemOnBlockEvent.class, event -> {
			if (running) asked++;
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		running = true;
		try {
			Checks.run("spawning", level, () -> spawning(level, pos));
			Checks.run("blocks", level, () -> blocks(level, pos));
		} finally {
			running = false;
			kept = null;
			level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
			level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
		}
	}

	private static @Nullable String spawning(ServerLevel level, BlockPos pos) {
		var pig = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("pig"));
		Entity stopped = pig.spawn(level, pos, EntitySpawnReason.COMMAND);
		running = false;
		Entity spawned = pig.spawn(level, pos, EntitySpawnReason.COMMAND);
		running = true;
		boolean there = spawned != null;
		if (there) spawned.discard();
		if (stopped == null || stopped.isRemoved()) return there ? null : "no pig spawned though nothing stopped it";
		stopped.discard();
		return "a pig spawned though its spawn was cancelled";
	}

	private static @Nullable String blocks(ServerLevel level, BlockPos pos) {
		ServerPlayer player = FakePlayerFactory.getMinecraft(level);
		player.setPos(Vec3.atBottomCenterOf(pos.above(2)));
		level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
		kept = pos;
		player.gameMode.destroyBlock(pos);
		if (block(level, pos) != Blocks.STONE) return "a block was broken though that was cancelled: " + block(level, pos);

		kept = pos.above();
		ProbeBlock.placed = 0;
		use(level, player, pos, new ItemStack(FfmlTest.PROBE_ITEM.get()));
		if (block(level, pos.above()) != Blocks.AIR) return "a block was placed though that was cancelled: " + block(level, pos.above());
		kept = null;
		use(level, player, pos, new ItemStack(FfmlTest.PROBE_ITEM.get()));
		if (block(level, pos.above()) != FfmlTest.PROBE.get()) return "a block wasn't placed though nothing stopped it: " + block(level, pos.above());
		// A block is told only once mods have let it be placed, and not again.
		if (ProbeBlock.placed != 1) return "one block was told " + ProbeBlock.placed + " times that it was placed";
		if (asked < 2) return "UseItemOnBlockEvent came " + asked + " times for two uses";
		player.gameMode.destroyBlock(pos.above());
		if (block(level, pos.above()) != Blocks.AIR) return "a block wasn't broken though nothing stopped it";

		level.setBlockAndUpdate(pos.above(), POTTED.get().defaultBlockState());
		if (POTTED.get().getPotted() != FfmlTest.PROBE.get()) return "the mod's pot holds " + POTTED.get().getPotted();
		use(level, player, pos.above(), ItemStack.EMPTY);
		return block(level, pos.above()) == Blocks.FLOWER_POT ? null : "the emptied pot became " + block(level, pos.above());
	}

	private static Block block(ServerLevel level, BlockPos pos) {
		return level.getBlockState(pos).getBlock();
	}

	private static void use(ServerLevel level, ServerPlayer player, BlockPos pos, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false));
	}
}
