package io.github.cmdralph.fabricatedfml.core.link;

import static io.github.cmdralph.fabricatedfml.core.link.World.ABSTRACT;
import static io.github.cmdralph.fabricatedfml.core.link.World.FINAL;
import static io.github.cmdralph.fabricatedfml.core.link.World.INTERFACE;
import static io.github.cmdralph.fabricatedfml.core.link.World.OBJECT;
import static io.github.cmdralph.fabricatedfml.core.link.World.PRIVATE;
import static io.github.cmdralph.fabricatedfml.core.link.World.PUBLIC;
import static io.github.cmdralph.fabricatedfml.core.link.World.STATIC;
import static io.github.cmdralph.fabricatedfml.core.link.World.call;
import static io.github.cmdralph.fabricatedfml.core.link.World.empty;
import static io.github.cmdralph.fabricatedfml.core.link.World.field;
import static io.github.cmdralph.fabricatedfml.core.link.World.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.INVOKEINTERFACE;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.NEW;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** What the checks say where not all is known: hierarchies past any real one, classes too large to look into, and what mixins give. */
class LinkLimitsTest {
	private final World world = new World();

	private static List<String> none() {
		return List.of();
	}

	private static void fill(ClassWriter writer) {
		for (int i = 0; i < 20; i++) writer.visitField(PUBLIC | STATIC | FINAL, "text" + i, "Ljava/lang/String;", null, i + "x".repeat(60_000)).visitEnd();
	}

