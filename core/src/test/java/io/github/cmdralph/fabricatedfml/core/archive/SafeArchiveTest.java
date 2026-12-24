package io.github.cmdralph.fabricatedfml.core.archive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class SafeArchiveTest {
	@TempDir
	Path tmp;

	@Test
	void readsValidArchive() throws Exception {
		Path jar = TestJars.create().text("a/b.txt", "hello").write(tmp.resolve("ok.jar"));
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			assertEquals("hello", archive.readText("a/b.txt"));
			assertNull(archive.read("missing"));
			assertTrue(archive.contains("a/b.txt"));
		}
	}

	/** Whatever a manifest looks like, the classes are those of Java's own class loader. */
	@ParameterizedTest
	@ValueSource(strings = {"META-INF/MANIFEST.MF|Multi-Release: true", "META-INF/MANIFEST.MF|multi-release: TRUE", "META-INF/MANIFEST.MF|Multi-Release: tr\n ue",
			"META-INF/MANIFEST.MF|Multi-Release: false", "META-INF/MANIFEST.MF|Name: x", "META-INF/manifest.mf|Multi-Release: true", "META-INF/other|Multi-Release: true"})
	void readsTheCopyOfAClassThatJavaLoads(String manifest) throws Exception {
		String[] parts = manifest.split("\\|");
		for (String filler : List.of("", repeated(900, "X-Filler-%d: " + "x".repeat(70) + "\n"))) {
			Path jar = Files.createTempFile(tmp, "versions", ".jar");
			TestJars made = TestJars.create().text(parts[0], "Manifest-Version: 1.0\n" + filler + parts[1] + "\n\n").text("a/B.class", "own").text("a/B.txt", "own")
					.text("META-INF/versions/x/a/B.class", "x");
			for (int java : List.of(8, 9, 11, 99)) made.text("META-INF/versions/" + java + "/a/B.class", "" + java).text("META-INF/versions/" + java + "/a/B.txt", "" + java);
			made.text("META-INF/versions/9/a/New.class", "9").text("META-INF/versions/8/a/Old.class", "8").text("META-INF/versions/99/a/Late.class", "99").write(jar);
			try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS); URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
				List<String> classes = new ArrayList<>();
				for (String name : List.of("a/B.class", "a/New.class", "a/Old.class", "a/Late.class")) {
					String loaded = null;
					try (InputStream in = loader.getResourceAsStream(name)) {
						if (in != null) loaded = new String(in.readAllBytes(), StandardCharsets.UTF_8);
					}
					assertEquals(loaded, archive.readText(name), name);
					assertEquals(loaded != null, archive.contains(name), name);
					if (loaded != null) classes.add(name);
				}
				assertEquals(classes, archive.classEntryNames());
				assertEquals("own", archive.readText("a/B.txt"), "a file is read as the jar has it");
				try (InputStream in = loader.getResourceAsStream("a/B.txt")) {
					assertArrayEquals(in.readAllBytes(), archive.readFromClassPath("a/B.txt"), "but for what a class loader reads");
				}
				assertEquals("99", archive.readText("META-INF/versions/99/a/B.class"));
			}
		}
	}

	/** A class is read again by each check that needs it, which adds nothing to what the archive holds. */
	@Test
	void anEntryReadAgainCountsOnce() throws Exception {
		Path jar = TestJars.create().text("a", "123456").text("b", "123456").write(tmp.resolve("twice.jar"));
		// Room for both entries once.
		try (SafeArchive archive = SafeArchive.open(jar, new ArchiveLimits(1 << 20, 100, 12, 10, 1 << 20, 100, 1))) {
			for (int i = 0; i < 5; i++) {
				assertEquals("123456", archive.readText("a"));
				assertEquals("123456", archive.readText("b"));
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				assertTrue(archive.copy("b", out));
				assertEquals(6, out.size());
			}
		}
	}

	@Test
	void rejectsUnsafeEntryNames() {
		for (String bad : new String[] {"../evil.txt", "/abs.txt", "a\\b.txt", "C:/x.txt", "a/../../b", "a//b", "./x", "a\u0000b"}) {
			assertThrows(ArchiveException.class, () -> SafeArchive.validateName(bad), bad);
		}
	}

	/**
	 * The allocation-free check accepts and refuses the names the check with a regular expression and a split did
	 *, over short names of the characters that matter; it also refuses a drive letter followed by a line
	 * separator, which the expression's {@code .*} let through.
	 */
	@Test
	void validatesNamesAsTheFormerCheckDid() {
		char[] alphabet = {'a', 'Z', '.', '/', '\\', ':', '\u0001', '\u007f', ' ', '\u00e9', '\u2028', '1'};
		Random random = new Random(42);
		for (int n = 0; n < 300_000; n++) {
			char[] name = new char[random.nextInt(9)];
			for (int i = 0; i < name.length; i++) name[i] = alphabet[random.nextInt(alphabet.length)];
			String s = new String(name);
			boolean driveLetter = s.length() > 1 && s.charAt(1) == ':' && Character.isLetter(s.charAt(0)) && s.charAt(0) < 0x80;
			boolean accepted = accepts(s);
			if (driveLetter) {
				assertFalse(accepted, s);
			} else {
				assertEquals(formerlyAccepted(s), accepted, () -> "name " + s.chars().mapToObj(Integer::toHexString).toList());
			}
		}
		for (String good : new String[] {"a/b/c.class", "META-INF/", "a/b/", "a/.b/..c", "x", "..a"}) assertTrue(accepts(good), good);
		for (String bad : new String[] {"a//", "..", ".", "a/./b", "a/..", "a/../", "C:", "z:x"}) assertFalse(accepts(bad), bad);
	}

	private static boolean accepts(String name) {
		try {
			SafeArchive.validateName(name);
			return true;
		} catch (ArchiveException e) {
			return false;
		}
	}

	/** The former check, as it read before PERF-2. */
	private static boolean formerlyAccepted(String name) {
		if (name.isEmpty() || name.length() > 1024 || name.startsWith("/") || name.indexOf('\\') >= 0) return false;
		if (java.util.regex.Pattern.compile("^[A-Za-z]:.*").matcher(name).matches()) return false;
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			if (c < 0x20 || c == 0x7f) return false;
		}
		String trimmed = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
		for (String segment : trimmed.split("/", -1)) {
			if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) return false;
		}
		return true;
	}

	@Test
	void rejectsZipSlipArchive() throws Exception {
		Path jar = TestJars.create().text("../../outside.txt", "pwned").write(tmp.resolve("slip.jar"));
		ArchiveException e = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, ArchiveLimits.DEFAULTS));
		assertTrue(e.getMessage().contains("Unsafe"), e.getMessage());
	}

	@Test
	void rejectsDuplicateEntries() throws Exception {
		// Write "a.txt" and "b.txt", then rename the second to "a.txt" in both headers (same length).
		byte[] bytes = TestJars.create().text("a.txt", "1").text("b.txt", "2").toBytes();
		String s = new String(bytes, StandardCharsets.ISO_8859_1).replace("b.txt", "a.txt");
		Path jar = Files.write(tmp.resolve("dup.jar"), s.getBytes(StandardCharsets.ISO_8859_1));
		ArchiveException e = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, ArchiveLimits.DEFAULTS));
		assertTrue(e.getMessage().contains("Duplicate") || e.getMessage().contains("zip"), e.getMessage());
	}

	/** The jar {@code builder} writes, with every name {@code from} renamed {@code to} (of the same length) in both headers. */
	private Path renamed(TestJars builder, String from, String to, String file) throws Exception {
		String s = new String(builder.toBytes(), StandardCharsets.ISO_8859_1).replace(from, to);
		return Files.write(tmp.resolve(file), s.getBytes(StandardCharsets.ISO_8859_1));
	}

	/**
	 * ReplayMod 1.20.1's jar has the directory entry {@code assets/} twice, both empty, and nothing else twice; it
	 * was refused. A directory's entry holds nothing two readers could see differently, nothing is extracted under an
	 * entry's name, and a directory is never read, so a repeated empty one is accepted, once. Its copies still count
	 * against the entry limit.
	 */
	@Test
	void acceptsADirectorysEmptyEntryRepeated() throws Exception {
		Path jar = renamed(TestJars.create().bytes("assets/", new byte[0]).text("assets/x/a.txt", "1").bytes("assetz/", new byte[0]),
				"assetz/", "assets/", "dir-twice.jar");
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			assertEquals(java.util.List.of("assets/", "assets/x/a.txt"), archive.entryNames());
			assertNull(archive.read("assets/"));
			assertEquals("1", archive.readText("assets/x/a.txt"));
		}
		ArchiveLimits twoEntries = new ArchiveLimits(1 << 20, 1 << 20, 1 << 20, 2, 1 << 20, 100, 1);
		ArchiveException e = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, twoEntries));
		assertTrue(e.getMessage().contains("more than 2 entries"), e.getMessage());
	}

	/**
	 * SEC-11's limit: a repeated file stays refused, whether or not it is empty, as two readers may take different copies;
	 * so does a repeated directory's entry when one copy declares content, which no directory has.
	 */
	@Test
	void stillRejectsARepeatedFileOrADirectoryEntryWithContent() throws Exception {
		Path emptyFiles = renamed(TestJars.create().bytes("a.txt", new byte[0]).bytes("b.txt", new byte[0]), "b.txt", "a.txt", "empty-twice.jar");
		ArchiveException e = assertThrows(ArchiveException.class, () -> SafeArchive.open(emptyFiles, ArchiveLimits.DEFAULTS));
		assertTrue(e.getMessage().contains("Duplicate entry 'a.txt'"), e.getMessage());

		Path withContent = renamed(TestJars.create().bytes("assets/", new byte[0]).text("assetz/", "hidden"), "assetz/", "assets/", "dir-content.jar");
		e = assertThrows(ArchiveException.class, () -> SafeArchive.open(withContent, ArchiveLimits.DEFAULTS));
		assertTrue(e.getMessage().contains("Duplicate entry 'assets/'"), e.getMessage());

		Path contentFirst = renamed(TestJars.create().text("assets/", "hidden").bytes("assetz/", new byte[0]), "assetz/", "assets/", "content-dir.jar");
		e = assertThrows(ArchiveException.class, () -> SafeArchive.open(contentFirst, ArchiveLimits.DEFAULTS));
		assertTrue(e.getMessage().contains("Duplicate entry 'assets/'"), e.getMessage());
	}

	@Test
	void rejectsCompressionBombs() throws Exception {
		Path jar = TestJars.create().bytes("bomb.bin", new byte[8 << 20]).write(tmp.resolve("bomb.jar"));
		ArchiveException e = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, ArchiveLimits.DEFAULTS));
		assertTrue(e.getMessage().contains("compression ratio"), e.getMessage());
	}

	@Test
	void enforcesLimitsOnActualBytes() throws Exception {
		ArchiveLimits tight = new ArchiveLimits(1 << 20, 1024, 1 << 20, 100, 1 << 20, 100, 1);
		Path jar = TestJars.create().bytes("big.bin", new byte[4096]).write(tmp.resolve("big.jar"));
		assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, tight));

		ArchiveLimits fewEntries = new ArchiveLimits(1 << 20, 1 << 20, 1 << 20, 2, 1 << 20, 100, 1);
		Path many = TestJars.create().text("1", "a").text("2", "b").text("3", "c").write(tmp.resolve("many.jar"));
		assertThrows(ArchiveException.class, () -> SafeArchive.open(many, fewEntries));
	}

	/** A comment or a name costs nothing in the archive, where it compresses, but all of them stay in memory. */
	@Test
	void refusesAnEndlessListOfEntries() throws Exception {
		Path jar = tmp.resolve("comments.jar");
		try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar))) {
			for (int i = 0; i < 300; i++) {
				java.util.zip.ZipEntry entry = new java.util.zip.ZipEntry("e" + i);
				entry.setComment("\u4e00".repeat(20_000));
				out.putNextEntry(entry);
			}
		}
		ArchiveException e = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, ArchiveLimits.DEFAULTS));
		assertTrue(e.getMessage().contains("list of entries longer than"), e.getMessage());
		Path fine = TestJars.create().text("name", "a").write(tmp.resolve("short.jar"));
		try (SafeArchive archive = SafeArchive.open(fine, ArchiveLimits.DEFAULTS)) {
			assertTrue(archive.listBytes() >= 50 && archive.listBytes() < 150, "" + archive.listBytes());
		}
	}

	/**
	 * ZipFile inflates past an entry's declared size, which the compression ratio check and a translation's memory
	 * reservation trust: an entry declaring 1000 bytes that holds 200,000 is refused when read.
	 */
	@Test
	void refusesAnEntryHoldingMoreThanItsHeaderDeclares() throws Exception {
		byte[] bytes = TestJars.create().bytes("big.bin", new byte[200_000]).text("small.txt", "hello").toBytes();
		ByteBuffer zip = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i + 46 < bytes.length; i++) {
			if (zip.getInt(i) != 0x02014b50) continue; // a central directory header
			String name = new String(bytes, i + 46, zip.getShort(i + 28), StandardCharsets.UTF_8);
			if (name.equals("big.bin")) zip.putInt(i + 24, 1000); // its uncompressed size
		}
		Path jar = Files.write(tmp.resolve("lying.jar"), bytes);
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			ArchiveException e = assertThrows(ArchiveException.class, () -> archive.read("big.bin"));
			assertTrue(e.getMessage().contains("more bytes than its header declares"), e.getMessage());
			assertEquals("hello", archive.readText("small.txt"));
		}
	}

	/** An entry is read into one array of its size, not into buffers then copied: about its size is allocated, not twice it. */
	@Test
	void readsAnEntryIntoOneArray() throws Exception {
		byte[] data = new byte[1 << 20];
		new Random(3).nextBytes(data);
		Path jar = TestJars.create().bytes("data.bin", data).write(tmp.resolve("data.jar"));
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			assertArrayEquals(data, archive.read("data.bin"));
			long before = threads.getCurrentThreadAllocatedBytes();
			byte[] again = archive.read("data.bin");
			long allocated = threads.getCurrentThreadAllocatedBytes() - before;
			assertArrayEquals(data, again);
			assertTrue(allocated < data.length * 3L / 2, allocated + " bytes allocated reading " + data.length);
		}
	}

	/**
	 * A header declaring far more than an entry holds costs no more to read than what it holds: the compressed size beside
	 * it is the archive author's too, so it bounds nothing. Here a 64 MiB entry, at a ratio the archive's check takes,
	 * holds 16 bytes.
	 */
	@Test
	void aLyingHeaderDoesntDecideWhatAReadAllocates() throws Exception {
		byte[] bytes = TestJars.create().bytes("lie.bin", "sixteen bytes!!!".getBytes(StandardCharsets.UTF_8)).toBytes();
		ByteBuffer zip = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i + 46 < bytes.length; i++) {
			if (zip.getInt(i) != 0x02014b50) continue;
			zip.putInt(i + 20, (64 << 20) / 100 + 1); // the central directory's compressed size
			zip.putInt(i + 24, 64 << 20); // and its uncompressed size
		}
		Path lying = Files.write(tmp.resolve("lie.jar"), bytes);
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
		try (SafeArchive archive = SafeArchive.open(lying, ArchiveLimits.DEFAULTS)) {
			long before = threads.getCurrentThreadAllocatedBytes();
			byte[] read = archive.read("lie.bin");
			long allocated = threads.getCurrentThreadAllocatedBytes() - before;
			assertEquals("sixteen bytes!!!", new String(read, StandardCharsets.UTF_8));
			assertTrue(allocated < 1 << 20, allocated + " bytes allocated reading 16 bytes under a 64 MiB header");
		}
	}

	/** Copying an entry gives the bytes reading it does, with the same limits. */
	@Test
	void copiesAnEntryAsItReadsIt() throws Exception {
		byte[] data = new byte[300_000];
		new Random(5).nextBytes(data);
		Path jar = TestJars.create().bytes("a/data.bin", data).text("b.txt", "hello").text("dir/", "").write(tmp.resolve("copy.jar"));
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			assertTrue(archive.copy("a/data.bin", out));
			assertArrayEquals(archive.read("a/data.bin"), out.toByteArray());
			out.reset();
			assertTrue(archive.copy("b.txt", out));
			assertEquals("hello", out.toString(StandardCharsets.UTF_8));
			out.reset();
			assertFalse(archive.copy("missing", out));
			assertFalse(archive.copy("dir/", out));
			assertEquals(0, out.size());
		}

		byte[] bytes = TestJars.create().bytes("big.bin", new byte[200_000]).toBytes();
		ByteBuffer zip = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i + 46 < bytes.length; i++) {
			if (zip.getInt(i) == 0x02014b50) zip.putInt(i + 24, 1000); // the central directory's uncompressed size
		}
		Path lying = Files.write(tmp.resolve("lying.jar"), bytes);
		try (SafeArchive archive = SafeArchive.open(lying, ArchiveLimits.DEFAULTS)) {
			ArchiveException e = assertThrows(ArchiveException.class, () -> archive.copy("big.bin", OutputStream.nullOutputStream()));
			assertTrue(e.getMessage().contains("more bytes than its header declares"), e.getMessage());
		}
	}

	/** The jar {@code builder} writes, in which the list of entries says that {@code name} holds {@code size} bytes. */
	private Path declaring(TestJars builder, String name, int size, String file) throws Exception {
		byte[] bytes = builder.toBytes();
		ByteBuffer zip = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i + 46 < bytes.length; i++) {
			if (zip.getInt(i) != 0x02014b50) continue;
			if (new String(bytes, i + 46, zip.getShort(i + 28), StandardCharsets.UTF_8).equals(name)) zip.putInt(i + 24, size);
		}
		return Files.write(tmp.resolve(file), bytes);
	}

	/**
	 * Java reads a manifest and the files of a signature whole, whatever their headers say, and does so again for each
	 * name that is asked for: such a jar is broken for it, and unpacking it takes what the author likes.
	 */
	@ParameterizedTest
	@ValueSource(strings = {"META-INF/MANIFEST.MF", "meta-inf/Manifest.mf", "META-INF/SIGNER.SF", "Meta-Inf/signer.rsa", "META-INF/S.DSA", "META-INF/S.ec"})
	void refusesAJarWithAFileThatJavaCantReadWhole(String name) throws Exception {
		String content = "Manifest-Version: 1.0\nMulti-Release: true\n\nName: a\nX: " + "x".repeat(200_000);
		for (boolean versions : new boolean[] {false, true}) {
			for (int declared : new int[] {70_000, 300_000}) {
				TestJars made = TestJars.create().text(name, content).text("a/B.class", "own");
				if (versions) made.text("META-INF/versions/9/a/B.class", "9");
				Path jar = declaring(made, name, declared, versions + "-" + declared + ".jar");
				ArchiveException e = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, ArchiveLimits.DEFAULTS).close());
				assertTrue(e.getMessage().startsWith("Java can't read it whole: ") && e.getMessage().contains("'" + name + "'"), e.getMessage());
			}
		}
	}

	/** Java's class loader leaves such a jar out without a word, so that none of its classes would be found. */
	@ParameterizedTest
	@ValueSource(strings = {"Multi-Release: true\nno colon", "Multi-Release: true\nLong: %s", "Class-Path: other.jar\nno colon", "no colon", "Long: %s", "Class-Path: other.jar"})
	void opensAJarOnlyIfJavasClassLoaderDoes(String manifest) throws Exception {
		Path jar = TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n" + manifest.formatted("x".repeat(600)) + "\n\n").text("a/B.class", "own")
				.write(tmp.resolve("manifest.jar"));
		boolean isFound;
		try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
			isFound = loader.findResource("a/B.class") != null;
		}
		assertEquals(manifest.indexOf('\n') < 0, isFound);
		if (isFound) {
			SafeArchive.open(jar, ArchiveLimits.DEFAULTS).close();
		} else {
			ArchiveException refused = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, ArchiveLimits.DEFAULTS));
			assertTrue(refused.getMessage().contains("META-INF/MANIFEST.MF"), refused.getMessage());
		}
	}

	/** Java parses it for each jar that a class is loaded from, without a limit on any of these. */
	@ParameterizedTest
	@ValueSource(strings = {"a long class path", "a name again and again", "a section again and again", "large sections of one name", "a section in any case",
			"names of one hash", "many sections with names of one hash", "very many sections"})
	void refusesAManifestThatCostsJavaTooMuch(String what) throws Exception {
		String text = "Manifest-Version: 1.0\n" + switch (what) {
			case "a long class path" -> "class-path: " + repeated(70, "a%d/\n  ") + "\n\n";
			case "a name again and again" -> "A: \n".repeat(400) + "\n";
			case "a section again and again" -> "\n" + repeated(400, "Name: a\nSealed: true\n\n");
			case "large sections of one name" -> ("\nName: a\n" + repeated(400, "Name-%d: x\n")).repeat(2) + "\n";
			case "a section in any case" -> "\nName: a\n" + repeated(400, "Name-%d: x\n") + "\nnAmE: a\n" + repeated(400, "Name-%d: x\n") + "\n";
			case "names of one hash" -> ofOneHash(13) + "\n";
			case "many sections with names of one hash" -> repeated(80, "\nName: %d\n" + ofOneHash(10)) + "\n";
			default -> "\n" + repeated(300_000, "Name: %d\n\n");
		};
		for (String file : List.of("META-INF/MANIFEST.MF", "META-INF/a.sf")) {
			Path jar = TestJars.create().text(file, text).write(tmp.resolve("costly.jar"));
			ArchiveException refused = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, ArchiveLimits.DEFAULTS));
			assertEquals("Its " + file + " would cost Java too much time and memory", refused.getMessage());
		}
	}

	/** "Aa" and "BB" have the same hash, and so has all that is made of them. */
	private static String ofOneHash(int bits) {
		return IntStream.range(0, 1 << bits)
				.mapToObj(i -> IntStream.range(0, bits).mapToObj(bit -> (i >> bit & 1) == 0 ? "Aa" : "BB").collect(Collectors.joining("", "", ": x\n")))
				.collect(Collectors.joining());
	}

	/** A name of more than seventy bytes goes on in the next line, and many begin alike. */
	@Test
	void opensASignedJarWithAClassPath() throws Exception {
		String manifest = "Manifest-Version: 1.0\r\nClass-Path:" + repeated(50, " a%d.jar\r\n ") + "\r\n\r\n"
				+ repeated(5_000, "Name: " + "a/".repeat(32) + "\r\n Type%d.class\r\nSHA-256-Digest: abc\r\n\r\n");
		Path jar = TestJars.create().text("META-INF/MANIFEST.MF", manifest).write(tmp.resolve("signed.jar"));
		SafeArchive.open(jar, ArchiveLimits.DEFAULTS).close();
	}

	private static String repeated(int count, String text) {
		return IntStream.range(0, count).mapToObj(text::formatted).collect(Collectors.joining());
	}

	/** Signed jars have manifests of several MB, a line or more for each of their files. */
	@Test
	void opensAJarWithALargeManifest() throws Exception {
		StringBuilder manifest = new StringBuilder("Manifest-Version: 1.0\nMulti-Release: true\n\n");
		Random random = new Random(7);
		while (manifest.length() < 4 << 20) {
			manifest.append("Name: a/C").append(random.nextInt()).append(".class\nSHA-256-Digest: ").append(Long.toHexString(random.nextLong())).append("\n\n");
		}
		Path jar = TestJars.create().text("META-INF/MANIFEST.MF", manifest.toString()).text("META-INF/S.SF", manifest.toString())
				.text("a/B.class", "own").text("META-INF/versions/9/a/B.class", "9").write(tmp.resolve("signed.jar"));
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			assertEquals("9", archive.readText("a/B.class"));
		}
	}

	/** Names of one hash make each lookup go through all of them, which a jar that is given up has to end. */
	@Test
	void stopsLookingForCopiesOfAJarThatIsGivenUp() throws Exception {
		TestJars made = TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMulti-Release: true\n\n");
		for (int i = 0; i < 20_000; i++) {
			StringBuilder name = new StringBuilder("META-INF/versions/9/a/");
			// "Aa" and "BB" have the same hash, and so has all that is made of them.
			for (int bit = 0; bit < 16; bit++) name.append((i >> bit & 1) == 0 ? "Aa" : "BB");
			made.text(name.append(".class").toString(), "");
		}
		Path jar = made.write(tmp.resolve("collide.jar"));
		Fence fence = new Fence(new Fence.Limits(Duration.ofMillis(100), Duration.ofSeconds(60), 1000));
		AtomicBoolean opened = new AtomicBoolean();
		CountDownLatch ended = new CountDownLatch(1);
		List<Fence.Outcome<String>> outcomes = assertTimeoutPreemptively(Duration.ofSeconds(60), () -> fence.run(List.of("jar"), () -> null, (none, part) -> {
			try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
				opened.set(true);
				return archive.toString();
			} finally {
				ended.countDown();
			}
		}, value -> 1));
		assertEquals(Fence.TOO_LONG, outcomes.get(0).problem());
		assertTrue(ended.await(60, TimeUnit.SECONDS));
		assertFalse(opened.get(), "it went on to the end");
	}

	/** Java's class loader takes a folder for the file of its name, and so gives an empty class in place of another jar's. */
	@ParameterizedTest
	@ValueSource(strings = {"victim/Main.class/", "META-INF/versions/9/victim/Main.class/"})
	void refusesAFolderNamedLikeAClass(String folder) throws Exception {
		Path jar = TestJars.create().text(folder, "").text("a.txt", "1").write(tmp.resolve("folder.jar"));
		ArchiveException e = assertThrows(ArchiveException.class, () -> SafeArchive.open(jar, ArchiveLimits.DEFAULTS).close());
		assertEquals("Folder named like a class: '" + folder + "'", e.getMessage());
	}

	/** Mixin asks the class loader for its configs, and Fabric Loader reads other files from the jar itself. */
	@Test
	void readsAFileFromTheClassPathAsJavaGivesIt() throws Exception {
		Path jar = TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMulti-Release: true\n\n")
				.text("a.json", "own").text("META-INF/versions/9/a.json", "9").text("META-INF/versions/9/new.json", "9")
				.text("META-INF/versions/99/late.json", "99").text("dir/x", "").text("own.json", "own").text("folder.json/", "")
				// A folder is found where a file of the same hash says that there is a version to look at.
				.text("Aa.json", "own").text("META-INF/versions/9/BB.json", "9").text("META-INF/versions/9/Aa.json/", "")
				.write(tmp.resolve("files.jar"));
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS); URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
			for (String name : List.of("a.json", "new.json", "late.json", "own.json", "folder.json", "BB.json", "Aa.json", "missing.json")) {
				String loaded = null;
				try (InputStream in = loader.getResourceAsStream(name)) {
					if (in != null) loaded = new String(in.readAllBytes(), StandardCharsets.UTF_8);
				}
				byte[] found = archive.readFromClassPath(name);
				assertEquals(loaded, found == null ? null : new String(found, StandardCharsets.UTF_8), name);
				assertEquals(loaded != null, archive.isOnClassPath(name), name);
			}
			assertEquals("own", archive.readText("a.json"));
			assertNull(archive.read("new.json"));
			assertFalse(archive.contains("new.json"));
		}
	}

	@Test
	void rejectsNonZipFiles() throws Exception {
		Path notZip = Files.writeString(tmp.resolve("not.jar"), "this is not a zip file");
		assertThrows(ArchiveException.class, () -> SafeArchive.open(notZip, ArchiveLimits.DEFAULTS));
	}

	@Test
	void neverModifiesTheInputFile() throws Exception {
		Path jar = TestJars.create().text("x.txt", "content").write(tmp.resolve("orig.jar"));
		String before = Hashing.sha256(jar);
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			archive.read("x.txt");
		}
		assertEquals(before, Hashing.sha256(jar));
	}

	@Test
	void deterministicWriterIsReproducibleAndOrderIndependent() throws Exception {
		Map<String, byte[]> a = new LinkedHashMap<>();
		a.put("z/last.txt", "z".getBytes(StandardCharsets.UTF_8));
		a.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
		a.put("a/first.class", new byte[] {1, 2, 3});
		Map<String, byte[]> b = new TreeMap<>(a);

		ByteArrayOutputStream outA = new ByteArrayOutputStream();
		ByteArrayOutputStream outB = new ByteArrayOutputStream();
		DeterministicJarWriter.write(outA, a);
		DeterministicJarWriter.write(outB, b);
		assertArrayEquals(outA.toByteArray(), outB.toByteArray());

		Path written = tmp.resolve("det.jar");
		DeterministicJarWriter.write(written, a);
		try (SafeArchive archive = SafeArchive.open(written, ArchiveLimits.DEFAULTS)) {
			assertEquals("META-INF/", archive.entryNames().get(0));
			assertEquals("META-INF/MANIFEST.MF", archive.entryNames().get(1));
			assertArrayEquals(new byte[] {1, 2, 3}, archive.read("a/first.class"));
		}
		try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(written.toFile())) {
			ZipEntry e = zf.getEntry("a/first.class");
			assertEquals(ZipEntry.STORED, e.getMethod());
			assertNull(e.getExtra());
		}
	}
}
