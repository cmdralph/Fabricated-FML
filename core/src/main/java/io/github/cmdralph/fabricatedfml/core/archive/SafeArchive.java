package io.github.cmdralph.fabricatedfml.core.archive;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.Fence;

/**
 * Read-only view of an untrusted jar that validates every entry before anything is read.
 *
 * <p>Checks performed when opening: archive size, entry count, entry names (no absolute paths, empty,
 * {@code ..} or {@code .} segments, backslashes, drive letters, control characters or duplicates, but for a
 * directory's empty entry repeated; no folder named like a class), declared entry sizes and compression ratios, and that
 * what Java reads whole without a limit, the manifest and the files of a signature, is as long as its header says. Reads
 * additionally count the actual decompressed bytes, so archives that lie about sizes in their headers are still bounded.
 *
 * <p>A jar can hold other copies of its files for newer versions of Java. A class is the copy that Java would load here,
 * whichever that is; the entries of the copies have names of their own. Another file is read as the jar has it, and by
 * {@link #readFromClassPath} as Java's class loader gives it.
 *
 * <p>The underlying file is opened read-only and never modified.
 */
public final class SafeArchive implements Closeable {
	private static final String CLASS = ".class";
	private static final String META_INF = "META-INF/";
	/** How the files of a signature end. */
	private static final List<String> SIGNATURE = List.of(".SF", ".DSA", ".RSA", ".EC");
	/** Where the copies for a version of Java are, each in a folder with its number. */
	private static final String VERSIONS = "META-INF/versions/";
	/** What {@link #copy} reads at a time. */
	private static final int COPY_BUFFER = 64 << 10;

	private final Path path;
	private final ArchiveLimits limits;
	private final ZipFile zip;
	private final Map<String, ZipEntry> entries;
	/** By a file's own name, where Java takes another copy than the entry of that name. */
	private final Map<String, ZipEntry> copies = new LinkedHashMap<>();
	private final int listBytes;
	private long manifestCost;
	/** The entries read so far, each counted once: reading one again holds nothing more of the archive. */
	private final Set<String> counted = new HashSet<>();
	private long totalRead;

	private SafeArchive(Path path, ArchiveLimits limits, ZipFile zip, Map<String, ZipEntry> entries, int listBytes) {
		this.path = path;
		this.limits = limits;
		this.zip = zip;
		this.entries = entries;
		this.listBytes = listBytes;
	}

