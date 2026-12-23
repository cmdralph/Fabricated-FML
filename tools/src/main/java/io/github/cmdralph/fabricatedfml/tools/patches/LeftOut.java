package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.LinkedHashMap;
import java.util.Map;

/** A method that gets no recipe although it was picked for one, and why. */
record LeftOut(String key, Reason reason, String detail) {
	enum Reason {
		GAME_RULE("a rule keeps it the game's"),
		ABSTRACT_IN_GAME("the game has no code here to replace"),
		STATIC_DIFFERS("the game's method is static and the platform's isn't, or the other way round"),
		FINAL_IN_SUPERCLASS("the game declares it final in a superclass"),
		CANNOT_BE_WRITTEN("no recipe makes the platform's code"),
		VANILLA_CODE("what would be written repeats the game's code"),
		UNRESOLVED("it needs something that isn't there after the change"),
		INACCESSIBLE("it needs something it can't reach, which a class tweaker can't open"),
		WOULD_NOT_VERIFY("the class would not verify with it");

		final String text;

		Reason(String text) {
			this.text = text;
		}

		String id() {
			return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
		}
	}

	Map<String, Object> json() {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("key", key);
		json.put("reason", reason.id());
		json.put("detail", detail == null ? reason.text : reason.text + ": " + detail);
		if (reason == Reason.UNRESOLVED) json.put("needs", detail);
		return json;
	}
}
