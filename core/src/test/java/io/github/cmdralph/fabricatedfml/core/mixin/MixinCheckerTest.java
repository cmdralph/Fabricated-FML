package io.github.cmdralph.fabricatedfml.core.mixin;

import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.THING;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertBroken;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertClean;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertWarning;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.config;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.source;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.thingMixin;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Configs, the lists of mixins, their targets and hierarchy, and input made to break the checker. */
class MixinCheckerTest {
	private static final String MISSING_FIELD = thingMixin("@Shadow private int missing;");

	private static MixinChecker.Result unchecked(String config) {
		ClassIndex world = new ClassIndex(ClassBytesSource.EMPTY);
		byte[] json = config == null ? null : config.getBytes(StandardCharsets.UTF_8);
		return new MixinChecker(world, ClassBytesSource.EMPTY, name -> false, true).check("mod.mixins.json", json, name -> null);
	}

	@Test
	void reportsNothingForAMixinThatFitsAndSaysWhatItTargets() {
		MixinChecker.Result result = MixinFixture.run("@Shadow private int count;");
		assertClean(result);
		assertEquals(Set.of(THING), result.targets());
		assertEquals(Map.of(THING, List.of()), result.additions());
	}

	@Test
	void aMissingConfigIsBroken() {
		assertBroken(unchecked(null), "not in the jar");
	}

	@Test
	void aConfigThatIsNotJsonOrHasValuesOfTheWrongKindIsBroken() {
		assertBroken(unchecked("{\"mixins\": ["), "can't be read");
		assertBroken(unchecked("[]"), "can't be read");
		assertBroken(unchecked("{\"mixins\": \"M\"}"), "can't be read");
		assertBroken(unchecked("{\"mixins\": [1]}"), "can't be read");
		assertBroken(unchecked("{\"injectors\": {\"defaultRequire\": \"one\"}}"), "can't be read");
	}

	@Test
	void anEmptyConfigIsFine() {
		assertClean(unchecked("{}"));
		assertClean(unchecked("\uFEFF// comment\n{\"required\": true, \"package\": \"mod\",}"));
	}

	@Test
	void hugeAndDeeplyNestedConfigsAreProblemsNotCrashes() {
		assertBroken(unchecked("{\"a\":" + "[".repeat(100_000)), "can't be read");
		assertBroken(unchecked("{\"a\": \"" + "x".repeat(2_000_000) + "\"}"), "can't be read");
	}

	@Test
	void aMissingMixinClassIsFatalOnlyInARequiredConfig() {
		assertBroken(unchecked("{\"required\": true, \"package\": \"mod\", \"mixins\": [\"Gone\"]}"), "not in the jar");
		assertWarning(unchecked("{\"package\": \"mod\", \"mixins\": [\"Gone\"]}"), "not in the jar");
		assertWarning(unchecked("{\"required\": false, \"package\": \"mod\", \"mixins\": [\"Gone\"]}"), "not in the jar");
	}

	@Test
	void countsTheMixinsOfTheSideAskedFor() {
		String config = "{\"required\": true, \"package\": \"mod\", \"client\": [\"ClientGone\"], \"server\": [\"ServerGone\"]}";
		MixinFixture fixture = MixinFixture.of(MISSING_FIELD);
		for (boolean client : new boolean[] {true, false}) {
			List<MixinProblem> problems = fixture.checker(client)
					.check("mod.mixins.json", config.getBytes(StandardCharsets.UTF_8), name -> null).problems();
			assertEquals(1, problems.size(), problems.toString());
			assertEquals(client ? "mod/ClientGone" : "mod/ServerGone", problems.get(0).mixin());
		}
	}

	@Test
	void aConfigWithoutAPackageLoadsNoMixins() {
		assertWarning(unchecked("{\"required\": true, \"mixins\": [\"mod.M\"]}"), "no package");
	}

	@Test
	void aConfigNeedingANewerMixinIsFatalOnlyWhereRequired() {
		MixinFixture fixture = MixinFixture.of(MISSING_FIELD);
		assertBroken(fixture.check("{\"required\": true, \"minVersion\": \"0.9\"}"), "needs Mixin 0.9");
		assertWarning(fixture.check("{\"minVersion\": \"1.0.0\"}"), "needs Mixin");
		assertClean(fixture.check("{\"required\": true, \"minVersion\": \"0.8.7\"}"));
		assertClean(fixture.check("{\"required\": true, \"minVersion\": \"0.8\"}"));
	}

