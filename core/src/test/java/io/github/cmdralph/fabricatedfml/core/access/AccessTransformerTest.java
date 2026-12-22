package io.github.cmdralph.fabricatedfml.core.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

class AccessTransformerTest {
	private static final String GAME = "net/minecraft/Game";
	private static final ClassBytesSource CLASSES = name -> name.equals(GAME) ? game() : null;

	private final List<String> notes = new ArrayList<>();

	private static byte[] game() {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, GAME, null, "java/lang/Object", null);
		writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "ticks", "I", null, null).visitEnd();
		writer.visitField(Opcodes.ACC_PROTECTED, "name", "Ljava/lang/String;", null, null).visitEnd();
		writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_NATIVE, "<init>", "()V", null, null).visitEnd();
		writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_NATIVE, "tick", "()V", null, null).visitEnd();
		writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE, "start", "(I)I", null, null).visitEnd();
		writer.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_FINAL | Opcodes.ACC_NATIVE, "stop", "()V", null, null).visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}

	private ClassTweaks convert(String text) throws MetadataException {
		ClassTweaks tweaks = new ClassTweaks();
		AccessTransformer.parse(text).convert(new ClassIndex(CLASSES), name -> name.startsWith("net/minecraft/"), tweaks, notes);
		return tweaks;
	}

	private String lines(String text) throws MetadataException {
		return convert(text).write("official").replace("classTweaker\tv1\tofficial\n", "").replace('\t', ' ');
	}

	@Test
	void opensClassesAndMembers() throws MetadataException {
		assertEquals("""
				accessible class net/minecraft/Game
				accessible field net/minecraft/Game ticks I
				accessible method net/minecraft/Game start (I)I
				extendable class net/minecraft/Game
				mutable field net/minecraft/Game ticks I
				""", lines("""
				# a comment
				public-f net.minecraft.Game # the class
				public-f net.minecraft.Game ticks
				public net.minecraft.Game start(I)I
				"""));
		assertEquals(List.of(), notes);
	}

	@Test
	void aPrivateMethodStaysOverridable() throws MetadataException {
		assertEquals("""
				accessible method net/minecraft/Game tick ()V
				extendable method net/minecraft/Game tick ()V
				""", lines("public net.minecraft.Game tick()V"));
	}

	@Test
	void protectedBecomesPublic() throws MetadataException {
		assertEquals("accessible method net/minecraft/Game stop ()V\nextendable method net/minecraft/Game stop ()V\n",
				lines("protected-f net.minecraft.Game stop()V"));
	}

	@Test
	void whatOnlyNarrowsIsDropped() throws MetadataException {
		assertEquals("", lines("private net.minecraft.Game tick()V\ndefault+f net.minecraft.Game"));
		assertEquals("accessible class net/minecraft/Game\n", lines("public+f net.minecraft.Game"));
	}

	@Test
	void wildcardsNameEveryMember() throws MetadataException {
		assertEquals("""
				accessible field net/minecraft/Game name Ljava/lang/String;
				accessible field net/minecraft/Game ticks I
				""", lines("public net.minecraft.Game *"));
		String methods = lines("public net.minecraft.Game *()");
		assertTrue(methods.contains("accessible method net/minecraft/Game <init> ()V\n"), methods);
		assertTrue(methods.contains("extendable method net/minecraft/Game tick ()V\n"), methods);
		assertTrue(!methods.contains("extendable method net/minecraft/Game <init>"), methods);
	}

	@Test
	void whatTheGameLacksIsNotedAndTheRestApplies() throws MetadataException {
		assertEquals("accessible class net/minecraft/Game\n", lines("""
				public net.minecraft.Gone
				public net.minecraft.Game gone
				public net.minecraft.Game gone()V
				public com.example.Library
				public net.minecraft.Game
				"""));
		assertEquals(4, notes.size(), notes.toString());
	}

	@Test
	void aLineThatMakesNoSenseIsRefused() {
		MetadataException e = assertThrows(MetadataException.class, () -> AccessTransformer.parse("public a.B\nopen a.C"));
		assertEquals("line 2 of its access transformer can't be read: open a.C", e.getMessage());
		assertThrows(MetadataException.class, () -> AccessTransformer.parse("public a.B run("));
	}

	@Test
	void theIndexSeesTheGameAsItWillBe() throws MetadataException {
		ClassTweaks tweaks = convert("public-f net.minecraft.Game\npublic net.minecraft.Game tick()V\npublic-f net.minecraft.Game ticks\nprotected net.minecraft.Game start(I)I");
		tweaks.addInterface(GAME, "com/example/Extension<TT;>");
		ClassIndex.ClassInfo info = new ClassIndex(CLASSES, tweaks, Map.of()).get(GAME);
		assertEquals(Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, info.access());
		assertEquals(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, info.methodAccess("tick()V"));
		assertEquals(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE, info.methodAccess("start(I)I"));
		assertEquals(Opcodes.ACC_PUBLIC, info.fieldAccess("ticks:I"));
		assertEquals(List.of("com/example/Extension"), info.interfaces());
	}

	@Test
	void readsWhatItWrote() throws MetadataException {
		ClassTweaks tweaks = convert("public-f net.minecraft.Game *\npublic-f net.minecraft.Game *()\npublic-f net.minecraft.Game");
		tweaks.addInterface(GAME, "com/example/Extension");
		String text = tweaks.write("official");
		assertEquals(text, ClassTweaks.read(text).write("official"));
		assertThrows(IllegalArgumentException.class, () -> ClassTweaks.read("accessWidener\tv2\tnamed\n"));
	}

	@Test
	void notesHaveAnEnd() throws MetadataException {
		lines("public net.minecraft.Gone\n".repeat(600));
		assertEquals(1, notes.stream().distinct().count());
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 600; i++) text.append("public net.minecraft.Gone").append(i).append('\n');
		lines(text.toString());
		assertEquals(500, notes.size());
	}
}
