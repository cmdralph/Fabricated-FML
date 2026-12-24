/*
 * Copyright (c) NeoForged and contributors
 * Adapted from FancyModLoader's EnumPrototype (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package io.github.cmdralph.fabricatedfml.core.enums;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.objectweb.asm.Type;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * Reads a mod's enum extension file with the rules and messages of FML's {@code EnumPrototype}, and limits of our own: a
 * class file can't hold what a file without them could ask for. Ported from FancyModLoader (see NOTICE).
 */
public final class EnumFile {
	/** No real file comes near any of these. */
	public static final int MAX_LENGTH = 1 << 18;
	private static final int MAX_ENTRIES = 256;
	private static final int MAX_NAME = 256;
	private static final int MAX_DESCRIPTOR = 1024;
	private static final int MAX_TEXT = 1024;
	/** Of a number written as text: as long as {@link Json} lets one be that isn't. Parsing takes longer than the text is long. */
	private static final int MAX_NUMBER = 64;
	private static final int MAX_PROBLEMS = 10;

	/** @param problems why the mod that names the file can't be loaded; its entries count only when there are none */
	public record Read(List<EnumEntry> entries, List<String> problems) {
		public Read {
			entries = List.copyOf(entries);
			problems = List.copyOf(problems);
		}
	}

	/** A value of the wrong kind, or one that isn't there, which the platform gives up the whole file for. */
	private static final class Unreadable extends RuntimeException {
		private static final long serialVersionUID = 1L;

		private Unreadable(String message) {
			super(message, null, false, false);
		}
	}

	private EnumFile() {
	}

	/** The path inside the jar as the platform looks it up, or null where it takes none. */
	public static String normalize(String path) {
		List<String> segments = new ArrayList<>();
		for (String segment : path.replace('\\', '/').split("/")) {
			if (segment.equals(".") || segment.equals("..")) return null;
			if (!segment.isEmpty()) segments.add(segment);
		}
		return String.join("/", segments);
	}

	public static String missing(String file, String mod) {
		return Lines.clean("Enum extender file " + file + ", provided by mod " + mod + ", does not exist", 1000);
	}

	public static String unreadable(String file, String mod, String why) {
		return Lines.clean("Failed to load enum extension data at " + file + " in mod " + mod + ": " + why, 1000);
	}

	/** @param file its path, for the messages */
	public static Read parse(String text, String mod, String file) {
		List<EnumEntry> entries = new ArrayList<>();
		List<String> problems = new ArrayList<>();
		try {
			if (!(Json.parse(text, MAX_LENGTH, Json.DEFAULT_MAX_DEPTH) instanceof Map<?, ?> json) || !(json.get("entries") instanceof List<?> list)) {
				throw new Unreadable("it has no list of entries");
			}
			if (list.size() > MAX_ENTRIES) throw new Unreadable("it has more than " + MAX_ENTRIES + " entries");
			for (Object one : list) {
				if (!(one instanceof Map<?, ?> entry)) throw new Unreadable("an entry is no object");
				EnumEntry read = entry(entry, mod, problem -> {
					if (problems.size() < MAX_PROBLEMS) problems.add(Lines.clean(problem, 1000));
				});
				if (read != null) entries.add(read);
			}
		} catch (JsonException | Unreadable | NumberFormatException | ArithmeticException e) {
			problems.add(unreadable(file, mod, e.getMessage()));
		}
		return new Read(entries, problems);
	}

	/** Takes the one problem of an entry that can't be used. */
	interface Problems {
		void add(String problem);
	}

	/** One entry, as the file and {@link EnumPlan} write it; null when it can't be used. */
	static EnumEntry entry(Map<?, ?> entry, String mod, Problems problems) {
		String target = text(entry.get("enum"), "enum");
		if (target.length() > MAX_NAME || !isClassName(target)) {
			problems.add("Enum " + target + ", specified by mod " + mod + ", is not a valid class descriptor");
			return null;
		}
		String name = text(entry.get("name"), "name");
		if (!name.toLowerCase(Locale.ROOT).startsWith(mod)) {
			problems.add("Enum constant name " + name + " for enum " + target + ", specified by mod " + mod + ", must be prefixed with the mod ID");
			return null;
		}
		if (name.length() > MAX_NAME || !isIdentifier(name)) {
			problems.add("Enum constant name " + name + " for enum " + target + ", specified by mod " + mod + ", is invalid");
			return null;
		}
		String constructor = text(entry.get("constructor"), "constructor");
		if (constructor.length() > MAX_DESCRIPTOR || !isConstructor(constructor)) {
			problems.add("Constructor " + constructor + " for enum " + target + ", specified by mod " + mod + ", is not a valid constructor descriptor");
			return null;
		}
		EnumEntry.Params params = params(entry.get("parameters"), mod, target, name, constructor, problems);
		return params == null ? null : new EnumEntry(mod, target, name, constructor, params);
	}

