package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.Recipe;

/** What a class's recipes must pass before they are written. */
class MemberRecipesTest {
	private static final String NAME = "net/minecraft/t/Small";

	private Platform platform;
	private ClassMembers members;

	@BeforeEach
	void take(@TempDir Path temp) throws IOException, MetadataException {
		Fixtures game = new Fixtures().add(NAME, """
				package net.minecraft.t;
				public class Small {
					public int twice(int a) { return a * 2; }
				+
				+	public int three() { return 3; }
				}
				""");
		Map<String, byte[]> vanilla = game.vanilla();
		Map<String, byte[]> patched = game.patched();
		platform = new Platform(vanilla, vanilla.keySet(), patched, Fixtures.platformJar(patched, "", "{}"), game.patches(temp));
		members = ClassMembers.of(platform, NAME, Set.of());
	}

	@Test
	void passesAClassWithItsMembers() {
		MemberRecipes.prove(platform, members, MemberRecipes.write(members));
	}

	@Test
	void failsWhereAMemberDoesNotArrive() {
		assertFails("don't bring [three()I]", ClassRecipes.write(members.game(), List.of(copyOfTwice()), List.of()));
	}

	@Test
	void failsWhereTheRecipesDoNotFitTheGame() {
		ClassNode other = NestedClasses.node(platform.vanilla.get(NAME + ".class"), ClassReader.EXPAND_FRAMES);
		MethodNode twice = other.methods.stream().filter(method -> method.name.equals("twice")).findFirst().orElseThrow();
		MethodNode recipe = new MethodNode(twice.access, twice.name, twice.desc, null, null);
		recipe.instructions.add(Recipe.copy("twice(I)I", 0, Recipe.code(twice).size()));
		// Written against code that the game doesn't have.
		twice.instructions.insert(new InsnNode(Opcodes.NOP));
		assertFails("don't apply", ClassRecipes.write(other, List.of(recipe), List.of()));
	}

	@Test
	void failsWhereTheClassWouldNotVerify() {
		MethodNode broken = new MethodNode(Opcodes.ACC_PUBLIC, "three", "()I", null, null);
		broken.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
		broken.instructions.add(new InsnNode(Opcodes.IRETURN));
		broken.maxStack = 1;
		broken.maxLocals = 1;
		assertFails("doesn't verify", ClassRecipes.write(members.game(), List.of(broken, copyOfTwice()), List.of()));
	}

	/** A recipe that makes one of the game's methods what it is. */
	private MethodNode copyOfTwice() {
		MethodNode game = members.game().methods.stream().filter(method -> method.name.equals("twice")).findFirst().orElseThrow();
		MethodNode same = new MethodNode(game.access, game.name, game.desc, null, null);
		same.instructions.add(Recipe.copy("twice(I)I", 0, Recipe.code(game).size()));
		same.maxStack = game.maxStack;
		same.maxLocals = game.maxLocals;
		return same;
	}

	private void assertFails(String why, byte[] recipes) {
		IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> MemberRecipes.prove(platform, members, new MemberRecipes.Written(recipes, Map.of())));
		assertTrue(failure.getMessage().contains(why), failure.getMessage());
		assertTrue(failure.getMessage().contains(NAME), failure.getMessage());
	}
}
