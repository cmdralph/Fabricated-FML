package io.github.cmdralph.fabricatedfml.neoforge.mixin.keymapping;

import java.util.List;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(KeyMapping.Category.class)
interface CategoryAccess {
	@Accessor("SORT_ORDER")
	static List<KeyMapping.Category> ffml$sorted() {
		throw new AssertionError();
	}
}
