package io.github.cmdralph.fabricatedfml.core.enums;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.objectweb.asm.Type;

/**
 * A constant that a mod asks to be added to an enum, as its file writes it.
 *
 * @param mod         the id of the mod that adds it
 * @param target      the enum's internal name
 * @param constructor the descriptor of the constructor's own parameters, without the constant's name and ordinal
 */
public record EnumEntry(String mod, String target, String name, String constructor, Params params) implements Comparable<EnumEntry> {
	/** Where the constructor's arguments come from. */
	public sealed interface Params {
	}

	/** Written in the file: each a {@code Boolean}, {@code Character}, boxed number, {@code String} or null. */
	public record Values(List<Object> values) implements Params {
		public Values {
			values = Collections.unmodifiableList(new ArrayList<>(values));
		}
	}

	/** A static field of a mod's class that holds the platform's {@code EnumProxy}. */
	public record FromField(String owner, String field) implements Params {
	}

	/** A static method of a mod's class that is asked for each argument. */
	public record FromMethod(String owner, String method) implements Params {
	}

	/** The descriptor of the constructor that is called, with the name and ordinal every enum constructor takes. */
	public String descriptor() {
		return "(Ljava/lang/String;I" + constructor.substring(1);
	}

	/** At least as many bytes as the code takes that adds it: a method can't hold more than 65535. */
	int codeSize() {
		return 40 + 24 * Type.getArgumentTypes(constructor).length;
	}

	/** The platform's order, which decides the ordinals: by mod id, then by name. */
	@Override
	public int compareTo(EnumEntry other) {
		int byMod = mod.compareTo(other.mod);
		return byMod != 0 ? byMod : name.compareTo(other.name);
	}
}
