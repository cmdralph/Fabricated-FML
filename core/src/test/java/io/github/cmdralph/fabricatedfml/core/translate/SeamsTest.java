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
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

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
		seams.collect(calling(owner, method), game, hit);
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

	/** A jar may hold a chain of any length; what lies past the end of the search may be the seam's class. */
	@Test
	void aVeryDeepChainEndsAndCountsAsNeedingTheSeam() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"spawn\", \"configs\": [], \"triggers\": [\"game/Mob.cancel\"]}]}");
		ClassIndex index = new ClassIndex(name -> name.startsWith("mod/C") ? type(name, "mod/C" + (Integer.parseInt(name.substring(5)) + 1)) : null);
		Set<String> hit = new TreeSet<>();
		seams.collect(calling("mod/C0", "cancel"), index, hit);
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

	private static Set<String> collected(Seams seams, ClassIndex game, ClassNode node) {
		Set<String> hit = new TreeSet<>();
		seams.collect(node, game, hit);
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

	/** Another mod's mixins may give the class so many interfaces that the search ends before it is over. */
	@Test
	void moreSupertypesThanAreFollowedLeaveNoSeamOut() throws JsonException {
		Seams seams = Seams.parse("{\"seams\": [{\"id\": \"spawn\", \"configs\": [], \"triggers\": [\"game/Mob.cancel\"]}]}");
		Map<String, byte[]> game = Map.of("game/Mob", type("game/Mob", "java/lang/Object"), "game/Monster", type("game/Monster", "game/Mob"),
				"game/Zombie", type("game/Zombie", "game/Monster"));
		ClassIndex index = new ClassIndex(game::get, new ClassTweaks(), Map.of("game/Zombie", IntStream.range(0, 1100).mapToObj(i -> "evil/I" + i).toList()));
		Set<String> hit = new TreeSet<>();
		seams.collect(calling("game/Zombie", "cancel"), index, hit);
		assertEquals(Set.of("game/Mob.cancel"), hit);
	}
}
