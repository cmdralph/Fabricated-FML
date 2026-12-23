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
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

/** What the JVM and Mixin make of the interfaces and methods a mixin gives its target. */
class InterfaceChecksTest {
	private static final String NOT_REQUIRED = "{\"package\": \"mod\", \"mixins\": [\"M\"]}";

	@Test
	void anInterfaceThatLeadsBackToItsTargetIsACircle() {
		String glowing = "package other;\npublic interface Glowing extends game.Named {}\n";
		assertBroken(MixinFixture.of(glowing, source("@Mixin(Named.class)\ninterface M extends other.Glowing { default void more() {} }")).check(NOT_REQUIRED), "game/Named");
		assertBroken(MixinFixture.of(source("@Mixin(Named.class)\ninterface M extends Named { @Invoker(\"name\") String callName(); }")).check(NOT_REQUIRED), "game/Named");
		assertClean(MixinFixture.of(glowing, source("@Mixin(Thing.class)\nabstract class M implements other.Glowing {}")).check(NOT_REQUIRED));
	}

	/** Its own target is no interface to Mixin that it would have to add. */
	@Test
	void aMixinMayExtendTheInterfaceItGoesInto() {
		MixinFixture fixture = MixinFixture.of("package other;\npublic interface Far {}\n",
				source("@Mixin(Named.class)\ninterface M extends Named, other.Far { default void more() { name(); } }"));
		for (String config : List.of(NOT_REQUIRED, config("M"))) {
			MixinChecker.Result result = fixture.check(config);
			assertClean(result);
			assertEquals(Map.of("game/Named", List.of("other/Far", "more()V")), result.additions());
		}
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

	/** Mixin doesn't take it, so its package is like any other, and what it lists is no mixin. */
	@Test
	void aConfigForANewerMixinClosesNoPackage() {
		MixinFixture fixture = MixinFixture.of("package other;\npublic interface Inside {}\n", source("@Mixin(Thing.class)\nabstract class M implements other.Inside {}"),
				source("@Mixin(Thing.class)\ninterface Base { @Accessor int getCount(); }"), source("@Mixin(Thing.class)\nabstract class User implements Base {}"));
		MixinChecker checker = fixture.checker(true);
		for (String newer : List.of("{\"package\": \"other\", \"minVersion\": \"0.9\"}", "{\"package\": \"mod\", \"minVersion\": \"0.9\", \"mixins\": [\"Base\"]}")) {
			checker.expect(newer.getBytes(StandardCharsets.UTF_8));
			assertWarning(checker.check("newer.mixins.json", newer.getBytes(StandardCharsets.UTF_8), name -> null), "needs Mixin 0.9");
		}
		assertClean(checker.check("mod.mixins.json", config("M").getBytes(StandardCharsets.UTF_8), name -> null));
		assertBroken(checker.check("mod.mixins.json", config("User").getBytes(StandardCharsets.UTF_8), name -> null), "mod/Base");
	}

	/** It logs what is wrong with the mixin, and the target loads without the interface. */
	@Test
	void whatMixinLeavesOutGivesNothing() {
		String gone = "package gone;\npublic interface Gone {}\n";
		String mixin = source("@Mixin(Thing.class)\nabstract class M implements gone.Gone { @Shadow private int renamed; }");
		assertWarning(MixinFixture.of(gone, mixin).check(NOT_REQUIRED), "gone/Gone");
		assertWarning(MixinFixture.of(gone, source("@Mixin(Named.class)\nabstract class M implements gone.Gone {}")).check(NOT_REQUIRED), "targets an interface");
		assertBroken(MixinFixture.of(gone, mixin).check(config("M")), "gone/Gone");
		assertBroken(MixinFixture.of(gone, source("@Mixin(Thing.class)\nabstract class M implements gone.Gone { @Shadow private int count; }")).check(NOT_REQUIRED), "gone/Gone");
		// Another mod may add the field.
		assertBroken(MixinFixture.of(gone, source("@Mixin(Thing.class)\nabstract class M implements gone.Gone { @Shadow private int other$renamed; }")).check(NOT_REQUIRED), "gone/Gone");
	}

	/** Neither what the target lacks is known, nor what the interface has. */
	@Test
	void whatIsTooLargeToLookIntoIsNoFault() {
		String large = IntStream.range(0, 20).mapToObj(i -> "String TEXT" + i + " = \"" + i + "x".repeat(60_000) + "\";\n").collect(Collectors.joining());
		String target = "package game;\npublic class Large { public static final " + large.replace(";\n", ";\npublic static final ").strip() + " int END = 0; }\n";
		assertWarning(MixinFixture.of(target, source("@Mixin(Large.class)\nabstract class M { @Shadow private int renamed; }")).check(config("M")), "too large");
		assertClean(MixinFixture.of("package other;\npublic interface Large { " + large + " void glow(); }\n",
				source("@Mixin(Thing.class)\n@Implements(@Interface(iface = other.Large.class, prefix = \"soft$\"))\nabstract class M { public void soft$glow() {} }")).check(config("M")));
	}

	/** One that doesn't fit is seen before anything is applied. */
	@Test
	void oneTargetThatDoesNotFitTakesTheMixinOutForAll() {
		String gone = "package gone;\npublic interface Gone {}\n";
		MixinFixture kind = MixinFixture.of(gone, source("@Mixin({Thing.class, Named.class})\nabstract class M implements gone.Gone {}"));
		assertWarning(kind.check(NOT_REQUIRED), "targets an interface");
		assertEquals(Map.of(), kind.check(NOT_REQUIRED).additions());
		assertBroken(kind.check(config("M")), "targets an interface");
		String away = "package game;\npublic class Away extends Unrelated {}\n";
		MixinFixture above = MixinFixture.of(gone, away, source("@Mixin({Away.class, Thing.class})\nabstract class M extends Unrelated implements gone.Gone {}"));
		for (String config : List.of(NOT_REQUIRED, config("M"))) {
			assertWarning(above.check(config), "superclass game/Unrelated");
			assertEquals(Map.of(), above.check(config).additions());
		}
	}

	/** Then the target has the interface already, and keeps it. */
	@Test
	void whatFailsHalfwayLeavesTheInterface() {
		String gone = "package gone;\npublic interface Gone {}\n";
		String mixin = "@Mixin(Thing.class)\nabstract class M implements gone.Gone { %s }";
		for (String wrong : List.of("@Inject(method = \"tick()V\", at = @At(\"HEAD\")) private void onTick(int by, CallbackInfo info) {}",
				"@Redirect(method = \"gone\", at = @At(\"HEAD\"), require = 1) private void onTick() {}", "@Accessor(\"renamed\") abstract int getRenamed();",
				"public static void open() {}", "public int size() { return 1; }")) {
			assertBroken(MixinFixture.of(gone, source(mixin.formatted(wrong)))
					.check("{\"package\": \"mod\", \"mixins\": [\"M\"], \"overwrites\": {\"requireAnnotations\": true}}"), "gone/Gone");
		}
		for (String wrong : List.of("@Overwrite public int renamed() { return 1; }", "static int open;", "@Accessor(\"count\") int getCount() { return 1; }")) {
			assertWarning(MixinFixture.of(gone, source(mixin.formatted(wrong))).check(NOT_REQUIRED), "gone/Gone");
		}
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

	@Test
	void aSoftInterfacesPrefixHasToEndInADollar() {
		String gone = "package gone;\npublic interface Gone {}\n";
		for (String prefix : List.of("", "$", "soft")) {
			String mixin = "@Mixin(Thing.class)\n@Implements(@Interface(iface = gone.Gone.class, prefix = \"" + prefix + "\"))\nabstract class M { %s }";
			for (String members : List.of("", "public void added() {}")) {
				MixinChecker.Result result = MixinFixture.of(gone, source(mixin.formatted(members))).check(config("M"));
				assertWarning(result, "the prefix");
				assertEquals(Map.of(), result.additions());
			}
		}
	}

	/** Mixin looks at the names of handlers only when it applies the mixin, and that isn't forgiven. */
	@Test
	void aHandlerMustNotLookLikeAMethodOfASoftInterface() {
		String glows = "package other;\npublic interface Glows { void glow(); }\n";
		String soft = "@Mixin(Thing.class)\n@Implements(@Interface(iface = other.Glows.class, prefix = \"soft$\"))\nabstract class M { public void soft$glow() {} %s }";
		String handler = "@Inject(method = \"tick()V\", at = @At(\"HEAD\")) private void soft$onTick(CallbackInfo info) {}";
		MixinFixture fixture = MixinFixture.of(glows, source(soft.formatted(handler)));
		assertBroken(fixture.check(config("M")), "no method onTick(");
		assertWarning(fixture.check(NOT_REQUIRED), "no method onTick(");
		assertWarning(MixinFixture.of(glows, source(soft.formatted(handler + " @Unique private void soft$other() {}"))).check(config("M")), "Mixin leaves it out");
		assertClean(MixinFixture.of(glows, source(soft.formatted(handler.replace("soft$", "mod$")))).check(config("M")));
	}

	/** The JVM refuses the target, although each of the two classes is fine by itself. */
	@Test
	void whatAMixinAddsMustNotOverrideAFinalMethod() {
		String base = "package game;\npublic class Fixed extends Unrelated { public final int size() { return 1; } final void near() {} private final void own() {} public static final void all() {} }\n";
		String below = "package game;\npublic class Below extends Fixed {}\n";
		String lowest = "package game;\npublic class Lowest extends Below {}\n";
		for (String into : List.of("Below", "Lowest")) {
			assertBroken(MixinFixture.of(base, below, lowest, source("@Mixin(" + into + ".class)\nabstract class M { public int size() { return 2; } }")).check(NOT_REQUIRED),
					"size()I");
			assertBroken(MixinFixture.of(base, below, lowest, source("@Mixin(" + into + ".class)\nabstract class M { void near() {} }")).check(NOT_REQUIRED), "near()V");
			assertClean(MixinFixture.of(base, below, lowest, source("@Mixin(" + into + ".class)\nabstract class M { private int size() { return 2; } public void own() {}"
					+ " public int size(int by) { return by; } public void all() {} }")).check(NOT_REQUIRED));
			assertWarning(MixinFixture.of(base, below, lowest, source("@Mixin(" + into + ".class)\nabstract class M { @Dynamic @Shadow public abstract int size(); }")).check(config("M")),
					"@Shadow method size()I");
		}
		String elsewhere = "package other;\npublic class Away extends game.Fixed {}\n";
		assertClean(MixinFixture.of(base, elsewhere, source("@Mixin(other.Away.class)\nabstract class M { public void near() {} }")).check(NOT_REQUIRED));
		assertWarning(MixinFixture.of(base, below, source("@Mixin(Below.class)\nabstract class M { @Shadow private int gone; public int size() { return 2; } }")).check(NOT_REQUIRED),
				"size()I");
		assertClean(MixinFixture.of(source("@Mixin(Thing.class)\nabstract class M { public int size(int by) { return by; } }")).check(NOT_REQUIRED));
		assertEquals(List.of(THING), List.copyOf(MixinFixture.of(source("@Mixin(Thing.class)\nabstract class M {}")).check(NOT_REQUIRED).targets()));
	}

	/** With the mixin's method in its place, the superclass's is no longer final. */
	@Test
	void aMethodThatAMixinReplacesIsNoLongerFinal() {
		String base = "package game;\npublic class Fixed { public final int size() { return 1; } }\n";
		String below = "package game;\npublic class Below extends Fixed {}\n";
		String user = source("@Mixin(Below.class)\nabstract class User { public int size() { return 3; } }");
		for (String mixin : List.of("@Overwrite public int size() { return 2; }", "public int size() { return 2; }")) {
			assertClean(MixinFixture.of(base, below, user, source("@Mixin(Fixed.class)\nabstract class M { " + mixin + " }")).checkInGame(config("M", "User")));
		}
		for (String mixin : List.of("@Overwrite public final int size() { return 2; }", "public int size(int by) { return 2; }")) {
			assertBroken(MixinFixture.of(base, below, user, source("@Mixin(Fixed.class)\nabstract class M { " + mixin + " }")).checkInGame(config("M", "User")), "size()I");
		}
	}

	/** One that isn't there is not put there by {@code @Overwrite}. */
	@Test
	void anOverwriteAddsNothing() {
		MixinFixture fixture = MixinFixture.of(source("@Mixin(Thing.class)\nabstract class M { @Overwrite public int renamed() { return 2; } }"),
				source("@Mixin(Thing.class)\nabstract class User { @Shadow public abstract int renamed(); }"));
		assertBroken(fixture.checkInGame(config("User", "M")), "@Shadow method renamed()I");
	}
}
