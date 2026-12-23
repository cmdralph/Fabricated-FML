package io.github.cmdralph.fabricatedfml.tools.patches;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** What the generator reads besides classes: the patches' lines, its rules and the listing of members. */
class InputsTest {
	@Test
	void linesAreThoseOfThePatchedFile() {
		PatchLines lines = PatchLines.parse("""
				--- a/File.java
				+++ b/File.java
				@@ -10,3 +10,5 @@
				 kept
				+// a comment
				+import net.neoforged.Hook;
				+added();
				 kept
				@@ -40,3 +_,2 @@
				 kept
				-removed();
				 kept
				""");
		assertEquals(Set.of(13), lines.added());
		assertEquals(Set.of(43), lines.cut());
		assertTrue(lines.touches(List.of(12, 13)));
		assertTrue(lines.touches(List.of(42, 43)));
		assertFalse(lines.touches(List.of(20, 30)));
		assertFalse(lines.touches(List.of()));
		assertThrows(IllegalArgumentException.class, () -> PatchLines.parse("@@ nonsense"));
	}

	@Test
	void rulesAreForTheirVersionsAndOthersAreRefused() {
		HookRules rules = HookRules.parse("""
				game [26.1-26.2] a/B#old()V   # gone later
				redirect a/B.call()V our/Class.call
				""", "26.3");
		assertFalse(rules.game("a/B#old()V"));
		assertEquals("our/Class.call", rules.redirect("a/B", "call", "()V"));
		rules.checkUsed();
		assertTrue(HookRules.parse("game [26.1-26.2] a/B#old()V", "26.2.1").game("a/B#old()V"));
		for (String bad : List.of("game a/B", "redirect a/B.call()V", "keep a/B#c()V", "game [26] a/B#c()V")) {
			assertThrows(IllegalArgumentException.class, () -> HookRules.parse(bad, "26.3"), bad);
		}
		assertThrows(IllegalArgumentException.class, () -> HookRules.parse("game [26.1-26.2] a/B#c()V", "26"));
		IllegalStateException unused = assertThrows(IllegalStateException.class,
				() -> HookRules.parse("redirect a/B.call()V our/Class.call", "26.3").checkUsed());
		assertTrue(unused.getMessage().contains("a/B.call()V"));
	}

	@Test
	void theListingSaysWhatIsThereAnyway() throws JsonException {
		MemberList members = MemberList.parse("""
				{"classes": [{"target": "a/B", "fields": ["a/B#f:I"], "methods": ["a/B#m()V"]}],
				 "added-classes": [{"class": "a/C"}],
				 "left-out": [{"key": "a/B#ours()V", "reason": "by-hand"}, {"key": "a/B#no()V", "reason": "unresolved"}],
				 "tweaks": []}
				""");
		assertEquals(Set.of("f:I", "m()V"), members.of("a/B"));
		assertEquals(Set.of("f:I", "m()V", "ours()V"), members.there("a/B"));
		assertEquals(Set.of("a/C"), members.addedClasses());
		assertThrows(JsonException.class, () -> MemberList.parse("{\"classes\": []}"));
	}
}
