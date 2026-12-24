package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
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
		return targets(mixin, members, "");
	}

	/** @param others the members of another mixin of the mod's into {@code Start} */
	private static List<String> targets(String mixin, String members, String others) {
		Map<String, byte[]> classes = MixinFixture.classes(TABLE, START, "package game; public class Other { public static void start() { Table.load(\"d\"); } }",
				written("@Mixin(" + mixin + ")\nabstract class M {\n" + members + "\n}\n"), written("@Mixin(Start.class)\nabstract class N {\n" + others + "\n}\n"));
		return targets(classes, new MovedPoints(CALLS));
	}

	private static String written(String declaration) {
		return MixinFixture.source(declaration).replace("\"PLATFORMS\"", "\"" + PLATFORMS + "\"").replace("\"GAMES\"", "\"" + GAMES + "\"");
	}

	private static List<String> targets(Map<String, byte[]> classes, MovedPoints points) {
		points.move(List.of("mod/M", "mod/N", "mod/Gone"), classes::get, new ClassIndex(classes::get), References.NONE);
		assertTrue(Set.of("mod/M.class").containsAll(points.moved().keySet()));
		List<String> before = targets(classes.get("mod/M"));
		byte[] moved = points.moved().get("mod/M.class");
		if (moved == null) return before;
		assertNotEquals(before, targets(moved));
		return targets(moved);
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

	/** The method may have other variables before the game's call than before the platform's: only a name tells the same one. */
	@Test
	void aVariableIsTheSameOneOnlyByItsName() {
		String variable = "@ModifyVariable(method = \"start\", at = " + at("") + "%s) private static int ours(int value) { return value; }";
		String local = "@Inject(method = \"start\", at = " + at("") + "%s) private static void ours(CallbackInfo info, %s int value) { }";
		for (String moved : List.of(variable.formatted(", name = \"value\""), variable.formatted(", argsOnly = true, ordinal = 0"),
				local.formatted("", "@Local(name = \"value\")"), local.formatted("", "@Local(argsOnly = true, ordinal = 1)"))) {
			assertEquals(List.of("game's"), targets("Start.class", moved), moved);
		}
		for (String kept : List.of(variable.formatted(""), variable.formatted(", ordinal = 0"), variable.formatted(", index = 2, name = \"value\""),
				local.formatted("", "@Local"), local.formatted("", "@Local(ordinal = 0, name = \"value\")"),
				local.formatted(", locals = LocalCapture.CAPTURE_FAILHARD", ""))) {
			assertEquals(List.of("platform's"), targets("Start.class", kept), kept);
		}
	}

	/** One of a mod's points for two platforms finds nothing on each of them, and must go on doing so. */
	@Test
	void aModThatKnowsTheGamesCallTooGetsNoneTwice() {
		String platforms = inject("\"start\"", at(", ordinal = 0"));
		String games = inject("\"start\"", at("").replace("PLATFORMS", "GAMES")).replace("ours", "others");
		assertEquals(List.of("platform's", "game's"), targets("Start.class", platforms + "\n" + games));
		assertEquals(List.of("platform's"), targets("Start.class", platforms, games));
		// In another method it is no second point, nor is one that finds either platform's.
		assertEquals(List.of("game's"), targets("Start.class", platforms, games.replace("start", "again")));
		assertEquals(List.of("game's"), targets("Start.class", platforms, games.replace("\"GAMES\"", "\"Lgame/Table;load\"")
				.replace("\"" + GAMES + "\"", "\"Lgame/Table;load\"")));
	}

	@Test
	void aHandlerThatMayFindNothingIsLeftAlone() {
		String handler = inject("\"start\"", at(""));
		assertEquals(List.of("platform's"), targets("Start.class", handler.replace("method =", "require = 0, method =")));
		assertEquals(List.of("game's"), targets("Start.class", handler.replace("method =", "require = 1, method =")));
		assertEquals(List.of("platform's"), targets("Start.class", "@Group(min = 1, max = 1) " + handler));
	}

	/** Mixin reads an annotation in pairs, so a value may be what another attribute is called. */
	@Test
	void aValueIsNoName() {
		assertEquals(List.of("game's"), targets("Start.class", inject("\"start\"", "@At(slice = \"target\", value = \"INVOKE\", target = \"PLATFORMS\")")));
	}

	/** Each of many points doesn't read the many methods again. */
	@Test
	void manyPointsAndMethodsEnd() {
		Map<String, byte[]> classes = MixinFixture.classes(TABLE, START, written("@Mixin(Start.class)\nabstract class M { " + inject("\"start\"", at("")) + " }"),
				written("@Mixin(Start.class)\nabstract class N { }"));
		ClassBytesSource source = classes::get;
		ClassNode mixin = source.readNode("mod/M", 0);
		AnnotationNode injector = InjectorType.annotation(mixin.methods.stream().filter(method -> method.name.equals("ours")).findFirst().orElseThrow());
		List<Object> points = new ArrayList<>(Annotations.list(injector, "at"));
		List<Object> methods = new ArrayList<>(List.of("start"));
		for (int i = 0; i < 60_000; i++) {
			points.add(new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/At;"));
			methods.add("gone");
		}
		Annotations.set(injector, "at", points);
		Annotations.set(injector, "method", methods);
		ClassWriter writer = new ClassWriter(0);
		mixin.accept(writer);
		classes.put("mod/M", writer.toByteArray());
		assertEquals(List.of("game's"), assertTimeoutPreemptively(Duration.ofSeconds(5), () -> targets(classes, new MovedPoints(CALLS))));
	}

	@Test
	void theTableIsReadAsItIsWritten() throws JsonException {
		assertEquals(CALLS, ChangedCalls.parse(CALLS.write()));
	}

	@Test
	void aClassThatCantBeReadStaysAsItIs() {
		MovedPoints points = new MovedPoints(CALLS);
		points.move(List.of("mod/M", "mod/Gone"), name -> name.equals("mod/M") ? new byte[] {1, 2, 3} : null, new ClassIndex(name -> null), References.NONE);
		assertEquals(Map.of(), points.moved());
	}

	/** It may be the one with a point at the game's call. */
	@Test
	void nothingMovesBesideAMixinThatCantBeRead() {
		Map<String, byte[]> classes = MixinFixture.classes(TABLE, START, written("@Mixin(Start.class)\nabstract class M { " + inject("\"start\"", at("")) + " }"));
		assertEquals(List.of("game's"), targets(classes, new MovedPoints(CALLS)));
		classes.put("mod/N", new byte[] {1, 2, 3});
		assertEquals(List.of("platform's"), targets(classes, new MovedPoints(CALLS)));
	}
}
