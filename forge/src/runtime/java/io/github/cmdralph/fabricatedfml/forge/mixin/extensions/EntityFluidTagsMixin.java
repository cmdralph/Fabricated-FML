package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import java.util.Set;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.forge.FluidsByTag;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.fluids.FluidType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge notes the fluids an entity is in by their type and leaves the game's notes by tag empty. The game's methods read
 * those where no mod needs Forge's, and Fabric mods ask by the tags of their own fluids. A Forge mod's fluid stays without
 * notes, as that mod expects.
 *
 * <p>The game's own versions, where they are left, need none of this and don't get it. Ahead of other mods' mixins, so that
 * those that look at the answer see this one.
 */
@Mixin(value = Entity.class, priority = 900)
abstract class EntityFluidTagsMixin {
	@Shadow
	@Final
	private Set<TagKey<Fluid>> fluidOnEyes;
	@Shadow
	protected Object2DoubleMap<TagKey<Fluid>> fluidHeight;

	@Shadow
	public abstract boolean touchingUnloadedChunk();

	/** Where Forge notes the type of the fluid that the eyes are in. */
	@WrapOperation(method = "updateFluidOnEyes", require = 0, at = @At(value = "INVOKE", remap = false,
			target = "Lnet/minecraft/class_3610;getFluidType()Lnet/minecraftforge/fluids/FluidType;"))
	private FluidType ffml$noteTags(FluidState fluid, Operation<FluidType> original) {
		FluidType type = original.call(fluid);
		if (!FluidsByTag.isForgeMods(type)) {
			fluid.getTags().forEach(fluidOnEyes::add);
		}
		return type;
	}

	/** Forge goes through all fluids here, whichever the tag is, and knows only the two of the game's. */
	@WrapWithCondition(method = "updateFluidHeightAndDoFluidPushing(Lnet/minecraft/tags/TagKey;D)Z", require = 0, at = @At(value = "INVOKE", remap = false,
			target = "Lnet/minecraft/class_1297;updateFluidHeightAndDoFluidPushing()V"))
	private boolean ffml$isGames(Entity self, TagKey<Fluid> tag) {
		return tag == FluidTags.WATER || tag == FluidTags.LAVA;
	}

	/** What Forge answers for any other tag, at a place that the game's version doesn't have. */
	@ModifyReturnValue(method = "updateFluidHeightAndDoFluidPushing(Lnet/minecraft/tags/TagKey;D)Z", require = 0, at = @At(value = "RETURN", ordinal = 2))
	private boolean ffml$ofTag(boolean none, TagKey<Fluid> tag, double speed) {
		if (touchingUnloadedChunk()) {
			return none;
		}
		double depth = FluidsByTag.push((Entity) (Object) this, tag, speed);
		fluidHeight.put(tag, Math.max(depth, 0));
		return depth >= 0;
	}
}