	public static SafeArchive open(Path path, ArchiveLimits limits) throws ArchiveException {
		long size;
		try {
			if (!Files.isRegularFile(path)) {
				throw new ArchiveException("Not a regular file: " + path);
			}
			size = Files.size(path);
		} catch (IOException e) {
			throw new ArchiveException("Cannot read " + path + ": " + e.getMessage(), e);
		}
		if (size > limits.maxJarBytes()) {
			throw new ArchiveException("Archive is " + size + " bytes, larger than the limit of " + limits.maxJarBytes());
		}

		ZipFile zip;
		try {
			zip = new ZipFile(path.toFile(), ZipFile.OPEN_READ, StandardCharsets.UTF_8);
		} catch (ZipException e) {
			throw new ArchiveException("Not a valid zip/jar file: " + e.getMessage(), e);
		} catch (IOException e) {
			throw new ArchiveException("Cannot open archive: " + e.getMessage(), e);
		}

		try {
			Map<String, ZipEntry> entries = new LinkedHashMap<>();
			long declaredTotal = 0;
			// Every entry counts, a repeated directory's too.
			int count = 0;
			long listed = 0;
			Enumeration<? extends ZipEntry> en = zip.entries();
			while (en.hasMoreElements()) {
				ZipEntry entry = en.nextElement();
				if (count++ >= limits.maxEntries()) {
					throw new ArchiveException("Archive has more than " + limits.maxEntries() + " entries");
				}
				listed += listed(entry);
				if (listed > limits.maxListBytes()) throw new ArchiveException("Archive has a list of entries longer than " + limits.maxListBytes() + " bytes");
				String name = entry.getName();
				validateName(name);
				// Java's class loader takes a folder for the file of its name and gives it empty, in place of the class that a
				// later jar has.
				if (entry.isDirectory() && name.endsWith(CLASS + "/")) throw new ArchiveException("Folder named like a class: '" + name + "'");
				ZipEntry first = entries.putIfAbsent(name, entry);
				if (first != null) {
					// A directory's empty entry repeated (ReplayMod 1.20.1's assets/) holds nothing two readers could see
					// differently: no entry is extracted by name, and a directory is never read.
					if (isEmptyDirectory(first) && isEmptyDirectory(entry)) continue;
					throw new ArchiveException("Duplicate entry '" + name + "'");
				}
				long declared = entry.getSize();
				if (declared > limits.maxEntryBytes()) {
					throw new ArchiveException("Entry '" + name + "' is " + declared + " bytes uncompressed, above the limit of " + limits.maxEntryBytes());
				}
				if (declared > 0) {
					declaredTotal += declared;
					if (declaredTotal > limits.maxTotalUncompressedBytes()) {
						throw new ArchiveException("Archive declares more than " + limits.maxTotalUncompressedBytes() + " uncompressed bytes");
					}
				}
				long compressed = entry.getCompressedSize();
				if (declared > ArchiveLimits.RATIO_CHECK_THRESHOLD && compressed > 0
						&& declared / compressed > limits.maxCompressionRatio()) {
					throw new ArchiveException("Entry '" + name + "' has a suspicious compression ratio of " + declared / compressed + ":1");
				}
			}
			SafeArchive archive = new SafeArchive(path, limits, zip, entries, (int) listed);
			// Before Java is let at the jar.
			archive.checkWhatJavaReadsWhole();
			archive.checkJavaUsesIt();
			archive.findCopies();
			return archive;
		} catch (ArchiveException | Error e) {
			// An error too: a check that is given up ends with one.
			closeQuietly(zip, e);
			throw e;
		} catch (RuntimeException e) {
			// ZipFile throws unchecked exceptions for some malformed central directories.
			ArchiveException ex = new ArchiveException("Malformed archive: " + e.getMessage(), e);
			closeQuietly(zip, ex);
			throw ex;
		}
	}

	/**
	 * Java reads a manifest, and the files of a signature, whole and without a limit, whatever their headers say, and where
	 * that fails it may do so again for each name it is asked for. So each is read here first, within the limits of any
	 * entry: a jar with one that isn't as long as its header says is broken for Java too.
	 */
	private void checkWhatJavaReadsWhole() throws ArchiveException {
		for (ZipEntry entry : entries.values()) {
			if (!isReadWholeByJava(entry.getName())) continue;
			if (entry.getSize() > ManifestCost.MAX) throw costly(entry);
			byte[] data;
			try {
				data = read(entry);
				if (data.length != entry.getSize()) throw new ArchiveException("Entry '" + entry.getName() + "' holds fewer bytes than its header declares");
			} catch (ArchiveException e) {
				throw new ArchiveException("Java can't read it whole: " + e.getMessage(), e);
			}
			if (isManifest(entry.getName())) manifestCost += ManifestCost.of(data);
			if (manifestCost > ManifestCost.MAX) throw costly(entry);
		}
	}

	private static ArchiveException costly(ZipEntry entry) {
		return new ArchiveException("Its " + entry.getName() + " would cost Java too much time and memory");
	}

	/** A manifest or, of a signature's files, the one that has the same form. */
	private static boolean isManifest(String name) {
		return name.equalsIgnoreCase(JarFile.MANIFEST_NAME) || name.regionMatches(true, name.length() - 3, ".SF", 0, 3);
	}

	/**
	 * Java's class loader leaves out a whole jar, and says nothing, if it can't read a manifest that speaks of versions or of
	 * a class path. Java itself is asked, for a file that is there; so it looks nowhere else, whatever that class path names.
	 */
	private void checkJavaUsesIt() throws ArchiveException {
		String manifest = entries.keySet().stream().filter(name -> name.equalsIgnoreCase(JarFile.MANIFEST_NAME)).findFirst().orElse(null);
		if (manifest == null) return;
		try (URLClassLoader loader = new URLClassLoader(new URL[] { path.toUri().toURL() }, null)) {
			if (loader.findResource(manifest) == null) throw new ArchiveException("Java can't make sense of its " + manifest + ", and would find no class of it");
		} catch (ArchiveException e) {
			throw e;
		} catch (IOException e) {
			throw new ArchiveException("Cannot open archive: " + e.getMessage(), e);
		}
	}

