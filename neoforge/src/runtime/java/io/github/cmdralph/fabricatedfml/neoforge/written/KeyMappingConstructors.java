package io.github.cmdralph.fabricatedfml.neoforge.written;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;

abstract class KeyMappingConstructors extends KeyMapping {
	public KeyMappingConstructors(String name, IKeyConflictContext context, InputConstants.Type type, int key, Category category) {
		this(name, context, KeyModifier.NONE, type.getOrCreate(key), category);
	}

	public KeyMappingConstructors(String name, IKeyConflictContext context, InputConstants.Key key, Category category) {
		this(name, context, KeyModifier.NONE, key, category);
	}

	public KeyMappingConstructors(String name, IKeyConflictContext context, KeyModifier modifier, InputConstants.Type type, int key, Category category) {
		this(name, context, modifier, type.getOrCreate(key), category);
	}

	public KeyMappingConstructors(String name, IKeyConflictContext context, KeyModifier modifier, InputConstants.Key key, Category category) {
		super(name, key.getType(), key.getValue(), category);
		this.keyConflictContext = context;
		this.keyModifierDefault = modifier;
		setKeyModifierAndCode(modifier, key);
	}
}
