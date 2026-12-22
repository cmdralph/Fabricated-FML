package io.github.cmdralph.fabricatedfml.guard;

import io.github.cmdralph.fabricatedfml.bridge.WorldGuard.Findings;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Asks before a world is changed without mods it was played with. */
public final class MissingModsScreen extends ConfirmScreen {
	/** What the player is about to do, as the language files name it. */
	public enum Action {
		OPEN("open"), OPTIMIZE("optimize");

		private final String key;

		Action(String key) {
			this.key = key;
		}
	}

	public MissingModsScreen(Findings findings, Action action, Runnable proceed, Runnable cancel) {
		super(yes -> (yes ? proceed : cancel).run(), Component.translatable("fabricated-fml.guard." + action.key + ".title"), Warning.forScreen(findings),
				Component.translatable("fabricated-fml.guard." + action.key), CommonComponents.GUI_CANCEL);
	}
}