	/** The manifest, whose name Java takes without regard to case, and the files of a signature beside it. */
	private static boolean isReadWholeByJava(String name) {
		if (!name.regionMatches(true, 0, META_INF, 0, META_INF.length()) || name.endsWith("/")) return false;
		String file = name.substring(META_INF.length());
		return file.equalsIgnoreCase("MANIFEST.MF")
				|| file.indexOf('/') < 0 && SIGNATURE.stream().anyMatch(end -> file.regionMatches(true, file.length() - end.length(), end, 0, end.length()));
	}

	/** Asks Java, whose rules on manifests, versions and settings of its own decide. Few jars have such copies. */
	private void findCopies() throws ArchiveException {
		Set<String> names = new LinkedHashSet<>();
		for (String entry : entries.keySet()) {
			if (!entry.startsWith(VERSIONS)) continue;
			int end = entry.indexOf('/', VERSIONS.length());
			if (end < 0) continue;
			// A folder too: Java finds it for the file of its name.
			String name = entry.substring(end + 1, entry.length() - (entry.endsWith("/") && end + 1 < entry.length() ? 1 : 0));
			if (!name.isEmpty()) names.add(name);
		}
		if (names.isEmpty()) return;
		try (JarFile jar = new JarFile(path.toFile(), false, ZipFile.OPEN_READ, JarFile.runtimeVersion())) {
			// Asked once: where it isn't, each lookup would find that out again.
			if (!jar.isMultiRelease()) return;
			for (String name : names) {
				// Names of one hash make each lookup go through all of them.
				Fence.check();
				JarEntry loaded = jar.getJarEntry(name);
				ZipEntry copy = loaded == null ? null : entries.get(loaded.getRealName());
				if (copy != null && !copy.getName().equals(name)) copies.put(name, copy);
			}
		} catch (IOException e) {
			throw new ArchiveException("Cannot open archive: " + e.getMessage(), e);
		}
	}

	/** A class as Java's class loader gives it; any other file as the jar has it, which is how Fabric Loader reads one. */
	private ZipEntry entry(String name) {
		return name.endsWith(CLASS) ? loaded(name) : entries.get(name);
	}

	/** What Java's class loader takes for a name from this jar, which may be a folder. */
	private ZipEntry loaded(String name) {
		ZipEntry entry = copies.get(name);
		if (entry == null) entry = entries.get(name);
		return entry == null ? entries.get(name + "/") : entry;
	}

	/** About what an entry takes in the archive's list: a fixed part, its name, and what else is said about it. */
	private static long listed(ZipEntry entry) {
		return ZipFile.CENHDR + bytes(entry.getName()) + (entry.getExtra() == null ? 0 : entry.getExtra().length)
				+ (entry.getComment() == null ? 0 : bytes(entry.getComment()));
	}

	/** How many bytes a text has at most as UTF-8. */
	private static int bytes(String text) {
		int bytes = text.length();
		for (int i = 0; i < text.length(); i++) {
			if (text.charAt(i) >= 0x80) bytes += 2;
		}
		return bytes;
	}

	/** A directory's entry (its name ends in {@code /}) declaring no content. */
	private static boolean isEmptyDirectory(ZipEntry entry) {
		return entry.isDirectory() && entry.getSize() == 0;
	}

	private static void closeQuietly(ZipFile zip, Throwable primary) {
		try {
			zip.close();
		} catch (IOException e) {
			primary.addSuppressed(e);
		}
	}

	/**
	 * Validates an archive entry name; package-private for tests. Every archive opened checks each of its entries' names,
	 * so this allocates nothing: the checks with a regular expression and a split took most of opening a game jar
	 *.
	 */
	static void validateName(String name) throws ArchiveException {
		int length = name.length();
		if (length == 0) throw new ArchiveException("Empty entry name");
		if (length > 1024) throw new ArchiveException("Entry name too long");
		char first = name.charAt(0);
		if (first == '/') throw new ArchiveException("Absolute entry name '" + name + "'");
		if (name.indexOf('\\') >= 0) throw new ArchiveException("Backslash in entry name '" + name + "'");
		if (length > 1 && name.charAt(1) == ':' && (first >= 'A' && first <= 'Z' || first >= 'a' && first <= 'z')) {
			throw new ArchiveException("Drive letter in entry name '" + name + "'");
		}
		for (int i = 0; i < length; i++) {
			char c = name.charAt(i);
			if (c < 0x20 || c == 0x7f) throw new ArchiveException("Control character in entry name");
		}
		// No empty, "." or ".." segment, a directory's trailing slash aside.
		int end = name.charAt(length - 1) == '/' ? length - 1 : length;
		int start = 0;
		for (int i = 0; i <= end; i++) {
			if (i < end && name.charAt(i) != '/') continue;
			int segment = i - start;
			if (segment == 0 || name.charAt(start) == '.' && (segment == 1 || segment == 2 && name.charAt(start + 1) == '.')) {
				throw new ArchiveException("Unsafe path segment in entry name '" + name + "'");
			}
			start = i + 1;
		}
	}

