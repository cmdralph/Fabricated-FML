package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The fluids that an entity is in, by the tags that Fabric mods gave Fabric API, with the game's numbers. NeoForge notes
 * them by its fluid types, which say nothing of a fluid that is neither water nor lava by the game's tags.
 */
public final class FluidsByTag {
	/** Below this depth a current counts less, and below this speed an entity at rest is still moved a little. */
	private static final double SHALLOW = 0.4;
	private static final double AT_REST = 0.003;
	private static final double LEAST_PUSH = AT_REST * 1.5;
	private static final double LEAST_CURRENT = 1.0E-5F;

	/** What keeps the fluids that an entity is in. */
	public interface Kept {
		/** Whether the entity is in a fluid of one of the Fabric mods' tags. */
		boolean ffml$isInTagged();
	}

	/** What is known of the fluids of one tag. */
	private static final class Notes {
		private final TagKey<Fluid> tag;
		private double depth;
		private boolean isAroundEyes;
		private Vec3 current = Vec3.ZERO;
		private int currents;

		private Notes(TagKey<Fluid> tag) {
			this.tag = tag;
		}
	}

	private final Notes[] all;

	private FluidsByTag(Notes[] all) {
		this.all = all;
	}

	/** Null when there are no tags but the game's, which NeoForge has types for. Every entity that is made asks. */
	public static @Nullable FluidsByTag of(Set<TagKey<Fluid>> tags) {
		List<Notes> all = null;
		for (TagKey<Fluid> tag : tags) {
			if (hasType(tag)) continue;
			if (all == null) all = new ArrayList<>();
			all.add(new Notes(tag));
		}
		return all == null ? null : new FluidsByTag(all.toArray(Notes[]::new));
	}

	/** Whether NeoForge has a type for the fluids of the tag. */
	public static boolean hasType(TagKey<Fluid> tag) {
		return tag == FluidTags.WATER || tag == FluidTags.LAVA;
	}

	public void forget() {
		for (Notes notes : all) {
			notes.depth = 0;
			notes.isAroundEyes = false;
			notes.current = Vec3.ZERO;
			notes.currents = 0;
		}
	}

	/** Notes the fluids around an entity. */
	public void look(Entity entity) {
		AABB box = entity.getFluidInteractionBox();
		if (box == null) return;
		Level level = entity.level();
		double feet = entity.getBoundingBox().minY;
		double eyes = entity.getEyeY();
		boolean isPushed = entity.isPushedByFluid();
		int maxX = Mth.ceil(box.maxX);
		int maxY = Mth.ceil(box.maxY);
		int maxZ = Mth.ceil(box.maxZ);
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

		// In the game's order: how much a current counts goes by the depth found up to it.
		for (int x = Mth.floor(box.minX); x < maxX; x++) {
			for (int y = Mth.floor(box.minY); y < maxY; y++) {
				for (int z = Mth.floor(box.minZ); z < maxZ; z++) {
					FluidState fluid = level.getFluidState(at.set(x, y, z));
					Notes notes = fluid.isEmpty() ? null : notes(fluid);
					if (notes == null) continue;
					double surface = y + fluid.getHeight(level, at);
					if (surface < box.minY) continue;
					if (x == entity.getBlockX() && z == entity.getBlockZ() && eyes >= y && eyes <= surface) notes.isAroundEyes = true;
					notes.depth = Math.max(notes.depth, surface - feet);
					// One that has a type is pushing by that already.
					if (!isPushed || !fluid.getFluidType().isAir()) continue;
					Vec3 current = fluid.getFlow(level, at);
					notes.current = notes.current.add(notes.depth < SHALLOW ? current.scale(notes.depth) : current);
					notes.currents++;
				}
			}
		}
	}

	/** As the game, which counts a fluid for the first tag it is in. */
	private @Nullable Notes notes(FluidState fluid) {
		for (Notes notes : all) {
			if (fluid.is(notes.tag)) return notes;
		}
		return null;
	}

	private @Nullable Notes notes(TagKey<Fluid> tag) {
		for (Notes notes : all) {
			if (notes.tag == tag) return notes;
		}
		return null;
	}

	public boolean isInAny() {
		for (Notes notes : all) {
			if (notes.depth > 0) return true;
		}
		return false;
	}

	public double depth(TagKey<Fluid> tag) {
		Notes notes = notes(tag);
		return notes == null ? 0 : notes.depth;
	}

	public boolean isAroundEyes(TagKey<Fluid> tag) {
		Notes notes = notes(tag);
		return notes != null && notes.isAroundEyes;
	}

	/** Has the fluids of the tag push the entity. */
	public void push(TagKey<Fluid> tag, Entity entity, double strength) {
		Notes notes = notes(tag);
		if (notes == null || notes.currents == 0 || notes.current.lengthSqr() < LEAST_CURRENT) return;
		// A player gets the mean of the currents, any other entity a push of one strength.
		Vec3 push = (entity instanceof Player ? notes.current.scale(1.0 / notes.currents) : notes.current.normalize()).scale(strength);
		Vec3 movement = entity.getDeltaMovement();
		boolean isAtRest = Math.abs(movement.x) < AT_REST && Math.abs(movement.z) < AT_REST;
		if (isAtRest && push.length() < LEAST_PUSH) push = push.normalize().scale(LEAST_PUSH);
		entity.addDeltaMovement(push);
	}
}
