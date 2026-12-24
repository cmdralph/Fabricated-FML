package io.github.cmdralph.fabricatedfml.tools;

import java.util.Set;

import org.objectweb.asm.Type;

/**
 * What a platform's source patches call the game's classes and members, asked by the names that the game runs with, which
 * are what everything else here reads.
 */
public interface SourceNames {
	/** Patches that are written in the names the game runs with. */
	SourceNames SAME = new SourceNames() {
		@Override
		public String type(String name) {
			return name;
		}

		@Override
		public Set<String> method(String name) {
			return Set.of(name);
		}

		@Override
		public Set<String> field(String name) {
			return Set.of(name);
		}
	};

	/** A class's name in the patches, both as internal names. */
	String type(String name);

	/**
	 * The names a patch may declare a method by.
	 *
	 * @throws IllegalStateException if the name is one of the game's that no name of the patches stands for
	 */
	Set<String> method(String name);

	/** The same for a field. */
	Set<String> field(String name);

	/** A field's or method argument's type with the names of the patches. */
	default Type source(Type type) {
		if (type.getSort() == Type.ARRAY) return Type.getType("[".repeat(type.getDimensions()) + source(type.getElementType()).getDescriptor());
		return type.getSort() == Type.OBJECT ? Type.getObjectType(type(type.getInternalName())) : type;
	}
}
