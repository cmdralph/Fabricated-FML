package io.github.cmdralph.fabricatedfml.core.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import org.junit.jupiter.api.Test;

class RequiredHooksTest {
	private static final HookClashes.Clash ELSEWHERE = new HookClashes.Clash("a/Server", "tick()V", "other", "M", "reason");

	@Test
	void aRequiredHookThatAModKeepsOutEndsTheLaunchAndNamesTheMod() throws JsonException {
		RequiredHooks required = RequiredHooks.parse("{\"requiredHooks\": [\"a/Server#init()Z\"]}");
		HookClashes.Clash clash = new HookClashes.Clash("a/Server", "init()Z", "culprit", "M", "reason");
		String said = required.refusal(List.of(ELSEWHERE, clash), "Forge").orElseThrow();
		assertTrue(said.startsWith("The Fabric mod culprit changes the game where Forge must: a.Server.init()Z\n"), said);
		assertTrue(!said.contains("other"), said);
	}

	@Test
	void otherHooksThatStayTheGamesEndNothing() throws JsonException {
		assertEquals(Optional.empty(), RequiredHooks.parse("{\"requiredHooks\": [\"a/Server#init()Z\"]}").refusal(List.of(ELSEWHERE), "Forge"));
		assertEquals(Optional.empty(), RequiredHooks.parse("{}").refusal(List.of(ELSEWHERE), "NeoForge"));
	}

	@Test
	void aListThatIsNoneIsRefused() {
		assertThrows(JsonException.class, () -> RequiredHooks.parse("{\"requiredHooks\": \"a/Server#init()Z\"}"));
	}
}
