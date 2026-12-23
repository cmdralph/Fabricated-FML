package io.github.cmdralph.fabricatedfml.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class RedirectsTest {
	@Test
	void aClassThatCantOrNeedNotBeRewrittenStaysAsItIs() {
		Redirects.Targets all = (owner, name, descriptor) -> "ours/Type." + name;
		Redirects.Targets none = (owner, name, descriptor) -> null;
		byte[] plain = TestJars.emptyClass("a/Plain", "java/lang/Object");
		assertSame(plain, Redirects.applyIfSafe(plain, none));
		// The only call is the constructor's own, which is left whatever the rules say.
		assertSame(plain, Redirects.applyIfSafe(plain, all));
		byte[] broken = { 1, 2, 3 };
		assertSame(broken, Redirects.applyIfSafe(broken, all));
		byte[] oversized = TestJars.classWithAnOversizedAttribute("a/Big");
		assertSame(oversized, Redirects.applyIfSafe(oversized, all));
		byte[] huge = new byte[ClassBytesSource.MAX_PARSED + 1];
		assertSame(huge, Redirects.applyIfSafe(huge, all));
	}
}
