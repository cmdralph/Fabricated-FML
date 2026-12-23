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
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal;
import net.minecraft.world.entity.monster.Monster;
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

/** Monsters that hold a mod's own bow or crossbow draw it, and the bow hears who wears it down. */
final class BowCheck {
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FfmlTest.ID);
	private static final DeferredItem<Bow> BOW = ITEMS.registerItem("bow", Bow::new);
	private static final DeferredItem<CrossbowItem> CROSSBOW = ITEMS.registerItem("crossbow", CrossbowItem::new);
	/** Longer than a monster has to see its target before it draws. */
	private static final int TICKS = 40;

	private BowCheck() {
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
	}

	static void check(ServerLevel level, BlockPos pos) {
		AbstractSkeleton skeleton = (AbstractSkeleton) monster(level, "skeleton", pos);
		Pillager pillager = (Pillager) monster(level, "pillager", pos.above(3));
		skeleton.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BOW.get()));
		pillager.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CROSSBOW.get()));
		skeleton.setTarget(pillager);
		pillager.setTarget(skeleton);
		String problem = draws(skeleton, new RangedBowAttackGoal<>(skeleton, 1, 20, 15));
		Checks.report("bows", level, problem == null ? draws(pillager, new RangedCrossbowAttackGoal<>(pillager, 1, 8)) : problem);

		skeleton.getMainHandItem().hurtAndBreak(1, skeleton, EquipmentSlot.MAINHAND);
		LivingEntity owner = BOW.get().owner;
		Checks.report("owner", level, owner == skeleton ? null : "the bow of " + skeleton + " was worn down by " + owner);
		BOW.get().owner = null;
	}

	private static Monster monster(ServerLevel level, String name, BlockPos pos) {
		Monster monster = (Monster) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(name)).create(level, EntitySpawnReason.COMMAND);
		monster.setPos(Vec3.atBottomCenterOf(pos));
		return monster;
	}

	private static @Nullable String draws(Monster monster, Goal goal) {
		if (!goal.canUse()) return monster.getMainHandItem() + " is no weapon to its holder";
		goal.start();
		for (int i = 0; i < TICKS && !monster.isUsingItem(); i++) {
			// What a monster sees is looked at anew each tick.
			monster.getSensing().tick();
			goal.tick();
		}
		return monster.isUsingItem() && monster.getUsedItemHand() == InteractionHand.MAIN_HAND ? null : monster.getMainHandItem() + " is never drawn";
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
