package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.mixin.References;

class SeamsTest {
	private static byte[] type(String name, String above) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, above, null);
		writer.visitEnd();
		return writer.toByteArray();
	}

	private static Set<String> hit(String owner, String method) throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"spawn\", \"configs\": [], \"triggers\": [\"game/Mob.cancel\"]}]}");
		ClassIndex game = new ClassIndex(Map.of("game/Mob", type("game/Mob", "java/lang/Object"), "game/Zombie", type("game/Zombie", "game/Mob"),
				"game/Loop", type("game/Loop", "game/Loop"))::get);
		Set<String> hit = new TreeSet<>();
		seams.collect(calling(owner, method), References.NONE, game, hit);
		return hit;
	}

	private static ClassNode calling(String owner, String method) {
		ClassNode node = new ClassNode();
		node.name = "mod/Main";
		MethodNode code = new MethodNode(Opcodes.ACC_STATIC, "run", "()V", null, null);
		code.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, method, "()V", false));
		node.methods.add(code);
		return node;
	}

	@Test
	void aMemberCountsThroughAClassBelowItsOwner() throws JsonException {
		assertEquals(Set.of("game/Mob.cancel"), hit("game/Mob", "cancel"));
		assertEquals(Set.of("game/Mob.cancel"), hit("game/Zombie", "cancel"));
		assertEquals(Set.of(), hit("game/Zombie", "other"));
		assertEquals(Set.of(), hit("game/Loop", "cancel"));
		assertEquals(Set.of(), hit("absent/Type", "cancel"));
	}

	/** A mod may give the platform a lambda for one of its interfaces: no method of the mod's then has the name. */
	@Test
	void aLambdaCountsAsTheMethodItStandsFor() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"level\", \"configs\": [], \"triggers\": [\"create(Lgame/Level;)Ljava/lang/Object;\"]}]}");
		ClassNode node = new ClassNode();
		node.name = "mod/Main";
		MethodNode code = new MethodNode(Opcodes.ACC_STATIC, "run", "()V", null, null);
		Handle factory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory", "()V", false);
		code.instructions.add(new InvokeDynamicInsnNode("create", "()Lgame/Factory;", factory, Type.getMethodType("(Lgame/Level;)Ljava/lang/Object;"),
				new Handle(Opcodes.H_INVOKESTATIC, "mod/Main", "lambda$run$0", "(Lgame/Level;)Lmod/Data;", false),
				Type.getMethodType("(Lgame/Level;)Lmod/Data;")));
		node.methods.add(code);
		Set<String> hit = new TreeSet<>();
		seams.collect(node, References.NONE, new ClassIndex(name -> null), hit);
		assertEquals(Set.of("create(Lgame/Level;)Ljava/lang/Object;"), hit);
	}

	/** A jar may hold a chain of any length; what lies past the end of the search may be the seam's class. */
	@Test
	void aVeryDeepChainEndsAndCountsAsNeedingTheSeam() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"spawn\", \"configs\": [], \"triggers\": [\"game/Mob.cancel\"]}]}");
		ClassIndex index = new ClassIndex(name -> name.startsWith("mod/C") ? type(name, "mod/C" + (Integer.parseInt(name.substring(5)) + 1)) : null);
		Set<String> hit = new TreeSet<>();
		seams.collect(calling("mod/C0", "cancel"), References.NONE, index, hit);
		assertEquals(Set.of("game/Mob.cancel"), hit);
	}

	@Test
	void aFileMayNameItsTriggersByTheirPlaceAndSeveralFilesAreOne() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"own\"}]}",
				"{\"triggers\": [\"a/A\", \"b/B\"], \"seams\": [{\"id\": \"two\", \"triggers\": [1, \"c/C\"],"
						+ " \"methods\": {\"game/Level\": [\"tick()V\"]}},"
						+ " {\"id\": \"one\", \"triggers\": [0], \"methods\": {\"game/Level\": [\"save()V\"], \"game/Mob\": [\"die()V\"]}}]}");
		assertEquals(List.of("b/B", "c/C"), seams.all().get(1).triggers());
		assertEquals(List.of("own"), ids(seams, Set.of()));
		assertEquals(List.of("own", "two"), ids(seams, Set.of("b/B")));
		assertEquals(Map.of("game/Level", Set.of("tick()V", "save()V"), "game/Mob", Set.of("die()V")), seams.methods(Set.of("a/A", "c/C")));
		assertEquals(List.of("own", "one"), ids(seams, Set.of("@game/Mob")));
		assertEquals(List.of("own", "two", "one"), ids(seams, Set.of("@game/Level")));
		assertEquals(Set.of("game/Level"), Seams.mixed(Set.of("@game/Level", "a/A")));
		for (String wrong : new String[] {"-1", "2", "0.5", "99999999999"}) {
			assertThrows(JsonException.class,
					() -> Seams.parse("{\"triggers\": [\"a/A\", \"b/B\"], \"seams\": [{\"id\": \"s\", \"triggers\": [" + wrong + "]}]}"), wrong);
		}
		assertThrows(JsonException.class, () -> Seams.parse("{}"));
		assertThrows(JsonException.class, () -> Seams.parse("{\"seams\": [{}]}"));
	}

	private static List<String> ids(Seams seams, Set<String> hit) {
		return seams.needed(hit).stream().map(Seams.Seam::id).toList();
	}

	@Test
	void aMixinIntoAClassThatASeamChangesIsNotedHoweverItIsNamed() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"s\", \"methods\": {\"game/Level\": [\"tick()V\"], \"game/Level$Part\": [\"tick()V\"]}}]}");
		ClassIndex game = new ClassIndex(name -> null);
		for (String name : new String[] {"game.Level", "game/Level", "Lgame/Level;", " game.Level "}) {
			assertEquals(Set.of("@game/Level"), collected(seams, game, mixin("targets", name)), name);
		}
		assertEquals(Set.of("@game/Level"), collected(seams, game, mixin("value", Type.getObjectType("game/Level"))));
		for (String name : new String[] {"game.Level.Part", "game/Level$Part", "game.Level$Part"}) {
			assertEquals(Set.of("@game/Level$Part"), collected(seams, game, mixin("targets", name)), name);
		}
		assertEquals(Set.of(), collected(seams, game, mixin("targets", "game.Other")));
		assertEquals(Set.of(), collected(seams, game, mixin("targets", "game/".repeat(200_000))));
		ClassNode marked = mixin("targets", "game.Level");
		marked.invisibleAnnotations.get(0).desc = "Lother/Mixin;";
		assertEquals(Set.of(), collected(seams, game, marked));
	}

	@Test
	void constantsAddedToAnEnumAreNotedWhereASeamAsks() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"s\", \"triggers\": [\"enum:game/Tone\"]}]}");
		Set<String> hit = new TreeSet<>();
		seams.extended("game/Other", hit);
		assertEquals(Set.of(), hit);
		seams.extended("game/Tone", hit);
		assertEquals(Set.of("enum:game/Tone"), hit);
		assertEquals(List.of("s"), ids(seams, hit));
	}

	@Test
	void aMixinIntoAClassThatSeamsOnlyCallIsNotedByTheMethodItGoesInto() throws JsonException {
		Seams seams = Seams.parse("{\"triggers\": [\"@api/Layouts\", \"@api/Layouts.arrange\", \"@api/Layouts.draw\"],"
				+ " \"seams\": [{\"id\": \"s\", \"triggers\": [0, 1, 2]}]}");
		ClassIndex game = new ClassIndex(name -> null);
		for (String selector : new String[] {"arrange", "arrange()V", "arrange*", "Lapi/Layouts;arrange()V", "api.Layouts.arrange", " arrange "}) {
			assertEquals(Set.of("@api/Layouts.arrange"), collected(seams, game, injecting(selector)), selector);
		}
		// What can't be told counts as any method of the class.
		for (String selector : new String[] {"/arr.*/", "@Desc", "*", "()V", "a->b", "x".repeat(2_000)}) {
			assertEquals(Set.of("@api/Layouts"), collected(seams, game, injecting(selector)), selector);
		}
		assertEquals(Set.of("@api/Layouts"), collected(seams, game, injecting()));

		ClassNode overwriting = withMethod("arrange", "Lorg/spongepowered/asm/mixin/Overwrite;", null);
		assertEquals(Set.of("@api/Layouts.arrange"), collected(seams, game, overwriting));
		// A method without an annotation may take the place of one of the class's.
		assertEquals(Set.of("@api/Layouts", "@api/Layouts.draw"), collected(seams, game, withMethod("draw", null, null)));
		assertEquals(Set.of("@api/Layouts"), collected(seams, game, withMethod("held", "Lorg/spongepowered/asm/mixin/Shadow;", null)));
		assertEquals(Set.of(), collected(seams, game, mixin("targets", "api.Unknown")));
	}

	/** A class that a seam changes keeps its own mark, whatever the mixin goes into. */
	@Test
	void aMixinIntoAChangedClassIsNotMarkedByItsMethods() throws JsonException {
		Seams seams = Seams.parse("{\"triggers\": [\"@api/Layouts.arrange\"], \"seams\": [{\"id\": \"s\", \"triggers\": [0],"
				+ " \"methods\": {\"api/Layouts\": [\"arrange()V\"]}}]}");
		assertEquals(Set.of("@api/Layouts"), collected(seams, new ClassIndex(name -> null), injecting("arrange")));
	}

	private static ClassNode injecting(String... selectors) {
		return withMethod("added", "Lorg/spongepowered/asm/mixin/injection/Inject;", new ArrayList<>(List.of(selectors)));
	}

	private static ClassNode withMethod(String name, String annotation, List<String> selectors) {
		ClassNode node = mixin("targets", "api.Layouts");
		MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE, name, "()V", null, null);
		if (annotation != null) {
			AnnotationNode marked = new AnnotationNode(annotation);
			if (selectors != null) marked.values = new ArrayList<>(List.of("method", selectors));
			method.visibleAnnotations = new ArrayList<>(List.of(marked));
		}
		node.methods.add(method);
		return node;
	}

	private static Set<String> collected(Seams seams, ClassIndex game, ClassNode node) {
		Set<String> hit = new TreeSet<>();
		seams.collect(node, References.NONE, game, hit);
		return hit;
	}

	private static ClassNode mixin(String key, Object target) {
		ClassNode node = new ClassNode();
		node.name = "mod/Mixed";
		AnnotationNode annotation = new AnnotationNode("Lorg/spongepowered/asm/mixin/Mixin;");
		annotation.values = new ArrayList<>(List.of(key, new ArrayList<>(List.of(target))));
		node.invisibleAnnotations = new ArrayList<>(List.of(annotation));
		return node;
	}

	/** Each form the build writes: one that no launch collects would leave a hook out without a word. */
	@Test
	void everyFormOfTriggerIsCollected() throws JsonException {
		List<String> forms = List.of("api/Super", "api/Implemented", "api/InDescriptor", "api/Made", "api/Named", "api/Handled",
				"game/Mob.call", "game/Mob.field", "game/Mob.handled", "game/Mob.<init>", "game/Mob.<init>(I)V", "game/Mob.<init>(J)V", "overridden(Lapi/Argument;)V", "@game/Mixed");
		StringBuilder table = new StringBuilder();
		StringBuilder seams = new StringBuilder();
		for (int i = 0; i < forms.size(); i++) {
			table.append(i == 0 ? "" : ",").append('"').append(forms.get(i)).append('"');
			seams.append(i == 0 ? "" : ",").append("{\"id\": \"s" + i + "\", \"triggers\": [" + i + "]}");
		}
		ClassIndex game = new ClassIndex(Map.of("game/Mob", type("game/Mob", "java/lang/Object"), "game/Zombie", type("game/Zombie", "game/Mob"),
				"mod/Own", type("mod/Own", "game/Zombie"))::get);
		ClassNode node = new ClassNode();
		node.name = "mod/Main";
		node.superName = "api/Super";
		node.interfaces = List.of("api/Implemented");
		node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "overridden", "(Lapi/Argument;)V", null, null));
		MethodNode code = new MethodNode(Opcodes.ACC_STATIC, "run", "(Lapi/InDescriptor;)V", null, null);
		code.instructions.add(new TypeInsnNode(Opcodes.NEW, "api/Made"));
		code.instructions.add(new LdcInsnNode(Type.getType("[Lapi/Named;")));
		// Through a class of the mod's own below the game's.
		code.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "mod/Own", "call", "()V", false));
		code.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, "game/Zombie", "field", "I"));
		code.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "game/Mob", "<init>", "()V", false));
		code.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "game/Mob", "<init>", "(I)V", false));
		code.instructions.add(new InvokeDynamicInsnNode("make", "()V", new Handle(Opcodes.H_INVOKESTATIC, "a/B", "b", "()V", false),
				new Handle(Opcodes.H_INVOKEVIRTUAL, "game/Mob", "handled", "(Lapi/Handled;)V", false),
				new Handle(Opcodes.H_NEWINVOKESPECIAL, "game/Mob", "<init>", "(J)V", false)));
		node.methods.add(code);
		AnnotationNode marked = new AnnotationNode("Lorg/spongepowered/asm/mixin/Mixin;");
		marked.values = List.of("targets", List.of("game.Mixed"));
		node.visibleAnnotations = List.of(marked);

		Seams parsed = Seams.parse("{\"triggers\": [" + table + "], \"seams\": [" + seams + "]}");
		Set<String> hit = new TreeSet<>();
		parsed.collect(node, References.NONE, game, hit);
		assertEquals(new TreeSet<>(forms), hit);
		assertEquals(forms.size(), parsed.needed(hit).size());

		Set<String> nothing = new TreeSet<>();
		parsed.collect(mixin("targets", "game.Other"), References.NONE, game, nothing);
		assertEquals(Set.of(), nothing);
	}

	/** The game's own constructor of a class says nothing about one that the platform adds. */
	@Test
	void aConstructorIsToldByItsArguments() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"a\", \"triggers\": [\"game/Mob.<init>(I)V\"]}]}");
		ClassIndex game = new ClassIndex(Map.of("game/Mob", type("game/Mob", "java/lang/Object"))::get);
		for (String desc : List.of("()V", "(I)V")) {
			ClassNode node = new ClassNode();
			node.name = "mod/Main";
			MethodNode code = new MethodNode(Opcodes.ACC_STATIC, "run", "()V", null, null);
			code.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "game/Mob", "<init>", desc, false));
			node.methods.add(code);
			assertEquals(desc.equals("(I)V") ? Set.of("game/Mob.<init>(I)V") : Set.of(), collected(seams, game, node));
		}
	}

	@Test
	void theGeneratedFileIsReadOnlyWhenItIsAskedFor() throws JsonException {
		int[] reads = {0};
		// Larger than a mod's JSON may be.
		String generated = "{\"triggers\": [\"a/A\"], \"seams\": [{\"id\": \"always\", \"triggers\": [], \"methods\": {\"game/Level\": [\"tick()V\"]}},"
				+ " {\"id\": \"a\", \"triggers\": [0], \"methods\": {\"game/Level\": [\"tick()V\", \"save()V\"]}}]}" + " ".repeat(Json.DEFAULT_MAX_LENGTH);
		Seams seams = Seams.deferred("{\"seams\": [{\"id\": \"level\", \"configs\": [\"level.json\"], \"triggers\": [\"a/A\"]}]}", () -> {
			reads[0]++;
			return generated;
		});
		assertEquals(List.of("level.json"), seams.configs());
		assertEquals(List.of("level.json"), seams.configs(Set.of("a/A")));
		assertEquals(List.of(), seams.configs(Set.of()));
		assertEquals(0, reads[0]);
		assertEquals(Map.of("game/Level", Set.of("tick()V")), seams.methods(Set.of()));
		assertEquals(Map.of("game/Level", Set.of("tick()V", "save()V")), seams.methods(Set.of("a/A")));
		assertEquals(1, reads[0]);
		for (String wrong : new String[] {"{}", "{\"seams\": [{\"id\": \"x\", \"configs\": [\"x.json\"]}]}"}) {
			Seams broken = Seams.deferred("{\"seams\": []}", () -> wrong);
			assertThrows(IllegalStateException.class, broken::files, wrong);
		}
	}

	/** Another mod's mixins may give the class so many interfaces that the search ends before it is over. */
	@Test
	void moreSupertypesThanAreFollowedLeaveNoSeamOut() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"spawn\", \"configs\": [], \"triggers\": [\"game/Mob.cancel\"]}]}");
		Map<String, byte[]> game = Map.of("game/Mob", type("game/Mob", "java/lang/Object"), "game/Monster", type("game/Monster", "game/Mob"),
				"game/Zombie", type("game/Zombie", "game/Monster"));
		ClassIndex index = new ClassIndex(game::get, new ClassTweaks(), Map.of("game/Zombie", IntStream.range(0, 1100).mapToObj(i -> "evil/I" + i).toList()));
		Set<String> hit = new TreeSet<>();
		seams.collect(calling("game/Zombie", "cancel"), References.NONE, index, hit);
		assertEquals(Set.of("game/Mob.cancel"), hit);
	}
}
