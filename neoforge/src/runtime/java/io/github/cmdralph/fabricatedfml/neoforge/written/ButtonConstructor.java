package io.github.cmdralph.fabricatedfml.neoforge.written;

import net.minecraft.client.gui.components.Button;

import io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client.ButtonBuilderAccess;

/** What mods' own buttons are made with: all that a builder was told. */
abstract class ButtonConstructor extends Button {
	@SuppressWarnings("rawtypes") // the builder has a type parameter since Minecraft 26.4
	protected ButtonConstructor(Builder builder) {
		super(((ButtonBuilderAccess) builder).ffml$x(), ((ButtonBuilderAccess) builder).ffml$y(), ((ButtonBuilderAccess) builder).ffml$width(),
				((ButtonBuilderAccess) builder).ffml$height(), ((ButtonBuilderAccess) builder).ffml$message(),
				((ButtonBuilderAccess) builder).ffml$onPress(), ((ButtonBuilderAccess) builder).ffml$createNarration());
		setTooltip(((ButtonBuilderAccess) builder).ffml$tooltip());
	}
}
