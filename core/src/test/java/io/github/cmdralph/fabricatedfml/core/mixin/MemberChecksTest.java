package io.github.cmdralph.fabricatedfml.core.mixin;

import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertBroken;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertClean;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.assertWarning;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.config;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.run;
import static io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture.source;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** Shadows, overwrites, the members a mixin merges, accessors and invokers. */
class MemberChecksTest {
	@Test
	void aShadowFieldMustBeTheTargetsOwnWithTheSameType() {
		assertClean(run("@Shadow private int count; @Shadow private static int total; @Shadow @Final private String label;"));
		assertBroken(run("@Shadow private long count;"), "@Shadow field count:J");
		assertBroken(run("@Shadow protected int inherited;"), "@Shadow field inherited:I");
	}

	@Test
	void finalOnAShadowDecidesNothing() {
		assertClean(run("@Shadow @Final private int count;"));
		assertClean(run("@Shadow private String label;"));
	}

	@Test
	void aShadowFieldIsFoundByAnAlias() {
		assertClean(run("@Shadow(aliases = \"count\") private int field_1;"));
		assertBroken(run("@Shadow(aliases = \"other\") private int field_1;"), "@Shadow field field_1");
	}

	@Test
	void aShadowMustBeStaticAsTheTargetsMemberIs() {
		assertBroken(run("@Shadow private int total;"), "being static");
		assertBroken(run("@Shadow private static int count;"), "being static");
		assertBroken(run("@Shadow private static void tick() {}"), "being static");
		assertClean(run("@Shadow public static String describe(int code) { return null; }"));
	}

	@Test
	void aShadowFieldIsNotAlsoUnique() {
		assertBroken(run("@Shadow @Unique private int count;"), "also @Unique");
	}

	@Test
	void aShadowMethodMustBeDeclaredByTheTarget() {
		assertClean(run("@Shadow private void helper(int amount) {}"));
		assertBroken(run("@Shadow private void helper(long amount) {}"), "@Shadow method helper(J)V");
		assertBroken(run("@Shadow protected void reset() {}"), "not declared in game/Thing");
	}

	@Test
	void aShadowMethodLosesItsPrefix() {
		assertClean(run("@Shadow private void shadow$helper(int amount) {}"));
		assertClean(run("@Shadow(prefix = \"thing$\") private void thing$helper(int amount) {}"));
		assertBroken(run("@Shadow(prefix = \"thing$\") private void thing$gone(int amount) {}"), "gone(I)V");
	}

	@Test
	void aMissingMemberAnotherMixinMayAddIsNotCertain() {
		assertWarning(run("@Shadow private int other$value;"), "suggests another mixin");
		assertWarning(run("@Shadow @Dynamic private int added;"), "@Dynamic");
		MixinFixture fixture = MixinFixture.of(source("@Mixin(Thing.class)\nclass Adds { @Unique public int added; }"),
				source("@Mixin(Thing.class)\nabstract class Uses { @Shadow public int added; }"));
		assertWarning(fixture.check(config("Adds", "Uses")), "another of the mod's mixins adds it");
		assertBroken(fixture.check(config("Uses")), "@Shadow field added");
	}

	@Test
	void anOptionalConfigOnlyWarnsAboutAMissingShadow() {
		MixinFixture fixture = MixinFixture.of(MixinFixture.thingMixin("@Shadow private int missing;"));
		assertWarning(fixture.check("{\"package\": \"mod\", \"mixins\": [\"M\"]}"), "@Shadow field missing");
	}

	@Test
	void aShadowSeesWhatTheWorldsAdditionsAndTweaksGiveItsTarget() {
		MixinFixture fixture = MixinFixture.of(MixinFixture.thingMixin("@Shadow private static int extra;"));
		ClassIndex world = new ClassIndex(fixture::bytes, new ClassTweaks(), Map.of(MixinFixture.THING, List.of("extra:I")));
		MixinChecker checker = new MixinChecker(world, fixture::bytes, name -> false, true);
		// Whether another mod's addition is static isn't known.
		assertWarning(checker.check("mod.mixins.json", config("M").getBytes(StandardCharsets.UTF_8), name -> null),
				"a mixin adds that member");
	}

	@Test
	void whatTheModsOwnMixinsAddedToTheWorldDoesNotCountAgainstThem() {
		MixinFixture fixture = MixinFixture.of(MixinFixture.thingMixin("private static int cache; public void extra() {}"));
		ClassIndex world = new ClassIndex(fixture::bytes, new ClassTweaks(),
				Map.of(MixinFixture.THING, List.of("cache:I", "extra()V")));
		String config = "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M\"], "
				+ "\"overwrites\": {\"requireAnnotations\": true}}";
		assertClean(new MixinChecker(world, fixture::bytes, name -> false, true)
				.check("mod.mixins.json", config.getBytes(StandardCharsets.UTF_8), name -> null));
	}

