package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Map;
import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle.DeferredRegisterAccess;
import io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle.NeoForgeModAccess;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * NeoForge gives every living entity attributes of its own, such as its speed in water, and registers them with the mods'
 * content. A Fabric mod says which attributes its mobs have as it starts, before that, so they are registered with the
 * game's.
 */
public final class OwnAttributes {
	private OwnAttributes() {
	}

	@SuppressWarnings("unchecked")
	public static void register() {
		Map<DeferredHolder<Attribute, ? extends Attribute>, Supplier<? extends Attribute>> entries = ((DeferredRegisterAccess<Attribute>) NeoForgeModAccess.ffml$attributes()).ffml$entries();
		entries.forEach((holder, supplier) -> Registry.register(BuiltInRegistries.ATTRIBUTE, holder.getId(), supplier.get()));
		// NeoForge would register them again, and the registry takes a name only once.
		entries.clear();
	}
}
