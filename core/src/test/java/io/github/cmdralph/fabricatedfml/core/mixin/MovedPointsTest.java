package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** A game whose {@code start} and {@code again} load without the number the platform gives, and mixins that name the platform's call. */
class MovedPointsTest {
	private static final String TABLE = """
			package game;
			public class Table {
				public static Object load(String name) { return name; }
				public static Object load(String name, int more) { return name; }
				public static void close() { }
			}
			""";
	private static final String START = """
			package game;
			public class Start {
				public static void start() { Table.load("a"); Table.close(); }
				public static void again() { Table.load("b"); }
				public static void platform() { Table.load("c", 1); }
				public static void never() { }
			}
			""";
	private static final String GAMES = "Lgame/Table;load(Ljava/lang/String;)Ljava/lang/Object;";
	private static final String PLATFORMS = "Lgame/Table;load(Ljava/lang/String;I)Ljava/lang/Object;";
	private static final Map<String, String> CHANGED = Map.of(PLATFORMS, GAMES);
	private static final ChangedCalls CALLS = new ChangedCalls(Map.of("game/Start#start()V", CHANGED, "game/Start#again()V", CHANGED,
			"game/Start#platform()V", CHANGED));

	/** The targets of all points in a mixin with these members after they were moved, in order. */
	private static List<String> targets(String mixin, String members) {
		Map<String, byte[]> classes = MixinFixture.classes(TABLE, START, "package game; public class Other { public static void start() { Table.load(\"d\"); } }",
				MixinFixture.source("@Mixin(" + mixin + ")\nabstract class M {\n" + members + "\n}\n").replace("\"PLATFORMS\"", "\"" + PLATFORMS + "\"")
						.replace("\"GAMES\"", "\"" + GAMES + "\""));
		MovedPoints points = new MovedPoints(CALLS);
		byte[] before = classes.get("mod/M");
		byte[] after = points.in("mod/M", before, new ClassIndex(classes::get));
		List<String> targets = targets(after);
		if (after == before) assertEquals(Map.of(), points.moved());
		else assertEquals(Set.of("mod/M.class"), points.moved().keySet());
		assertSame(after, points.in("mod/M", before, new ClassIndex(classes::get)));
		return targets;
	}

	private static List<String> targets(byte[] mixin) {
		List<String> targets = new ArrayList<>();
		ClassBytesSource source = name -> mixin;
		for (MethodNode method : source.readNode("mod/M", 0).methods) {
			AnnotationNode injector = InjectorType.annotation(method);
			if (injector != null) collect(injector, targets);
		}
		return targets.stream().map(target -> target.equals(GAMES) ? "game's" : target.equals(PLATFORMS) ? "platform's" : target).toList();
	}

	private static void collect(AnnotationNode annotation, List<String> targets) {
		for (int i = 1; annotation.values != null && i < annotation.values.size(); i += 2) {
			Object value = annotation.values.get(i);
			if (annotation.desc.endsWith("/At;") && annotation.values.get(i - 1).equals("target")) targets.add((String) value);
			for (Object one : value instanceof List<?> list ? list : List.of(value)) {
				if (one instanceof AnnotationNode nested) collect(nested, targets);
			}
		}
	}

	private static String inject(String method, String at) {
		return "@Inject(method = " + method + ", at = " + at + ") private static void ours(CallbackInfo info) { }";
	}

	private static String at(String more) {
		return "@At(value = \"INVOKE\", target = \"PLATFORMS\"" + more + ")";
	}

	@Test
	void aPlaceIsTheGamesCallWhereThePlatformsIsnt() {
		assertEquals(List.of("game's"), targets("Start.class", inject("\"start\"", at(", shift = At.Shift.BEFORE"))));
		assertEquals(List.of("game's"), targets("Start.class", inject("{\"start\", \"again()V\"}", at(", shift = At.Shift.AFTER, ordinal = 0"))));
		assertEquals(List.of("game's"), targets("targets = \"game.Start\"", inject("\"start\"", at("").replace("\"PLATFORMS\"", "\"Lgame/Table;load(Ljava/lang/String;I)\""))));
		assertEquals(List.of("game's"), targets("Start.class",
				"@ModifyVariable(method = \"start\", at = " + at("") + ") private static int ours(int value) { return value; }"));
	}

