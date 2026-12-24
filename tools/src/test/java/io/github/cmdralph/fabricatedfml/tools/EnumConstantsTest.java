package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/** The constants a platform adds to an enum of the game's. */
class EnumConstantsTest {
	private static final String POSE = "net/minecraft/t/Pose";
	@TempDir
	Path folder;

	private AddedMembers.Result take(Fixtures game, String... byHand) throws IOException, MetadataException {
		Map<String, byte[]> vanilla = game.vanilla();
		Map<String, byte[]> patched = game.patched();
		return AddedMembers.take(new Platform(vanilla, vanilla.keySet(), patched, Fixtures.platformJar(patched, "", "{}"), game.patches(folder)),
				Set.of(byHand));
	}

	private static List<String> constants(Applied game) {
		return Stream.of((Object[]) Applied.call(game.game(POSE), "values")).map(one -> one + " " + ((Enum<?>) one).ordinal()).toList();
	}

	private static List<String> leftOut(AddedMembers.Result result) {
		return ((List<?>) result.listing().get("left-out")).stream().map(one -> (Map<?, ?>) one).map(one -> one.get("key") + " " + one.get("detail")).toList();
	}

	@Test
	void comeBehindTheGamesOwn() throws Exception {
		Fixtures fixtures = new Fixtures().add(POSE, """
				package net.minecraft.t;
				public enum Pose {
					STANDING(1),
				-	SITTING(2);
				+	SITTING(2),
				+	/** Whatever the item says. */
				+	CUSTOM(4),
				+	LYING(8);

					public static final Pose LAST = values()[values().length - 1];
					private final int size;

					Pose(int size) { this.size = size; }

					public int size() { return size; }
				}
				""");
		AddedMembers.Result result = take(fixtures);
		assertEquals(List.of(), leftOut(result));
		Applied game = new Applied(result, fixtures);
		assertEquals(List.of("STANDING 0", "SITTING 1", "CUSTOM 2", "LYING 3"), constants(game));
		Object custom = Applied.get(game.game(POSE), "CUSTOM");
		assertEquals(4, Applied.call(custom, "size"));
		assertEquals(custom, Applied.call(game.game(POSE), "valueOf", "CUSTOM"));
		assertEquals("LYING", Applied.get(game.game(POSE), "LAST").toString(), "what the enum makes of its constants sees them");
	}

	@Test
	void areLeftOutWhereTheGamesWouldGetOtherNumbers() throws Exception {
		Fixtures fixtures = new Fixtures().add(POSE, """
				package net.minecraft.t;
				public enum Pose {
					STANDING,
				+	CUSTOM,
					SITTING
				}
				""");
		AddedMembers.Result result = take(fixtures);
		assertEquals(1, leftOut(result).size());
		assertTrue(leftOut(result).get(0).endsWith("the game's constants would get other numbers"), leftOut(result).toString());
		assertEquals(List.of("STANDING 0", "SITTING 1"), constants(new Applied(result, fixtures)));
	}

	/** One method lists them all, so a constant that can't be made takes the others with it. */
	@Test
	void allComeOrNone() throws Exception {
		Fixtures fixtures = new Fixtures().add(POSE, """
				package net.minecraft.t;
				public enum Pose {
				-	STANDING;
				+	STANDING,
				+	CUSTOM,
				+	LYING {
				+		@Override
				+		public int size() { return 3; }
				+	};

					public int size() { return 1; }
				}
				""");
		AddedMembers.Result result = take(fixtures);
		assertEquals(List.of(POSE + "#CUSTOM", POSE + "#LYING"), leftOut(result).stream().map(line -> line.substring(0, line.indexOf(':'))).toList());
		assertEquals(List.of("STANDING 0"), constants(new Applied(result, fixtures)));
	}

	@Test
	void oneWhoseValueNeedsWhatIsNotThereTakesTheOthersWithIt() throws Exception {
		Fixtures fixtures = new Fixtures().add("net/minecraft/t/Sizes", """
				package net.minecraft.t;
				public class Sizes {
				+	@SuppressWarnings("unused")
				+	public static int late() { assert POSES > 1; return 2; }
					public static final int POSES = 1;
				}
				""").add(POSE, """
				package net.minecraft.t;
				public enum Pose {
				-	STANDING(1);
				+	STANDING(1),
				+	CUSTOM(2),
				+	LYING(Sizes.late());

					Pose(int size) { }
				}
				""");
		AddedMembers.Result result = take(fixtures);
		List<String> poses = leftOut(result).stream().filter(line -> line.startsWith(POSE)).map(line -> line.substring(0, line.indexOf(':'))).toList();
		assertEquals(List.of(POSE + "#CUSTOM", POSE + "#LYING"), poses);
		assertEquals(List.of("STANDING 0"), constants(new Applied(result, fixtures)));
	}

	@Test
	void anotherMethodThatAsksForTheConstantIsTaken() throws Exception {
		Fixtures fixtures = new Fixtures().add(POSE, """
				package net.minecraft.t;
				public enum Pose {
				-	STANDING;
				+	STANDING,
				+	CUSTOM;
				+
				+	public boolean isCustom() { return this == CUSTOM; }
				}
				""");
		Applied game = new Applied(take(fixtures), fixtures);
		assertEquals(true, Applied.call(Applied.get(game.game(POSE), "CUSTOM"), "isCustom"));
	}
}
