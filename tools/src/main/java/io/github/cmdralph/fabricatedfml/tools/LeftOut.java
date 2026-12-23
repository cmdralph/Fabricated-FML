package io.github.cmdralph.fabricatedfml.tools;

import java.util.LinkedHashMap;
import java.util.Map;

/** A member or class of the platform's that is not taken, and why. */
record LeftOut(String key, Reason reason, String detail) {
	enum Reason {
		ENUM_CONSTANT("it is an enum constant, which only an enum extension can add"),
		INTERFACE_FIELD("it is a field of an interface, and only classes get fields"),
		ABSTRACT_IN_CONCRETE_CLASS("abstract, in a class vanilla makes objects of"),
		RETYPED_FIELD("vanilla has a field of this name with another type"),
		NOT_WHOLLY_ADDED("the patch doesn't write its whole declaration and body"),
		VANILLA_CODE("it repeats vanilla code"),
		FINAL_IN_SUPERCLASS("vanilla declares it final in a superclass"),
		OVERRIDES_VANILLA("the game would run it in place of its own, which is for a seam to do"),
		ASSERTION("it uses an assert, which needs vanilla's class to be set up for it"),
		SERIALIZABLE_LAMBDA("it makes a serializable lambda, which needs a method the class lacks"),
		WOULD_NOT_VERIFY("it would not verify without the platform's other changes"),
		NEEDS_INITIALISER("its first value can't be computed in the game's constructors as the platform computes it"),
		NEEDS_INNER_CLASS("a constructor that needs an anonymous class or a switch table can't be carried"),
		VANILLA_INITIALISER("it holds the first values vanilla gives its fields"),
		UNRESOLVED("it needs something that isn't there after the change"),
		INACCESSIBLE("it needs something it can't reach, which a class tweaker can't open"),
		BY_HAND("our own code adds it");

		final String text;

		Reason(String text) {
			this.text = text;
		}
	}

	Map<String, Object> json() {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("key", key);
		json.put("reason", reason.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
		json.put("detail", detail == null ? reason.text : reason.text + ": " + detail);
		return json;
	}
}