	@Test
	void whereThePlatformsCallIsItStays() {
		assertEquals(List.of("platform's"), targets("Start.class", inject("\"platform\"", at(""))));
		assertEquals(List.of("platform's"), targets("Start.class", inject("{\"start\", \"platform\"}", at(""))));
	}

	@Test
	void nothingIsGuessed() {
		// No method, one where neither call is, and one the platform is not known to change.
		assertEquals(List.of("platform's"), targets("Start.class", inject("\"gone\"", at(""))));
		assertEquals(List.of("platform's"), targets("Start.class", inject("\"never\"", at(""))));
		assertEquals(List.of("platform's"), targets("Other.class", inject("\"start\"", at(""))));
		assertEquals(List.of("platform's"), targets("{Start.class, Other.class}", inject("\"start\"", at(""))));
		// Another call, and a place counted from the call in instructions, of which there are others.
		assertEquals(List.of("Lgame/Table;close()V"), targets("Start.class", inject("\"start\"", "@At(value = \"INVOKE\", target = \"Lgame/Table;close()V\")")));
		assertEquals(List.of("platform's"), targets("Start.class", inject("\"start\"", at(", shift = At.Shift.BY, by = -2"))));
	}

	/** The game's call has other arguments, so one that gets them or makes the call would do something else. */
	@Test
	void aHandlerThatNeedsThePlatformsCallKeepsIt() {
		assertEquals(List.of("platform's"), targets("Start.class", "@Redirect(method = \"start\", at = " + at("")
				+ ") private static Object ours(String name, int more) { return name; }"));
		assertEquals(List.of("platform's"), targets("Start.class", "@ModifyArg(method = \"start\", at = " + at("")
				+ ") private static String ours(String name) { return name; }"));
		assertEquals(List.of("platform's"), targets("Start.class", "@WrapOperation(method = \"start\", at = " + at("")
				+ ") private static Object ours(String name, int more, Operation<Object> call) { return name; }"));
	}

	@Test
	void theEndsOfASliceAreOnlyPlaces() {
		assertEquals(List.of("Lgame/Table;close()V", "game's"), targets("Start.class", "@Redirect(method = \"start\", at = @At(value = \"INVOKE\", "
				+ "target = \"Lgame/Table;close()V\"), slice = @Slice(from = " + at("") + ")) private static void ours() { }"));
	}

	/** A mod that has a point for each of two platforms would get both. */
	@Test
	void aModThatKnowsTheGamesCallTooGetsNoneTwice() {
		assertEquals(List.of("platform's", "game's"), targets("Start.class", inject("\"start\"", at(", ordinal = 0")) + "\n"
				+ inject("\"start\"", at("").replace("PLATFORMS", "GAMES")).replace("ours", "others")));
		assertEquals(List.of("platform's", "Lgame/Table;load"), targets("Start.class", inject("\"start\"", at("")) + "\n"
				+ inject("\"again\"", at("").replace("PLATFORMS", "Lgame/Table;load")).replace("ours", "others")));
	}

	@Test
	void theTableIsReadAsItIsWritten() throws JsonException {
		assertEquals(CALLS, ChangedCalls.parse(CALLS.write()));
	}

	@Test
	void aClassThatCantBeReadStaysAsItIs() {
		byte[] broken = {1, 2, 3};
		assertSame(broken, new MovedPoints(CALLS).in("mod/M", broken, new ClassIndex(name -> null)));
		assertSame(null, new MovedPoints(CALLS).in("mod/M", null, new ClassIndex(name -> null)));
	}
}