	private static EnumEntry.Params params(Object given, String mod, String target, String name, String constructor, Problems problems) {
		String where = " for field " + name + " in enum " + target + ", specified by mod " + mod;
		if (given instanceof List<?> values) return values(values, constructor, where, problems);
		if (given == null) throw new Unreadable("an entry has no parameters");
		if (!(given instanceof Map<?, ?> source)) {
			problems.add("Unexpected parameter declaration " + given + where);
			return null;
		}
		String owner = text(source.get("class"), "class");
		if (owner.length() > MAX_NAME || !isClassName(owner)) {
			problems.add("Parameter source class " + owner + where + ", is not a valid class descriptor");
			return null;
		}
		if (source.containsKey("method")) {
			String method = text(source.get("method"), "method");
			if (method.length() <= MAX_NAME && isIdentifier(method)) return new EnumEntry.FromMethod(owner, method);
			problems.add("Parameter source method " + method + where + ", is not a valid method name");
		} else if (source.containsKey("field")) {
			String field = text(source.get("field"), "field");
			if (field.length() <= MAX_NAME && isIdentifier(field)) return new EnumEntry.FromField(owner, field);
			problems.add("Parameter source field " + field + where + ", is not a valid field name");
		} else {
			problems.add("Unexpected reference parameter declaration " + source + where);
		}
		return null;
	}

	private static EnumEntry.Params values(List<?> values, String constructor, String where, Problems problems) {
		Type[] types = Type.getArgumentTypes(constructor);
		if (types.length != values.size()) {
			problems.add("Parameter count " + values.size() + " does not match argument count " + types.length + " of constructor " + constructor + where);
			return null;
		}
		List<Object> result = new ArrayList<>();
		for (int i = 0; i < types.length; i++) {
			Object value = values.get(i);
			switch (types[i].getDescriptor()) {
				case "Z" -> result.add(value instanceof Boolean flag ? flag : Boolean.parseBoolean(text(value, "parameter")));
				case "C" -> {
					String text = text(value, "parameter");
					if (text.length() != 1) {
						problems.add("Invalid character " + text + " at parameter index " + i + where);
						return null;
					}
					result.add(text.charAt(0));
				}
				// The platform narrows a number, and takes a text only where it says exactly such a number.
				case "B" -> result.add(value instanceof BigDecimal number ? number.byteValue() : Byte.parseByte(number(value)));
				case "S" -> result.add(value instanceof BigDecimal number ? number.shortValue() : Short.parseShort(number(value)));
				case "I" -> result.add(value instanceof BigDecimal number ? number.intValue() : Integer.parseInt(number(value)));
				case "J" -> result.add(value instanceof BigDecimal number ? number.longValue() : Long.parseLong(number(value)));
				case "F" -> result.add(Float.parseFloat(number(value)));
				case "D" -> result.add(Double.parseDouble(number(value)));
				case "Ljava/lang/String;" -> {
					String text = value == null ? null : text(value, "parameter");
					if (text != null && text.length() > MAX_TEXT) throw new Unreadable("a text parameter is longer than " + MAX_TEXT + " characters");
					result.add(text);
				}
				default -> {
					if (value != null) {
						problems.add("Unsupported immediate argument type " + types[i] + " at parameter index " + i + where);
						return null;
					}
					result.add(null);
				}
			}
		}
		return new EnumEntry.Values(result);
	}

	/** An entry as {@link #entry} reads it. */
	static Map<String, Object> write(EnumEntry entry) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("enum", entry.target());
		json.put("name", entry.name());
		json.put("constructor", entry.constructor());
		if (entry.params() instanceof EnumEntry.FromField field) {
			json.put("parameters", source(field.owner(), "field", field.field()));
		} else if (entry.params() instanceof EnumEntry.FromMethod method) {
			json.put("parameters", source(method.owner(), "method", method.method()));
		} else {
			// As texts where JSON would lose something: an infinite float is no JSON number.
			json.put("parameters", ((EnumEntry.Values) entry.params()).values().stream()
					.map(value -> value == null || value instanceof Boolean ? value : value.toString()).toList());
		}
		return json;
	}

	/** In a fixed order, as all that is written for the cache. */
	private static Map<String, Object> source(String owner, String kind, String member) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("class", owner);
		json.put(kind, member);
		return json;
	}

	private static String text(Object value, String what) {
		if (value instanceof String || value instanceof Boolean || value instanceof BigDecimal) return value.toString();
		throw new Unreadable("an entry's " + what + " is missing or no text");
	}

	private static String number(Object value) {
		String text = text(value, "parameter");
		if (text.length() > MAX_NUMBER) throw new Unreadable("a number is longer than " + MAX_NUMBER + " characters");
		return text;
	}

	private static boolean isIdentifier(String text) {
		if (text.isEmpty() || !Character.isJavaIdentifierStart(text.codePointAt(0))) return false;
		return text.codePoints().skip(1).allMatch(Character::isJavaIdentifierPart);
	}

	private static boolean isClassName(String name) {
		for (String part : name.split("/", -1)) {
			if (!isIdentifier(part)) return false;
		}
		return true;
	}

	private static boolean isConstructor(String descriptor) {
		if (!descriptor.startsWith("(") || !descriptor.endsWith(")V")) return false;
		boolean isArray = false;
		for (int i = 1; i < descriptor.length() - 2; i++) {
			char c = descriptor.charAt(i);
			if ("ZCBSIFJD".indexOf(c) >= 0) {
				isArray = false;
			} else if (c == '[') {
				isArray = true;
			} else {
				int end = descriptor.indexOf(';', i);
				if (c != 'L' || end <= i || !isClassName(descriptor.substring(i + 1, end))) return false;
				i = end;
				isArray = false;
			}
		}
		return !isArray;
	}
}
