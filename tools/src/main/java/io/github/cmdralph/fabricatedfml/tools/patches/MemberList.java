package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Causes.Cause;

/**
 * What the listing of added members says is there anyway: the members and classes the platform adds that the game gets
 * without a hook.
 *
 * @param members      by class, fields as {@code name:desc}, methods and constructors as {@code name(args)ret}
 * @param addedClasses the classes added whole
 * @param byHand       the members our own code adds, as {@code class#name(args)ret} and {@code class#name:desc}
 * @param filling      by class, the methods of the game's whose hooks give added fields their values
 * @param leftOut      why each member that isn't taken is left out, by its key
 * @param tweaks       what the members need opened
 */
record MemberList(Map<String, Set<String>> members, Set<String> addedClasses, Set<String> byHand, ClassTweaks tweaks,
		Map<String, Set<String>> filling, Map<String, Cause> leftOut) {
	static MemberList parse(String text) throws JsonException {
		Map<String, Object> json = Json.parseObject(text, Integer.MAX_VALUE);
		Map<String, Set<String>> members = new TreeMap<>();
		Map<String, Set<String>> filling = new TreeMap<>();
		for (Object one : list(json, "classes")) {
			Map<?, ?> target = (Map<?, ?>) one;
			String name = (String) target.get("target");
			Set<String> own = members.computeIfAbsent(name, key -> new TreeSet<>());
			for (String kind : List.of("fields", "methods", "constructors")) {
				if (target.get(kind) instanceof List<?> list) list.forEach(member -> own.add(String.valueOf(member).substring(name.length() + 1)));
			}
			if (target.get("filled") instanceof Map<?, ?> filled) {
				for (Object methods : filled.values()) {
					for (Object method : (List<?>) methods) {
						String[] key = String.valueOf(method).split("#", 2);
						filling.computeIfAbsent(key[0], type -> new TreeSet<>()).add(key[1]);
					}
				}
			}
		}
		Set<String> added = new TreeSet<>();
		for (Object one : list(json, "added-classes")) added.add((String) ((Map<?, ?>) one).get("class"));
		Set<String> byHand = new TreeSet<>();
		Map<String, Cause> leftOut = new TreeMap<>();
		for (Object one : list(json, "left-out")) {
			Map<?, ?> left = (Map<?, ?>) one;
			if ("by-hand".equals(left.get("reason"))) byHand.add((String) left.get("key"));
			else leftOut.put((String) left.get("key"), new Cause((String) left.get("detail"), (String) left.get("needs")));
		}
		StringBuilder tweaks = new StringBuilder("classTweaker\tv1\tofficial\n");
		list(json, "tweaks").forEach(line -> tweaks.append(line).append('\n'));
		return new MemberList(members, added, byHand, ClassTweaks.read(tweaks.toString()), filling, leftOut);
	}

	private static List<?> list(Map<String, Object> json, String name) throws JsonException {
		if (json.get(name) instanceof List<?> list) return list;
		throw new JsonException("The listing of members has no " + name);
	}

	Set<String> filling(String type) {
		return filling.getOrDefault(type, Set.of());
	}

	Set<String> of(String type) {
		return members.getOrDefault(type, Set.of());
	}

	/** The members of a class that are there at runtime: the added ones and those our own code adds. */
	Set<String> there(String type) {
		Set<String> there = new TreeSet<>(of(type));
		byHand.forEach(key -> {
			if (key.startsWith(type + "#")) there.add(key.substring(type.length() + 1));
		});
		return there;
	}
}