	@Test
	void anOverwriteNeedsTheMethodItReplaces() {
		assertClean(run("@Overwrite public int size() { return 0; }"));
		assertClean(run("@Overwrite(aliases = \"size\") public int method_1() { return 0; }"));
		assertBroken(run("@Overwrite public long size() { return 0; }"), "@Overwrite method size()J");
		assertBroken(run("@Overwrite public static int size() { return 0; }"), "being static");
		assertBroken(run("@Overwrite @Intrinsic public int size() { return 0; }"), "@Intrinsic");
	}

	@Test
	void aMergedStaticMemberMustBePrivate() {
		assertClean(run("private static int cache; private static void helperOfMine() {}"));
		assertBroken(run("public static void helperOfMine() {}"), "static method helperOfMine is not private");
		assertBroken(run("static int cache;"), "static field cache is not private");
	}

	@Test
	void aMergedFieldAgreesWithTheTargetsOnBeingStatic() {
		assertClean(run("private int count;"));
		assertBroken(run("private static int count;"), "differs from the target's in being static");
		assertClean(run("@Unique private static int count;"));
	}

	@Test
	void anUnannotatedOverwriteIsFatalOnlyWhereTheConfigRequiresAnnotations() {
		MixinFixture fixture = MixinFixture.of(MixinFixture.thingMixin("public int size() { return 0; }"));
		assertClean(fixture.check(config("M")));
		assertBroken(fixture.check("{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M\"], "
				+ "\"overwrites\": {\"requireAnnotations\": true}}"), "without @Overwrite");
	}

	private static MixinChecker.Result accessor(String members) {
		return MixinFixture.of(source("@Mixin(Thing.class)\ninterface A {\n" + members + "\n}")).check(config("A"));
	}

	@Test
	void anAccessorNamesItsFieldByItsOwnNameOrItsValue() {
		assertClean(accessor("@Accessor int getCount(); @Accessor void setCount(int value); @Accessor String getLabel();"));
		assertClean(accessor("@Accessor(\"count\") int mod$amount(); @Accessor static int getTotal() { return 0; }"));
		assertClean(accessor("@Accessor int getCOUNT();"));
		assertBroken(accessor("@Accessor int getMissing();"), "finds no field missing:I");
		assertBroken(accessor("@Accessor long getCount();"), "finds no field count:J");
		assertBroken(accessor("@Accessor(\"gone\") int mod$amount();"), "finds no field gone:I");
		assertBroken(accessor("@Accessor int amount();"), "names no member");
	}

	@Test
	void anAccessorOfTheWrongShapeIsRefused() {
		assertBroken(accessor("@Accessor int getCount(int value);"), "getter that takes arguments");
		assertBroken(accessor("@Accessor void setCount();"), "setter that doesn't take exactly one");
		assertBroken(accessor("@Accessor static int getCount() { return 0; }"), "is static but the field count is not");
		assertBroken(accessor("@Accessor(\"count\") default int count() { return 0; }"), "is not abstract");
		MixinFixture two = MixinFixture.of(source(
				"@Mixin({Thing.class, Unrelated.class})\ninterface A { @Accessor static int getTotal() { return 0; } }"));
		assertBroken(two.check(config("A")), "several targets");
	}

	@Test
	void anInvokerNeedsItsMethodOrConstructor() {
		assertClean(accessor("@Invoker void callHelper(int amount); @Invoker(\"size\") int mod$size();"));
		assertClean(accessor("@Invoker static String invokeDescribe(int code) { return null; }"));
		assertClean(accessor("@Invoker static Thing newThing() { return null; }"));
		assertClean(accessor("@Invoker(\"<init>\") static Thing make() { return null; }"));
		assertBroken(accessor("@Invoker void callHelper(long amount);"), "finds no method helper(J)V");
		assertBroken(accessor("@Invoker static Thing newThing(int value) { return null; }"), "no constructor <init>(I)V");
		assertBroken(accessor("@Invoker(\"<init>\") Thing make();"), "not static");
		assertBroken(accessor("@Invoker static int invokeSize() { return 0; }"), "is static but the method size is not");
		assertWarning(accessor("@Invoker void callOther$method();"), "suggests another mixin");
	}
}
