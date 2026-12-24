package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.entity.player.SleepingTimeCheckEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

/** What a mod says about when a player sleeps, and a block of its own that is a bed because it says so. */
final class SleepCheck {
	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, FfmlTest.ID);
	private static final RegistryObject<Cot> COT = BLOCKS.register("cot", () -> new Cot(BlockBehaviour.Properties.of()));

	private static volatile @Nullable Player actor;
	private static Event.Result time = Event.Result.DEFAULT;
	private static @Nullable Player.BedSleepingProblem problem;
	private static int asked;

	private SleepCheck() {
	}

	static void register(IEventBus modBus) {
		BLOCKS.register(modBus);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerSleepInBedEvent.class, event -> {
			if (event.getEntity() != actor) return;
			asked++;
			if (problem != null) event.setResult(problem);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, SleepingTimeCheckEvent.class, event -> {
			if (event.getEntity() == actor) event.setResult(time);
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		long dayTime = level.getDayTime();
		try {
			Checks.run("sleeping", level, () -> {
				FakePlayer player = Players.fake(level, "sleeper");
				player.setGameMode(GameType.CREATIVE); // no monster keeps it awake
				player.setPos(Vec3.atBottomCenterOf(pos));
				actor = player;
				String found = events(level, pos, player);
				return found != null ? found : cot(level, pos, player);
			});
		} finally {
			actor = null;
			time = Event.Result.DEFAULT;
			problem = null;
			setTime(level, dayTime);
			Players.clear(level, pos);
		}
	}

	private static @Nullable String events(ServerLevel level, BlockPos pos, FakePlayer player) {
		level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
		level.setBlock(pos, Blocks.RED_BED.defaultBlockState()
				.setValue(HorizontalDirectionalBlock.FACING, Direction.EAST), Block.UPDATE_CLIENTS);
		setTime(level, 6000);
		if (sleeps(player, pos) == null) return "a player slept by day with no mod's leave";
		time = Event.Result.ALLOW;
		if (sleeps(player, pos) != null) return "a player didn't sleep by day though SleepingTimeCheckEvent allowed it";
		time = Event.Result.DEFAULT;
		setTime(level, 18000);
		if (sleeps(player, pos) != null) return "a player couldn't sleep at night";
		time = Event.Result.DENY;
		if (sleeps(player, pos) == null) return "a player slept at night though SleepingTimeCheckEvent denied it";
		time = Event.Result.DEFAULT;
		problem = Player.BedSleepingProblem.OTHER_PROBLEM;
		Player.BedSleepingProblem refused = sleeps(player, pos);
		if (refused != problem) return "PlayerSleepInBedEvent refused a sleep, and the player got " + refused;
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		return asked == 5 ? null : "PlayerSleepInBedEvent came " + asked + " times for five tries";
	}

	/** Tries to sleep and gets up again: null if the player slept. */
	private static @Nullable Player.BedSleepingProblem sleeps(FakePlayer player, BlockPos bed) {
		var tried = player.startSleepInBed(bed);
		if (player.isSleeping()) player.stopSleepInBed(true, false);
		return tried.left().orElse(null);
	}

	private static void setTime(ServerLevel level, long time) {
		level.setDayTime(time);
		level.updateSkyBrightness();
	}

	private static @Nullable String cot(ServerLevel level, BlockPos pos, FakePlayer player) {
		level.setBlockAndUpdate(pos, COT.get().defaultBlockState());
		Cot.occupied = 0;
		Cot.vacated = 0;
		player.startSleeping(pos);
		Direction facing = player.getBedOrientation();
		player.stopSleeping();
		if (facing != Direction.EAST) return "a sleeper on a mod's bed that says east faces " + facing;
		return Cot.occupied == 1 && Cot.vacated == 1 ? null
				: "a mod's bed was told " + Cot.occupied + " times that it was taken and " + Cot.vacated + " that it was left";
	}

	private static final class Cot extends HorizontalDirectionalBlock {
		static int occupied;
		static int vacated;

		Cot(BlockBehaviour.Properties properties) {
			super(properties);
			registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
		}

		@Override
		protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
			builder.add(FACING);
		}

		@Override
		public boolean isBed(BlockState state, BlockGetter level, BlockPos pos, @Nullable Entity sleeper) {
			return true;
		}

		@Override
		public Direction getBedDirection(BlockState state, LevelReader level, BlockPos pos) {
			return Direction.EAST;
		}

		@Override
		public void setBedOccupied(BlockState state, Level level, BlockPos pos, LivingEntity sleeper, boolean taken) {
			if (taken) occupied++;
			else vacated++;
		}
	}
}