	/** About how long the archive's list of entries is, which stays in memory while it is open. */
	public int listBytes() {
		return listBytes;
	}

	/** What its manifest and the files of a signature cost Java, as {@link ManifestCost} counts. */
	public long manifestCost() {
		return manifestCost;
	}

	/** All entry names (including directories) in archive order. */
	public List<String> entryNames() {
		return List.copyOf(entries.keySet());
	}

	/**
	 * Names of the classes Java can load, as {@code .class} entries, excluding module descriptors, in archive order; then
	 * those that are there only for its version.
	 */
	public List<String> classEntryNames() {
		return Stream.concat(entries.keySet().stream(), copies.keySet().stream().filter(name -> !entries.containsKey(name)))
				.filter(n -> n.endsWith(CLASS) && !n.startsWith("META-INF/") && !n.endsWith("module-info.class"))
				.toList();
	}

	/** The names under which Java takes another copy than the entry of that name: of a multi-release jar, for its version. */
	public Set<String> versionedNames() {
		return Collections.unmodifiableSet(copies.keySet());
	}

	public boolean contains(String name) {
		return entry(name) != null;
	}

	/** The size an entry declares, which is never less than what is read of it; -1 where it is not there. */
	public long declaredSize(String name) {
		ZipEntry entry = entry(name);
		return entry == null ? -1 : entry.getSize();
	}

	/**
	 * Reads an entry fully, enforcing the per-entry and per-archive limits on the bytes actually decompressed, and the
	 * entry's declared size: {@code ZipFile} inflates past it, and the checks made when the archive was opened (the
	 * compression ratio, the declared total) and the memory a translation reserves trust it.
	 *
	 * @return the bytes, or {@code null} if the entry does not exist or is a directory
	 */
	public synchronized byte[] read(String name) throws ArchiveException {
		return read(entry(name));
	}

	/** Whether Java's class loader finds something of this name in the jar. */
	public boolean isOnClassPath(String name) {
		return loaded(name) != null;
	}

	/**
	 * A file as Java's class loader gives it, within the limits of {@link #read}: what the game reads by name from the
	 * class path, as Mixin does its configs, has to be looked at in this copy. A folder of the name is given empty.
	 *
	 * @return the bytes, or {@code null} if Java finds nothing of the name here
	 */
	public synchronized byte[] readFromClassPath(String name) throws ArchiveException {
		ZipEntry entry = loaded(name);
		return entry != null && entry.isDirectory() ? new byte[0] : read(entry);
	}

	private synchronized byte[] read(ZipEntry entry) throws ArchiveException {
		if (entry == null || entry.isDirectory()) return null;
		String name = entry.getName();
		long limit = limit(name);
		long budget = entry.getSize() >= 0 ? Math.min(entry.getSize(), limit) : limit;
		try (InputStream in = zip.getInputStream(entry)) {
			byte[] data;
			if (budget == entry.getSize() && presized(entry)) {
				// Into one array of the size it declares: readNBytes reads into buffers of its own, then copies them.
				data = new byte[(int) budget];
				int read = in.readNBytes(data, 0, data.length);
				if (read < data.length) data = Arrays.copyOf(data, read);
			} else {
				// Reading one byte past the budget detects oversized entries whatever their headers claim; the trailing
				// read() also rejects entries too large for a Java array when the budget is above that.
				data = in.readNBytes((int) Math.min(budget + 1, Integer.MAX_VALUE - 8));
			}
			if (data.length > budget || in.read() >= 0) throw oversized(name, budget, limit);
			count(name, data.length);
			return data;
		} catch (ArchiveException e) {
			throw e;
		} catch (IOException e) {
			throw failed(name, e);
		}
	}

