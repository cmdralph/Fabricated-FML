package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * What the listing of added members says is there anyway: the members and classes the platform adds that the game gets
 * without a hook.
 *
 * @param members      by class, fields as {@code name:desc}, methods and constructors as {@code name(args)ret}
 * @param addedClasses the classes added whole
 * @param byHand       the members our own code adds, as {@code class#name(args)ret} and {@code class#name:desc}
 * @param tweaks       what the members need opened
 */
record MemberList(Map<String, Set<String>> members, Set<String> addedClasses, Set<String> byHand, ClassTweaks tweaks) {
	static MemberList parse(String text) throws JsonException {
		Map<String, Object> json = Json.parseObject(text, Integer.MAX_VALUE);
		Map<String, Set<String>> members = new TreeMap<>();
		for (Object one : list(json, "classes")) {
			Map<?, ?> target = (Map<?, ?>) one;
			String name = (String) target.get("target");
			Set<String> own = members.computeIfAbsent(name, key -> new TreeSet<>());
			for (String kind : List.of("fields", "methods", "constructors")) {
				if (target.get(kind) instanceof List<?> list) list.forEach(member -> own.add(String.valueOf(member).substring(name.length() + 1)));
			}
		}
		Set<String> added = new TreeSet<>();
		for (Object one : list(json, "added-classes")) added.add((String) ((Map<?, ?>) one).get("class"));
		Set<String> byHand = new TreeSet<>();
		for (Object one : list(json, "left-out")) {
			Map<?, ?> left = (Map<?, ?>) one;
			if ("by-hand".equals(left.get("reason"))) byHand.add((String) left.get("key"));
		}
		StringBuilder tweaks = new StringBuilder("classTweaker\tv1\tofficial\n");
		list(json, "tweaks").forEach(line -> tweaks.append(line).append('\n'));
		return new MemberList(members, added, byHand, ClassTweaks.read(tweaks.toString()));
	}

	private static List<?> list(Map<String, Object> json, String name) throws JsonException {
		if (json.get(name) instanceof List<?> list) return list;
		throw new JsonException("The listing of members has no " + name);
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
