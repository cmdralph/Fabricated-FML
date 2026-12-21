package io.github.cmdralph.fabricatedfml.neoforge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;

/** Reads language files in which a translation may be a whole text component, which Minecraft's own reader refuses. */
public final class Languages {
	private Languages() {
	}

	public static void loadFromJson(InputStream in, BiConsumer<String, String> texts, BiConsumer<String, Component> components) {
		JsonObject plain = new JsonObject();
		for (Map.Entry<String, JsonElement> entry : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()) {
			if (entry.getValue().isJsonPrimitive()) {
				plain.add(entry.getKey(), entry.getValue());
				continue;
			}
			Component component = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, entry.getValue())
					.getOrThrow(problem -> new JsonParseException("The translation of " + entry.getKey() + " is not a text component: " + problem));
			texts.accept(entry.getKey(), component.getString());
			components.accept(entry.getKey(), component);
		}
		Language.loadFromJson(new ByteArrayInputStream(plain.toString().getBytes(StandardCharsets.UTF_8)), texts);
	}
}
