package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

class PlatformCallsTest {
	private static final String TABLE = """
			package g;
			public class Table {
				public static int load(int a) { return a; }
				public static int load(int a, int b) { return a; }
				public static int load(int a, long b) { return a; }
				public static int read(int a) { return a; }
				public static void stop() { }
			}
			""";

	/** What is found where a method of {@code g/Start} with the first body has the second one on the platform. */
	private static Map<String, Map<String, String>> changed(String before, String after) {
		return PlatformCalls.changed(classes(before), classes(after)).methods();
	}

	private static Map<String, byte[]> classes(String body) {
		Map<String, byte[]> classes = new TreeMap<>(Compiled.compile(Map.of("g/Table", TABLE, "g/Start",
				"package g; public class Start { public static void start() { " + body + " } }"), Map.of()));
		classes.put("g/data.json", new byte[] {(byte) body.length()});
		return classes;
	}

	private static Map<String, Map<String, String>> found(String platforms, String games) {
		return Map.of("g/Start#start()V", Map.of("Lg/Table;load(" + platforms + ")I", "Lg/Table;load(" + games + ")I"));
	}

	@Test
	void findsACallWithOtherArgumentsInThePlaceOfTheGames() {
		assertEquals(found("II", "I"), changed("Table.read(1); Table.load(1);", "Table.stop(); Table.read(1); Table.load(1, 2);"));
		assertEquals(found("II", "I"), changed("Table.load(1); Table.read(1); Table.load(2);", "Table.load(1, 2); Table.read(1); Table.load(2, 2);"));
	}

	/** The calls that both make once say where a call is. */
	@Test
	void aCallThatMovedPastAnotherIsNotFound() {
		assertEquals(Map.of(), changed("Table.read(1); Table.load(1);", "Table.load(1, 2); Table.read(1);"));
		assertEquals(Map.of(), changed("Table.load(1); Table.read(1); Table.load(2);", "Table.load(1, 2); Table.load(2, 2); Table.read(1);"));
		// The platform's method may do no more than call the one that does the work.
		assertEquals(Map.of(), changed("Table.load(1);", "Table.load(1, 2);"));
		assertEquals(Map.of(), changed("Table.read(1); Table.read(2); Table.load(1);", "Table.load(1, 2);"));
	}

	@Test
	void whatMayBeInAnotherPlaceIsNotFound() {
		assertEquals(Map.of(), changed("Table.load(1);", "Table.load(1);"));
		assertEquals(Map.of(), changed("Table.read(0); Table.load(1);", "Table.read(0); Table.load(1); Table.load(1, 2);"));
		assertEquals(Map.of(), changed("Table.read(0); Table.load(1); Table.load(2);", "Table.read(0); Table.load(1); Table.load(1, 2);"));
		assertEquals(Map.of(), changed("Table.read(0); Table.load(1);", "Table.read(0); Table.load(1, 2); Table.load(2, 2);"));
		assertEquals(Map.of(), changed("Table.read(0); Table.load(1);", "Table.read(0); Table.load(1, 2); Table.load(1, 2L);"));
		assertEquals(Map.of(), changed("Table.read(1);", "Table.load(1, 2);"));
	}

	@Test
	void theNumbersOfNamelessClassesSayNothing() {
		String nameless = "new Object() { int x = Table.load(%s); };";
		assertEquals(Map.of(), changed(nameless.formatted("1"), nameless.formatted("1, 2")));
	}
}