	@Test
	void readsNumbersBooleansAndStringsAsGsonDoes() {
		MixinFixture fixture = MixinFixture.of(MISSING_FIELD);
		assertClean(fixture.check("{\"required\": true, \"minVersion\": 0.8}"));
		assertBroken(fixture.check("{\"required\": true, \"minVersion\": 0.9}"), "needs Mixin 0.9");
		String gone = MixinFixture.thingMixin("@Inject(method = \"gone\", at = @At(\"HEAD\")) private void on(CallbackInfo info) {}");
		String config = "{\"required\": \"TRUE\", \"package\": \"mod\", \"mixins\": [\"M\"], "
				+ "\"injectors\": {\"defaultRequire\": %s}}";
		for (String one : new String[] {"1", "\"1\"", "\"1.0\"", "1e0"}) {
			assertBroken(MixinFixture.of(gone).check(config.formatted(one)), "finds no method gone");
		}
		assertClean(unchecked("{\"package\": 1, \"refmap\": false, \"plugin\": null, \"required\": \"yes\"}"));
	}

	@Test
	void aConfigGsonWouldThrowOnCannotBeRead() {
		for (String require : new String[] {"1.5", "\"1.5\"", "2147483648", "\"2147483648\"", "\"\"", "true", "[1]"}) {
			assertBroken(unchecked("{\"injectors\": {\"defaultRequire\": " + require + "}}"), "can't be read");
		}
		assertBroken(unchecked("{\"required\": 1}"), "can't be read");
		assertBroken(unchecked("{\"minVersion\": []}"), "can't be read");
		assertBroken(unchecked("{\"package\": {}}"), "can't be read");
	}

	@Test
	void takesSettingsFromTheParentConfig() {
		MixinFixture fixture = MixinFixture.of(MISSING_FIELD);
		String child = "{\"package\": \"mod\", \"mixins\": [\"M\"], \"parent\": \"base.mixins.json\"}";
		assertBroken(fixture.check(child, Map.of("base.mixins.json", "{\"required\": true}")), "@Shadow field missing");
		assertWarning(fixture.check(child, Map.of("base.mixins.json", "{}")), "@Shadow field missing");
		assertWarning(fixture.check(child), "parent config base.mixins.json is not in the jar");
		assertWarning(fixture.check(child, Map.of("base.mixins.json", "{")), "can't be read");
		assertBroken(fixture.check("{\"parent\": \"mod.mixins.json\"}"), "its parent");
	}

	@Test
	void nothingOfAConfigWithAPluginIsCertain() {
		MixinFixture fixture = MixinFixture.of(MISSING_FIELD);
		String config = "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M\", \"Gone\"], \"plugin\": \"mod.Plugin\"}";
		MixinChecker.Result result = fixture.check(config);
		assertWarning(result, "plugin may skip");
		assertEquals(2, result.problems().size(), result.problems().toString());
	}

	@Test
	void aListedClassWithoutMixinAnnotationOrTargetIsRefused() {
		MixinFixture fixture = MixinFixture.of(source("class Plain {}"), source("@Mixin\nclass Aimless {}"));
		assertBroken(fixture.check(config("Plain")), "no @Mixin annotation");
		assertBroken(fixture.check(config("Aimless")), "names no target");
	}

	@Test
	void aCorruptMixinClassIsAProblem() {
		byte[] config = config("M").getBytes(StandardCharsets.UTF_8);
		ClassIndex world = new ClassIndex(ClassBytesSource.EMPTY);
		for (byte[] data : new byte[][] {{1, 2, 3}, TestJars.classWithAnOversizedAttribute("mod/M"), TestJars.emptyClass("mod/Other",
				"java/lang/Object")}) {
			MixinChecker checker = new MixinChecker(world, name -> data, name -> false, true);
			assertBroken(checker.check("mod.mixins.json", config, name -> null), "corrupt");
		}
	}

