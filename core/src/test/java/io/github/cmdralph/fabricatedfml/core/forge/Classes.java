package io.github.cmdralph.fabricatedfml.core.forge;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.forge.stub.ArrayUtils;
import io.github.cmdralph.fabricatedfml.core.forge.stub.CapabilityToken;
import io.github.cmdralph.fabricatedfml.core.forge.stub.Event;
import io.github.cmdralph.fabricatedfml.core.forge.stub.EventListenerHelper;
import io.github.cmdralph.fabricatedfml.core.forge.stub.IExtensibleEnum;
import io.github.cmdralph.fabricatedfml.core.forge.stub.ListenerList;
import io.github.cmdralph.fabricatedfml.core.forge.stub.UnsafeHacks;

/** Classes made for the tests, the stand-ins for Forge's under Forge's names, and a loader that runs them all. */
final class Classes extends ClassLoader {
	static final String EVENT = "net/minecraftforge/eventbus/api/Event";
	static final String TOKEN = "net/minecraftforge/common/capabilities/CapabilityToken";
	static final String EXTENSIBLE = "net/minecraftforge/common/IExtensibleEnum";
	private static final Map<Class<?>, String> STUBS = Map.of(Event.class, EVENT,
			ListenerList.class, "net/minecraftforge/eventbus/ListenerList",
			EventListenerHelper.class, "net/minecraftforge/eventbus/api/EventListenerHelper",
			CapabilityToken.class, TOKEN, IExtensibleEnum.class, EXTENSIBLE,
			UnsafeHacks.class, "net/minecraftforge/fml/unsafe/UnsafeHacks",
			ArrayUtils.class, "org/apache/commons/lang3/ArrayUtils");

	private final Map<String, byte[]> classes = new HashMap<>();

	Classes() {
		super(Classes.class.getClassLoader());
		STUBS.keySet().forEach(stub -> add(stub(stub)));
	}

	/** The stand-in's bytes, with the names of what it stands for. */
	static byte[] stub(Class<?> type) {
		Map<String, String> names = new HashMap<>();
		STUBS.forEach((stub, name) -> names.put(stub.getName().replace('.', '/'), name));
		try (InputStream in = type.getResourceAsStream(type.getSimpleName() + ".class")) {
			ClassWriter writer = new ClassWriter(0);
			new ClassReader(in).accept(new ClassRemapper(writer, new SimpleRemapper(Opcodes.ASM9, names)), 0);
			return writer.toByteArray();
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	/** Makes the class known to this loader; one of the same name before it is forgotten. */
	void add(byte[] data) {
		classes.put(new ClassReader(data).getClassName(), data);
	}

	/** Loads and initialises a class that was added, so that the JVM verifies it. */
	Class<?> get(String name) {
		try {
			return Class.forName(name.replace('/', '.'), true, this);
		} catch (ClassNotFoundException e) {
			throw new AssertionError(e);
		}
	}

	/** The superclasses of what was added, as the passes ask for them. */
	List<String> supertypes(String name) {
		byte[] data = classes.get(name);
		return data == null || new ClassReader(data).getSuperName() == null ? List.of() : List.of(new ClassReader(data).getSuperName());
	}

	@Override
	protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
		byte[] data = classes.get(name.replace('.', '/'));
		if (data == null) return super.loadClass(name, resolve);
		Class<?> loaded = findLoadedClass(name);
		return loaded != null ? loaded : defineClass(name, data, 0, data.length);
	}

	static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, 0);
		return node;
	}

	static ClassWriter type(int access, String name, String signature, String superName, String... interfaces) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V17, access, name, signature, superName, interfaces);
		return writer;
	}

	static ClassWriter type(String name, String superName, String... interfaces) {
		return type(Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, superName, interfaces);
	}

	/** A public constructor that does nothing but call that of the superclass. */
	static void constructor(ClassWriter writer, String superName) {
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
		code.visitCode();
		code.visitVarInsn(Opcodes.ALOAD, 0);
		code.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(0, 0);
	}

	static void mark(MethodVisitor code, String annotation) {
		code.visitAnnotation("L" + annotation + ";", true).visitEnd();
	}
}
