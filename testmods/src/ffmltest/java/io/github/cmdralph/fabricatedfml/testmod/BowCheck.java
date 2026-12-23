package io.github.cmdralph.fabricatedfml.testmod;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal;
import net.minecraft.world.entity.animal.golem.SnowGolem;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

/** Mobs, monsters or not, that hold a mod's own bow or crossbow draw it, and the bow hears who wears it down. */
final class BowCheck {
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FfmlTest.ID);
	private static final DeferredItem<Bow> BOW = ITEMS.registerItem("bow", Bow::new);
	private static final DeferredItem<CrossbowItem> CROSSBOW = ITEMS.registerItem("crossbow", CrossbowItem::new);
	/** Longer than a mob has to see its target before it draws. */
	private static final int TICKS = 40;

	private BowCheck() {
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
	}

	static void check(ServerLevel level, BlockPos pos) {
		Checks.run("bows", level, () -> bows(level, pos));
		Checks.run("owner", level, () -> owner(level, pos));
	}

	private static @Nullable String bows(ServerLevel level, BlockPos pos) {
		AbstractSkeleton skeleton = skeleton(level, pos);
		Pillager pillager = (Pillager) Checks.withMonsters(level, () -> mob(level, "pillager", pos.above(3)));
		SnowGolem golem = (SnowGolem) mob(level, "snow_golem", pos);
		pillager.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CROSSBOW.get()));
		golem.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BOW.get()));
		skeleton.setTarget(pillager);
		golem.setTarget(pillager);
		pillager.setTarget(skeleton);
		String problem = draws(skeleton, new RangedBowAttackGoal<>(skeleton, 1, 20, 15));
		if (problem == null) problem = draws(golem, new RangedBowAttackGoal<>(golem, 1, 20, 15));
		return problem == null ? draws(pillager, new RangedCrossbowAttackGoal<>(pillager, 1, 8)) : problem;
	}

	private static @Nullable String owner(ServerLevel level, BlockPos pos) {
		AbstractSkeleton skeleton = skeleton(level, pos);
		skeleton.getMainHandItem().hurtAndBreak(1, skeleton, EquipmentSlot.MAINHAND);
		LivingEntity owner = BOW.get().owner;
		BOW.get().owner = null;
		return owner == skeleton ? null : "the bow of " + skeleton + " was worn down by " + owner;
	}

	private static AbstractSkeleton skeleton(ServerLevel level, BlockPos pos) {
		AbstractSkeleton skeleton = (AbstractSkeleton) Checks.withMonsters(level, () -> mob(level, "skeleton", pos));
		skeleton.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BOW.get()));
		return skeleton;
	}

	private static Mob mob(ServerLevel level, String name, BlockPos pos) {
		Mob mob = (Mob) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(name)).create(level, EntitySpawnReason.COMMAND);
		mob.setPos(Vec3.atBottomCenterOf(pos));
		return mob;
	}

	private static @Nullable String draws(Mob mob, Goal goal) {
		if (!goal.canUse()) return mob.getMainHandItem() + " is no weapon to its holder";
		goal.start();
		for (int i = 0; i < TICKS && !mob.isUsingItem(); i++) {
			// What a mob sees is looked at anew each tick.
			mob.getSensing().tick();
			goal.tick();
		}
		return mob.isUsingItem() && mob.getUsedItemHand() == InteractionHand.MAIN_HAND ? null : mob.getMainHandItem() + " is never drawn";
	}

	private static final class Bow extends BowItem {
		private @Nullable LivingEntity owner;

		private Bow(Properties properties) {
			super(properties);
		}

		// The callback takes an item up to Minecraft 26.2, then a stack.
		@Override
		@SuppressWarnings({"rawtypes", "unchecked"})
		public int damageItem(ItemStack stack, int amount, @Nullable LivingEntity entity, Consumer onBroken) {
			owner = entity;
			return amount;
		}
	}
}
