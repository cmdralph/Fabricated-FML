package io.github.cmdralph.fabricatedfml.neoforge;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.raid.Raider;

/** What a raid asks of a raider type in place of its field, which a constant that a mod adds leaves empty. */
public interface SuppliedRaiderType {
	EntityType<? extends Raider> ffml$entityType();
}
