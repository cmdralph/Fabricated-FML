package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import io.github.cmdralph.fabricatedfml.core.names.Selectors.Kind;

class SelectorsTest {
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Living game/class_1
			c game/Tag game/class_2
			c game/ListTag game/class_3
			c game/Side game/class_4
			c game/Side$Kind game/class_4$class_5
			m m_1_ method_1
			m m_2_ method_2
			m m_5_ method_5
			m f_1_ field_1
			o game/ListTag add (ILgame/Tag;)V method_30
			o game/ListTag m_5_ (Lgame/Side;)V method_50
			o game/Side UP field_7
			""");
	/** A mixin of {@code game/ListTag}, one of {@code game/Side}, and one of a class of another mod. */
	private static final Names.Supertypes TYPES = type -> switch (type) {
		case "mod/ListMixin" -> List.of("game/ListTag");
		case "mod/SideMixin" -> List.of("game/Side");
		default -> List.<String>of();
	};
	private static final Selectors SELECTORS = new Selectors(NAMES, TYPES);

	private record Case(String written, Kind kind, String self, String renamed) {
	}

	private static Case of(String written, String renamed) {
		return new Case(written, Kind.EITHER, "mod/Mixin", renamed);
	}

	private static void check(Case... cases) {
		assertAll(Stream.of(cases).map(one -> (Executable) () -> assertEquals(one.renamed(),
				SELECTORS.rename(one.written(), one.kind(), one.self(), null), one.written())));
	}

	@Test
	void membersAreRenamedWithTheirOwnersAndDescriptors() {
		check(of("m_1_", "method_1"),
				of("m_1_()V", "method_1()V"),
				of("Lgame/Living;m_1_(Lgame/Tag;)Lgame/Side;", "Lgame/class_1;method_1(Lgame/class_2;)Lgame/class_4;"),
				of("game/Living.m_1_(I)V", "game/class_1.method_1(I)V"),
				of("game.Living.m_1_", "game.class_1.method_1"),
				of("Lgame/Living;f_1_:Lgame/Side;", "Lgame/class_1;field_1:Lgame/class_4;"),
				of("f_1_:[Lgame/Side;", "field_1:[Lgame/class_4;"),
				of("[Lgame/Side;.clone()Ljava/lang/Object;", "[Lgame/class_4;.clone()Ljava/lang/Object;"),
				of("<init>(Lgame/Side;)V", "<init>(Lgame/class_4;)V"),
				of("Lgame/Living;<init>(I)V", "Lgame/class_1;<init>(I)V"),
				of("Lmod/Own;run()V", "Lmod/Own;run()V"),
				of("LivingThing(Lmod/A;)V", "LivingThing(Lmod/A;)V"),
				of("lambda$m_1_$0", "lambda$m_1_$0"));
	}

	@Test
	void quantifiersAndSpacesStay() {
		check(of("m_1_*", "method_1*"),
				of("m_1_+", "method_1+"),
				of("m_1_{1,3}()V", "method_1{1,3}()V"),
				of("Lgame/Living;m_1_{2}", "Lgame/class_1;method_1{2}"),
				of("*", "*"),
				of("Lgame/Living;*", "Lgame/class_1;*"),
				of("{2}(Lgame/Side;)V", "{2}(Lgame/class_4;)V"),
				of(" Lgame/Living; m_1_ ( Lgame/Tag; I ) V ", " Lgame/class_1; method_1 ( Lgame/class_2; I ) V "),
				of("f_1_ : Lgame/Side;", "field_1 : Lgame/class_4;"),
				of("m_1_ -> {1} m_2_", "method_1 -> {1} method_2"),
				of("Lgame/Living;m_1_->+m_2_", "Lgame/class_1;method_1->+method_2"));
	}

	@Test
	void classesAloneKeepTheWayTheyAreWritten() {
		check(of("Lgame/Side;", "Lgame/class_4;"),
				of("game/Side", "game/class_4"),
				of("game.Side", "game.class_4"),
				of("game.Side$Kind", "game.class_4$class_5"),
				of("La.b.Own;", "La.b.Own;"),
				of("Lgame.Side;", "Lgame.class_4;"),
				of("mod.Own", "mod.Own"),
				of("Lmod/Own;", "Lmod/Own;"),
				// What a constructor of a class is aimed at.
				of("(ILgame/Tag;)Lgame/Living;", "(ILgame/class_2;)Lgame/class_1;"),
				of("(Lgame.Side;)Lmod.Own;", "(Lgame.class_4;)Lmod.Own;"));
		assertEquals("game.class_4", SELECTORS.className("game.Side"));
		assertEquals("Lgame/class_4;", SELECTORS.className("Lgame/Side;"));
		assertEquals("mod.Side", SELECTORS.className("mod.Side"));
	}

	@Test
	void aMemberWithoutAnOwnerIsLookedUpInTheTargets() {
		check(new Case("add", Kind.METHOD, "mod/ListMixin", "method_30"),
				new Case("add(ILgame/Tag;)V", Kind.EITHER, "mod/ListMixin", "method_30(ILgame/class_2;)V"),
				new Case("add(ILgame/Tag;)", Kind.METHOD, "mod/ListMixin", "method_30(ILgame/class_2;)"),
				new Case("m_5_", Kind.METHOD, "mod/ListMixin", "method_50"),
				new Case("m_5_", Kind.EITHER, "mod/ListMixin", "method_50"),
				new Case("m_5_", Kind.METHOD, "mod/Mixin", "method_5"),
				new Case("add", Kind.METHOD, "mod/Mixin", "add"),
				new Case("Lgame/ListTag;add(ILgame/Tag;)V", Kind.EITHER, "mod/Mixin", "Lgame/class_3;method_30(ILgame/class_2;)V"),
				new Case("UP", Kind.FIELD, "mod/SideMixin", "field_7"),
				new Case("UP", Kind.EITHER, "mod/SideMixin", "field_7"),
				new Case("UP:Lgame/Side;", Kind.EITHER, "mod/SideMixin", "field_7:Lgame/class_4;"),
				new Case("UP", Kind.METHOD, "mod/SideMixin", "UP"));
		assertEquals("method_30", SELECTORS.rename("add", Kind.METHOD, "mod/ListMixin", "(ILgame/Tag;)V"));
	}

	@Test
	void whatIsNoNameStaysAsItIs() {
		for (String text : List.of("@Desc(\"m_1_\")", "@:m_1_", " @Surrogate", "/m_1_|m_2_/", "name=/m_1_/ desc=/Lgame\\/Side;/", "owner=/game/ /", "",
				"   ", "->", "Lgame/Side", "(Lgame/Side", "m_1_".repeat(3000))) {
			assertEquals(text, SELECTORS.rename(text, Kind.METHOD, "mod/Mixin", null));
		}
	}

	@Test
	void aLongChainIsReadWithoutRecursion() {
		String chain = "->".repeat(4000);
		assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertEquals(chain, SELECTORS.rename(chain, Kind.METHOD, "mod/Mixin", null)));
	}
}
