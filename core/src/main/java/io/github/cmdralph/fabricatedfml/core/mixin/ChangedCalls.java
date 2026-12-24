package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The calls in the game's methods that the platform gives other arguments, as {@code load(manager, list)} for
 * {@code load(manager)}: it makes each as often as the game makes the one in its place. The build writes them from the
 * platform's patched game.
 *
 * @param methods by the game's method, written {@code class#name(arguments)result}: the platform's calls, each with the
 *                game's in its place, written {@code Lclass;name(arguments)result}
 */
public record ChangedCalls(Map<String, Map<String, String>> methods) {
	/** Of a platform that is not known to change any. */
	public static final ChangedCalls EMPTY = new ChangedCalls(Map.of());

	public ChangedCalls {
		Map<String, Map<String, String>> sorted = new TreeMap<>();
		methods.forEach((method, calls) -> sorted.put(method, Collections.unmodifiableMap(new TreeMap<>(calls))));
		methods = Collections.unmodifiableMap(sorted);
	}

	public static ChangedCalls parse(String text) throws JsonException {
		Map<String, Map<String, String>> methods = new TreeMap<>();
		for (Map.Entry<String, Object> method : Json.parseObject(text, Integer.MAX_VALUE).entrySet()) {
			if (!(method.getValue() instanceof Map<?, ?> calls)) throw new JsonException("The changed calls of " + method.getKey() + " are no object");
			Map<String, String> read = new TreeMap<>();
			calls.forEach((platforms, games) -> read.put(String.valueOf(platforms), String.valueOf(games)));
			methods.put(method.getKey(), read);
		}
		return new ChangedCalls(methods);
	}

	public String write() {
		return Json.write(new LinkedHashMap<>(methods), true);
	}
}