	@Test
	void terminatesOnCircularHierarchies() {
		world.type("mod/A", "mod/B");
		world.type("mod/B", "mod/A");
		world.add(INTERFACE | PUBLIC, "mod/I", OBJECT, List.of("mod/J"), writer -> method(writer, PUBLIC | ABSTRACT, "go", "()V"));
		world.add(INTERFACE | PUBLIC, "mod/J", OBJECT, List.of("mod/I"), writer -> method(writer, PUBLIC | ABSTRACT, "go", "()V"));
		world.use("mod/Use", "mod/A", code -> {
			call(code, INVOKEVIRTUAL, "mod/A", "go", "()V");
			code.visitFieldInsn(GETSTATIC, "mod/I", "x", "I");
			call(code, INVOKEINTERFACE, "mod/I", "go", "()V");
		});
		world.type("mod/Both", OBJECT, "mod/I");

		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
			assertEquals(List.of("MISSING_METHOD mod/A go()V", "MISSING_FIELD mod/I x:I"), world.problems());
			assertEquals(1, world.problems("mod/Both").size());
		});
	}

	@Test
	void stopsFollowingAHierarchyNoRealCodeHasAndSaysNothingOfTheRest() {
		world.add(PUBLIC, "mod/D0", OBJECT, List.of(), writer -> empty(writer, PUBLIC | STATIC, "top", "()V"));
		for (int i = 1; i <= 3000; i++) world.type("mod/D" + i, "mod/D" + (i - 1));
		world.use(code -> {
			call(code, INVOKESTATIC, "mod/D3000", "top", "()V");
			call(code, INVOKESTATIC, "mod/D3000", "none", "()V");
			call(code, INVOKESTATIC, "mod/D900", "none", "()V");
		});

		assertEquals(List.of("MISSING_METHOD mod/D900 none()V"), world.problems());
	}

	/** What isn't followed may implement the method, or be the class that opens its member to those below. */
	@Test
	void whatIsNotFollowedMayBeWhatFits() {
		String[] many = IntStream.range(0, 1100).mapToObj(i -> "mod/I" + i).toArray(String[]::new);
		for (String name : many) world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "draw", "()V"));
		world.type("mod/Wide", OBJECT, many);
		assertEquals(none(), world.problems("mod/Wide"));

		world.add(PUBLIC, "game/Base", OBJECT, List.of(), writer -> empty(writer, World.PROTECTED | STATIC, "guarded", "()V"));
		world.type("mod/D0", "game/Base");
		for (int i = 1; i <= 1100; i++) world.type("mod/D" + i, "mod/D" + (i - 1));
		for (String above : List.of("mod/D1100", "game/Base", OBJECT)) {
			world.use("mod/Use", above, code -> call(code, INVOKESTATIC, "game/Base", "guarded", "()V"));
			assertEquals(above.equals(OBJECT) ? List.of("NOT_ACCESSIBLE game/Base guarded()V") : none(), world.problems(), above);
		}
	}

	/** What is asked for is what a mod's result depends on, there or not, so another mod could make it depend on any number. */
	@Test
	void stopsAskingForMissingInterfacesNoRealCodeHas() {
		String[] missing = IntStream.range(0, 5000).mapToObj(i -> "gone/I" + i).toArray(String[]::new);
		world.type("mod/Wide", OBJECT, missing);
		world.use(code -> {
			code.visitFieldInsn(GETSTATIC, "mod/Wide", "gone", "I");
			code.visitInsn(Opcodes.POP);
			call(code, INVOKESTATIC, "mod/Wide", "gone", "()V");
		});
		Set<String> asked = ConcurrentHashMap.newKeySet();
		ClassIndex index = world.index().view(Map.of(), asked::add);
		assertEquals(1, new LinkChecker(index).check(world.node("mod/Use")).size());
		assertEquals(ClassIndex.Resolution.UNKNOWN, index.resolveField("mod/Wide", "gone:I"));
		assertTrue(asked.size() < 1100, asked.size() + " asked for");
	}

	@Test
	void stopsAskingForSuperclassesNoRealCodeHas() {
		ClassIndex index = new ClassIndex(name -> {
			if (!name.startsWith("deep/D")) return null;
			world.type(name, "deep/D" + (Integer.parseInt(name.substring("deep/D".length())) + 1));
			return world.classes.remove(name);
		});
		assertEquals(ClassIndex.Resolution.UNKNOWN, index.resolveField("deep/D0", "gone:I"));
	}

	/** With or without the mixin the member isn't there. */
	@Test
	void aMissingInterfaceThatAMixinGivesDoesNotExcuseAMissingMember() {
		world.type("game/Item");
		world.additions.put("game/Item", List.of("gone/Glows"));
		world.use(code -> {
			call(code, INVOKESTATIC, "game/Item", "none", "()V");
			code.visitFieldInsn(GETSTATIC, "game/Item", "none", "I");
		});

		assertEquals(List.of("MISSING_METHOD game/Item none()V", "MISSING_FIELD game/Item none:I"), world.problems());
		assertEquals(ClassIndex.Resolution.UNKNOWN, world.index().resolveMethod("game/Item", "none()V"), "whoever has it may be there another time");
	}

	/** The JVM looks through a class's interfaces before its superclass. */
	@Test
	void aConstantThatAMixinGivesIsNearerThanASuperclassesField() {
		world.add(INTERFACE | PUBLIC, "compat/Logging", OBJECT, List.of(), writer -> field(writer, PUBLIC | STATIC | FINAL, "LOG", "I"));
		world.type("game/Mob", "game/Entity");
		world.additions.put("game/Mob", List.of("compat/Logging"));
		for (int access : new int[] {PRIVATE | STATIC, World.PROTECTED, PUBLIC}) {
			world.add(PUBLIC, "game/Entity", OBJECT, List.of(), writer -> field(writer, access, "LOG", "I"));
			world.use(code -> code.visitFieldInsn(GETSTATIC, "game/Mob", "LOG", "I"));
			assertEquals(none(), world.problems(), "access " + access);
			world.use(code -> code.visitFieldInsn(GETSTATIC, "game/Entity", "LOG", "I"));
			assertEquals(1, world.problems().size(), "access " + access);
		}
		world.add(PUBLIC, "game/Mob", "game/Entity", List.of(), writer -> field(writer, PRIVATE | STATIC, "LOG", "I"));
		world.use(code -> code.visitFieldInsn(GETSTATIC, "game/Mob", "LOG", "I"));
		assertEquals(List.of("NOT_ACCESSIBLE game/Mob LOG:I"), world.problems());
	}

	/** The mod whose mixin adds the interface answers for that, not every one that has a class below. */
	@Test
	void whatAnAddedInterfaceLeavesOpenIsNoProblemOfTheClassesBelow() {
		world.type("game/Block").type("mod/Use", "game/Block");
		world.add(INTERFACE | PUBLIC, "compat/Glows", OBJECT, List.of("compat/Above"), writer -> method(writer, PUBLIC | ABSTRACT, "glow", "()V"));
		world.add(INTERFACE | PUBLIC, "compat/Above", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "rise", "()V"));
		world.additions.put("game/Block", List.of("compat/Glows"));

		assertEquals(none(), world.problems());
	}

	/** Every mod that uses the class would depend on them, and on all that they extend. */
	@Test
	void whatMixinsGiveIsLookedAtOnlyWhereSomethingIsMissing() {
		List<String> given = IntStream.range(0, 20).mapToObj(i -> "evil/I" + i).toList();
		given.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, IntStream.range(0, 50).mapToObj(i -> name + "/" + i + "x".repeat(200)).toList(), writer -> {
		}));
		world.add(PUBLIC, "game/Block", OBJECT, List.of(), writer -> empty(writer, PUBLIC, "there", "()V"));
		world.type("mod/Below", "game/Block");
		world.additions.put("game/Block", given);
		Set<String> asked = ConcurrentHashMap.newKeySet();
		ClassIndex index = world.index().view(Map.of(), asked::add);
		world.use("mod/Use", "game/Block", code -> call(code, INVOKEVIRTUAL, "mod/Below", "there", "()V"));
		assertEquals(List.of(), new LinkChecker(index).check(world.node("mod/Use")));
		assertEquals(Set.of("mod/Use", "mod/Below", "game/Block", OBJECT), asked);

		world.use("mod/Other", "game/Block", code -> call(code, INVOKEVIRTUAL, "mod/Below", "gone", "()V"));
		assertEquals(List.of(), new LinkChecker(index).check(world.node("mod/Other")), "nobody knows what the rest have");
		assertEquals(ClassIndex.Resolution.UNKNOWN, index.resolveMethod("mod/Below", "gone()V"));
		assertTrue(asked.stream().mapToInt(String::length).sum() < 20_000, asked.size() + " asked for");
	}

	/** The interface has the code of a method that another, which the class has itself, only declares. */
	@Test
	void whatAMixinGivesMayImplementWhatTheClassHasToHave() {
		world.add(INTERFACE | PUBLIC, "game/Shape", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "draw", "()V"));
		world.add(PUBLIC | ABSTRACT, "game/Base", OBJECT, List.of("game/Shape"), writer -> {
		});
		world.add(INTERFACE | PUBLIC, "compat/Round", OBJECT, List.of("game/Shape"), writer -> empty(writer, PUBLIC, "draw", "()V"));
		world.add(PUBLIC, "mod/Use", "game/Base", List.of(), writer -> method(writer, PUBLIC, "run", "()V", code -> {
			code.visitVarInsn(Opcodes.ALOAD, 0);
			call(code, INVOKESPECIAL, "game/Base", "draw", "()V");
			code.visitInsn(Opcodes.RETURN);
		}));
		assertEquals(List.of("ABSTRACT_METHOD game/Shape draw()V", "ABSTRACT_METHOD game/Shape draw()V"), world.problems());
		world.additions.put("game/Base", List.of("compat/Round"));
		assertEquals(none(), world.problems());

		List<String> many = IntStream.range(0, 300).mapToObj(i -> "evil/I" + i).toList();
		many.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> {
		}));
		world.additions.put("game/Base", many.subList(0, 200));
		assertEquals(2, world.problems().size());
		world.additions.put("game/Base", many);
		assertEquals(none(), world.problems(), "one that isn't looked at may have the code");
	}

	/** Its file is too large to look into, not absent, and nothing is known of what it has. */
	@Test
	void aClassTooLargeToLookIntoIsThere() {
		world.add(PUBLIC | ABSTRACT, "mod/Large", "game/Base", List.of(), writer -> {
			empty(writer, PUBLIC | STATIC, "own", "()V");
			fill(writer);
		});
		world.add(PUBLIC | ABSTRACT, "game/Base", OBJECT, List.of(), writer -> {
			method(writer, PUBLIC | ABSTRACT, "draw", "()V");
			empty(writer, World.PRIVATE | STATIC, "own", "()V");
			field(writer, World.PRIVATE | STATIC, "text1", "Ljava/lang/String;");
		});
		world.use("mod/Use", "mod/Large", code -> {
			call(code, INVOKESTATIC, "mod/Large", "own", "()V");
			call(code, INVOKESTATIC, "mod/Large", "other", "()V");
			code.visitFieldInsn(GETSTATIC, "mod/Large", "text1", "Ljava/lang/String;");
			code.visitTypeInsn(Opcodes.NEW, "mod/Large");
			code.visitInsn(Opcodes.DUP);
			call(code, INVOKESPECIAL, "mod/Large", "<init>", "(I)V");
		});
		assertEquals(List.of("INCOMPATIBLE_CLASS mod/Large"), world.problems());
		assertEquals(ClassIndex.Resolution.UNKNOWN, world.index().resolveMethod("mod/Use", "gone()V"));
	}

	/** It may have the code of a method that one above it only declares, or a static one of the same name. */
	@Test
	void anInterfaceTooLargeToLookIntoMayHaveTheMethod() {
		world.add(INTERFACE | PUBLIC, "lib/Task", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "run", "()V"));
		world.add(INTERFACE | PUBLIC, "lib/Large", OBJECT, List.of("lib/Task"), writer -> {
			empty(writer, PUBLIC, "run", "()V");
			fill(writer);
		});
		world.type("lib/Base", OBJECT, "lib/Large");
		world.add(PUBLIC, "mod/Use", "lib/Base", List.of(), writer -> method(writer, PUBLIC, "run", "()V", code -> {
			code.visitVarInsn(Opcodes.ALOAD, 0);
			call(code, INVOKESPECIAL, "lib/Base", "run", "()V");
			code.visitMethodInsn(INVOKESTATIC, "lib/Large", "run", "()V", true);
			code.visitInsn(Opcodes.RETURN);
		}));
		assertEquals(none(), world.problems());
		world.add(INTERFACE | PUBLIC, "lib/Large", OBJECT, List.of("lib/Task"), writer -> {
		});
		assertEquals(List.of("ABSTRACT_METHOD lib/Task run()V", "INCOMPATIBLE_CLASS lib/Task run()V"), world.problems());
	}

	/** Java's compiler refuses such a name, the JVM doesn't. */
	@Test
	void anInterfaceTooLargeToLookIntoMayHaveAStaticMethodNamedAsOneOfObject() {
		world.add(INTERFACE | PUBLIC, "lib/Large", OBJECT, List.of(), writer -> {
			empty(writer, PUBLIC | STATIC, "notify", "()V");
			fill(writer);
		});
		world.use(code -> code.visitMethodInsn(INVOKESTATIC, "lib/Large", "notify", "()V", true));
		assertEquals(none(), world.problems());
	}

	@Test
	void aNestHostTooLargeToLookIntoMayListTheClass() {
		world.nest(true);
		world.add(PUBLIC, "mod/Outer", OBJECT, List.of(), writer -> {
			field(writer, PRIVATE, "secret", "I");
			fill(writer);
		});
		assertEquals(none(), world.problems("mod/Outer$Other"));
	}

	/** Each result that depends on them keeps their names. */
	@Test
	void interfacesWithNamesNoRealOnesHaveMakeNothingMissing() {
		List<String> given = IntStream.range(0, 100).mapToObj(i -> "evil/" + "x".repeat(300) + i).toList();
		given.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> {
		}));
		world.type("game/Block");
		world.use(code -> call(code, INVOKEVIRTUAL, "game/Block", "maybe", "()V"));
		world.additions.put("game/Block", given.subList(0, 40));
		assertEquals(List.of("MISSING_METHOD game/Block maybe()V"), world.problems());
		world.additions.put("game/Block", given);
		assertEquals(none(), world.problems());
	}

	/** One of those may have the field, and would come before the superclass. */
	@Test
	void aFieldOfASuperclassIsNoFaultWhereNotAllInterfacesAreKnown() {
		List<String> given = IntStream.range(0, 100).mapToObj(i -> "evil/" + "x".repeat(300) + i).toList();
		given.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> {
		}));
		world.add(PUBLIC, "game/Base", OBJECT, List.of(), writer -> field(writer, World.PRIVATE | STATIC, "size", "I"));
		world.type("game/Block", "game/Base");
		world.use(code -> code.visitFieldInsn(GETSTATIC, "game/Block", "size", "I"));
		world.additions.put("game/Block", given.subList(0, 40));
		assertEquals(1, world.problems().size(), world.problems().toString());
		world.additions.put("game/Block", given);
		assertEquals(none(), world.problems());
	}

	/** Past the limit nobody knows what is there, so nothing is said of it. */
	@Test
	void moreInterfacesThanAreFollowedMakeNothingMissing() {
		List<String> many = IntStream.range(0, 1100).mapToObj(i -> "evil/I" + i).toList();
		many.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> {
		}));
		world.add(INTERFACE | PUBLIC, "game/Feature", OBJECT, List.of(), writer -> empty(writer, PUBLIC, "enable", "()V"));
		world.type("game/Base", OBJECT, "game/Feature").type("game/Block", "game/Base");
		world.additions.put("game/Block", many);
		world.use(code -> {
			call(code, INVOKEVIRTUAL, "game/Block", "enable", "()V");
			call(code, INVOKEVIRTUAL, "game/Block", "maybe", "()V");
			code.visitFieldInsn(GETSTATIC, "game/Block", "maybe", "I");
		});
		assertEquals(none(), world.problems());

		world.type("game/Block", "game/Base", many.toArray(String[]::new));
		world.additions.clear();
		assertEquals(none(), world.problems());
	}
}
