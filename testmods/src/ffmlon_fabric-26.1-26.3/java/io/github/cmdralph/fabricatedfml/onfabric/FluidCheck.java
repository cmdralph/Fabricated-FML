package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.EmptyFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.jspecify.annotations.Nullable;

/**
 * Fluids that say no {@code FluidType}, as those of a Fabric mod: brine is in the game's tag of water, sludge in no tag, and
 * ooze in one of the mod's own, which it has told Fabric API about. Brine is in that one too.
 * NeoForge itself throws for them, so this mod, which it can't load, is where they can be.
 */
@SuppressWarnings("deprecation") // Asking by a tag is the game's way, which NeoForge marks for mods.
@EventBusSubscriber(modid = OnFabric.ID)
public final class FluidCheck {
	private static final Identifier BRINE = Identifier.fromNamespaceAndPath(OnFabric.ID, "brine");
	private static final Identifier SLUDGE = Identifier.fromNamespaceAndPath(OnFabric.ID, "sludge");
	private static final Identifier OOZE = Identifier.fromNamespaceAndPath(OnFabric.ID, "ooze");
	private static final TagKey<Fluid> IN_OOZE = TagKey.create(Registries.FLUID, OOZE);
	private static final String FLUID_API = "net.fabricmc.fabric.api.registry.fluid.";
	/** How strong the current of a fluid is that Fabric API is told is like water, and of water. */
	private static final double PUSH = 0.014;
	private static final double SAME = 1e-6;
	private static final int HEIGHT = 230;

	private FluidCheck() {
	}

	@SubscribeEvent
	public static void register(RegisterEvent event) {
		event.register(Registries.FLUID, OOZE, () -> {
			FabricApi.call(FLUID_API + "EntityFluidInteractionRegistry", null, "register", IN_OOZE,
					FabricApi.constant(FLUID_API + "FluidBehavior", "WATER_LIKE"));
			return new FullFluid();
		});
		event.register(Registries.FLUID, BRINE, FullFluid::new);
		event.register(Registries.FLUID, SLUDGE, FullFluid::new);
		for (Identifier fluid : List.of(OOZE, BRINE, SLUDGE)) event.register(Registries.BLOCK, fluid, () -> new FluidBlock(fluid));
	}

	@SubscribeEvent
	public static void started(ServerStartedEvent event) {
		ServerLevel level = event.getServer().overworld();
		String problem = wrong(BRINE, NeoForgeMod.WATER_TYPE.value());
		if (problem == null) problem = wrong(SLUDGE, NeoForgeMod.EMPTY_TYPE.value());
		OnFabric.report("fluid", problem);
		problem = inOoze(Dip.into(level, block(OOZE)));
		OnFabric.report("fluid-tag", problem == null ? pushedOnce(Dip.into(level, block(BRINE))) : problem);
		OnFabric.report("fluid-travel", travels(level));
	}

	private static Block block(Identifier fluid) {
		return BuiltInRegistries.BLOCK.getValue(fluid);
	}

	/**
	 * What happens to a pig in a block of something.
	 *
	 * @param pushed  its movement once it has looked at the fluids around it
	 * @param way     how far it goes from there in a tick without a wish of its own
	 * @param moving  its movement after that
	 * @param isAfter whether it is in the fluid once that is gone
	 */
	private record Dip(boolean isAroundEyes, double depth, boolean isInWater, Vec3 pushed, Vec3 way, Vec3 moving, boolean isAfter) {
		private static Dip into(ServerLevel level, Block block) {
			// Away from the chunk's edge: the game looks at no fluids where a chunk beside them isn't loaded.
			BlockPos pos = level.getChunkAt(level.getRespawnData().pos()).getPos().getMiddleBlockPosition(HEIGHT);
			level.setBlockAndUpdate(pos, block.defaultBlockState());
			LivingEntity pig = (LivingEntity) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("pig"))
					.create(level, EntitySpawnReason.COMMAND);
			Vec3 start = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
			pig.setPos(start);
			pig.baseTick();
			boolean isAroundEyes = pig.isEyeInFluid(IN_OOZE);
			double depth = pig.getFluidHeight(IN_OOZE);
			boolean isInWater = pig.isInWater();
			Vec3 pushed = pig.getDeltaMovement();
			pig.travel(Vec3.ZERO);
			Vec3 way = pig.position().subtract(start);
			Vec3 moving = pig.getDeltaMovement();
			level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
			pig.baseTick();
			return new Dip(isAroundEyes, depth, isInWater, pushed, way, moving, pig.isEyeInFluid(IN_OOZE) || pig.getFluidHeight(IN_OOZE) != 0);
		}
	}

	private static @Nullable String inOoze(Dip ooze) {
		if (!ooze.isAroundEyes()) return "eyes in the fluid aren't in its tag";
		if (Math.abs(ooze.depth() - 1) > 0.01) return "a pig in it is " + ooze.depth() + " deep";
		if (ooze.isInWater()) return "a pig is in water in a fluid that isn't tagged so";
		if (ooze.isAfter()) return "a pig is still in it once it is gone";
		return pushedOnce(ooze);
	}

	/** Any entity but a player is pushed with the whole strength. */
	private static @Nullable String pushedOnce(Dip fluid) {
		return Math.abs(fluid.pushed().x - PUSH) < SAME ? null : "the current pushes a pig by " + fluid.pushed();
	}

	/** Who is in a fluid of a Fabric mod's tag is moved as that says, and in one without a tag as in air. */
	private static @Nullable String travels(ServerLevel level) {
		Dip air = Dip.into(level, Blocks.AIR);
		Dip ooze = Dip.into(level, block(OOZE));
		if (air.moving().y >= 0) return "a pig in air moves by " + air.moving();
		if (Math.abs(ooze.way().x - PUSH) > SAME) return "a pig that is pushed by ooze goes " + ooze.way();
		if (ooze.moving().y >= 0 || ooze.moving().y < air.moving().y / 2) return "a pig sinks by " + ooze.moving() + " in ooze and by " + air.moving() + " in air";
		Dip sludge = Dip.into(level, block(SLUDGE));
		return sludge.moving().equals(air.moving()) ? null : "a pig moves by " + sludge.moving() + " in sludge and by " + air.moving() + " in air";
	}

	private static @Nullable String wrong(Identifier fluid, FluidType expected) {
		FluidType type = BuiltInRegistries.FLUID.getValue(fluid).getFluidType();
		return type == expected ? null : fluid + " has the type " + type + " instead of " + expected;
	}

	/** A full block of fluid that flows to the east. */
	private static final class FullFluid extends EmptyFluid {
		@Override
		protected boolean isEmpty() {
			return false;
		}

		@Override
		public Vec3 getFlow(BlockGetter level, BlockPos pos, FluidState state) {
			return new Vec3(1, 0, 0);
		}

		@Override
		public float getHeight(FluidState state, BlockGetter level, BlockPos pos) {
			return 1;
		}

		@Override
		public float getOwnHeight(FluidState state) {
			return 1;
		}

		@Override
		public int getAmount(FluidState state) {
			return 8;
		}
	}

	private static final class FluidBlock extends Block {
		private final Identifier fluid;

		private FluidBlock(Identifier fluid) {
			super(BlockBehaviour.Properties.of().noCollision().setId(ResourceKey.create(Registries.BLOCK, fluid)));
			this.fluid = fluid;
		}

		@Override
		protected FluidState getFluidState(BlockState state) {
			// The constructor asks before it knows.
			return fluid == null ? Fluids.EMPTY.defaultFluidState() : BuiltInRegistries.FLUID.getValue(fluid).defaultFluidState();
		}
	}
}
