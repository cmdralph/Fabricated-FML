package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;

/** A mod presses forward for one tick in MovementInputUpdateEvent, and the player walks by it in that tick. */
final class InputCheck {
	private static final int WAIT_TICKS = 40;
	private static boolean armed;
	private static boolean pressed;

	private InputCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MovementInputUpdateEvent.class, event -> {
			var player = Minecraft.getInstance().player;
			if (armed && event.getEntity() == player && event.getInput() == player.input) {
				event.getInput().forwardImpulse = 1;
				armed = false;
				pressed = true;
			}
		});
		ClientChecks.step("input", (minecraft, level, tick) -> {
			if (tick == 0) armed = true;
			// Judged at the end of the tick in which the event came: the next one reads the keys again.
			if (!pressed && tick < WAIT_TICKS) return false;
			armed = false;
			Checks.report("input", level, pressed && minecraft.player.zza > 0 ? null
					: pressed ? "the player did not take the input the mod gave: it goes " + minecraft.player.zza
							: "the player's input was never offered to mods");
			return true;
		});
	}
}