	@Test
	void aMissingTargetStopsMixinOnlyFromItsStrictLevelOnAndIsSilentForPseudo() {
		MixinFixture fixture = MixinFixture.of(source("@Mixin(targets = \"game.Gone\")\nclass M {}"),
				source("@Pseudo\n@Mixin(targets = \"game.Gone\")\nclass P {}"));
		MixinChecker.Result required = fixture.check(config("M"));
		assertWarning(required, "no class game/Gone");
		assertEquals(Set.of("game/Gone"), required.targets());
		assertWarning(fixture.check("{\"package\": \"mod\", \"mixins\": [\"M\"]}"), "no class game/Gone");
		assertClean(fixture.check(config("P")));
		// From 0.17.4 on Mixin stops on it, unless the config is not required.
		for (boolean isRequired : new boolean[] {true, false}) {
			byte[] json = (isRequired ? config("M") : "{\"package\": \"mod\", \"mixins\": [\"M\"]}").getBytes(StandardCharsets.UTF_8);
			MixinChecker.Result strict = fixture.checker(true).check("mod.mixins.json", json, name -> null, true);
			if (isRequired) assertBroken(strict, "no class game/Gone");
			else assertWarning(strict, "no class game/Gone");
		}
	}

	@Test
	void readsTargetsGivenByNameAndThroughTheRefmap() {
		MixinFixture fixture = MixinFixture.of(source("""
				@Mixin(targets = "game.Thing")
				abstract class M {
					@Shadow private int missing;
				}
				"""), source("""
				@Mixin(targets = "game.Alias")
				abstract class R {
					@Shadow private int count;
				}
				"""));
		assertBroken(fixture.check(config("M")), "not in game/Thing");
		String withRefmap = "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"R\"], \"refmap\": \"r.json\"}";
		assertClean(fixture.check(withRefmap, Map.of("r.json", "{\"mappings\": {\"mod/R\": {\"game.Alias\": \"game/Thing\"}}}")));
		assertWarning(fixture.check(withRefmap), "refmap r.json is not in the jar");
		assertWarning(fixture.check(withRefmap, Map.of("r.json", "[")), "refmap r.json can't be read");
	}

	@Test
	void aMixinsSuperclassMustBeAboveItsTarget() {
		MixinFixture fixture = MixinFixture.of(source("@Mixin(Thing.class)\nabstract class M extends Base {}"),
				source("@Mixin(Thing.class)\nabstract class Wrong extends Unrelated {}"),
				source("@Mixin(Thing.class)\nabstract class Itself extends Thing {}"),
				source("@Mixin(Base.class)\nclass BaseMixin {}"),
				source("@Mixin(Thing.class)\nabstract class OverMixin extends BaseMixin {}"));
		assertClean(fixture.check(config("M")));
		assertBroken(fixture.check(config("Wrong")), "superclass game/Unrelated");
		assertBroken(fixture.check(config("Itself")), "superclass game/Thing");
		assertClean(fixture.check(config("BaseMixin", "OverMixin")));
	}

	@Test
	void interfaceMixinsGoIntoInterfacesAndClassMixinsIntoClasses() {
		MixinFixture fixture = MixinFixture.of(source("@Mixin(Thing.class)\ninterface IntoClass { default void extra() {} }"),
				source("@Mixin(Named.class)\nclass IntoInterface {}"),
				source("@Mixin(Named.class)\ninterface Both { default void extra() {} }"),
				source("@Mixin(Thing.class)\ninterface Getter { @Accessor int getCount(); }"));
		assertBroken(fixture.check(config("IntoClass")), "interface mixin targets a class");
		assertBroken(fixture.check(config("IntoInterface")), "class mixin targets an interface");
		assertClean(fixture.check(config("Both")));
		assertClean(fixture.check(config("Getter")));
	}

