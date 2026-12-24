package io.github.cmdralph.fabricatedfml.core.forge;

import static io.github.cmdralph.fabricatedfml.core.forge.Classes.node;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Modifier;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.forge.stub.Event;

class EventClassesTest {
	private static final String CANCELABLE = "net/minecraftforge/eventbus/api/Cancelable";
	private static final String HAS_RESULT = "net/minecraftforge/eventbus/api/Event$HasResult";
	private static final String GETTER = "()Lnet/minecraftforge/eventbus/ListenerList;";

	private final Classes classes = new Classes();
	private final ForgePasses passes = new ForgePasses(Side.CLIENT, classes::supertypes);

	private static byte[] event(String name, String superName, String... annotations) {
		ClassWriter writer = Classes.type(name, superName);
		for (String annotation : annotations) writer.visitAnnotation("L" + annotation + ";", true).visitEnd();
		return writer.toByteArray();
	}

	private byte[] added(byte[] data) throws Exception {
		byte[] changed = passes.apply(data);
		classes.add(changed);
		return changed;
	}

	private Object ask(Object event, String method) throws Exception {
		return event.getClass().getMethod(method).invoke(event);
	}

	@Test
	void eachEventHasItsOwnListAndAnswersFromItsAnnotations() throws Exception {
		added(Classes.stub(Event.class));
		added(event("mod/Plain", Classes.EVENT));
		added(event("mod/Stoppable", "mod/Plain", CANCELABLE));
		added(event("mod/Decided", "mod/Stoppable", HAS_RESULT));

		Object base = classes.get(Classes.EVENT).getConstructor().newInstance();
		Object plain = classes.get("mod/Plain").getConstructor().newInstance();
		Object stoppable = classes.get("mod/Stoppable").getConstructor().newInstance();
		Object decided = classes.get("mod/Decided").getConstructor().newInstance();
		for (Object event : List.of(base, plain)) {
			assertEquals(false, ask(event, "isCancelable"));
			assertEquals(false, ask(event, "hasResult"));
		}
		assertEquals(true, ask(stoppable, "isCancelable"));
		assertEquals(false, ask(stoppable, "hasResult"));
		// The answer to one annotation is inherited, as its method is.
		assertEquals(true, ask(decided, "isCancelable"));
		assertEquals(true, ask(decided, "hasResult"));

		Object list = ask(decided, "getListenerList");
		assertSame(list, ask(decided, "getListenerList"));
		Object parent = list.getClass().getField("parent").get(list);
		assertSame(classes.get("mod/Stoppable"), parent.getClass().getField("of").get(parent));
		Object root = ask(base, "getListenerList");
		assertNull(root.getClass().getField("parent").get(root));
		var field = classes.get("mod/Decided").getDeclaredField("LISTENER_LIST");
		assertEquals(Modifier.PRIVATE | Modifier.STATIC | Modifier.FINAL, field.getModifiers());
	}

	@Test
	void anInitialiserThatLoopsToItsStartStillVerifies() throws Exception {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/Looping", null, Classes.EVENT, null);
		writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "COUNT", "I", null, null);
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
		code.visitCode();
		Label start = new Label();
		code.visitLabel(start);
		code.visitFieldInsn(Opcodes.GETSTATIC, "mod/Looping", "COUNT", "I");
		code.visitInsn(Opcodes.ICONST_1);
		code.visitInsn(Opcodes.IADD);
		code.visitInsn(Opcodes.DUP);
		code.visitFieldInsn(Opcodes.PUTSTATIC, "mod/Looping", "COUNT", "I");
		code.visitInsn(Opcodes.ICONST_3);
		code.visitJumpInsn(Opcodes.IF_ICMPLT, start);
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(0, 0);
		Classes.constructor(writer, Classes.EVENT);
		added(Classes.stub(Event.class));
		added(writer.toByteArray());
		assertEquals(3, classes.get("mod/Looping").getField("COUNT").get(null));
		Object event = classes.get("mod/Looping").getConstructor().newInstance();
		assertSame(ask(event, "getListenerList"), ask(event, "getListenerList"));
	}

	@Test
	void whatAnEventDeclaresItselfStays() throws Exception {
		byte[] once = added(event("mod/Twice", Classes.EVENT, CANCELABLE));
		assertSame(once, passes.apply(once));
	}

	@Test
	void classesThatAreNoEventsAreLeft() throws Exception {
		classes.add(event("mod/Unrelated", "java/lang/Object"));
		for (byte[] data : List.of(event("mod/Other", "mod/Unrelated", CANCELABLE), event("mod/Orphan", "mod/Unknown", CANCELABLE),
				event("net/minecraft/Thing", Classes.EVENT), event("com/mojang/Thing", Classes.EVENT), event("Loose", Classes.EVENT))) {
			assertSame(data, passes.apply(data));
		}
		assertEquals(List.of(), node(event("mod/Unrelated", "java/lang/Object")).methods.stream().filter(method -> method.desc.equals(GETTER)).toList());
	}

	@Test
	void superclassesThatGoRoundAreRefused() {
		classes.add(event("mod/First", "mod/Second"));
		classes.add(event("mod/Second", "mod/First"));
		byte[] data = event("mod/Third", "mod/First");
		assertThrows(RefusedClassException.class, () -> passes.apply(data));
	}
}
