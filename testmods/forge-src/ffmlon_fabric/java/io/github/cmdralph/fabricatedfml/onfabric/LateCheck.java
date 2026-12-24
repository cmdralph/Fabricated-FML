package io.github.cmdralph.fabricatedfml.onfabric;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.RecordItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.WaterFluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fluids.FluidType;
import net.minecraftforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Objects made before what they are made from is registered, and registered the way a Fabric mod does it, straight into the
 * game's registries. The game only notes what it is given; Forge's versions of these constructors ask Forge's registries.
 */
@SuppressWarnings("deprecation") // The game's constructors and getters, which Forge marks for mods.
final class LateCheck {
	/** Never registered, as the game allows for a sound and for an effect. */
	private static final SoundEvent TUNE = SoundEvent.createVariableRangeEvent(id("late_tune"));
	private static final MobEffect UNHEARD = new Unheard();
	private static final int HEIGHT = 200;

	private static @Nullable Made made;

	private record Made(FlowingFluid water, RecordItem disc, BucketItem bucket, LiquidBlock pool, FlowerBlock flower,
			Block block, BlockItem item, BlockItem plant, Block pot) {
	}

	private LateCheck() {
	}

	/** The game's constructors of these three are not public. */
	private static final class Unheard extends MobEffect {
		private Unheard() {
			super(MobEffectCategory.NEUTRAL, 0);
		}
	}

	private static final class Disc extends RecordItem {
		private Disc(SoundEvent sound) {
			super(1, sound, new Item.Properties().stacksTo(1), 1);
		}
	}

	private static final class Pool extends LiquidBlock {
		private Pool(FlowingFluid fluid) {
			super(fluid, plain());
		}
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class, event -> {
			if (event.getRegistryKey().equals(Registries.FLUID)) make();
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> {
			ServerLevel level = event.getServer().overworld();
			OnFabric.report("late", problem());
			OnFabric.report("pot", potted(level));
		});
	}

	private static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(OnFabric.ID, path);
	}

	private static BlockBehaviour.Properties plain() {
		return BlockBehaviour.Properties.of().noLootTable();
	}

	private static void make() {
		FlowingFluid water = new WaterFluid.Source() {
			@Override
			public FluidType getFluidType() {
				return ForgeMod.WATER_TYPE.get();
			}
		};
		RecordItem disc = new Disc(TUNE);
		BucketItem bucket = new BucketItem(water, new Item.Properties().stacksTo(1));
		LiquidBlock pool = new Pool(water);
		FlowerBlock flower = new FlowerBlock(UNHEARD, 1, plain());
		Block block = new Block(plain());
		BlockItem item = new BlockItem(block, new Item.Properties());
		Registry.register(BuiltInRegistries.FLUID, id("late_water"), water);
		Registry.register(BuiltInRegistries.ITEM, id("late_disc"), disc);
		Registry.register(BuiltInRegistries.ITEM, id("late_bucket"), bucket);
		Registry.register(BuiltInRegistries.BLOCK, id("late_pool"), pool);
		Registry.register(BuiltInRegistries.BLOCK, id("late_flower"), flower);
		// The item before its block, and a pot before its plant.
		Registry.register(BuiltInRegistries.ITEM, id("early_item"), item);
		Registry.register(BuiltInRegistries.BLOCK, id("early_item"), block);
		Block plant = new FlowerBlock(MobEffects.GLOWING, 1, plain());
		Block pot = new FlowerPotBlock(plant, plain());
		Registry.register(BuiltInRegistries.BLOCK, id("late_plant"), plant);
		Registry.register(BuiltInRegistries.BLOCK, id("potted_late_plant"), pot);
		BlockItem plantItem = new BlockItem(plant, new Item.Properties());
		Registry.register(BuiltInRegistries.ITEM, id("late_plant"), plantItem);
		made = new Made(water, disc, bucket, pool, flower, block, item, plantItem, pot);
	}

	private static @Nullable String problem() {
		if (made == null) return "the fluids' registry event never came";
		if (made.disc.getSound() != TUNE) return "a disc made of a sound that isn't registered plays " + made.disc.getSound();
		if (made.bucket.getFluid() != made.water || made.pool.getFluid() != made.water) {
			return "a bucket and a block made before their fluid hold " + made.bucket.getFluid() + " and " + made.pool.getFluid();
		}
		if (made.flower.getSuspiciousEffect() != UNHEARD || new MobEffectInstance(UNHEARD).getEffect() != UNHEARD) {
			return "a flower and an effect's instance don't hold an effect that isn't registered";
		}
		return made.item.getBlock() == made.block && Item.BY_BLOCK.get(made.block) == made.item ? null
				: "an item registered before its block places " + made.item.getBlock();
	}

	/** A player puts the plant into an empty pot of the game's. */
	private static @Nullable String potted(ServerLevel level) {
		if (made == null) return "the fluids' registry event never came";
		BlockPos pos = level.getSharedSpawnPos().atY(HEIGHT);
		level.setBlockAndUpdate(pos, Blocks.FLOWER_POT.defaultBlockState());
		FakePlayer player = FakePlayerFactory.get(level,
				new GameProfile(UUID.nameUUIDFromBytes(OnFabric.ID.getBytes(StandardCharsets.UTF_8)), OnFabric.ID));
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(made.plant));
		level.getBlockState(pos).use(level, player, InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
		String problem = level.getBlockState(pos).is(made.pot) ? null
				: "an empty pot used with a plant whose pot was made before it is now " + level.getBlockState(pos);
		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		return problem;
	}
}
