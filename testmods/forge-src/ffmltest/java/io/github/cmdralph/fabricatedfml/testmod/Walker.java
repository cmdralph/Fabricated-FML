package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * A mob of the mod's own, for what only a mod's mob shows. It is never put into a level, as the mod has no renderer
 * for it.
 */
public final class Walker extends PathfinderMob {
	static final double HEALTH = 13;

	private static final DeferredRegister<EntityType<?>> ENTITIES =
			DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, FfmlTest.ID);
	static final RegistryObject<EntityType<Walker>> TYPE = ENTITIES.register("walker",
			() -> EntityType.Builder.of(Walker::new, MobCategory.MISC).sized(0.6F, 1.8F).build(FfmlTest.ID + ":walker"));

	private Walker(EntityType<Walker> type, Level level) {
		super(type, level);
	}

	static void register(IEventBus modBus) {
		ENTITIES.register(modBus);
		modBus.addListener(EventPriority.NORMAL, false, EntityAttributeCreationEvent.class, event -> event.put(TYPE.get(),
				createMobAttributes().add(Attributes.MAX_HEALTH, HEALTH).build()));
	}
}
