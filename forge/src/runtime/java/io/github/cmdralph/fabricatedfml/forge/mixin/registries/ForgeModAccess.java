package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.registries.DeferredRegister;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ForgeMod.class, remap = false)
public interface ForgeModAccess {
	@Accessor("ATTRIBUTES")
	static DeferredRegister<Attribute> ffml$attributes() {
		throw new AssertionError();
	}
}
