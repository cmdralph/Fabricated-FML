package io.github.cmdralph.fabricatedfml.testmod;

import java.lang.reflect.Member;
import java.util.Arrays;
import java.util.stream.Stream;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPickItemFromBlockPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.common.extensions.IBlockExtension;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

/** What a mod has to say about sleeping, effects and the ways an entity moves, as NeoForge lets it. */
final class LivingCheck {
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FfmlTest.ID);
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FfmlTest.ID);
	private static final DeferredItem<Reed> REED = ITEMS.registerItem("reed", Reed::new);
	private static final DeferredBlock<Cot> COT = BLOCKS.registerBlock("cot", Cot::new, () -> BlockBehaviour.Properties.of());
	private static final DeferredBlock<Gift> GIFT = BLOCKS.registerBlock("gift", Gift::new, () -> BlockBehaviour.Properties.of());

	private static boolean running;
	private static boolean refuseSleep;
	private static boolean allowSleep;
	private static int asked;

	private LivingCheck() {
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
		BLOCKS.register(modBus);
		NeoForge.EVENT_BUS.addListener(CanPlayerSleepEvent.class, event -> {
			if (!running) return;
			asked++;
			if (allowSleep) event.setProblem(null);
			if (refuseSleep) event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
		});
		NeoForge.EVENT_BUS.addListener(MobEffectEvent.Remove.class, event -> {
			if (running && MobEffects.LUCK.equals(event.getEffect())) event.setCanceled(true);
		});
		NeoForge.EVENT_BUS.addListener(MobEffectEvent.Applicable.class, event -> {
			if (running && MobEffects.GLOWING.equals(event.getEffectInstance().getEffect())) {
				event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
			}
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		running = true;

		try {
			Checks.run("sleeping", level, () -> sleeping(level, pos));
			Checks.run("effects", level, () -> effects(level, pos));
			Checks.run("swimming", level, () -> swimming(level, pos));
			Checks.run("gliding", level, () -> gliding(level, pos));
			Checks.run("boat", level, () -> boat(level, pos));
			Checks.run("fishing", level, () -> fishing(level, pos));
			Checks.run("picking", level, () -> picking(level, pos));
		} finally {
			running = false;
			allowSleep = false;
			refuseSleep = false;
			Players.clear(level, pos);
		}
	}

	private static @Nullable String sleeping(ServerLevel level, BlockPos pos) {
		FakePlayer player = new FakePlayer(level, Players.profile("sleeper"));
		player.setGameMode(GameType.CREATIVE); // no monster keeps it awake
		player.setPos(Vec3.atBottomCenterOf(pos));
		BlockState foot = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("red_bed")).defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
		level.setBlock(pos, foot, Block.UPDATE_CLIENTS);
		level.setBlock(pos.east(), foot.setValue(BedBlock.PART, BedPart.HEAD), Block.UPDATE_CLIENTS);
		time(level, "day");

		if (sleeps(level, player, pos.east())) return "a player slept by day with no mod's leave";
		if (asked != 1) return "CanPlayerSleepEvent came " + asked + " times for one try by day";
		allowSleep = true;
		if (!sleeps(level, player, pos.east())) return "a player didn't sleep by day though CanPlayerSleepEvent allowed it";
		allowSleep = false;

		time(level, "night");
		asked = 0;
		if (!sleeps(level, player, pos.east())) return "a player couldn't sleep at night";
		if (asked != 1) return "CanPlayerSleepEvent came " + asked + " times for one try at night";
		refuseSleep = true;
		if (sleeps(level, player, pos.east())) return "a player slept though CanPlayerSleepEvent refused it";
		refuseSleep = false;
		time(level, "day");
		return cot(level, pos.north(), player);
	}

	/** Tries the bed with an empty hand, and gets up again. */
	private static boolean sleeps(ServerLevel level, FakePlayer player, BlockPos bed) {
		player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(bed), Direction.UP, bed, false));
		boolean sleeping = player.isSleeping();

		if (sleeping) {
			player.stopSleepInBed(true, false);
		}

		return sleeping;
	}

	private static void time(ServerLevel level, String marker) {
		var source = level.getServer().createCommandSourceStack().withSuppressedOutput();
		level.getServer().getCommands().performPrefixedCommand(source, "time set " + marker);
		level.environmentAttributes().invalidateTickCache();
		level.updateSkyBrightness();
	}

	/** A block of the mod's that is a bed because it says so, where NeoForge still asks that. */
	private static @Nullable String cot(ServerLevel level, BlockPos pos, FakePlayer player) {
		if (!has(IBlockExtension.class, "isBed")) {
			return null;
		}

		level.setBlockAndUpdate(pos, COT.get().defaultBlockState());
		player.setPos(Vec3.atBottomCenterOf(pos));
		Cot.occupied = 0;
		Cot.vacated = 0;
		player.startSleeping(pos);
		Direction facing = player.getBedOrientation();
		player.stopSleeping();
		if (facing != Direction.EAST) return "a sleeper on a mod's bed that faces east faces " + facing;
		return Cot.occupied == 1 && Cot.vacated == 1 ? null
				: "a mod's bed was told " + Cot.occupied + " times that it was taken and " + Cot.vacated + " that it was left";
	}

	private static @Nullable String effects(ServerLevel level, BlockPos pos) {
		var pig = (LivingEntity) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("pig"))
				.create(level, EntitySpawnReason.COMMAND);
		pig.setPos(Vec3.atBottomCenterOf(pos));
		pig.addEffect(new MobEffectInstance(MobEffects.LUCK, 100));
		pig.addEffect(new MobEffectInstance(MobEffects.UNLUCK, 100));
		pig.removeAllEffects();
		if (!pig.hasEffect(MobEffects.LUCK)) return "an effect went though its removal was cancelled";
		if (pig.hasEffect(MobEffects.UNLUCK)) return "an effect stayed though nothing kept it";
		pig.forceAddEffect(new MobEffectInstance(MobEffects.GLOWING, 100), null);
		if (pig.hasEffect(MobEffects.GLOWING)) return "an effect was forced on though a mod ruled it out";
		pig.forceAddEffect(new MobEffectInstance(MobEffects.UNLUCK, 100), null);
		return pig.hasEffect(MobEffects.UNLUCK) ? null : "an effect wasn't forced on though nothing ruled it out";
	}

	private static @Nullable String swimming(ServerLevel level, BlockPos pos) {
		var swimmer = new Mover(level);
		swimmer.setPos(Vec3.atBottomCenterOf(pos));
		swimmer.setSprinting(true);
		swimmer.updateSwimming();
		if (swimmer.isSwimming()) return "a player swims in air";
		if (!has(IEntityExtension.class, "canStartSwimming")) return null;
		swimmer.swimmer = true;
		swimmer.updateSwimming();
		return swimmer.isSwimming() ? null : "a mod's player that can start to swim anywhere didn't";
	}

	private static @Nullable String gliding(ServerLevel level, BlockPos pos) {
		var glider = new Mover(level);
		glider.setPos(Vec3.atBottomCenterOf(pos.above(3)));
		glider.setOnGround(false);
		if (glider.glides()) return "a player with nothing on can glide";
		if (!has(NeoForgeMod.class, "GLIDING_FLIGHT")) return null;
		glider.getAttribute(flight()).setBaseValue(1);
		return glider.glides() ? null : "a player can't glide though NeoForge's attribute says so";
	}

	/** The attribute by reflection, as the oldest of the versions has none to name. */
	@SuppressWarnings("unchecked")
	private static Holder<Attribute> flight() {
		try {
			return (Holder<Attribute>) NeoForgeMod.class.getField("GLIDING_FLIGHT").get(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Whether this NeoForge has a member of a name: what only some have can't be named by what all are built from. */
	private static boolean has(Class<?> type, String name) {
		return Stream.<Member>concat(Arrays.stream(type.getMethods()), Arrays.stream(type.getFields()))
				.anyMatch(member -> member.getName().equals(name));
	}

	private static @Nullable String boat(ServerLevel level, BlockPos pos) {
		@SuppressWarnings("unchecked")
		var type = (EntityType<Boat>) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("oak_boat"));
		double water = sinks(level, pos, Blocks.WATER, new Boat(type, level, () -> Items.OAK_BOAT));
		double refused = sinks(level, pos, Blocks.WATER, new Landlubber(type, level));
		double oil = sinks(level, pos, DrownCheck.OIL.get(), new Boat(type, level, () -> Items.OAK_BOAT));
		if (refused >= water - 0.01) return "a mod's boat that floats on nothing moved by " + refused + " in water, a boat by " + water;
		return oil > refused + 0.01 ? null : "a boat moved by " + oil + " in a mod's fluid that carries boats";
	}

	/** How a boat moves up or down in its first tick, dipped in a block. */
	private static double sinks(ServerLevel level, BlockPos pos, Block block, Boat boat) {
		level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
		boat.setPos(pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5);
		boat.tick();
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		return boat.getDeltaMovement().y;
	}

	private static @Nullable String fishing(ServerLevel level, BlockPos pos) {
		FakePlayer player = new FakePlayer(level, Players.profile("angler"));
		player.setPos(Vec3.atBottomCenterOf(pos));
		if (!keeps(level, player, new ItemStack(REED.get()))) return "a hook came in though a mod's item can cast it";
		return keeps(level, player, new ItemStack(Items.STICK)) ? "a hook stayed out for a stick" : null;
	}

	private static boolean keeps(ServerLevel level, FakePlayer player, ItemStack held) {
		player.setItemInHand(InteractionHand.MAIN_HAND, held);
		var hook = new FishingHook(player, level, 0, 0);
		hook.tick();
		boolean kept = !hook.isRemoved();
		hook.discard();
		return kept;
	}

	private static @Nullable String picking(ServerLevel level, BlockPos pos) {
		FakePlayer player = new FakePlayer(level, Players.profile("picker"));
		// A listener of the game's, as a fake player's own hears nothing.
		var listener = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
				CommonListenerCookie.createInitial(player.getGameProfile(), false));
		player.setGameMode(GameType.SURVIVAL);
		player.setPos(Vec3.atBottomCenterOf(pos.above()));
		player.getInventory().setItem(20, new ItemStack(Items.DIAMOND));
		level.setBlockAndUpdate(pos, GIFT.get().defaultBlockState());
		listener.handlePickItemFromBlock(new ServerboundPickItemFromBlockPacket(pos, false));
		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		return player.getMainHandItem().is(Items.DIAMOND) ? null
				: "picking a mod's block that shows each player its own item gave " + player.getMainHandItem();
	}

	private static final class Mover extends FakePlayer {
		boolean swimmer;

		Mover(ServerLevel level) {
			super(level, Players.profile("mover"));
		}

		public boolean canStartSwimming() {
			return swimmer;
		}

		boolean glides() {
			return canGlide();
		}
	}

	/** A boat that no fluid carries, by either way NeoForge has of asking. */
	private static final class Landlubber extends Boat {
		Landlubber(EntityType<Boat> type, Level level) {
			super(type, level, () -> Items.OAK_BOAT);
		}

		public boolean canBoatInFluid(FluidState fluid) {
			return false;
		}

		public boolean canBoatInFluid(Holder<Fluid> fluid) {
			return false;
		}
	}

	private static final class Reed extends Item {
		Reed(Item.Properties properties) {
			super(properties);
		}

		@Override
		public boolean canPerformAction(ItemInstance stack, ItemAbility ability) {
			return ability == ItemAbilities.FISHING_ROD_CAST;
		}
	}

	private static final class Cot extends Block {
		static int occupied;
		static int vacated;

		Cot(BlockBehaviour.Properties properties) {
			super(properties);
		}

		/** NeoForge's own way out of a bed still asks the state which way it faces. */
		@Override
		protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
			builder.add(BlockStateProperties.HORIZONTAL_FACING);
		}

		public boolean isBed(BlockState state, BlockGetter level, BlockPos pos, LivingEntity sleeper) {
			return true;
		}

		public Direction getBedDirection(BlockState state, LevelReader level, BlockPos pos) {
			return Direction.EAST;
		}

		public void setBedOccupied(BlockState state, Level level, BlockPos pos, LivingEntity sleeper, boolean taken) {
			if (taken) occupied++;
			else vacated++;
		}
	}

	/** Shows whoever picks it an item of their own. */
	private static final class Gift extends Block {
		Gift(BlockBehaviour.Properties properties) {
			super(properties);
		}

		@Override
		public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean includeData, Player player) {
			return new ItemStack(Items.DIAMOND);
		}
	}
}
