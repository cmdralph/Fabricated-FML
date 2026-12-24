package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingEquipmentChangeEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** What a mod decides about a mob's effects, the damage it takes, its death, what it drops and what it wears. */
final class LivingCheck {
	/** The one mob the listeners answer about, and what the check asks of them. */
	private static volatile @Nullable Entity actor;
	private static float damage;
	private static boolean spare;
	private static boolean otherDrops;
	private static final List<String> WORN = new ArrayList<>();

	private LivingCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MobEffectEvent.Remove.class, event -> {
			if (event.getEntity() == actor && event.getEffect() == MobEffects.LUCK) event.setCanceled(true);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MobEffectEvent.Applicable.class, event -> {
			if (event.getEntity() == actor && event.getEffectInstance().getEffect() == MobEffects.GLOWING) {
				event.setResult(Event.Result.DENY);
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingHurtEvent.class, event -> {
			if (event.getEntity() == actor && damage > 0) event.setAmount(damage);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDeathEvent.class, event -> {
			if (event.getEntity() == actor && spare) {
				event.getEntity().setHealth(1);
				event.setCanceled(true);
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDropsEvent.class, event -> {
			if (event.getEntity() != actor || !otherDrops) return;
			Entity dead = event.getEntity();
			event.getDrops().clear();
			event.getDrops().add(new ItemEntity(dead.level(), dead.getX(), dead.getY(), dead.getZ(),
					new ItemStack(Items.DIAMOND)));
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingEquipmentChangeEvent.class, event -> {
			if (event.getEntity() == actor && event.getSlot() == EquipmentSlot.MAINHAND) {
				WORN.add(event.getFrom().getItem() + " to " + event.getTo().getItem());
			}
		});
	}

	static void check(ServerLevel level, BlockPos pos) {
		try {
			Checks.run("effects", level, () -> effects(level, pos));
			Checks.run("living", level, () -> living(level, pos));
		} finally {
			actor = null;
			damage = 0;
			spare = false;
			otherDrops = false;
			Players.clear(level, pos);
		}
	}

	/** A pig at the place, which is never put into the level, as the one the listeners answer about. */
	private static Pig pig(ServerLevel level, BlockPos pos) {
		Pig pig = new Pig(EntityType.PIG, level);
		pig.setPos(Vec3.atBottomCenterOf(pos));
		actor = pig;
		return pig;
	}

	private static @Nullable String effects(ServerLevel level, BlockPos pos) {
		Pig pig = pig(level, pos);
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

	private static @Nullable String living(ServerLevel level, BlockPos pos) {
		Pig hurt = pig(level, pos);
		float health = hurt.getHealth();
		damage = 5;
		hurt.hurt(level.damageSources().generic(), 1);
		damage = 0;
		if (hurt.getHealth() != health - 5) return "LivingHurtEvent made 1 damage 5, and the pig lost " + (health - hurt.getHealth());

		Pig spared = pig(level, pos);
		spare = true;
		spared.hurt(level.damageSources().generic(), 100);
		spare = false;
		if (spared.isDeadOrDying()) return "a pig died though LivingDeathEvent was cancelled";

		Pig killed = pig(level, pos);
		otherDrops = true;
		killed.hurt(level.damageSources().generic(), 100);
		otherDrops = false;
		var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2));
		String found = drops.size() == 1 && drops.get(0).getItem().is(Items.DIAMOND) ? null
				: "LivingDropsEvent made a pig drop a diamond alone, and it dropped "
						+ drops.stream().map(ItemEntity::getItem).toList();
		drops.forEach(ItemEntity::discard);
		if (found != null) return found;

		Pig dressed = pig(level, pos);
		dressed.tick();
		WORN.clear();
		dressed.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK));
		dressed.tick();
		return WORN.equals(List.of("air to stick")) ? null : "LivingEquipmentChangeEvent told of " + WORN;
	}
}
