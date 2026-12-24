package io.github.cmdralph.fabricatedfml.tools.names;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.tools.Jars;

/** A class of a game jar as far as names go. Its members are in the order of the file, which renaming keeps. */
record JarClass(String name, int access, String superName, List<String> interfaces, List<Member> fields, List<Member> methods) {
	record Member(String name, String descriptor, int access) {
	}

	/** The classes of a jar by name. */
	static Map<String, JarClass> read(Path jar) throws IOException {
		Map<String, JarClass> classes = new TreeMap<>();
		for (Map.Entry<String, byte[]> file : Jars.read(List.of(jar)).entrySet()) {
			if (!file.getKey().endsWith(".class")) continue;
			try {
				JarClass read = read(file.getValue());
				classes.put(read.name, read);
			} catch (RuntimeException e) {
				throw new TableException("No class file: " + file.getKey() + " in " + jar + " (" + e + ")", e);
			}
		}
		if (classes.isEmpty()) throw new TableException("No classes in " + jar);
		return classes;
	}

	private static JarClass read(byte[] data) {
		ClassReader reader = new ClassReader(data);
		List<Member> fields = new ArrayList<>();
		List<Member> methods = new ArrayList<>();
		reader.accept(new ClassVisitor(Opcodes.ASM9) {
			@Override
			public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
				fields.add(new Member(name, descriptor, access));
				return null;
			}

			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				methods.add(new Member(name, descriptor, access));
				return null;
			}
		}, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		return new JarClass(reader.getClassName(), reader.getAccess(), reader.getSuperName(), List.of(reader.getInterfaces()), fields, methods);
	}
}