	@Test
	void reportsWhatMixinsAddToTheirTargets() {
		MixinFixture fixture = MixinFixture.of("""
				package mod;
				public interface Extra {
					void extra();
					int soft();
				}
				""", source("""
				@Mixin(Thing.class)
				@Implements(@Interface(iface = Runnable.class, prefix = "soft$"))
				abstract class M implements Extra {
					@Unique private int added;
					@Unique private M next;
					@Shadow private int count;
					@Shadow public abstract void log(String message);
					@Override public void extra() {}
					@Override public int soft() { return added; }
					public void soft$run() {}
					@Unique private static M of(M other) { return other; }
					@Inject(method = "tick()V", at = @At("HEAD")) private void onTick(CallbackInfo info) {}
					@Overwrite public int size() { return 0; }
				}
				"""), source("@Mixin(Thing.class)\ninterface Getter { @Accessor int getCount(); @Invoker void callHelper(int amount); }"));
		MixinChecker.Result result = fixture.check(config("M", "Getter"));
		assertClean(result);
		List<String> added = result.additions().get(THING);
		assertEquals(Set.of("mod/Extra", "java/lang/Runnable", "added:I", "next:Lgame/Thing;", "extra()V", "soft()I", "run()V",
				"of(Lgame/Thing;)Lgame/Thing;", "mod/Getter", "getCount()I", "callHelper(I)V"), Set.copyOf(added), added.toString());
	}

	/** The JVM refuses the target then, whatever the config says of the mixin. */
	@Test
	void anInterfaceThatIsNotThereKeepsTheTargetFromLoading() {
		String gone = "package other;\npublic interface Gone {}\n";
		MixinFixture hard = MixinFixture.of(gone, source("@Mixin(Thing.class)\nabstract class M implements other.Gone {}"));
		assertBroken(hard.check("{\"package\": \"mod\", \"mixins\": [\"M\"]}"), "other/Gone");
		MixinFixture soft = MixinFixture.of(gone, source("@Mixin(Thing.class)\n@Implements(@Interface(iface = other.Gone.class, prefix = \"soft$\"))\nabstract class M {}"));
		assertBroken(soft.check(config("M")), "other/Gone");
		assertWarning(hard.check("{\"package\": \"mod\", \"mixins\": [\"M\"], \"plugin\": \"mod.Plugin\"}"), "other/Gone");
	}

	@Test
	void aWorldWhoseSuperclassesGoInCirclesEnds() {
		MixinFixture fixture = MixinFixture.of(source("@Mixin(targets = \"game.Loop\")\nabstract class M extends Unrelated {}"));
		byte[] loop = TestJars.emptyClass("game/Loop", "game/Loop2");
		byte[] back = TestJars.emptyClass("game/Loop2", "game/Loop");
		ClassIndex world = new ClassIndex(name -> name.equals("game/Loop") ? loop : name.equals("game/Loop2") ? back : null);
		MixinChecker checker = new MixinChecker(world, name -> fixture.bytes(name), name -> false, true);
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertBroken(
				checker.check("mod.mixins.json", config("M").getBytes(StandardCharsets.UTF_8), name -> null), "superclass"));
	}

	@Test
	void aConfigListingAVeryLargeNumberOfMixinsIsCutShort() {
		StringBuilder names = new StringBuilder("\"m0\"");
		for (int i = 1; i < 20_000; i++) names.append(",\"m").append(i).append('"');
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
			MixinChecker.Result result = unchecked("{\"required\": true, \"package\": \"mod\", \"mixins\": [" + names + "]}");
			assertTrue(result.problems().size() <= 1_000, "problems: " + result.problems().size());
			assertBroken(result, "not in the jar");
		});
	}

	/** A config that Mixin refuses adds nothing, so no mod may count on what it holds. */
	@Test
	void aRefusedConfigAddsNothing() {
		MixinFixture fixture = MixinFixture.of(thingMixin("public void added() { }"));
		for (String more : List.of("\"minVersion\": \"99.0\"", "\"parent\": \"mod.mixins.json\"")) {
			byte[] json = ("{\"package\": \"mod\", \"mixins\": [\"M\"], " + more + "}").getBytes(StandardCharsets.UTF_8);
			assertEquals(Map.of(), fixture.checker(true).additions("mod.mixins.json", json, name -> null), more);
		}
		byte[] fine = "{\"package\": \"mod\", \"mixins\": [\"M\"]}".getBytes(StandardCharsets.UTF_8);
		assertEquals(Set.of(THING), fixture.checker(true).additions("mod.mixins.json", fine, name -> null).keySet());
	}
}
