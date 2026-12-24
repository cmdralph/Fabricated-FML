package io.github.cmdralph.fabricatedfml.probe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeInternalHandler;
import net.minecraftforge.common.loot.LootModifierManager;

/**
 * The global loot modifiers the data packs have loaded, by the file that names each and the class it became. Forge shows
 * them to nobody; the names read here are Forge's own, which no mapping changes.
 */
final class LootModifiers {
	private final Findings findings;

	LootModifiers(Findings findings) {
		this.findings = findings;
	}

	void list() throws ReflectiveOperationException {
		Method manager = ForgeInternalHandler.class.getDeclaredMethod("getLootModifierManager");
		manager.setAccessible(true);
		Field loaded = LootModifierManager.class.getDeclaredField("registeredLootModifiers");
		loaded.setAccessible(true);
		Map<?, ?> modifiers = (Map<?, ?>) loaded.get(manager.invoke(null));
		modifiers.forEach((id, modifier) -> {
			if (Findings.wanted((ResourceLocation) id)) {
				findings.section("loot_modifiers").put(id.toString(), findings.clean(modifier.getClass().getName()));
			}
		});
	}
}
