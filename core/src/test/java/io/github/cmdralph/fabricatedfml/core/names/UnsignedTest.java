package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

class UnsignedTest {
	private static String without(String manifest) {
		return new String(Unsigned.manifest(manifest.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
	}

	@Test
	void theFilesOfASignatureAreKnown() {
		for (String entry : List.of("META-INF/MOD.SF", "META-INF/mod.rsa", "META-INF/MOD.DSA", "meta-inf/MOD.EC", "META-INF/SIG-MOD")) {
			assertTrue(Unsigned.isSignature(entry), entry);
		}
		for (String entry : List.of("META-INF/MANIFEST.MF", "META-INF/deep/MOD.SF", "MOD.SF", "assets/META-INF/MOD.RSA", "META-INF/SF")) {
			assertFalse(Unsigned.isSignature(entry), entry);
		}
	}

	@Test
	void digestsGoAndTheRestStaysByteForByte() {
		String manifest = "Manifest-Version: 1.0\r\nMixinConfigs: mod.mixins.json\r\nSHA-256-Digest-Manifest: main sect\r\n ion stays\r\n\r\n"
				+ "Name: a/A.class\r\nSHA-256-Digest: abc\r\n def\r\n\r\n"
				+ "Name: a/\r\nSealed: true\r\nSHA1-Digest: ghi\r\nImplementation-Title: \u00e9\r\n\r\n"
				+ "Name: a/very/long\r\n /name\r\nSHA-256-Digest-ja: jkl\r\n";
		assertEquals("Manifest-Version: 1.0\r\nMixinConfigs: mod.mixins.json\r\nSHA-256-Digest-Manifest: main sect\r\n ion stays\r\n\r\n"
				+ "Name: a/\r\nSealed: true\r\nImplementation-Title: \u00e9\r\n\r\n", without(manifest));
	}

	@Test
	void aManifestWithoutDigestsIsNotTouched() {
		byte[] manifest = "Manifest-Version: 1.0\n\nName: a/\nSealed: true\n\n\nName: b/\n".getBytes(StandardCharsets.UTF_8);
		assertArrayEquals(manifest, Unsigned.manifest(manifest).clone());
		assertTrue(manifest == Unsigned.manifest(manifest));
		assertEquals("Manifest-Version: 1.0", without("Manifest-Version: 1.0"));
		assertEquals("", without(""));
	}
}
