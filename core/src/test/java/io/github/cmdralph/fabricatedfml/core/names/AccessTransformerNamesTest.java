package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.access.AccessTransformer;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

class AccessTransformerNamesTest {
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Side game/class_1
			c game/Side$Kind game/class_1$class_2
			m m_1_ method_1
			m f_1_ field_1
			o game/Side UP field_7
			o game/Side m_1_ (I)V method_10
			""");

	private static String renamed(String text) {
		return AccessTransformerNames.rename(text, NAMES, type -> List.of());
	}

	@Test
	void classesAndMembersAreRenamedAndAllElseStays() throws MetadataException {
		String text = """
				# m_1_ of game.Side, as the comment says

				public game.Side
				public-f game.Side$Kind f_1_ # f_1_ is here
				\tprotected+f\tgame.Side   UP
				public game.Side m_1_(I)V
				public game.Side m_1_(Lgame/Side;)Lgame/Side$Kind;
				default game.Side <init>(Lgame/Side;)V
				public game.Side *
				public game.Side *()
				public game.Side field_146331_K
				public mod.Own m_1_()V#close
				public game/Side f_1_
				not a line of one
				""";
		String expected = """
				# m_1_ of game.Side, as the comment says

				public game.class_1
				public-f game.class_1$class_2 field_1 # f_1_ is here
				\tprotected+f\tgame.class_1   field_7
				public game.class_1 method_10(I)V
				public game.class_1 method_1(Lgame/class_1;)Lgame/class_1$class_2;
				default game.class_1 <init>(Lgame/class_1;)V
				public game.class_1 *
				public game.class_1 *()
				public game.class_1 field_146331_K
				public mod.Own method_1()V#close
				public game/class_1 field_1
				not a line of one
				""";
		assertEquals(expected, renamed(text));
		AccessTransformer.parse(renamed(text.replace("not a line of one\n", "")));
	}

	@Test
	void lineEndsStay() {
		assertEquals("public game.class_1 field_1\r\npublic game.class_1\rpublic game.class_1", renamed("public game.Side f_1_\r\npublic game.Side\rpublic game.Side"));
		assertEquals("", renamed(""));
	}

	@Test
	void aBrokenDescriptorLeavesTheMemberToBeReportedByItsReader() {
		assertEquals("public game.class_1 m_1_(Lgame/Side", renamed("public game.Side m_1_(Lgame/Side"));
	}
}
