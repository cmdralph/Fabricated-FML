package io.github.cmdralph.fabricatedfml.core.link;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** Classes built for a test, and the checks run against them. */
final class World {
	static final int PUBLIC = Opcodes.ACC_PUBLIC;
	static final int PROTECTED = Opcodes.ACC_PROTECTED;
	static final int PRIVATE = Opcodes.ACC_PRIVATE;
	static final int STATIC = Opcodes.ACC_STATIC;
	static final int FINAL = Opcodes.ACC_FINAL;
	static final int ABSTRACT = Opcodes.ACC_ABSTRACT;
	static final int INTERFACE = Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT;
	static final String OBJECT = "java/lang/Object";

	final Map<String, byte[]> classes = new HashMap<>();
	final ClassTweaks tweaks = new ClassTweaks();
	final Map<String, List<String>> additions = new HashMap<>();

	World add(int access, String name, String superName, List<String> interfaces, Consumer<ClassWriter> body) {
		return add(Opcodes.V21, access, name, superName, interfaces, body);
	}

	World add(int version, int access, String name, String superName, List<String> interfaces, Consumer<ClassWriter> body) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(version, access, name, null, superName, interfaces.toArray(String[]::new));
		body.accept(writer);
		writer.visitEnd();
		classes.put(name, writer.toByteArray());
		return this;
	}

	/** A public class with nothing in it. */
	World type(String name) {
		return type(name, OBJECT);
	}

	World type(String name, String superName, String... interfaces) {
		return add(PUBLIC, name, superName, List.of(interfaces), writer -> {
		});
	}

	static void field(ClassWriter writer, int access, String name, String descriptor) {
		writer.visitField(access, name, descriptor, null, null).visitEnd();
	}

	/** An abstract or native method. */
	static void method(ClassWriter writer, int access, String name, String descriptor) {
		writer.visitMethod(access, name, descriptor, null, null).visitEnd();
	}

	static void method(ClassWriter writer, int access, String name, String descriptor, Consumer<MethodVisitor> code) {
		MethodVisitor visitor = writer.visitMethod(access, name, descriptor, null, null);
		visitor.visitCode();
		code.accept(visitor);
		visitor.visitMaxs(10, 10);
		visitor.visitEnd();
	}

	/** A method that does nothing. */
	static void empty(ClassWriter writer, int access, String name, String descriptor) {
		method(writer, access, name, descriptor, code -> code.visitInsn(Opcodes.RETURN));
	}

	/** The class {@code mod/Use}, whose static method {@code run} holds the code. */
	World use(Consumer<MethodVisitor> code) {
		return use("mod/Use", OBJECT, code);
	}

	World use(String name, String superName, Consumer<MethodVisitor> code) {
		return add(PUBLIC, name, superName, List.of(), writer -> method(writer, PUBLIC | STATIC, "run", "()V", visitor -> {
			code.accept(visitor);
			visitor.visitInsn(Opcodes.RETURN);
		}));
	}

	static void call(MethodVisitor code, int opcode, String owner, String name, String descriptor) {
		code.visitMethodInsn(opcode, owner, name, descriptor, opcode == Opcodes.INVOKEINTERFACE);
	}

	ClassIndex index() {
		return new ClassIndex(classes::get, tweaks, additions);
	}

	ClassNode node(String name) {
		ClassNode node = new ClassNode();
		new ClassReader(classes.get(name)).accept(node, ClassReader.SKIP_FRAMES);
		return node;
	}

	List<LinkProblem> check(String name) {
		return new LinkChecker(index()).check(node(name));
	}

	/** The problems as {@code KIND owner member}, without where they are. */
	List<String> problems(String name) {
		return check(name).stream()
				.map(problem -> problem.kind() + " " + problem.owner() + (problem.member() == null ? "" : " " + problem.member()))
				.toList();
	}

	List<String> problems() {
		return problems("mod/Use");
	}

	/** Three classes that read one another's private field; the host may not list the last one. */
	void nest(boolean hostAgrees) {
		add(PUBLIC, "mod/Outer", OBJECT, List.of(), writer -> {
			writer.visitNestMember("mod/Outer$Inner");
			if (hostAgrees) writer.visitNestMember("mod/Outer$Other");
			field(writer, PRIVATE, "secret", "I");
			method(writer, PUBLIC, "read", "()V", code -> {
				code.visitFieldInsn(Opcodes.GETFIELD, "mod/Outer$Inner", "secret", "I");
				code.visitInsn(Opcodes.RETURN);
			});
		});
		add(PUBLIC, "mod/Outer$Inner", OBJECT, List.of(), writer -> {
			writer.visitNestHost("mod/Outer");
			field(writer, PRIVATE, "secret", "I");
		});
		add(PUBLIC, "mod/Outer$Other", OBJECT, List.of(), writer -> {
			writer.visitNestHost("mod/Outer");
			method(writer, PUBLIC, "read", "()V", code -> {
				code.visitFieldInsn(Opcodes.GETFIELD, "mod/Outer", "secret", "I");
				code.visitFieldInsn(Opcodes.GETFIELD, "mod/Outer$Inner", "secret", "I");
				code.visitInsn(Opcodes.RETURN);
			});
		});
	}
}
