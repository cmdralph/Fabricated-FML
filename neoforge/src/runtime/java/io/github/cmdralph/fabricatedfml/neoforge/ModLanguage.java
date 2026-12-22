package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.server.LanguageHook;

/** Minecraft's built-in language under the texts of the mods, which NeoForge puts in once the mods are loaded. */
public final class ModLanguage extends Language {
	private final Language vanilla;
	private final Map<String, String> texts = new HashMap<>();
	private final Map<String, Component> components = new HashMap<>();

	private ModLanguage(Language vanilla) {
		this.vanilla = vanilla;
	}

	public static Language over(Language vanilla) {
		ModLanguage language = new ModLanguage(vanilla);
		LanguageHook.captureLanguageMap(language.texts, language.components);
		return language;
	}

	@Override
	public String getOrDefault(String key, String fallback) {
		String text = texts.get(key);
		return text != null ? text : vanilla.getOrDefault(key, fallback);
	}

	@Override
	public boolean has(String key) {
		return texts.containsKey(key) || vanilla.has(key);
	}

	@Override
	public boolean isDefaultRightToLeft() {
		return vanilla.isDefaultRightToLeft();
	}

	@Override
	public FormattedCharSequence getVisualOrder(FormattedText text) {
		return vanilla.getVisualOrder(text);
	}

	@Override
	public Map<String, String> getLanguageData() {
		return texts;
	}

	@Override
	public Component getComponent(String key) {
		return components.get(key);
	}
}
