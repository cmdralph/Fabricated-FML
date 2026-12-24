package io.github.cmdralph.fabricatedfml.onfabric;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** An effect that a mod lets nothing cure stays when its bearer drinks milk, also after it was saved and read. */
final class MilkCheck {
	private static final int TICKS = 1000;

	private MilkCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class,
				event -> OnFabric.report("milk", problem(event.getServer().overworld())));
	}

	private static @Nullable String problem(ServerLevel level) {
		MobEffectInstance incurable = new MobEffectInstance(MobEffects.GLOWING, TICKS);
		incurable.setCurativeItems(List.of());
		LivingEntity pig = EntityType.PIG.create(level);
		pig.addEffect(new MobEffectInstance(MobEffects.LUCK, TICKS));
		pig.addEffect(MobEffectInstance.load(incurable.save(new CompoundTag())));
		new ItemStack(Items.MILK_BUCKET).finishUsingItem(level, pig);
		if (pig.hasEffect(MobEffects.LUCK)) return "milk leaves an effect that it cures";
		return pig.hasEffect(MobEffects.GLOWING) ? null : "milk takes an effect that nothing cures";
	}
}
