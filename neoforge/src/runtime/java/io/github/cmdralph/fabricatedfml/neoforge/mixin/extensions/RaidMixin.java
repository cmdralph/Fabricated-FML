package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import io.github.cmdralph.fabricatedfml.neoforge.SuppliedRaiderType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A wave with a raider that a mod adds would fail on the empty field. */
@Mixin(Raid.class)
abstract class RaidMixin {
	@Redirect(method = "spawnGroup", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
			target = "Lnet/minecraft/world/entity/raid/Raid$RaiderType;entityType:Lnet/minecraft/world/entity/EntityType;"))
	private EntityType<? extends Raider> ffml$entityType(Raid.RaiderType type) {
		return ((SuppliedRaiderType) (Object) type).ffml$entityType();
	}
}
