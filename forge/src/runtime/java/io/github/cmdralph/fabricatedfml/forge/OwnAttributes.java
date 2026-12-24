package io.github.cmdralph.fabricatedfml.forge;

import java.util.Map;
import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.mixin.registries.DeferredRegisterAccess;
import io.github.cmdralph.fabricatedfml.forge.mixin.registries.ForgeModAccess;
import io.github.cmdralph.fabricatedfml.forge.mixin.registries.RegistryObjectAccess;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraftforge.registries.RegistryObject;

/**
 * Forge gives every living entity attributes of its own, such as its speed in water, and registers them with the mods'
 * content. A Fabric mod says which attributes its mobs have as it starts, before that, so they are registered with the
 * game's.
 */
public final class OwnAttributes {
	private OwnAttributes() {
	}

	@SuppressWarnings("unchecked")
	public static void register() {
		Map<RegistryObject<Attribute>, Supplier<? extends Attribute>> entries = ((DeferredRegisterAccess<Attribute>) ForgeModAccess.ffml$attributes()).ffml$entries();
		entries.replaceAll((holder, supplier) -> {
			Attribute attribute = Registry.register(BuiltInRegistries.ATTRIBUTE, holder.getId(), supplier.get());
			((RegistryObjectAccess) (Object) holder).ffml$bind(Registries.ATTRIBUTE.location());
			// Forge registers each once more, which changes nothing where it is the same.
			return () -> attribute;
		});
	}
}
