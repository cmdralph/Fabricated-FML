package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;

/** What only a client can see of a NeoForge mod beside Fabric mods. Only a client loads this class. */
final class ClientChecks {
	private static boolean done;

	private ClientChecks() {
	}

	static void register() {
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> {
			if (done || !KeyConflictContext.GUI.isActive()) return; // the first screen, before any world
			done = true;
			keys(Minecraft.getInstance());
		});
	}

	/** Fabric mods set the game's keys, and read them, with a screen open. */
	private static void keys(Minecraft minecraft) {
		OptionInstance<Boolean> crouch = minecraft.options.toggleCrouch();
		OptionInstance<Boolean> sprint = minecraft.options.toggleSprint();
		boolean crouchToggled = crouch.get();
		boolean sprintToggled = sprint.get();
		crouch.set(false); // held, as the game comes
		sprint.set(false);
		boolean forward = heldDown(minecraft.options.keyUp);
		boolean sneaking = heldDown(minecraft.options.keyShift);
		boolean sprinting = heldDown(minecraft.options.keySprint);
		crouch.set(true);
		KeyMapping sneak = minecraft.options.keyShift;
		boolean was = sneak.isDown();
		sneak.setDown(true);
		boolean turned = sneak.isDown() != was;
		sneak.setDown(true); // and back
		crouch.set(crouchToggled);
		sprint.set(sprintToggled);
		OnFabric.report("keys", forward && sneaking && sprinting && turned ? null
				: "with a screen open, a key set down reads as down, and as up again once let go: forward " + forward + ", sneak "
						+ sneaking + ", sprint " + sprinting + ", and the key that toggles turned: " + turned);
	}

	private static boolean heldDown(KeyMapping key) {
		key.setDown(true);
		boolean down = key.isDown();
		key.setDown(false);
		return down && !key.isDown();
	}
}
