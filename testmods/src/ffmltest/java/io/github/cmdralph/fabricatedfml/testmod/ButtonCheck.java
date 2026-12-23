package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/** A button of the mod's own class, made with all that a builder was told. */
public final class ButtonCheck {
	private static int presses;

	private ButtonCheck() {
	}

	private static final class Own extends Button.Plain {
		@SuppressWarnings("rawtypes") // the builder has a type parameter since Minecraft 26.4
		private Own(Builder builder) {
			super(builder);
		}

		private void press() {
			onPress.onPress(this);
		}
	}

	public static void check(Level level) {
		Checks.run("button", level, () -> problem());
	}

	private static @Nullable String problem() {
		presses = 0;
		Own own = new Own(Button.builder(Component.literal("own"), button -> presses++).bounds(1, 2, 30, 40));
		own.press();
		if (own.getX() != 1 || own.getY() != 2 || own.getWidth() != 30 || own.getHeight() != 40 || !own.getMessage().getString().equals("own")) {
			return "it is " + own.getWidth() + "x" + own.getHeight() + " at " + own.getX() + "," + own.getY() + " and says " + own.getMessage().getString();
		}
		return presses == 1 ? null : "it was pressed once and acted " + presses + " times";
	}
}
