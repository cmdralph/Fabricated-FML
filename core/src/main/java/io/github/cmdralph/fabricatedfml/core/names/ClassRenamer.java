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

	private final Names names;
	private final Names.Supertypes supertypes;

	/** @param supertypes knows the game's classes, the jar's and those of other mods, all by the names that the jar uses */
	public ClassRenamer(Names names, Names.Supertypes supertypes) {
		this.names = names;
		this.supertypes = supertypes;
	}

	public byte[] rename(byte[] data) {
		ClassReader reader = new ClassReader(data);
		ClassWriter writer = new ClassWriter(0);
		reader.accept(new ClassRemapper(Opcodes.ASM9, writer, new Mapper()) {
			@Override
			protected MethodVisitor createMethodRemapper(MethodVisitor visitor) {
				return new Code(visitor, remapper);
			}
		}, 0);
		return writer.toByteArray();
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
			return owner.startsWith("[") ? name : names.method(owner, name, descriptor, supertypes);
		}

		@Override
		public String mapFieldName(String owner, String name, String descriptor) {
			return names.field(owner, name, supertypes);
		}

		@Override
		public Object mapValue(Object value) {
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
				called = names.method(type.getInternalName(), name, method.getDescriptor(), supertypes);
			}
			super.visitInvokeDynamicInsn(called, descriptor, bootstrap, arguments);
		}
	}
}
