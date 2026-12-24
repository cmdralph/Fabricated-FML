package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import net.minecraft.world.entity.ai.attributes.Attribute;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(NeoForgeMod.class)
public interface NeoForgeModAccess {
	@Accessor("ATTRIBUTES")
	static DeferredRegister<Attribute> ffml$attributes() {
		throw new AssertionError();
	}
}
