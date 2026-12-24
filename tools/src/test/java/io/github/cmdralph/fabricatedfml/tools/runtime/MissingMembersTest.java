package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

class MissingMembersTest {
	private static final String GATE = "net/minecraft/Gate";
	private static final Map<String, byte[]> GAME = compile("public Gate(int kind) { }");
	private static final Map<String, byte[]> PATCHED = compile("""
			public static final int CUSTOM = Integer.parseInt("1");
			int near;
			private int own;
			public Gate(int kind) { }
			protected Gate(String sound) { }
			public int open() { return 1; }
			private void hidden() { }
			void nearby() { }
			@Override public int shut() { return 2; }
			""");

	private static Map<String, byte[]> compile(String body) {
		return Compiled.compile(Map.of("net/minecraft/Block", "package net.minecraft; public class Block { public int shut() { return 1; } }", GATE,
				"package net.minecraft; public class Gate extends Block { " + body + " }"), Map.of());
	}

	private static byte[] recipes(List<String> fields, List<String> methods) throws Exception {
		ClassNode patched = MovedCalls.node(PATCHED.get(GATE + ".class"));
		List<MethodNode> added = patched.methods.stream().filter(method -> methods.contains(method.name + method.desc)).toList();
		return ClassRecipes.write(MovedCalls.node(GAME.get(GATE + ".class")), added,
				patched.fields.stream().filter(field -> fields.contains(field.name)).toList());
	}

	@Test
	void findsWhatAModCouldNameAndNothingBrings() throws Exception {
		assertEquals(Set.of(GATE + "#CUSTOM:I", GATE + "#<init>(Ljava/lang/String;)V", GATE + "#open()I"),
				MissingMembers.find(Map.of(), PATCHED, GAME));
	}

	@Test
	void whatTheMembersAndTheHooksBringIsThere() throws Exception {
		Map<String, byte[]> library = new TreeMap<>();
		library.put(ClassRecipes.MEMBERS + GATE + ClassRecipes.SUFFIX, recipes(List.of("CUSTOM"), List.of("open()I")));
		library.put(ClassRecipes.HOOKS + GATE + ClassRecipes.SUFFIX, recipes(List.of(), List.of("<init>(Ljava/lang/String;)V")));
		assertEquals(Set.of(), MissingMembers.find(library, PATCHED, GAME));
	}

	@Test
	void whatOurMixinsAddIsThere() throws Exception {
		Map<String, byte[]> compiled = Compiled.compile(Map.of(
				"org/spongepowered/asm/mixin/Mixin", "package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value(); }",
				"net/minecraft/Gate", "package net.minecraft; public class Gate { }",
				"io/github/cmdralph/mixin/GateMixin", "package io.github.cmdralph.mixin; @org.spongepowered.asm.mixin.Mixin(net.minecraft.Gate.class)"
						+ " abstract class GateMixin { public int open() { return 1; } }",
				"io/github/cmdralph/mixin/Helper", "package io.github.cmdralph.mixin; class Helper { }"), Map.of());
		Map<String, byte[]> library = new TreeMap<>();
		compiled.forEach((path, data) -> {
			if (path.startsWith("io/")) library.put(path, data);
		});
		assertEquals(Set.of(GATE + "#CUSTOM:I", GATE + "#<init>(Ljava/lang/String;)V"), MissingMembers.find(library, PATCHED, GAME));
	}
}
