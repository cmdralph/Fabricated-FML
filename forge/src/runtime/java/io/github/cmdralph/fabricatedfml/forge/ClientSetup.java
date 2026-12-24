package io.github.cmdralph.fabricatedfml.forge;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.fml.ModLoader;

/** What Forge's {@code Minecraft} asks of mods while it is made, between making what they add to. */
public final class ClientSetup {
	private ClientSetup() {
	}

	/** Called in the game's constructor, after Forge's client hooks are set up. */
	public static void begin(Minecraft game) {
		ModLoader.get().postEvent(new RenderLevelStageEvent.RegisterStageEvent());
		ForgeHooksClient.onRegisterParticleProviders(game.particleEngine);
	}
}
