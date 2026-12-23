package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * NeoForge asks the block under an entity for effects of its own, both when it sprints and when it lands: an entity
 * that is in no level does both on the probe block, whose overrides say that they were asked.
 */
public final class Underfoot {
	static boolean ran;
	static boolean landed;

	private Underfoot() {
	}

	static void check(ServerLevel level, BlockPos floor) {
		ran = false;
		landed = false;
		new Stander(level, floor).sprintAndFall();
		Checks.report("underfoot", level, ran && landed ? null : "the probe block was "
				+ (ran ? "" : "not ") + "asked about running and " + (landed ? "" : "not ") + "about landing");
	}

	private static final class Stander extends ArmorStand {
		private Stander(Level level, BlockPos floor) {
			super(level, floor.getX() + 0.5, floor.getY() + 1, floor.getZ() + 0.5);
		}

		private void sprintAndFall() {
			spawnSprintParticle();
			setPos(getX(), getY() + 0.5, getZ());
			fallDistance = 10;
			move(MoverType.SELF, new Vec3(0, -1, 0));
			// From 26.4 on it lands here.
			applyEffectsFromBlocks();
		}
	}
}
