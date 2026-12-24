package io.github.cmdralph.fabricatedfml.core.names;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.Fence;

/** Writes a class of a Forge jar with the names of the game that Fabric Loader runs. */
public final class ClassRenamer {
	private static final String LAMBDAS = "java/lang/invoke/LambdaMetafactory";
	private static final String HELPER = "net/minecraftforge/fml/util/ObfuscationReflectionHelper";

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
		reader.accept(renaming(writer, doubt -> {
		}), 0);
		return writer.toByteArray();
	}

	/**
	 * Passes a class on to {@code next} with the game's names. For one class only.
	 *
	 * @param doubts is told what may not be found when the game runs
	 */
	ClassVisitor renaming(ClassVisitor next, Consumer<String> doubts) {
		Mapper mapper = new Mapper(doubts);
		return new ClassRemapper(Opcodes.ASM9, next, mapper) {
			/** Of the method that is being visited: a tree of its code has to know it to count its parameters. */
			private String descriptor;

			@Override
			public MethodVisitor visitMethod(int access, String name, String method, String signature, String[] exceptions) {
				descriptor = method;
				return super.visitMethod(access, name, method, signature, exceptions);
			}

			@Override
			protected MethodVisitor createMethodRemapper(MethodVisitor visitor) {
				Code code = new Code(visitor, remapper);
				// A method is read as a whole first, as a switch says what it compares only further down.
				return new MethodNode(Opcodes.ASM9, 0, null, descriptor, null, null) {
					@Override
					public void visitEnd() {
						if (!StringSwitches.rekey(this, mapper::constant)) {
							doubts.accept("a switch over strings in it has a case whose string is renamed and may not match");
						}
						mapper.asksHelper = asksHelper(this);
						accept(code);
						mapper.asksHelper = false;
					}
				};
			}
		};
	}

	/** Whether the method looks members up through Forge's helper, which takes SRG names as they are. */
	private static boolean asksHelper(MethodNode method) {
		for (AbstractInsnNode instruction : method.instructions) {
			if (instruction instanceof MethodInsnNode call && call.owner.equals(HELPER)) return true;
		}
		return false;
	}

	private String method(String owner, String name, String descriptor) {
		String prefix = prefixes.of(owner, name, descriptor);
		return prefix + names.method(owner, name.substring(prefix.length()), descriptor, supertypes);
	}

	private final class Mapper extends Remapper {
		/** A class can name one long string thousands of times. */
		private final Map<String, String> constants = new HashMap<>();
		private final Set<String> checked = new HashSet<>();
		private final Consumer<String> doubts;
		/** Whether the method that is being written asks Forge's helper for members. */
		private boolean asksHelper;

		private Mapper(Consumer<String> doubts) {
			super(Opcodes.ASM9);
			this.doubts = doubts;
		}

		/** What a string of the class says once names are in it, or itself: see {@link Texts}. */
		private String constant(String text) {
			Fence.check();
			return constants.computeIfAbsent(text, written -> Texts.rename(written, names, supertypes));
		}

		/** Doubts a renamed string that still holds a name that the game doesn't have, once. */
		private void check(String text) {
			if (asksHelper || !checked.add(text)) return;
			String left = Texts.unrenamed(text, names);
			if (left != null) doubts.accept("a string in it names " + left + ", which the game doesn't call so");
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
			Object mapped = super.mapValue(value);
			if (!(mapped instanceof String text)) return mapped;
			String renamed = constant(text);
			check(renamed);
			return renamed;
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
