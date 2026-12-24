package io.github.cmdralph.fabricatedfml.core.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.forge.stub.CapabilityToken;

class CapabilityTokensTest {
	private static final ForgePasses PASSES = new ForgePasses(Side.CLIENT, name -> List.of());

	private static byte[] token(String signature) {
		ClassWriter writer = Classes.type(Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "mod/Token", signature, Classes.TOKEN);
		Classes.constructor(writer, Classes.TOKEN);
		return writer.toByteArray();
	}

	private static String of(String argument) throws Exception {
		Classes classes = new Classes();
		classes.add(PASSES.apply(Classes.stub(CapabilityToken.class)));
		classes.add(PASSES.apply(token("L" + Classes.TOKEN + "<" + argument + ">;")));
		return classes.get("mod/Token").getConstructor().newInstance().toString();
	}

	@Test
	void aSubclassNamesItsTypeArgument() throws Exception {
		assertEquals("CapabilityToken[java/lang/String]", of("Ljava/lang/String;"));
		assertEquals("CapabilityToken[java/util/Map]", of("Ljava/util/Map<Ljava/lang/String;[Ljava/lang/Integer;>;"));
		assertEquals("CapabilityToken[mod/Outer$Inner]", of("Lmod/Outer<Ljava/lang/String;>.Inner;"));
	}

	@Test
	void aSubclassThatSaysNoTypeIsRefused() {
		for (String signature : new String[] {null, "L" + Classes.TOKEN + "<TT;>;", "L" + Classes.TOKEN + "<", "Ljava/lang/Object;"}) {
			byte[] data = token(signature);
			assertThrows(RefusedClassException.class, () -> PASSES.apply(data), signature);
		}
	}

	@Test
	void typeArgumentsNestedWithoutEndAreRefused() {
		byte[] data = token("L" + Classes.TOKEN + "<" + "Ljava/util/List<".repeat(3000) + "Ljava/lang/String;" + ">;".repeat(3000) + ">;");
		assertThrows(RefusedClassException.class, () -> PASSES.apply(data));
	}

	@Test
	void otherClassesAreLeft() throws Exception {
		ClassWriter writer = Classes.type("mod/Other", "java/lang/Object");
		byte[] data = writer.toByteArray();
		assertSame(data, PASSES.apply(data));
	}
}
