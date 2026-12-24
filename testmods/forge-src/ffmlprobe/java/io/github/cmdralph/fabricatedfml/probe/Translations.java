package io.github.cmdralph.fabricatedfml.probe;

import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.IForgeRegistry;

/** What this side calls each block, item and entity of a mod: a language file that was not loaded leaves the key. */
final class Translations {
	private Translations() {
	}

	static void list(Findings findings) {
		of(findings, ForgeRegistries.BLOCKS, id -> ForgeRegistries.BLOCKS.getValue(id).getDescriptionId());
		of(findings, ForgeRegistries.ITEMS, id -> ForgeRegistries.ITEMS.getValue(id).getDescriptionId());
		of(findings, ForgeRegistries.ENTITY_TYPES, id -> ForgeRegistries.ENTITY_TYPES.getValue(id).getDescriptionId());
	}

	private interface Key {
		String of(ResourceLocation id);
	}

	private static void of(Findings findings, IForgeRegistry<?> registry, Key key) {
		registry.getKeys().stream().filter(Findings::wanted).sorted().forEach(id -> findings.guard("name of " + id, () -> {
			String name = key.of(id);
			findings.section("translations").put(name, findings.clean(Language.getInstance().getOrDefault(name)));
		}));
	}
}
