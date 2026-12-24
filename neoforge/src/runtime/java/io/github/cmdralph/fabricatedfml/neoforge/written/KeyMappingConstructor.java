package io.github.cmdralph.fabricatedfml.neoforge.written;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;

/** By the game's own constructor, which Fabric mods' mixins may be in and which enters the mapping in the game's table too. */
abstract class KeyMappingConstructor extends KeyMapping {
	public KeyMappingConstructor(String name, IKeyConflictContext context, KeyModifier modifier, InputConstants.Key key, Category category) {
		super(name, key.getType(), key.getValue(), category);
		this.keyConflictContext = context;
		this.keyModifierDefault = modifier;
		setKeyModifierAndCode(modifier, key);
	}
}
