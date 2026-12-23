package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Button.Builder.class)
public interface ButtonBuilderAccess {
	@Accessor("x")
	int ffml$x();

	@Accessor("y")
	int ffml$y();

	@Accessor("width")
	int ffml$width();

	@Accessor("height")
	int ffml$height();

	@Accessor("message")
	Component ffml$message();

	@Accessor("onPress")
	Button.OnPress ffml$onPress();

	@Accessor("createNarration")
	Button.CreateNarration ffml$createNarration();

	@Accessor("tooltip")
	@Nullable Tooltip ffml$tooltip();
}
