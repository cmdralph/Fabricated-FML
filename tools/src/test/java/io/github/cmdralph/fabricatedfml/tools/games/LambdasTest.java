package io.github.cmdralph.fabricatedfml.tools.games;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.tools.Fixtures;

/** Lambdas of one class before and after patches that shift the compiler's numbers. */
class LambdasTest {
	private static ClassNode tree(Map<String, byte[]> classes) {
		ClassNode type = new ClassNode();
		new ClassReader(classes.get("game/Things.class")).accept(type, 0);
		return type;
	}

	private static Lambdas.Pairs pair(String source) {
		Fixtures fixtures = new Fixtures().add("game/Things", source);
		return Lambdas.pair(tree(fixtures.vanilla()), tree(fixtures.patched()));
	}

	/** By the line of its method's and lambda's numbers, without the descriptor. */
	private static Map<String, String> names(Map<String, String> paired) {
		Map<String, String> names = new TreeMap<>();
		paired.forEach((patched, plain) -> names.put(patched.substring(0, patched.indexOf('(')), plain.substring(0, plain.indexOf('('))));
		return names;
	}

	@Test
	void aLambdaThatAPatchAddsShiftsNoPair() {
		Lambdas.Pairs pairs = pair("""
				package game;
				import java.util.function.*;
				public class Things {
					public void tick() {
				+		Supplier<String> added = () -> "new";
						Runnable first = () -> System.out.println("first");
						Consumer<String> second = text -> {
							Runnable inner = () -> System.out.println(text);
						};
					}
				}
				""");
		assertEquals(Map.of("lambda$tick$1", "lambda$tick$0", "lambda$tick$3", "lambda$tick$2", "lambda$tick$2", "lambda$tick$1"),
				names(pairs.paired()));
		assertEquals(List.of(), pairs.plainOnly());
		assertEquals(1, pairs.patchedOnly().size());
		assertTrue(pairs.patchedOnly().get(0).startsWith("lambda$tick$0()"), pairs.patchedOnly().toString());
	}

	@Test
	void aBodyThatMovesOrCatchesMoreIsStillPaired() {
		Lambdas.Pairs pairs = pair("""
				package game;
				import java.util.function.*;
				public class Things {
					public void draw(int side) {
				-		Function<String, Integer> length = text -> text.length() + side;
				+		draw(side, "more");
					}
				+	public void draw(int side, String more) {
				+		Function<String, Integer> length = text -> text.length() + side + more.length();
				+	}
				}
				""");
		assertEquals(Map.of("lambda$draw$0", "lambda$draw$0"), names(pairs.paired()));
		assertTrue(pairs.paired().keySet().iterator().next().contains("Ljava/lang/String;Ljava/lang/String;)"), pairs.paired().toString());
		assertEquals(List.of(), pairs.plainOnly());
		assertEquals(List.of(), pairs.patchedOnly());
	}

	@Test
	void bodiesThatCouldBeEitherAreLeftUnpaired() {
		Lambdas.Pairs pairs = pair("""
				package game;
				public class Things {
					public void old() {
				-		Runnable one = () -> System.out.println(1);
				-		Runnable two = () -> System.out.println(2);
					}
				+	public void moved() {
				+		Runnable one = () -> System.out.println(1);
				+		Runnable two = () -> System.out.println(2);
				+	}
				}
				""");
		assertEquals(Map.of(), pairs.paired());
		assertEquals(2, pairs.plainOnly().size());
		assertEquals(2, pairs.patchedOnly().size());
	}

	@Test
	void aClassWithoutLambdasHasNothingToSay() {
		assertTrue(pair("""
				package game;
				public class Things {
					public String name() {
				-		return "a";
				+		return String.valueOf('a');
					}
				}
				""").isEmpty());
	}
}
