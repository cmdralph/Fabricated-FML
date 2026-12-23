package io.github.cmdralph.fabricatedfml.neoforge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import net.neoforged.neoforge.common.conditions.ConditionalOps;
import net.neoforged.neoforge.common.conditions.ICondition;

/** NeoForge's load conditions, where the game's method that reads a data file stays. */
public final class DataConditions {
	/** What a file parses to when its conditions leave it out. */
	public static final Object SKIPPED = new Object();

	private DataConditions() {
	}

	public static boolean leftOut(DynamicOps<JsonElement> ops, Object file) {
		return file instanceof JsonObject object && object.has(ConditionalOps.DEFAULT_CONDITIONS_KEY)
				&& !ICondition.conditionsMatched(ops, object);
	}

	/** The part of a file to read: NeoForge lets one with conditions hold its content apart, as {@code neoforge:value}. */
	public static Object content(Object file) {
		return file instanceof JsonObject object && object.has(ConditionalOps.DEFAULT_CONDITIONS_KEY)
				&& object.has(ConditionalOps.CONDITIONAL_VALUE_KEY) ? object.get(ConditionalOps.CONDITIONAL_VALUE_KEY) : file;
	}
}
