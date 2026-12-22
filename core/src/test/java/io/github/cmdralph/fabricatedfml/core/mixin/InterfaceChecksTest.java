package io.github.cmdralph.fabricatedfml.core.mixin;

import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.THING;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertBroken;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertClean;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertWarning;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.config;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.source;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** What the JVM and Mixin make of the interfaces and methods a mixin gives its target. */
class InterfaceChecksTest {
	private static final String NOT_REQUIRED = "{\"package\": \"mod\", \"mixins\": [\"M\"]}";

	@Test
	void anInterfaceThatLeadsBackToItsTargetIsACircle() {
		String glowing = "package other;\npublic interface Glowing extends game.Named {}\n";
		assertBroken(MixinFixture.of(glowing, source("@Mixin(Named.class)\ninterface M extends other.Glowing { default void more() {} }")).check(NOT_REQUIRED), "game/Named");
		assertBroken(MixinFixture.of(source("@Mixin(Named.class)\ninterface M { default void more() {} }")).giving("mod/M", "game/Named").check(NOT_REQUIRED), "game/Named");
		assertClean(MixinFixture.of(glowing, source("@Mixin(Thing.class)\nabstract class M implements other.Glowing {}")).check(NOT_REQUIRED));
	}

	/** The one beside it may extend it; the JVM looks at every link. */
	@Test
	void eachLinkToAnInterfaceCounts() {
		String own = "package lib;\ninterface Own {}\n";
		String near = "package lib;\npublic interface Near extends Own {}\n";
		String far = "package other;\npublic interface Far {}\n";
		String mixin = source("@Mixin(Thing.class)\nabstract class M implements lib.Near, other.Far {}");
		assertBroken(MixinFixture.of(own, near, far, mixin).giving("other/Far", "lib/Own").check(NOT_REQUIRED), "lib/Own");
		assertClean(MixinFixture.of(own, near, far, mixin).check(NOT_REQUIRED));
	}

	/** On a server nobody opens an accessor that is listed for the client. */
	@Test
	void anAccessorHasToBeListedForThisSide() {
		MixinFixture fixture = MixinFixture.of(source("@Mixin(Thing.class)\ninterface Base { @Accessor int getCount(); }"),
				source("@Mixin(Thing.class)\ninterface M extends Base { @Accessor(\"count\") int alsoCount(); }"));
		byte[] config = "{\"package\": \"mod\", \"mixins\": [\"M\"], \"client\": [\"Base\"]}".getBytes(StandardCharsets.UTF_8);
		assertClean(fixture.checker(true).check("mod.mixins.json", config, name -> null));
		assertBroken(fixture.checker(false).check("mod.mixins.json", config, name -> null), "mod/Base");
	}

	/** Nothing can be loaded from the package of any config. */
	@Test
	void thePackagesOfAllConfigsAreClosed() {
		MixinFixture fixture = MixinFixture.of("package other;\npublic interface Inside {}\n", source("@Mixin(Thing.class)\nabstract class M implements other.Inside {}"),
				source("@Mixin(Thing.class)\ninterface Base { @Accessor int getCount(); }"), source("@Mixin(Thing.class)\nabstract class User implements Base {}"));
		assertClean(fixture.check(NOT_REQUIRED));
		MixinChecker checker = fixture.checker(true);
		checker.expect("{\"package\": \"other\", \"mixins\": []}".getBytes(StandardCharsets.UTF_8));
		checker.expect("no config".getBytes(StandardCharsets.UTF_8));
		checker.expect(config("Base").getBytes(StandardCharsets.UTF_8));
		assertBroken(checker.check("mod.mixins.json", NOT_REQUIRED.getBytes(StandardCharsets.UTF_8), name -> null), "other/Inside");
		assertClean(checker.check("mod.mixins.json", config("User").getBytes(StandardCharsets.UTF_8), name -> null));
	}

