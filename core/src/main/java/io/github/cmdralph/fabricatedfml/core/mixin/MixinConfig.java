package io.github.cmdralph.fabricatedfml.core.mixin;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The parts of a mixin config that decide what is checked and what is fatal. A setting left out is {@code null}, so that a
 * parent config can give it.
 */
record MixinConfig(String mixinPackage, List<String> common, List<String> client, List<String> server, String refmap,
		Boolean required, boolean plugin, Integer defaultRequire, Boolean requireOverwriteAnnotations, String parent,
		String minVersion) {
	/** The Mixin version Fabric's fork reports. */
	static final String MIXIN_VERSION = "0.8.7";
	private static final int MAX_PACKAGE = 1024;

	static MixinConfig parse(byte[] json) throws JsonException {
		String text = new String(json, StandardCharsets.UTF_8);
		if (text.startsWith("\uFEFF")) text = text.substring(1);
		Map<String, Object> root = Json.parseObject(text);
		String mixinPackage = orEmpty(string(root, "package"));
		// It goes before each mixin's name; no jar can hold a class with a longer one.
		if (mixinPackage.length() > MAX_PACKAGE) throw new IllegalArgumentException("its package is too long");
		return new MixinConfig(mixinPackage, strings(root, "mixins"), strings(root, "client"),
				strings(root, "server"), string(root, "refmap"), bool(root, "required"), string(root, "plugin") != null,
				integer(object(root, "injectors"), "defaultRequire"), bool(object(root, "overwrites"), "requireAnnotations"),
				string(root, "parent"), string(root, "minVersion"));
	}

	MixinConfig withParent(MixinConfig from) {
		return new MixinConfig(mixinPackage, common, client, server, refmap, required != null ? required : from.required, plugin,
				defaultRequire != null ? defaultRequire : from.defaultRequire,
				requireOverwriteAnnotations != null ? requireOverwriteAnnotations : from.requireOverwriteAnnotations, parent,
				minVersion);
	}

	/** The file that Mixin reads the config's refmap from. */
	String refmapName() {
		return refmap == null ? "mixin.refmap.json" : refmap;
	}

	/** Mixin takes a config as required only where it (or its parent) says so. */
	boolean isRequired() {
		return Boolean.TRUE.equals(required);
	}

	/** The {@code require} of an injector that doesn't state one. */
	int require() {
		return defaultRequire == null ? 0 : defaultRequire;
	}

	boolean overwritesNeedAnnotations() {
		return Boolean.TRUE.equals(requireOverwriteAnnotations);
	}

	boolean needsNewerMixin() {
		return minVersion != null && compareVersions(minVersion, MIXIN_VERSION) > 0;
	}

	List<String> mixinsFor(boolean clientSide) {
		List<String> all = new ArrayList<>(common);
		all.addAll(clientSide ? client : server);
		return all;
	}

	String internalName(String mixin) {
		String prefix = mixinPackage.isEmpty() || mixinPackage.endsWith(".") ? mixinPackage : mixinPackage + ".";
		return (prefix + mixin).replace('.', '/');
	}

	/** Compares dotted version numbers; a part that isn't a number counts as none, as in Mixin. */
	private static int compareVersions(String left, String right) {
		String[] a = left.split("[.-]", 5);
		String[] b = right.split("[.-]", 5);
		for (int i = 0; i < 4; i++) {
			int difference = Integer.compare(part(a, i), part(b, i));
			if (difference != 0) return difference;
		}
		return 0;
	}

	private static int part(String[] parts, int index) {
		if (index >= parts.length || !parts[index].matches("\\d{1,9}")) return 0;
		return Integer.parseInt(parts[index]);
	}

	private static String orEmpty(String value) {
		return value == null ? "" : value;
	}

	/** Gson, which Mixin reads configs with, takes a number or a boolean as its text. */
	private static String string(Map<?, ?> map, String key) throws JsonException {
		Object value = map.get(key);
		if (value == null) return null;
		if (value instanceof String || value instanceof BigDecimal || value instanceof Boolean) {
			String string = value.toString();
			return string.isEmpty() ? null : string;
		}
		throw new JsonException("\"" + key + "\" is not a string");
	}

	private static Boolean bool(Map<?, ?> map, String key) throws JsonException {
		Object value = map.get(key);
		if (value == null) return null;
		if (value instanceof Boolean bool) return bool;
		if (value instanceof String string) return Boolean.parseBoolean(string);
		throw new JsonException("\"" + key + "\" is not true or false");
	}

	/** As Gson: a number, or a string holding one, that is a whole number an {@code int} holds. */
	private static Integer integer(Map<?, ?> map, String key) throws JsonException {
		Object value = map.get(key);
		if (value == null) return null;
		double number = Double.NaN;
		if (value instanceof BigDecimal || value instanceof String) {
			try {
				number = Double.parseDouble(value.toString());
			} catch (NumberFormatException e) {
				throw new JsonException("\"" + key + "\" is not a number");
			}
		}
		// Not a number at all, a fraction and a number too large all differ from their int.
		if ((int) number != number) throw new JsonException("\"" + key + "\" is not a whole number");
		return (int) number;
	}

	private static Map<?, ?> object(Map<?, ?> map, String key) throws JsonException {
		Object value = map.get(key);
		if (value == null) return Map.of();
		if (value instanceof Map<?, ?> object) return object;
		throw new JsonException("\"" + key + "\" is not an object");
	}

	private static List<String> strings(Map<?, ?> map, String key) throws JsonException {
		Object value = map.get(key);
		if (value == null) return List.of();
		if (value instanceof List<?> list) {
			List<String> strings = new ArrayList<>(list.size());
			for (Object item : list) {
				if (!(item instanceof String string)) throw new JsonException("\"" + key + "\" holds something that is not a string");
				strings.add(string);
			}
			return strings;
		}
		throw new JsonException("\"" + key + "\" is not an array");
	}
}
