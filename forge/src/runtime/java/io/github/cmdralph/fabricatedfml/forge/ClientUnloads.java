package io.github.cmdralph.fabricatedfml.forge;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Fabric API's client event, in a class of its own: the common mixin that posts it also runs where there is no client. */
public final class ClientUnloads {
	private ClientUnloads() {
	}

	public static void blockEntity(BlockEntity entity, Level level) {
		if (level instanceof ClientLevel client) {
			ClientBlockEntityEvents.BLOCK_ENTITY_UNLOAD.invoker().onUnload(entity, client);
		}
	}
}