	/** It logs what is wrong with the mixin, and the target loads without the interface. */
	@Test
	void whatMixinLeavesOutGivesNothing() {
		String gone = "package gone;\npublic interface Gone {}\n";
		String mixin = source("@Mixin(Thing.class)\nabstract class M implements gone.Gone { @Shadow private int renamed; }");
		assertWarning(MixinFixture.of(gone, mixin).check(NOT_REQUIRED), "gone/Gone");
		assertWarning(MixinFixture.of(gone, source("@Mixin(Named.class)\nabstract class M implements gone.Gone {}")).check(NOT_REQUIRED), "gone/Gone");
		assertBroken(MixinFixture.of(gone, mixin).check(config("M")), "gone/Gone");
		assertBroken(MixinFixture.of(gone, source("@Mixin(Thing.class)\nabstract class M implements gone.Gone { @Shadow private int count; }")).check(NOT_REQUIRED), "gone/Gone");
	}

	/** Mixin takes the prefix off only what the interface has, and leaves the whole mixin out otherwise. */
	@Test
	void aSoftInterfaceHasToHaveTheMethod() {
		String soft = "@Mixin(Thing.class)\n@Implements(@Interface(iface = other.Glows.class, prefix = \"soft$\"))\nabstract class M { public void added() {} %s }";
		String above = "package other;\npublic interface Above { void rise(int by); }\n";
		String glows = "package other;\npublic interface Glows extends Above { void glow(); }\n";
		assertClean(MixinFixture.of(above, glows, source(soft.formatted("public void soft$glow() {} public void soft$rise(int by) {}"))).check(config("M")));
		for (String wrong : List.of("public void soft$glowing() {}", "public void soft$glow(int by) {}", "private void soft$glow() {}")) {
			MixinChecker.Result result = MixinFixture.of(above, glows, source(soft.formatted(wrong))).check(config("M"));
			assertWarning(result, "Mixin leaves it out");
			assertEquals(Map.of("other/Glows", List.of(), "other/Above", List.of()), result.additions(), wrong);
		}
	}

	/** The JVM refuses the target, although each of the two classes is fine by itself. */
	@Test
	void whatAMixinAddsMustNotOverrideAFinalMethod() {
		String base = "package game;\npublic class Fixed extends Unrelated { public final int size() { return 1; } final void near() {} private void own() {} public static final void all() {} }\n";
		String below = "package game;\npublic class Below extends Fixed {}\n";
		String lowest = "package game;\npublic class Lowest extends Below {}\n";
		for (String into : List.of("Below", "Lowest")) {
			assertBroken(MixinFixture.of(base, below, lowest, source("@Mixin(" + into + ".class)\nabstract class M { public int size() { return 2; } }")).check(NOT_REQUIRED),
					"size()I");
			assertBroken(MixinFixture.of(base, below, lowest, source("@Mixin(" + into + ".class)\nabstract class M { void near() {} }")).check(NOT_REQUIRED), "near()V");
			assertClean(MixinFixture.of(base, below, lowest, source("@Mixin(" + into + ".class)\nabstract class M { private int size() { return 2; } public void own() {}"
					+ " public int size(int by) { return by; } @Shadow public void all() {} }").replace("@Shadow public void all() {}", "")).check(NOT_REQUIRED));
		}
		String elsewhere = "package other;\npublic class Away extends game.Fixed {}\n";
		assertClean(MixinFixture.of(base, elsewhere, source("@Mixin(other.Away.class)\nabstract class M { public void near() {} }")).check(NOT_REQUIRED));
		assertWarning(MixinFixture.of(base, below, source("@Mixin(Below.class)\nabstract class M { @Shadow private int gone; public int size() { return 2; } }")).check(NOT_REQUIRED),
				"size()I");
		assertClean(MixinFixture.of(source("@Mixin(Thing.class)\nabstract class M { public int size(int by) { return by; } }")).check(NOT_REQUIRED));
		assertEquals(List.of(THING), List.copyOf(MixinFixture.of(source("@Mixin(Thing.class)\nabstract class M {}")).check(NOT_REQUIRED).targets()));
	}
}
