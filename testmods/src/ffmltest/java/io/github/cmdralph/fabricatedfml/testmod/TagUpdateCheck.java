package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

/** Tags that reach the client while it plays, as after a server's reload: mods are told. */
public final class TagUpdateCheck {
	private static int updates;

	private TagUpdateCheck() {
	}

	static void register() {
		NeoForge.EVENT_BUS.addListener(TagsUpdatedEvent.ClientPacketReceived.class, event -> updates++);
	}

	public static void check(Level level) {
		ClientPacketListener connection = Minecraft.getInstance().player.connection;
		updates = 0;
		connection.handleUpdateTags(new ClientboundUpdateTagsPacket(Map.of()));
		Checks.report("tagupdate", level, updates == 1 ? null : "mods were told " + updates + " times");
	}
}
