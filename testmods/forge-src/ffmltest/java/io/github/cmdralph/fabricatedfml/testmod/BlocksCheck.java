package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/**
 * What a mod decides about blocks that a player breaks, places and uses, through events, and what a block of its own
 * says about being harvested, broken and blown up.
 */
final class BlocksCheck {
	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, FfmlTest.ID);
	private static final RegistryObject<Stubborn> STUBBORN =
			BLOCKS.register("stubborn", () -> new Stubborn(BlockBehaviour.Properties.of()));
	/** A pot of the game's with a plant of the mod's, both named by what gives them. */
	private static final RegistryObject<FlowerPotBlock> POTTED = BLOCKS.register("potted_probe",
			() -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, FfmlTest.PROBE,
					BlockBehaviour.Properties.copy(Blocks.FLOWER_POT)));

	/** Where breaking, placing and using are refused while the check asks for it. */
	private static volatile @Nullable BlockPos kept;
	private static volatile boolean refuseUse;
	private static volatile @Nullable Player actor;
	private static int used;
	/** Whether the state of the mod's liquid knew its fluid during setup, and when the packs for a world are looked up. */
	private static volatile boolean early;
	private static volatile boolean flowed;

	private BlocksCheck() {
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		modBus.addListener(EventPriority.NORMAL, false, FMLCommonSetupEvent.class,
				event -> early = !Oil.BLOCK.get().defaultBlockState().getFluidState().isEmpty());
		modBus.addListener(EventPriority.NORMAL, false, AddPackFindersEvent.class, event -> {
			if (event.getPackType() == PackType.SERVER_DATA) {
				flowed = !Oil.BLOCK.get().defaultBlockState().getFluidState().isEmpty();
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, BlockEvent.BreakEvent.class, event -> {
			if (event.getPlayer() == actor && event.getPos().equals(kept)) event.setCanceled(true);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, BlockEvent.EntityPlaceEvent.class, event -> {
			if (event.getEntity() == actor && event.getPos().equals(kept)) event.setCanceled(true);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.RightClickBlock.class,
				event -> {
					if (event.getEntity() != actor) return;
					used++;
					if (refuseUse) event.setCanceled(true);
				});
	}

	static void check(ServerLevel level, BlockPos pos) {
		Checks.run("states", level, BlocksCheck::states);
		Checks.run("rails", level, () -> activates(Blocks.ACTIVATOR_RAIL) && !activates(Blocks.POWERED_RAIL) ? null
				: "activator rail: " + activates(Blocks.ACTIVATOR_RAIL) + ", powered rail: " + activates(Blocks.POWERED_RAIL));
		try {
			Checks.run("blocks", level, () -> {
				FakePlayer player = Players.fake(level, "builder");
				player.setPos(Vec3.atBottomCenterOf(pos.above(2)));
				actor = player;
				String problem = events(level, pos, player);
				if (problem == null) problem = overrides(level, pos, player);
				return problem != null ? problem : pot(level, pos, player);
			});
		} finally {
			actor = null;
			kept = null;
			refuseUse = false;
			Stubborn.harvested = true;
			Stubborn.holds = false;
			Players.clear(level, pos);
		}
	}

	private static @Nullable String states() {
		if (early) return "the state of the mod's liquid had its fluid before the mods were set up";
		if (!flowed) return "the state of the mod's liquid had no fluid once the mods were loaded";
		for (Block block : ForgeRegistries.BLOCKS) {
			for (BlockState state : block.getStateDefinition().getPossibleStates()) {
				if (Block.stateById(Block.getId(state)) != state) return state + " has the number " + Block.getId(state);
			}
		}
		return null;
	}

	private static boolean activates(Block rail) {
		return ((PoweredRailBlock) rail).isActivatorRail();
	}

	private static @Nullable String events(ServerLevel level, BlockPos pos, FakePlayer player) {
		BlockPos above = pos.above();
		ItemStack probes = new ItemStack(FfmlTest.PROBE_ITEM.get(), 8);
		level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
		kept = pos;
		player.gameMode.destroyBlock(pos);
		if (!is(level, pos, Blocks.STONE)) return "a block was broken though BreakEvent was cancelled";

		kept = above;
		Players.use(level, player, pos, probes.copy());
		if (!is(level, above, Blocks.AIR)) return "a block was placed though EntityPlaceEvent was cancelled";
		kept = null;
		refuseUse = true;
		Players.use(level, player, pos, probes.copy());
		if (!is(level, above, Blocks.AIR)) return "a block was placed though RightClickBlock was cancelled";
		refuseUse = false;
		Players.use(level, player, pos, probes.copy());
		if (!is(level, above, FfmlTest.PROBE.get())) return "a block was not placed though nothing stopped it";
		if (used != 3) return "RightClickBlock came " + used + " times for three uses";
		player.gameMode.destroyBlock(above);
		return is(level, above, Blocks.AIR) ? null : "a block was not broken though nothing stopped it";
	}

	private static @Nullable String overrides(ServerLevel level, BlockPos pos, FakePlayer player) {
		Players.clear(level, pos);
		Stubborn.harvested = false;
		int dropped = broken(level, pos, player);
		if (!is(level, pos, Blocks.AIR) || dropped != 0) return "a block that refuses to be harvested dropped " + dropped;
		Stubborn.harvested = true;
		dropped = broken(level, pos, player);
		if (dropped != 1) return "a block that lets itself be harvested dropped " + dropped;
		Stubborn.holds = true;
		broken(level, pos, player);
		if (!is(level, pos, STUBBORN.get())) return "a block that stays when a player destroys it went";
		Stubborn.blown = 0;
		level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 1, Level.ExplosionInteraction.BLOCK);
		return Stubborn.blown == 1 && is(level, pos, STUBBORN.get()) ? null
				: "an explosion told the mod's block " + Stubborn.blown + " times, and left " + level.getBlockState(pos);
	}

	private static @Nullable String pot(ServerLevel level, BlockPos pos, FakePlayer player) {
		Players.clear(level, pos);
		level.setBlockAndUpdate(pos, POTTED.get().defaultBlockState());
		if (POTTED.get().getContent() != FfmlTest.PROBE.get()) return "the mod's pot holds " + POTTED.get().getContent();
		Players.use(level, player, pos, ItemStack.EMPTY);
		return is(level, pos, Blocks.FLOWER_POT) ? null : "the emptied pot became " + level.getBlockState(pos);
	}

	/** Puts the mod's block there, has the player break it, and counts and takes what it dropped. */
	private static int broken(ServerLevel level, BlockPos pos, FakePlayer player) {
		level.setBlockAndUpdate(pos, STUBBORN.get().defaultBlockState());
		player.gameMode.destroyBlock(pos);
		var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2));
		drops.forEach(ItemEntity::discard);
		return drops.size();
	}

	private static boolean is(ServerLevel level, BlockPos pos, Block block) {
		return level.getBlockState(pos).is(block);
	}

	private static final class Stubborn extends Block {
		static boolean harvested = true;
		static boolean holds;
		static int blown;

		Stubborn(BlockBehaviour.Properties properties) {
			super(properties);
		}

		@Override
		public boolean canHarvestBlock(BlockState state, BlockGetter level, BlockPos pos, Player player) {
			return harvested;
		}

		@Override
		public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest,
				FluidState fluid) {
			return !holds && super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
		}

		@Override
		public void onBlockExploded(BlockState state, Level level, BlockPos pos, Explosion explosion) {
			blown++;
		}
	}
}
