package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Set;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.FluidsByTag;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.InFluidPredicate;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge keeps the fluids an entity is in by their types and throws when it is asked for a tag that has none. Fabric API
 * asks by the tags that Fabric mods gave it, which are noted beside.
 */
@Mixin(EntityFluidInteraction.class)
abstract class EntityFluidInteractionMixin implements FluidsByTag.Kept {
	@Unique
	private static final String UPDATE = "update(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)V";
	/** Says from then on whether there was any fluid. */
	@Unique
	private static final String UPDATE_26_3 = "update(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Z";

	@Unique
	private static final InFluidPredicate<Entity> ffml$TYPED = (entity, type, depth) -> !type.isAir();

	@Unique
	private @Nullable FluidsByTag ffml$byTag;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$keepTags(Set<TagKey<Fluid>> tags, CallbackInfo info) {
		ffml$byTag = FluidsByTag.of(tags);
	}

	@ModifyExpressionValue(method = {UPDATE, UPDATE_26_3}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getFluidInteractionBox()Lnet/minecraft/world/phys/AABB;"))
	private @Nullable AABB ffml$forget(@Nullable AABB box) {
		if (ffml$byTag != null) ffml$byTag.forget();
		return box;
	}

	@ModifyExpressionValue(method = {UPDATE, UPDATE_26_3}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityFluidInteraction;hasFluidAndLoaded(Lnet/minecraft/world/level/Level;IIIIII)Z"))
	private boolean ffml$look(boolean isNear, @Local(argsOnly = true) Entity entity) {
		if (isNear && ffml$byTag != null) ffml$byTag.look(entity);
		return isNear;
	}

	/**
	 * @author Fabricated-FML
	 * @reason NeoForge throws for a tag that has no type. This is asked for each entity in each tick, so it is no injection.
	 */
	@Overwrite
	static FluidType getFluidTypeByTag(TagKey<Fluid> tag) {
		if (tag == FluidTags.WATER) return NeoForgeMod.WATER_TYPE.value();
		return tag == FluidTags.LAVA ? NeoForgeMod.LAVA_TYPE.value() : NeoForgeMod.EMPTY_TYPE.value();
	}

	/** What has no type is no fluid to NeoForge, which on its own never meets one: nobody is in it. */
	@ModifyReturnValue(method = "getFluidHeight(Lnet/neoforged/neoforge/fluids/FluidType;)D", at = @At("RETURN"))
	private double ffml$notInUntyped(double depth, FluidType type) {
		return type.isAir() ? 0 : depth;
	}

	@ModifyReturnValue(method = "isInAnyFluid", at = @At("RETURN"))
	private boolean ffml$isInTyped(boolean isInAny) {
		return isInAny && isInFluidMatching(null, ffml$TYPED);
	}

	@Shadow
	public abstract <E extends Entity> boolean isInFluidMatching(E entity, InFluidPredicate<E> predicate);

	@ModifyExpressionValue(method = "getFluidHeight(Lnet/minecraft/tags/TagKey;)D", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityFluidInteraction;getFluidHeight(Lnet/neoforged/neoforge/fluids/FluidType;)D"))
	private double ffml$depth(double depth, @Local(argsOnly = true) TagKey<Fluid> tag) {
		return ffml$byTag == null || FluidsByTag.hasType(tag) ? depth : Math.max(depth, ffml$byTag.depth(tag));
	}

	@ModifyExpressionValue(method = "isInFluid(Lnet/minecraft/tags/TagKey;)Z", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityFluidInteraction;isInFluid(Lnet/neoforged/neoforge/fluids/FluidType;)Z"))
	private boolean ffml$isIn(boolean isIn, @Local(argsOnly = true) TagKey<Fluid> tag) {
		return isIn || ffml$byTag != null && !FluidsByTag.hasType(tag) && ffml$byTag.depth(tag) > 0;
	}

	@ModifyExpressionValue(method = "isEyeInFluid(Lnet/minecraft/tags/TagKey;)Z", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityFluidInteraction;isEyeInFluid(Lnet/neoforged/neoforge/fluids/FluidType;)Z"))
	private boolean ffml$isAroundEyes(boolean isAround, @Local(argsOnly = true) TagKey<Fluid> tag) {
		return isAround || ffml$byTag != null && !FluidsByTag.hasType(tag) && ffml$byTag.isAroundEyes(tag);
	}

	@Override
	public boolean ffml$isInTagged() {
		return ffml$byTag != null && ffml$byTag.isInAny();
	}

	@WrapWithCondition(method = "applyCurrentTo(Lnet/minecraft/tags/TagKey;Lnet/minecraft/world/entity/Entity;D)V", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityFluidInteraction;applyCurrentTo(Lnet/neoforged/neoforge/fluids/FluidType;Lnet/minecraft/world/entity/Entity;D)V"))
	private boolean ffml$push(EntityFluidInteraction self, FluidType type, Entity entity, double strength, @Local(argsOnly = true) TagKey<Fluid> tag) {
		if (FluidsByTag.hasType(tag)) return true;
		if (ffml$byTag != null) ffml$byTag.push(tag, entity, strength);
		return false;
	}
}
