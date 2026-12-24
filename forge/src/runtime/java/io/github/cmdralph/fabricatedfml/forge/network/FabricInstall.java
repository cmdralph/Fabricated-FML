package io.github.cmdralph.fabricatedfml.forge.network;

import java.util.function.Predicate;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;

/**
 * A channel of our own, by which each side of Forge's handshake knows that the other runs Forge mods on Fabric as well.
 * The two number the game's registries in Fabric's way and leave them to Fabric API to sync, so a real Forge client or
 * server must not get further. To a side without Forge the channel means nothing.
 */
public final class FabricInstall {
	/** A player of real Forge is shown this name as what is missing. */
	public static final ResourceLocation CHANNEL = new ResourceLocation("fabricated-fml", "fabric_install");
	private static final String VERSION = "1";

	private FabricInstall() {
	}

	public static void register() {
		Predicate<String> accepted = version -> VERSION.equals(version) || NetworkRegistry.ACCEPTVANILLA.equals(version);
		NetworkRegistry.newEventChannel(CHANNEL, () -> VERSION, accepted, accepted);
	}
}
