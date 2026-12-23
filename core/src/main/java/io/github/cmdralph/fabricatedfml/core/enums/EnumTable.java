package io.github.cmdralph.fabricatedfml.core.enums;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The enums of the game that the platform makes extensible, which the build writes from the platform's patched game.
 *
 * @param api   the internal name of the platform's enum extension package, with its slash
 * @param enums by internal name
 */
public record EnumTable(String api, Map<String, EnumInfo> enums) {
	/** Of a launch that knows of no extensible enum. */
	public static final EnumTable EMPTY = new EnumTable("", Map.of());

	public EnumTable {
		enums = Collections.unmodifiableMap(new TreeMap<>(enums));
	}

	/** The interface an enum has to implement to be extensible. */
	public String marker() {
		return api + "IExtensibleEnum";
	}

	public static EnumTable parse(String text) throws JsonException {
		Map<String, Object> json = Json.parseObject(text, Integer.MAX_VALUE);
		if (!(json.get("api") instanceof String api) || !(json.get("enums") instanceof Map<?, ?> all)) throw new JsonException("The table of enums is incomplete");
		Map<String, EnumInfo> enums = new TreeMap<>();
		for (Map.Entry<?, ?> one : all.entrySet()) {
			if (!(one.getValue() instanceof Map<?, ?> info)) throw new JsonException("An enum of the table is no object");
			enums.put(String.valueOf(one.getKey()), EnumInfo.read(info));
		}
		return new EnumTable(api, enums);
	}

	public String write() {
		Map<String, Object> all = new LinkedHashMap<>();
		enums.forEach((name, info) -> all.put(name, info.write()));
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("api", api);
		json.put("enums", all);
		return Json.write(json, true);
	}
}
