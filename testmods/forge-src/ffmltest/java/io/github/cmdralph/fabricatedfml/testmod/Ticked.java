package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.server.level.ServerLevel;

/** A check that needs the world to tick. */
interface Ticked {
	/** Asked after each server tick: true once the check has reported and put the world back. */
	boolean tick(ServerLevel level);
}
