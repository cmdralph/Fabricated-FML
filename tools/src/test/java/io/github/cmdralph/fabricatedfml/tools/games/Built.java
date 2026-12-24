package io.github.cmdralph.fabricatedfml.tools.games;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;

/** Small classes and jars made by hand, for what no compiler writes and for names that have to be exact. */
final class Built {
	private Built() {
	}

	/** A public class of Java 17; {@code members} adds what is in it. */
	static byte[] type(String name, String superName, Consumer<ClassWriter> members) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, superName, null);
		members.accept(writer);
		writer.visitEnd();
		return writer.toByteArray();
	}

	static byte[] type(String name) {
		return type(name, "java/lang/Object", writer -> { });
	}

	/** A method of the class whose code {@code body} writes. */
	static void method(ClassWriter writer, int access, String name, String descriptor, Consumer<MethodVisitor> body) {
		MethodVisitor method = writer.visitMethod(access, name, descriptor, null, null);
		method.visitCode();
		body.accept(method);
		method.visitMaxs(8, 8);
		method.visitEnd();
	}

	/** Files by entry; text is written as UTF-8. */
	static Map<String, byte[]> files(Object... entries) {
		Map<String, byte[]> files = new LinkedHashMap<>();
		for (int i = 0; i < entries.length; i += 2) {
			files.put((String) entries[i], entries[i + 1] instanceof byte[] data ? data : ((String) entries[i + 1]).getBytes(StandardCharsets.UTF_8));
		}
		return files;
	}

	static Path jar(Path path, Map<String, byte[]> files) throws IOException {
		DeterministicJarWriter.write(path, files);
		return path;
	}
}
