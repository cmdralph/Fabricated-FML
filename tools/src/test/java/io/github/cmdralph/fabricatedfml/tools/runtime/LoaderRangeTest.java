package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** The answers are those of {@code LoaderBridge.isOldMixin}, which asks Fabric Loader. */
class LoaderRangeTest {
	@Test
	void aModThatAcceptsALoaderBelowTwelveGoesByTheOldRules() throws JsonException {
		for (String old : List.of("", "\"depends\": {\"minecraft\": \">=1.20\"}", "\"depends\": {\"fabricloader\": \"*\"}",
				"\"depends\": {\"fabricloader\": \">=0.4.0\"}", "\"depends\": {\"fabricloader\": \">=0.8.0\"}",
				"\"depends\": {\"fabricloader\": \">=0.11.7\"}", "\"depends\": {\"fabricloader\": \"<0.19\"}",
				"\"depends\": {\"fabricloader\": \">0.11.9 <0.12.1\"}", "\"depends\": {\"fabricloader\": \"0.11.x\"}",
				"\"depends\": {\"fabricloader\": \"0.x\"}", "\"depends\": {\"fabricloader\": \"^0.11\"}",
				"\"depends\": {\"fabricloader\": \"~0.11.3\"}", "\"depends\": {\"fabricloader\": \"=0.9.2+build.200\"}",
				"\"depends\": {\"fabric-loader\": \">=0.11\"}", "\"depends\": {\"fabricloader\": [\">=0.16\", \"0.11.x\"]}",
				"\"recommends\": {\"fabricloader\": \">=0.19\"}", "\"breaks\": {\"fabricloader\": \"<0.10\"}",
				"\"depends\": {\"fabricloader\": \">=0.11\"}, \"breaks\": {\"fabricloader\": \"0.12.x\"}",
				"\"breaks\": {\"fabricloader\": [\"<0.10\", \"~0.10\"]}", "\"breaks\": {\"fabricloader\": \"0.x\"}")) {
			assertTrue(takesOld(old), old);
		}
	}

	@Test
	void aModThatAcceptsNoneGoesByTheCurrentOnes() throws JsonException {
		for (String current : List.of("\"depends\": {\"fabricloader\": \">=0.12\"}", "\"depends\": {\"fabricloader\": \">=0.12.0-\"}",
				"\"depends\": {\"fabricloader\": \">=0.14 <0.16\"}", "\"depends\": {\"fabricloader\": \"^0.15\"}",
				"\"depends\": {\"fabricloader\": \"~0.14.21\"}", "\"depends\": {\"fabricloader\": \"0.15.x\"}",
				"\"depends\": {\"fabricloader\": \"0.14.21\"}", "\"depends\": {\"fabric-loader\": \">=0.19.5\"}",
				"\"depends\": {\"fabricloader\": [\">=0.16\", \"0.15.x\"]}", "\"breaks\": {\"fabricloader\": \"<0.14\"}",
				"\"breaks\": {\"fabricloader\": [\"<0.10\", \">=0.10 <0.13\"]}",
				"\"depends\": {\"fabricloader\": \">=0.11\"}, \"breaks\": {\"fabricloader\": \"<0.15\"}")) {
			assertFalse(takesOld(current), current);
		}
	}

	private static boolean takesOld(String relations) throws JsonException {
		return LoaderRange.takesOld(Json.parseObject("{\"id\": \"mod\"" + (relations.isEmpty() ? "" : ", " + relations) + "}"));
	}
}
