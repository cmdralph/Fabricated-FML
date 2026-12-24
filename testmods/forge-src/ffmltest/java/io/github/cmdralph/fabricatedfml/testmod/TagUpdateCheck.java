package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Map;
import net.minecraft.network.protocol.game.ClientboundUpdateTagsPacket;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/** Tags that reach the client while it plays, as after a server's reload: mods are told. */
final class TagUpdateCheck {
	private static int updates;

	private TagUpdateCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TagsUpdatedEvent.class, event -> {
			if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.CLIENT_PACKET_RECEIVED) updates++;
		});
		ClientChecks.once("tagupdate", (minecraft, level) -> {
			updates = 0;
			minecraft.player.connection.handleUpdateTags(new ClientboundUpdateTagsPacket(Map.of()));
			return updates == 1 ? null : "mods were told " + updates + " times";
		});
	}
}
