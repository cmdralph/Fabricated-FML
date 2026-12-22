package io.github.cmdralph.fabricatedfml.guard;

import io.github.cmdralph.fabricatedfml.bridge.WorldGuard.Findings;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Asks before a world is opened without mods it was played with. */
public final class MissingModsScreen extends ConfirmScreen {
	public MissingModsScreen(Findings findings, Runnable open, Runnable cancel) {
		super(yes -> (yes ? open : cancel).run(), Component.translatable("fabricated-fml.guard.title"), Warning.forScreen(findings),
				Component.translatable("fabricated-fml.guard.open"), CommonComponents.GUI_CANCEL);
	}
}
