package io.github.cmdralph.fabricatedfml.core.archive;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.jar.Manifest;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManifestCostTest {
	private static final int WARNING = 100_000;

	@Test
	void anOrdinaryOneCostsItsLength() {
		byte[] manifest = "Manifest-Version: 1.0\r\nMain-Class: a.B\r\n\r\n".getBytes(StandardCharsets.UTF_8);
		assertEquals(manifest.length + 61, ManifestCost.of(manifest));
	}

	/** In what order lines and sections come, how long they are and how their names are written: Java itself is the measure. */
	@Test
	void countsAllThatJavaWarnsOf() {
		Random random = new Random(7);
		int warned = 0;
		for (int i = 0; i < 4_000; i++) {
			byte[] manifest = random(random);
			int warnings = warnings(manifest);
			warned += Math.min(warnings, 1);
			assertTrue(ManifestCost.of(manifest) >= (long) warnings * WARNING, () -> warnings + " warnings, but " + ManifestCost.of(manifest) + ": "
					+ new String(manifest, StandardCharsets.ISO_8859_1));
		}
		assertTrue(warned > 1_000, "only " + warned + " with warnings");
	}

	/** Java takes the end of a line that just fills its buffer for an empty line, after which another section begins. */
	@Test
	void countsASectionThatOnlyJavaSees() {
		String names = IntStream.range(0, 100).mapToObj(i -> "A" + i + ": x\n").collect(Collectors.joining());
		byte[] manifest = ("Manifest-Version: 1.0\n\nName: a\n" + names + "\nName: b\nL: " + "x".repeat(508) + "\r\nName: a\n" + names + "\n").getBytes(StandardCharsets.UTF_8);
		assertEquals(100, warnings(manifest));
		assertTrue(ManifestCost.of(manifest) >= 100 * WARNING);
	}

	private static byte[] random(Random random) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes("Manifest-Version: 1.0\n".getBytes(StandardCharsets.ISO_8859_1));
		for (int lines = random.nextInt(60); lines > 0; lines--) {
			String line = switch (random.nextInt(8)) {
				case 0 -> "\n" + (random.nextBoolean() ? "Name: s" : "nAmE: s") + random.nextInt(3);
				case 1 -> "\nName: \u00ff" + (char) (0xf8 + random.nextInt(3));
				case 2 -> " more";
				case 3 -> "L" + random.nextInt(3) + ": " + "x".repeat(505 + random.nextInt(5));
				case 4 -> "Name: s" + random.nextInt(3);
				default -> (random.nextBoolean() ? "A" : "a") + random.nextInt(20) + ": x";
			};
			out.writeBytes((line + switch (random.nextInt(3)) {
				case 0 -> "\r\n";
				case 1 -> "\r";
				default -> "\n";
			}).getBytes(StandardCharsets.ISO_8859_1));
		}
		out.write('\n');
		return out.toByteArray();
	}

	/** Up to where it gives up, too. */
	private static int warnings(byte[] manifest) {
		int[] count = {0};
		Logger logger = Logger.getLogger("java.util.jar");
		Handler counting = new Handler() {
			@Override
			public void publish(LogRecord record) {
				count[0]++;
			}

			@Override
			public void flush() { }

			@Override
			public void close() { }
		};
		boolean usesParents = logger.getUseParentHandlers();
		logger.setUseParentHandlers(false);
		logger.addHandler(counting);
		try {
			new Manifest(new ByteArrayInputStream(manifest));
		} catch (IOException e) {
			// What it warned of before that counts.
		} finally {
			logger.removeHandler(counting);
			logger.setUseParentHandlers(usesParents);
		}
		return count[0];
	}
}
