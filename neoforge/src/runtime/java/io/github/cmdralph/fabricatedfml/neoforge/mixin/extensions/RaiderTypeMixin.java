package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.neoforge.SuppliedRaiderType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** NeoForge's constructor for added raider types takes a supplier and leaves the game's field null. */
@Mixin(Raid.RaiderType.class)
abstract class RaiderTypeMixin implements SuppliedRaiderType {
	@Shadow
	@Final
	private EntityType<? extends Raider> entityType;
	/** Filled by that constructor; the game's own constants have only the field. */
	Supplier<EntityType<? extends Raider>> entityTypeSupplier;

	@Override
	public EntityType<? extends Raider> ffml$entityType() {
		return entityType != null ? entityType : entityTypeSupplier.get();
	}
}
