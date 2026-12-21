package io.github.cmdralph.fabricatedfml.tools.api;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Small jars of classes made with ASM, for the tests. */
final class Jar {
	private final Map<String, byte[]> entries = new LinkedHashMap<>();

	/** A class under construction. */
	static final class Type {
		private final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		private final String name;

		private Type(String name, int access, String superName, String... interfaces) {
			this.name = name;
			writer.visit(Opcodes.V17, access, name, null, superName, interfaces);
		}

		Type field(int access, String field, String descriptor) {
			writer.visitField(access, field, descriptor, null, null).visitEnd();
			return this;
		}

		/** A method that does nothing, or one without code if the flags say so. */
		Type method(int access, String method, String descriptor) {
			if ((access & Opcodes.ACC_ABSTRACT) != 0) {
				writer.visitMethod(access, method, descriptor, null, null).visitEnd();
				return this;
			}
			return code(access, method, descriptor, visitor -> visitor.visitInsn(Opcodes.ACONST_NULL));
		}

		/** A method whose instructions are these; it ends in {@code return}. */
		Type code(int access, String method, String descriptor, Consumer<MethodVisitor> body) {
			MethodVisitor visitor = writer.visitMethod(access, method, descriptor, null, null);
			visitor.visitCode();
			body.accept(visitor);
			visitor.visitInsn(Opcodes.RETURN);
			visitor.visitMaxs(0, 0);
			visitor.visitEnd();
			return this;
		}

		Type mixin() {
			writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
			return this;
		}

		private byte[] bytes() {
			writer.visitEnd();
			return writer.toByteArray();
		}
	}

	static Type type(String name) {
		return new Type(name, Opcodes.ACC_PUBLIC, "java/lang/Object");
	}

	static Type type(String name, String superName, String... interfaces) {
		return new Type(name, Opcodes.ACC_PUBLIC, superName, interfaces);
	}

	static Type contract(String name) {
		return new Type(name, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, "java/lang/Object");
	}

	Jar add(Type type) {
		entries.put(type.name + ".class", type.bytes());
		return this;
	}

	Jar file(String path, byte[] data) {
		entries.put(path, data);
		return this;
	}

	Jar file(String path, String text) {
		return file(path, text.getBytes(StandardCharsets.UTF_8));
	}

	byte[] bytes() throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		write(bytes);
		return bytes.toByteArray();
	}

	Path write(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		try (OutputStream out = Files.newOutputStream(file)) {
			write(out);
		}
		return file;
	}

	private void write(OutputStream out) throws IOException {
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
	}
}