	/**
	 * Copies an entry to {@code out} with the limits {@link #read} enforces, without holding it in memory: for an entry
	 * only written elsewhere (a server bundler's game jar, extracted to the cache). On a failure, what was copied before
	 * it is the caller's to discard.
	 *
	 * @return whether the entry exists (a directory doesn't count)
	 * @throws ArchiveException where reading the entry fails or exceeds the limits
	 * @throws IOException      where writing to {@code out} fails, as {@code out} threw it
	 */
	public synchronized boolean copy(String name, OutputStream out) throws IOException {
		ZipEntry entry = entry(name);
		if (entry == null || entry.isDirectory()) return false;
		// Counted under the entry's own name, as a read is.
		String stored = entry.getName();
		long limit = limit(stored);
		long budget = entry.getSize() >= 0 ? Math.min(entry.getSize(), limit) : limit;
		long copied = 0;
		byte[] buffer = new byte[COPY_BUFFER];
		InputStream opened;
		try {
			opened = zip.getInputStream(entry);
		} catch (IOException e) {
			throw failed(name, e);
		}
		try (InputStream in = opened) {
			for (int n; (n = readSome(in, buffer, name)) > 0; copied += n) {
				if (n > budget - copied) throw oversized(name, budget, limit);
				out.write(buffer, 0, n);
			}
		}
		count(stored, copied);
		return true;
	}

	/** How much an entry may hold now. */
	private long limit(String name) {
		return counted.contains(name) ? limits.maxEntryBytes()
				: Math.min(limits.maxEntryBytes(), limits.maxTotalUncompressedBytes() - totalRead);
	}

	private void count(String name, long bytes) {
		if (counted.add(name)) totalRead += bytes;
	}

	private static int readSome(InputStream in, byte[] buffer, String name) throws ArchiveException {
		try {
			return in.read(buffer);
		} catch (IOException e) {
			throw failed(name, e);
		}
	}

	private static ArchiveException failed(String name, IOException e) {
		return new ArchiveException("Failed to read entry '" + name + "': " + e.getMessage(), e);
	}

	/**
	 * Whether {@link #read} may make the array for an entry from the size it declares, before reading it: only a small
	 * one ({@link ArchiveLimits#RATIO_CHECK_THRESHOLD}), as a header declaring more than the entry holds then costs at
	 * most that. Both sizes in an archive's headers are its author's to write: a compressed size bounds nothing the
	 * archive's own length doesn't, so a larger entry is read into buffers as it arrives, costing what it holds.
	 */
	private static boolean presized(ZipEntry entry) {
		return entry.getSize() <= ArchiveLimits.RATIO_CHECK_THRESHOLD;
	}

	private static ArchiveException oversized(String name, long budget, long limit) {
		return new ArchiveException("Entry '" + name + "' " + (budget < limit ? "holds more bytes than its header declares"
				: "exceeds the decompression limit"));
	}

	/** {@link #read} for what is parsed as a whole: a larger entry is refused before it is inflated. */
	public byte[] read(String name, int maxBytes) throws ArchiveException {
		ZipEntry entry = entry(name);
		// What it holds is checked against what it declares as it is read.
		if (entry != null && entry.getSize() > maxBytes) {
			throw new ArchiveException("Entry '" + name + "' is " + entry.getSize() + " bytes; at most " + maxBytes + " are read of its kind");
		}
		return read(name);
	}

	/** The first {@code max} bytes of an entry, or all of a shorter one, without inflating the rest; {@code null} as {@link #read}. */
	public synchronized byte[] readStart(String name, int max) throws ArchiveException {
		ZipEntry entry = entry(name);
		if (entry == null || entry.isDirectory()) return null;
		try (InputStream in = zip.getInputStream(entry)) {
			return in.readNBytes(max);
		} catch (IOException e) {
			throw failed(name, e);
		}
	}

	/** Reads an entry as UTF-8 text, or returns {@code null} if absent. */
	public String readText(String name) throws ArchiveException {
		byte[] data = read(name);
		return data == null ? null : new String(data, StandardCharsets.UTF_8);
	}

	@Override
	public void close() throws IOException {
		zip.close();
	}

	@Override
	public String toString() {
		return "SafeArchive[" + path + "]";
	}
}
