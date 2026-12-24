package io.github.cmdralph.fabricatedfml.core.names;

import java.util.List;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.MethodRemapper;
import org.objectweb.asm.commons.Remapper;

/** Writes a class of a Forge jar with the names of the game that Fabric Loader runs. */
public final class ClassRenamer {
	private static final String LAMBDAS = "java/lang/invoke/LambdaMetafactory";

	/** The start of a member's name that isn't part of what the game calls it, and stays: a mixin's shadows have one. */
	@FunctionalInterface
	interface Prefixes {
		/** The prefix of a method's name, or an empty string. */
		String of(String owner, String name, String descriptor);
	}

	/** A string that is written as it is: it has been dealt with, or is the key to a refmap. */
	record Kept(String text) {
	}

	private final Names names;
	private final Names.Supertypes supertypes;
	private final Prefixes prefixes;

	/** @param supertypes knows the game's classes, the jar's and those of other mods, all by the names that the jar uses */
	public ClassRenamer(Names names, Names.Supertypes supertypes) {
		this(names, supertypes, (owner, name, descriptor) -> "");
	}

	ClassRenamer(Names names, Names.Supertypes supertypes, Prefixes prefixes) {
		this.names = names;
		this.supertypes = supertypes;
		this.prefixes = prefixes;
	}

	public byte[] rename(byte[] data) {
		ClassReader reader = new ClassReader(data);
		ClassWriter writer = new ClassWriter(0);
		reader.accept(renaming(writer), 0);
		return writer.toByteArray();
	}

	/** Passes a class on to {@code next} with the game's names. */
	ClassVisitor renaming(ClassVisitor next) {
		return new ClassRemapper(Opcodes.ASM9, next, new Mapper()) {
			@Override
			protected MethodVisitor createMethodRemapper(MethodVisitor visitor) {
				return new Code(visitor, remapper);
			}
		};
	}

	private String method(String owner, String name, String descriptor) {
		String prefix = prefixes.of(owner, name, descriptor);
		return prefix + names.method(owner, name.substring(prefix.length()), descriptor, supertypes);
	}

	/** What a string of a class says once names are in it, or itself: see {@link Texts}. */
	private Object constant(Object value) {
		return value instanceof String text ? Texts.rename(text, names) : value;
	}

	private final class Mapper extends Remapper {
		private Mapper() {
			super(Opcodes.ASM9);
		}

		@Override
		public String map(String type) {
			return names.type(type);
		}

		@Override
		public String mapMethodName(String owner, String name, String descriptor) {
			return owner.startsWith("[") ? name : method(owner, name, descriptor);
		}

		@Override
		public String mapFieldName(String owner, String name, String descriptor) {
			return names.field(owner, name, supertypes);
		}

		@Override
		public Object mapValue(Object value) {
			if (value instanceof Kept kept) return kept.text();
			return constant(super.mapValue(value));
		}
	}

	private final class Code extends MethodRemapper {
		private Code(MethodVisitor visitor, Remapper remapper) {
			super(Opcodes.ASM9, visitor, remapper);
		}

		/** ASM leaves the name of a call site alone, which for a lambda is that of the method it stands for. */
		@Override
		public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrap, Object... arguments) {
			String called = name;
			if (bootstrap.getOwner().equals(LAMBDAS) && arguments.length > 0 && arguments[0] instanceof Type method) {
				Type type = Type.getReturnType(descriptor);
				called = method(type.getInternalName(), name, method.getDescriptor());
			}
			super.visitInvokeDynamicInsn(called, descriptor, bootstrap, arguments);
		}
	}
}
