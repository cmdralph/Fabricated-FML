package io.github.cmdralph.fabricatedfml.core.enums;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class EnumFileTest {
	private static final String TARGET = "g/Kind";

	private static EnumFile.Read parse(String entries) {
		return EnumFile.parse("{\"entries\": [" + entries + "]}", "alpha", "META-INF/enums.json");
	}

	private static String entry(String target, String name, String constructor, String parameters) {
		return "{\"enum\": \"" + target + "\", \"name\": \"" + name + "\", \"constructor\": \"" + constructor + "\", \"parameters\": " + parameters + "}";
	}

	private static void refuses(String entry, String problem) {
		EnumFile.Read read = parse(entry);
		assertEquals(List.of(), read.entries());
		assertEquals(List.of(problem), read.problems());
	}

	@Test
	void readsConstantsAsTheConstructorTakesThem() {
		EnumFile.Read read = parse(entry(TARGET, "ALPHA_A", "(ZCBSIJFDLjava/lang/String;Ljava/lang/Object;)V",
				"[true, \"x\", -2, 300, 7, 5000000000, 1.5, 2, \"words\", null]"));
		assertEquals(List.of(), read.problems());
		assertEquals(List.of(new EnumEntry("alpha", TARGET, "ALPHA_A", "(ZCBSIJFDLjava/lang/String;Ljava/lang/Object;)V",
				new EnumEntry.Values(Arrays.asList(true, 'x', (byte) -2, (short) 300, 7, 5_000_000_000L, 1.5f, 2.0, "words", null)))), read.entries());
		assertEquals("(Ljava/lang/String;IZCBSIJFDLjava/lang/String;Ljava/lang/Object;)V", read.entries().get(0).descriptor());
	}

	@Test
	void readsWhereArgumentsComeFrom() {
		EnumFile.Read read = parse(entry(TARGET, "alpha_a", "()V", "{\"class\": \"m/Params\", \"field\": \"PROXY\"}") + ","
				+ entry(TARGET, "Alpha_B", "(I)V", "{\"class\": \"m/Params\", \"method\": \"get\"}"));
		assertEquals(List.of(), read.problems());
		assertEquals(new EnumEntry.FromField("m/Params", "PROXY"), read.entries().get(0).params());
		assertEquals(new EnumEntry.FromMethod("m/Params", "get"), read.entries().get(1).params());
	}

	@Test
	void saysWhatIsWrongWithAnEntryAsThePlatformDoes() {
		refuses(entry("g//Kind", "ALPHA_A", "()V", "[]"), "Enum g//Kind, specified by mod alpha, is not a valid class descriptor");
		refuses(entry(TARGET, "BETA_A", "()V", "[]"),
				"Enum constant name BETA_A for enum g/Kind, specified by mod alpha, must be prefixed with the mod ID");
		refuses(entry(TARGET, "ALPHA A", "()V", "[]"), "Enum constant name ALPHA A for enum g/Kind, specified by mod alpha, is invalid");
		for (String constructor : List.of("()I", "(V)V", "(L;)V", "([)V", "(I")) {
			refuses(entry(TARGET, "ALPHA_A", constructor, "[]"),
					"Constructor " + constructor + " for enum g/Kind, specified by mod alpha, is not a valid constructor descriptor");
		}
		String where = " for field ALPHA_A in enum g/Kind, specified by mod alpha";
		refuses(entry(TARGET, "ALPHA_A", "(I)V", "[]"), "Parameter count 0 does not match argument count 1 of constructor (I)V" + where);
		refuses(entry(TARGET, "ALPHA_A", "(C)V", "[\"ab\"]"), "Invalid character ab at parameter index 0" + where);
		refuses(entry(TARGET, "ALPHA_A", "(Ljava/lang/Object;)V", "[1]"), "Unsupported immediate argument type Ljava/lang/Object; at parameter index 0" + where);
		refuses(entry(TARGET, "ALPHA_A", "()V", "7"), "Unexpected parameter declaration 7" + where);
		refuses(entry(TARGET, "ALPHA_A", "()V", "{\"class\": \"m.Params\", \"field\": \"F\"}"),
				"Parameter source class m.Params" + where + ", is not a valid class descriptor");
		refuses(entry(TARGET, "ALPHA_A", "()V", "{\"class\": \"m/P\", \"field\": \"a b\"}"),
				"Parameter source field a b" + where + ", is not a valid field name");
		refuses(entry(TARGET, "ALPHA_A", "()V", "{\"class\": \"m/P\", \"method\": \"<init>\"}"),
				"Parameter source method <init>" + where + ", is not a valid method name");
		assertTrue(parse(entry(TARGET, "ALPHA_A", "()V", "{\"class\": \"m/P\"}")).problems().get(0)
				.startsWith("Unexpected reference parameter declaration "));
	}

	@Test
	void givesUpAFileThatCannotBeRead() {
		for (String text : List.of("", "[]", "{}", "{\"entries\": 1}", "{\"entries\": [1]}", "{\"entries\": [{}]}",
				"{\"entries\": [" + entry(TARGET, "ALPHA_A", "(I)V", "[\"one\"]") + "]}",
				"{\"entries\": [{\"enum\": \"g/Kind\", \"name\": \"ALPHA_A\", \"constructor\": \"()V\"}]}")) {
			List<String> problems = EnumFile.parse(text, "alpha", "e.json").problems();
			assertEquals(1, problems.size(), text);
			assertTrue(problems.get(0).startsWith("Failed to load enum extension data at e.json in mod alpha: "), problems.get(0));
		}
	}

	@Test
	void boundsWhatAFileCanAskFor() {
		String one = entry(TARGET, "ALPHA_A", "()V", "[]");
		assertTrue(parse(one + ("," + one).repeat(256)).problems().get(0).contains("more than 256 entries"));
		refuses(entry(TARGET, "alpha" + "a".repeat(300), "()V", "[]"),
				EnumFile.parse("{\"entries\": [" + entry(TARGET, "alpha" + "a".repeat(300), "()V", "[]") + "]}", "alpha", "e").problems().get(0));
		assertTrue(parse(entry(TARGET, "ALPHA_A", "(Ljava/lang/String;)V", "[\"" + "a".repeat(2000) + "\"]")).problems().get(0).contains("longer than"));
		assertTrue(EnumFile.parse(" ".repeat(EnumFile.MAX_LENGTH + 1), "alpha", "e.json").problems().get(0).startsWith("Failed to load"));
		// Many bad entries don't fill the report.
		assertEquals(10, parse(entry(TARGET, "BETA", "()V", "[]") + ("," + entry(TARGET, "BETA", "()V", "[]")).repeat(50)).problems().size());
	}

	private static EnumFile.Read number(String type, String value) {
		return parse(entry(TARGET, "ALPHA_A", "(" + type + ")V", "[" + value + "]"));
	}

	@Test
	void readsANumberWrittenAsTextWithThePlatformsRanges() {
		for (String[] refused : new String[][] {{"B", "300"}, {"B", "1.0"}, {"S", "40000"}, {"I", "1.9"}, {"I", "3000000000"}, {"I", "1e3"}, {"J", "1.5"},
				{"J", "9223372036854775808"}, {"F", "one"}, {"D", ""}}) {
			EnumFile.Read read = number(refused[0], "\"" + refused[1] + "\"");
			assertEquals(1, read.problems().size(), refused[1]);
			assertTrue(read.problems().get(0).startsWith("Failed to load enum extension data at "), read.problems().get(0));
		}
		EnumFile.Read read = parse(entry(TARGET, "ALPHA_A", "(BSIJFD)V", "[\"-128\", \"+300\", \"7\", \"-5\", \"1.5\", \"NaN\"]"));
		assertEquals(List.of(), read.problems());
		assertEquals(new EnumEntry.Values(List.of((byte) -128, (short) 300, 7, -5L, 1.5f, Double.NaN)), read.entries().get(0).params());
		// A number that is written as one is narrowed, as the platform's reader does.
		assertEquals(new EnumEntry.Values(List.of((byte) 44, 1)), parse(entry(TARGET, "ALPHA_A", "(BI)V", "[300, 1.9]")).entries().get(0).params());
	}

	@Test
	void boundsANumberWrittenAsText() {
		for (String type : List.of("B", "S", "I", "J", "F", "D")) {
			assertTrue(number(type, "\"" + "0".repeat(65) + "1\"").problems().get(0).contains("longer than 64 characters"), type);
		}
		assertEquals(List.of(), number("I", "\"" + "0".repeat(63) + "1\"").problems());
	}

	@Test
	void takesPathsAsThePlatformDoes() {
		assertEquals("META-INF/enums.json", EnumFile.normalize("/META-INF\\\\enums.json"));
		assertNull(EnumFile.normalize("../enums.json"));
		assertNull(EnumFile.normalize("META-INF/./enums.json"));
	}
}
