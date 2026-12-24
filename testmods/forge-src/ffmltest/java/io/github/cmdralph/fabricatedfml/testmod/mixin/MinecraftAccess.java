package io.github.cmdralph.fabricatedfml.testmod.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Minecraft.class)
public interface MinecraftAccess {
	@Invoker("pickBlock")
	void ffmltest$pickBlock();
}
