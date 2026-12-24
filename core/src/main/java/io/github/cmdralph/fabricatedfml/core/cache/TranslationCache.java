package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricatedfml.core.archive.AtomicFiles;
import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * On-disk cache of translation outputs under {@code <gameDir>/.fabricated-fml/cache/v1}.
 *
 * <ul>
 *   <li><b>Sandboxed:</b> the root must resolve inside the game directory and no path component may be
 *       a link (a symbolic link, or a Windows junction, which the real path shows); cleanup deletes no link's
 *       target.</li>
 *   <li><b>Integrity-checked:</b> every entry records the SHA-256 of each file it contains and of the record; entries are
 *       verified before use and rebuilt if anything differs. For that a launch reads each file of the cache's that it uses.
 *       Only one that begins as the last one that went well did believes the hashes remembered for them, and it has to end as
 *       that did, writing nothing ({@link #trust}): so nothing is ever made from a damaged file and kept.</li>
 *   <li><b>Durable where remembered:</b> what a launch wrote is flushed to the disk before the index remembers its hash
 *       ({@link Written}), so that a file a power cut left empty is read again, and made again.</li>
 *   <li><b>Atomic:</b> entries are written to a temporary directory and moved into place. Launches sharing one
 *       game directory keep each other's entries: one already there that is the same stays, and the index is
 *       merged under a lock.</li>
 *   <li><b>Self-cleaning:</b> entries and nested jars unused for a configurable number of launches are deleted; an
 *       item that can't be deleted (a jar in use on Windows) is tried again the next launch. Nothing is deleted while
 *       another launch may have taken it and not saved that yet ({@link RunningLaunch}).</li>
 * </ul>
 */
public final class TranslationCache {
	public static final String LAYOUT_VERSION = "v1";
	/** For the files written here: an entry lists every class of other mods it depends on. */
	private static final int MAX_RECORD_LENGTH = 64 << 20;
	private static final Pattern SAFE_NAME = Pattern.compile("[a-z0-9_.-]{1,160}");
	private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
	private static final String ENTRY_FILE = "entry.json";
	/** In an entry's record: the hash of the rest of it. */
	private static final String RECORD_HASH = "recordSha256";
	private static final String INDEX_FILE = "index.json";
	/** How many times a store tries again when another launch is storing the same entry. */
	private static final int STORE_ATTEMPTS = 3;

	private final Path root;
	private final boolean reuse;
	private final boolean verify;
	/** By name, whatever its case: a folder found under another case than it has is the one that was used. */
	private final Map<String, Long> lastUsed = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);
	private final Map<String, Memo> hashMemo = new ConcurrentSkipListMap<>();
	/** {@code <parent jar sha>!/<entry>} → the nested jar extracted from it, so unchanged parents aren't re-read. */
	private final Map<String, NestedRef> nestedIndex = new ConcurrentSkipListMap<>();
	/**
	 * The unused items cleanup left this launch, as they were in use (Windows) or another launch was running: kept in the
	 * index, to be tried again next launch.
	 */
	private final Set<String> left = new ConcurrentSkipListSet<>(String.CASE_INSENSITIVE_ORDER);
	private final List<String> notes = Collections.synchronizedList(new ArrayList<>());
	private final long launch;
	private final RunningLaunch running;
	/** What this launch wrote, to be on the disk before the index remembers it. */
	final Written written = new Written();
	/** The files of the cache's own that this launch read for their hash. */
	private final Set<String> read = ConcurrentHashMap.newKeySet();
	private Mark mark;
	private volatile boolean trusting;
	/** Something was to be stored though the cache is trusted; whoever wanted that may have taken the refusal for its own trouble. */
	private volatile boolean unlikeLast;
	/** What this launch gives the game ({@link #endsWith}). */
	private String outcome;
	private boolean kept;
	/** How what is stored or set aside is moved: another only in the tests, as no file system here refuses as Windows does. */
	Mover mover = AtomicFiles::move;

	/** As {@link AtomicFiles#move}. */
	interface Mover {
		void move(Path source, Path target, CopyOption... options) throws IOException;
	}

	/**
	 * @param reuse  whether existing entries may be reused (config {@code cache.enabled})
	 * @param verify whether entries are re-hashed before reuse (config {@code cache.verifyIntegrity})
	 */
	public TranslationCache(Path gameDir, boolean reuse, boolean verify) throws IOException {
		Path game = gameDir.toAbsolutePath().normalize();
		Files.createDirectories(game);
		Path realGame = game.toRealPath();
		Path candidate = realGame.resolve(".fabricated-fml").resolve("cache").resolve(LAYOUT_VERSION).normalize();
		if (!candidate.startsWith(realGame)) {
			throw new IOException("Cache directory escapes the game directory: " + candidate);
		}
		this.root = candidate;
		this.reuse = reuse;
		this.verify = verify;
		try {
			CacheFiles.createRealDirectories(realGame, candidate);
			// Cleanup deletes inside these, so they must not lead out of the game directory either.
			for (String dir : new String[] {"entries", "nested", "tmp"}) CacheFiles.createRealDirectory(root.resolve(dir));
		} catch (IOException e) {
			throw new IOException(CacheException.message(root, e), e);
		}
		this.running = new RunningLaunch(root);
		this.launch = readIndex(false) + 1;
		cleanTmp();
	}

	public Path root() {
		return root;
	}

	/**
	 * Believes the hashes remembered for the cache's own files if the last launch was of this kind and went well. Until this
	 * is called, and else, each file is read before it is used.
	 *
	 * <p>Whoever trusts the cache has to find all in it: what would store something, or give the game something else than the
	 * last launch, throws {@link UnlikeLastLaunch}. Everything is then to be done again with a new cache that may not be
	 * trusted ({@link #abandon}).
	 *
	 * @param launch what tells one kind of launch from another: all that is installed, the game and the settings
	 * @param may    false for a launch that has to read the files whatever the last one was
	 */
	public boolean trust(String launch, boolean may) {
		mark = Mark.take(root, launch);
		trusting = reuse && may && mark.allowsTrust();
		return trusting;
	}

	public boolean isTrusting() {
		return trusting;
	}

	/** @param given all that this launch gives the game, the same for two that give it the same */
	public void endsWith(String given) {
		if (trusting && (unlikeLast || !mark.isSame(given))) throw new UnlikeLastLaunch("the game would get something else than at the last launch");
		outcome = given;
	}

	/** Ends a launch that is done again. */
	public void abandon() {
		running.end();
	}

	/**
	 * To be run once the game works that this launch led to, after {@link #finish}: the next one like it may trust the cache.
	 * Keeps nothing of the cache in memory.
	 */
	public Runnable worked() {
		return mark == null || outcome == null || !kept ? () -> {
		} : mark.putBack(outcome, trusting);
	}

	private void beforeWriting(String what) {
		if (!trusting) return;
		unlikeLast = true;
		throw new UnlikeLastLaunch(what + " is not in the cache any more, or damaged");
	}

	/** Notes about cache maintenance (rebuilt entries, deletions) for the report. */
	public List<String> notes() {
		synchronized (notes) {
			return List.copyOf(notes);
		}
	}

	/** A complete cache entry. */
	public record Entry(Path dir, Map<String, Object> metadata) {
		public Path file(String fileName) {
			return dir.resolve(fileName);
		}

		/** Whether the entry holds the file (lookup verified every file it lists). */
		public boolean has(String fileName) {
			return metadata.get("files") instanceof Map<?, ?> files && files.containsKey(fileName);
		}
	}

	/**
	 * An entry that only has to be put in its place: all that takes long for a large one is done.
	 *
	 * @param files  file name → content
	 * @param record {@code metadata} with the hashes of the files and its own, as it is written
	 */
	public record Draft(Map<String, byte[]> files, Map<String, Object> metadata, byte[] record) {
	}

	/** Directory-safe entry name: {@code <modid>-<first 40 hex of key>}. */
	public static String entryName(String modId, String keyHash) {
		String name = (modId + "-" + keyHash.substring(0, Math.min(40, keyHash.length()))).toLowerCase(java.util.Locale.ROOT);
		if (!SAFE_NAME.matcher(name).matches()) throw new IllegalArgumentException("Unsafe cache entry name " + name);
		return name;
	}

	/** A file's SHA-256, valid while its {@code stamp} (size, times, file key) is unchanged. */
	private record Memo(String stamp, String sha256, long launch) {
	}

	private record NestedRef(String sha256, long launch) {
	}

	/**
	 * Returns a verified entry, or empty when absent, disabled, or failing verification (then deleted).
	 *
	 * @param requiredFiles files the entry must hold (and list in its {@code entry.json})
	 */
	public Optional<Entry> lookup(String name, String... requiredFiles) {
		lastUsed.put(name, launch);
		if (!reuse) return Optional.empty();
		Path dir = root.resolve("entries").resolve(name);
		Path entryJson = dir.resolve(ENTRY_FILE);
		if (Files.isSymbolicLink(dir) || !Files.isRegularFile(entryJson, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
		String stamp = null;
		try {
			stamp = stamp(entryJson);
			Map<String, Object> meta = Json.parseObject(Files.readString(entryJson, StandardCharsets.UTF_8), MAX_RECORD_LENGTH);
			if (verify && !recordHash(meta).equals(meta.get(RECORD_HASH))) throw new JsonException("hash mismatch for " + ENTRY_FILE);
			if (!(meta.get("files") instanceof Map<?, ?> files)) throw new JsonException("missing files");
			for (String required : requiredFiles) {
				if (!files.containsKey(required)) throw new JsonException("missing " + required);
			}
			for (Map.Entry<?, ?> f : files.entrySet()) {
				String fileName = String.valueOf(f.getKey());
				if (!SAFE_NAME.matcher(fileName).matches()) throw new JsonException("unsafe file name " + fileName);
				Path file = dir.resolve(fileName);
				if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new JsonException("missing " + fileName);
				if (verify && !sha256(file).equals(f.getValue())) throw new JsonException("hash mismatch for " + fileName);
			}
			return Optional.of(new Entry(dir, meta));
		} catch (IOException | JsonException | RuntimeException e) {
			notes.add("Cache entry " + name + " failed verification (" + e.getMessage() + ") and will be rebuilt");
			setAsideIfStill(dir, stamp);
			return Optional.empty();
		}
	}

	/** Unless another launch sharing the game directory has put a sound entry there meanwhile, which a game may be using. */
	void setAsideIfStill(Path dir, String recordStamp) {
		try {
			if (stamp(dir.resolve(ENTRY_FILE)).equals(recordStamp)) setAside(dir);
		} catch (IOException e) {
			// In use (Windows) or gone already: the next store replaces it, or finds it replaced.
		}
	}

	/**
	 * @param files    file name → content (names must be simple, e.g. {@code overlay.jar})
	 * @param metadata extra JSON-serialisable metadata recorded in {@code entry.json}
	 */
	public static Draft draft(Map<String, byte[]> files, Map<String, Object> metadata) {
		Map<String, Object> hashes = new TreeMap<>();
		files.forEach((name, content) -> {
			if (!SAFE_NAME.matcher(name).matches() || name.equals(ENTRY_FILE)) throw new IllegalArgumentException("Unsafe cache file name " + name);
			hashes.put(name, Hashing.sha256(content));
		});
		Map<String, Object> meta = new LinkedHashMap<>(metadata);
		meta.put("files", hashes);
		meta.put(RECORD_HASH, recordHash(meta));
		return new Draft(files, meta, Json.write(meta, true).getBytes(StandardCharsets.UTF_8));
	}

	/** Stores an entry made of these ({@link #draft}). */
	public Entry store(String name, Map<String, byte[]> files, Map<String, Object> metadata) {
		return store(name, draft(files, metadata));
	}

	/** Atomically stores an entry. */
	public Entry store(String name, Draft draft) {
		try {
			return write(name, draft);
		} catch (IOException e) {
			throw new CacheException(root, e);
		}
	}

	private Entry write(String name, Draft draft) throws IOException {
		beforeWriting(name);
		Path tmp = Files.createTempDirectory(root.resolve("tmp"), "entry");
		try {
			fill(tmp, draft);
			Path target = root.resolve("entries").resolve(name);
			for (int attempt = 1; ; attempt++) {
				if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
					try {
						// An attempt before this one moved it, and another launch took it away.
						if (!Files.exists(tmp)) fill(Files.createDirectory(tmp), draft);
						mover.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
						lastUsed.put(name, launch);
						for (Map.Entry<?, ?> h : hashes(draft.metadata()).entrySet()) remember(target.resolve((String) h.getKey()), (String) h.getValue());
						return new Entry(target, draft.metadata());
					} catch (IOException e) {
						// Another launch sharing the game directory moved its copy in first: look at it below.
						if (attempt == STORE_ATTEMPTS) return storedByAnother(name, target, draft, e);
						continue;
					}
				}
				// Already there: stored by another launch sharing the game directory, whose game may be using it,
				// or left by a launch that didn't reuse it. The same files stay as they are; others are replaced. A record
				// of them other than this translation's is written over (an edited entry.json, which reading it rejected:
				// kept, the mod would be translated again each launch), the files staying.
				try {
					// An entry that is a link is never used (lookup): it goes, and what it leads to stays.
					if (!CacheFiles.isLink(target)) {
						// Without the rights to it, it can't be read, written over or moved away.
						CacheFiles.giveRights(target);
						if (holdsSameFiles(target, hashes(draft.metadata()))) {
							if (!Arrays.equals(Files.readAllBytes(target.resolve(ENTRY_FILE)), draft.record())) {
								AtomicFiles.writeAtomically(target.resolve(ENTRY_FILE), draft.record(), root.resolve("tmp"));
								notes.add("Cache entry " + name + " held another record of its files than this translation's (an edited entry.json?): rewritten");
							}
							lastUsed.put(name, launch);
							return new Entry(target, draft.metadata());
						}
					}
					if (attempt == STORE_ATTEMPTS) throw new IOException("Could not replace the cache entry " + name + ": another launch keeps storing it");
					setAside(target);
				} catch (NoSuchFileException e) {
					// Another launch cleaned it up meanwhile, or set it aside to put its own there.
					if (attempt == STORE_ATTEMPTS) return storedByAnother(name, target, draft, e);
				}
			}
		} finally {
			CacheFiles.deleteQuietly(tmp);
		}
	}

	private static void fill(Path dir, Draft draft) throws IOException {
		for (Map.Entry<String, byte[]> f : draft.files().entrySet()) Files.write(dir.resolve(f.getKey()), f.getValue());
		Files.write(dir.resolve(ENTRY_FILE), draft.record());
	}

	/** The entry that another launch stored while this one was still trying to; where there is none, the trouble is thrown. */
	private Entry storedByAnother(String name, Path target, Draft draft, IOException trouble) throws IOException {
		if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS) || CacheFiles.isLink(target) || !holdsSameFiles(target, hashes(draft.metadata()))) {
			throw trouble;
		}
		lastUsed.put(name, launch);
		return new Entry(target, draft.metadata());
	}

	private static Map<?, ?> hashes(Map<String, Object> metadata) {
		return (Map<?, ?>) metadata.get("files");
	}

	/** Whether the entry at {@code dir} holds a record of its own and exactly the files {@code hashes} lists, each intact. */
	private boolean holdsSameFiles(Path dir, Map<?, ?> hashes) {
		try {
			Path record = dir.resolve(ENTRY_FILE);
			// A link isn't one: it would never be used, so the entry is replaced.
			if (!Files.isRegularFile(record, LinkOption.NOFOLLOW_LINKS)) return false;
			Map<String, Object> meta = Json.parseObject(Files.readString(record, StandardCharsets.UTF_8), MAX_RECORD_LENGTH);
			if (!hashes.equals(meta.get("files"))) return false;
			for (Map.Entry<?, ?> h : hashes.entrySet()) {
				Path file = dir.resolve((String) h.getKey());
				if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !sha256(file).equals(h.getValue())) return false;
			}
			return true;
		} catch (IOException | JsonException | RuntimeException e) {
			return false;
		}
	}

	/** An entry's record as JSON reads it back. */
	private static Map<String, Object> record(Map<String, Object> meta) {
		try {
			return Json.parseObject(Json.write(meta, false), MAX_RECORD_LENGTH);
		} catch (JsonException e) {
			throw new IllegalArgumentException("A cache entry's record could not be read back: " + e.getMessage(), e);
		}
	}

	/** The hash of a record without this hash itself. */
	private static String recordHash(Map<String, Object> meta) {
		Map<String, Object> rest = record(meta);
		rest.remove(RECORD_HASH);
		return Hashing.sha256(Json.write(rest, false));
	}

	/**
	 * Moves {@code path} out of the way in one step, then deletes it: a launch looking it up meanwhile finds nothing there
	 * rather than part of it.
	 */
	private void setAside(Path path) throws IOException {
		Path aside = root.resolve("tmp").resolve(path.getFileName() + ".old-" + System.nanoTime());
		mover.move(path, aside, StandardCopyOption.ATOMIC_MOVE);
		CacheFiles.deleteQuietly(aside);
	}

	private void setAsideQuietly(Path path) {
		try {
			setAside(path);
		} catch (IOException e) {
			// In use (Windows) or gone already: the next store replaces it, or finds it replaced.
		}
	}

	/** Stores a nested jar content-addressed by SHA-256 and returns its path. */
	public Path storeNested(byte[] data) {
		String sha = Hashing.sha256(data);
		Path target = nestedJar(sha);
		try {
			if (!intactNested(target, sha)) {
				beforeWriting(nestedUse(sha));
				Path tmp = Files.createTempFile(root.resolve("tmp"), ".nested", ".tmp");
				try {
					Content content = out -> out.write(data);
					hashed(content, tmp);
					place(tmp, target, sha, content);
				} finally {
					CacheFiles.deleteQuietly(tmp);
				}
			}
		} catch (IOException e) {
			throw new CacheException(root, e);
		}
		lastUsed.put(nestedUse(sha), launch);
		return target;
	}

	/** {@link #storeNested(byte[])}, remembering that {@code entry} of the jar hashed {@code parentSha} holds it. */
	public Path storeNested(byte[] data, String parentSha, String entry) {
		Path target = storeNested(data);
		nestedIndex.put(nestedRef(parentSha, entry), new NestedRef(nestedSha(target), launch));
		return target;
	}

	/** A nested jar's bytes, written to the stream it is given ({@link #storeNested(Content, String, String)}). */
	@FunctionalInterface
	public interface Content {
		void writeTo(OutputStream out) throws IOException;
	}

	/**
	 * {@link #storeNested(byte[], String, String)} for a jar written to the cache as it is read, never held in memory whole
	 * (a server bundler's game jar): hashed as it is written to a temporary file, which then becomes the stored jar unless
	 * that is there already.
	 */
	public Path storeNested(Content content, String parentSha, String entry) throws IOException {
		beforeWriting(nestedRef(parentSha, entry));
		Path tmp;
		try {
			tmp = Files.createTempFile(root.resolve("tmp"), ".nested", ".tmp");
		} catch (IOException e) {
			throw new CacheException(root, e);
		}
		try {
			String sha = hashed(content, tmp);
			Path target = nestedJar(sha);
			try {
				if (!intactNested(target, sha)) place(tmp, target, sha, content);
			} catch (IOException e) {
				throw new CacheException(root, e);
			}
			lastUsed.put(nestedUse(sha), launch);
			nestedIndex.put(nestedRef(parentSha, entry), new NestedRef(sha, launch));
			return target;
		} finally {
			CacheFiles.deleteQuietly(tmp);
		}
	}

	/** Writes it to {@code file} and returns its hash. */
	private String hashed(Content content, Path file) throws IOException {
		MessageDigest digest = Hashing.sha256Digest();
		WatchedOutput watched = null;
		try (OutputStream opened = Files.newOutputStream(file)) {
			watched = new WatchedOutput(new DigestOutputStream(new BufferedOutputStream(opened), digest));
			try (OutputStream out = watched) {
				content.writeTo(out);
			}
		} catch (IOException e) {
			// What the content itself can't read is the caller's to report.
			if (watched != null && !watched.failed()) throw e;
			throw new CacheException(root, e);
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	/**
	 * The nested jar a previous launch extracted from {@code entry} of the jar hashed {@code parentSha}, if it is still
	 * in the cache (and intact, when verifying): the parent's content decides the nested jar's, so it needn't be read.
	 */
	public Optional<Path> nested(String parentSha, String entry) {
		NestedRef ref = nestedIndex.get(nestedRef(parentSha, entry));
		return ref == null ? Optional.empty() : storedNested(ref.sha256(), parentSha, entry);
	}

	/** {@link #storedNested(String)}, remembering that {@code entry} of the jar hashed {@code parentSha} holds it. */
	public Optional<Path> storedNested(String sha, String parentSha, String entry) {
		Optional<Path> target = storedNested(sha);
		if (target.isPresent()) nestedIndex.put(nestedRef(parentSha, entry), new NestedRef(sha, launch));
		return target;
	}

	/**
	 * The jar {@link #storeNested} stored with the SHA-256 {@code sha}, if it is still in the cache (and intact, when
	 * verifying): a caller that knows a jar's hash without reading it (the build recorded it) needn't read it.
	 */
	public Optional<Path> storedNested(String sha) {
		if (!reuse || !SHA256.matcher(sha).matches()) return Optional.empty();
		Path target = nestedJar(sha);
		if (!intactNested(target, sha)) return Optional.empty();
		lastUsed.put(nestedUse(sha), launch);
		return Optional.of(target);
	}

	/** Where the nested jar with the SHA-256 {@code sha} is stored. */
	private Path nestedJar(String sha) {
		return root.resolve("nested").resolve(sha + ".jar");
	}

	/** The nested jar's name in {@link #lastUsed}, as cleanup finds it. */
	private static String nestedUse(String sha) {
		return "nested/" + sha + ".jar";
	}

	/** {@link #nestedIndex}'s key for {@code entry} of the jar hashed {@code parentSha}. */
	private static String nestedRef(String parentSha, String entry) {
		return parentSha + "!/" + entry;
	}

	/**
	 * Moves a jar written to tmp/ to where it is stored.
	 *
	 * @param content what was written there
	 */
	private void place(Path tmp, Path target, String sha, Content content) throws IOException {
		for (int attempt = 1; ; attempt++) {
			try {
				// A folder in the way, which a file can't be moved onto.
				if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
					CacheFiles.giveRights(target);
					try {
						setAside(target);
					} catch (NoSuchFileException e) {
						// Another launch sharing the game directory did it first.
					}
				}
				// An attempt before this one moved it, and another launch took it away.
				if (!Files.exists(tmp) && !hashed(content, tmp).equals(sha)) {
					throw new CacheException(root, new IOException("What " + target + " is made from has changed"));
				}
				mover.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				remember(target, sha);
				return;
			} catch (IOException e) {
				// Another launch may have just stored the same jar, and hold it open (Windows).
				if (intactNested(target, sha)) return;
				if (attempt == STORE_ATTEMPTS) throw e;
			}
		}
	}

	/** Whether the nested jar stored at {@code target} is there and, when verifying, holds what its hash says. */
	private boolean intactNested(Path target, String sha) {
		try {
			return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && (!verify || sha256(target).equals(sha));
		} catch (IOException e) {
			// It is ours, and the jar it was made from can make it again.
			return false;
		}
	}

	/** The SHA-256 of a jar stored by {@link #storeNested}, which is its file name. */
	public static String nestedSha(Path nestedJar) {
		String name = nestedJar.getFileName().toString();
		return name.substring(0, name.length() - ".jar".length());
	}

	/**
	 * SHA-256 of a file, memoised across launches so unchanged mods are not re-hashed. The memo is keyed by path,
	 * size, modification time, creation time and, where the file system has them, change time and file key (inode):
	 * copying a jar over another with its old timestamp kept ({@code cp -p}, a restored backup) still changes the change
	 * time. Windows has neither, so there the creation time tells, which a jar copied in as a new file gets; one
	 * written over the old file in place may keep that file's. A file changed with all of them kept, its size
	 * included, isn't seen. One of the cache's own is therefore read once by each launch that doesn't {@link #trust}.
	 */
	public String sha256(Path file) throws IOException {
		String key = memoKey(file);
		String stamp = stamp(file);
		Memo memo = hashMemo.get(key);
		boolean isKnown = memo != null && memo.stamp().equals(stamp);
		if (isKnown && (trusting || read.contains(key) || !Path.of(key).startsWith(root))) {
			hashMemo.put(key, new Memo(stamp, memo.sha256(), launch));
			return memo.sha256();
		}
		String sha = Hashing.sha256(file);
		if (Path.of(key).startsWith(root)) {
			read.add(key);
			// Whoever wrote it may have been stopped before it was on the disk.
			if (!isKnown || !memo.sha256().equals(sha)) written.add(key);
		}
		hashMemo.put(key, new Memo(stamp, sha, launch));
		return sha;
	}

	/** Whether the file is there and has the hash it had when it was found. */
	public boolean isStill(Path file, String sha) {
		try {
			return sha256(file).equals(sha);
		} catch (IOException e) {
			return false;
		}
	}

	/** Records the hash of a file this cache just wrote, so the next launch doesn't hash it again. */
	private void remember(Path file, String sha) throws IOException {
		String key = memoKey(file);
		hashMemo.put(key, new Memo(stamp(file), sha, launch));
		written.add(key);
	}

	private static String memoKey(Path file) {
		return file.toAbsolutePath().normalize().toString();
	}

	/**
	 * What changes when a file does, as {@link #sha256} tells (its size, modification, creation and change times, and file
	 * key): for what is kept from a file across launches without reading it again.
	 */
	public static String stamp(Path file) throws IOException {
		BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
		return attrs.size() + "|" + attrs.lastModifiedTime().toMillis() + "|" + attrs.creationTime().toMillis() + "|" + changeTime(file) + "|" + attrs.fileKey();
	}

	private static Object changeTime(Path file) {
		try {
			return Files.getAttribute(file, "unix:ctime");
		} catch (UnsupportedOperationException | IllegalArgumentException | IOException e) {
			return "";
		}
	}

	/**
	 * Deletes entries and nested jars that have not been used for {@code maxUnusedLaunches} launches, then persists
	 * the index. Call once per launch after all lookups.
	 */
	public void finish(int maxUnusedLaunches) {
		// Before the lock, which others wait for. What can't be flushed isn't remembered, so it is read again next time.
		List<String> unflushed = written.flush();
		IndexLock lock = IndexLock.of(root, notes);
		try {
			// Asked before the index is read: a launch that has ended by then has saved there what it used.
			boolean beside = running.beside();
			// What other launches sharing the game directory recorded since this one read the index.
			long saved = readIndex(true);
			unflushed.forEach(hashMemo::remove);
			kept = unflushed.isEmpty();
			cleanAndSave(Math.max(launch, saved), maxUnusedLaunches, beside);
		} finally {
			running.end();
			if (lock != null) lock.close();
		}
	}

	private void cleanAndSave(long savedLaunch, int maxUnusedLaunches, boolean beside) {
		gcDirectory(root.resolve("entries"), "", maxUnusedLaunches, beside);
		gcDirectory(root.resolve("nested"), "nested/", maxUnusedLaunches, beside);
		// What is left that long unused has no file to clean: a name looked up but never stored (a failed translation).
		// An item cleanup left stays, to be tried again.
		lastUsed.entrySet().removeIf(e -> launch - e.getValue() > maxUnusedLaunches && !left.contains(e.getKey()));
		hashMemo.values().removeIf(m -> launch - m.launch() > maxUnusedLaunches);
		nestedIndex.values().removeIf(n -> launch - n.launch() > maxUnusedLaunches);
		try {
			Map<String, Object> index = new LinkedHashMap<>();
			index.put("launch", savedLaunch);
			index.put("lastUsed", new TreeMap<>(lastUsed));
			Map<String, Object> hashes = new TreeMap<>();
			hashMemo.forEach((k, m) -> hashes.put(k, List.of(m.stamp(), m.sha256(), m.launch())));
			index.put("hashes", hashes);
			Map<String, Object> nested = new TreeMap<>();
			nestedIndex.forEach((k, n) -> nested.put(k, List.of(n.sha256(), n.launch())));
			index.put("nested", nested);
			Path saved = root.resolve(INDEX_FILE);
			// A folder in the way, which a file can't be moved onto.
			if (Files.isDirectory(saved, LinkOption.NOFOLLOW_LINKS)) {
				CacheFiles.giveRights(saved);
				setAside(saved);
			}
			// An index that a power cut empties is only reset, so a launch that wrote nothing doesn't wait for the disk.
			AtomicFiles.writeAtomically(saved, Json.write(index, true).getBytes(StandardCharsets.UTF_8), root.resolve("tmp"),
					written.isEmpty() ? file -> {
					} : written.flusher);
		} catch (IOException e) {
			notes.add("Could not save cache index: " + e.getMessage());
		}
	}

	private void gcDirectory(Path dir, String prefix, int maxUnused, boolean beside) {
		if (!Files.isDirectory(dir)) return;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
			for (Path p : stream) {
				String name = prefix + p.getFileName();
				Long used = lastUsed.get(name);
				if (used == null) {
					// First time seen by this index (e.g. created before an upgrade): start counting now.
					lastUsed.put(name, launch);
					continue;
				}
				if (launch - used > maxUnused) {
					// Asked again for each: one may have started since.
					if (beside || running.beside()) {
						left.add(name);
						continue;
					}
					CacheFiles.deleteQuietly(p);
					if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
						// In use (a jar FML has open, on Windows): the item stays, as unused as before, for the next launch.
						left.add(name);
						notes.add("Could not remove unused cache item " + name + "; it is tried again next launch");
						continue;
					}
					lastUsed.remove(name);
					notes.add("Removed unused cache item " + name);
				}
			}
		} catch (IOException e) {
			notes.add("Cache cleanup of " + dir + " failed: " + e.getMessage());
		}
	}

	/**
	 * Reads the index into this launch's maps and returns the launch count it saved.
	 *
	 * @param merge whether to keep this launch's own record of an item where it is the newer (when saving)
	 */
	private long readIndex(boolean merge) {
		Path index = root.resolve(INDEX_FILE);
		if (!Files.isRegularFile(index, LinkOption.NOFOLLOW_LINKS)) return 0;
		try {
			// The cache's own file, which grows with the number of mods: not held to the cap for mod-supplied JSON.
			Map<String, Object> json = Json.parseObject(Files.readString(index, StandardCharsets.UTF_8), MAX_RECORD_LENGTH);
			if (json.get("lastUsed") instanceof Map<?, ?> m) {
				for (Map.Entry<?, ?> e : m.entrySet()) {
					if (e.getValue() instanceof Number n) lastUsed.merge(String.valueOf(e.getKey()), n.longValue(), Math::max);
				}
			}
			if (json.get("hashes") instanceof Map<?, ?> h) {
				h.forEach((k, v) -> {
					if (v instanceof List<?> l && l.size() == 3 && l.get(0) instanceof String stamp && l.get(1) instanceof String sha
							&& l.get(2) instanceof Number used) {
						Memo saved = new Memo(stamp, sha, used.longValue());
						hashMemo.merge(String.valueOf(k), saved, (own, other) -> merge && own.launch() >= other.launch() ? own : other);
					}
				});
			}
			if (json.get("nested") instanceof Map<?, ?> n) {
				n.forEach((k, v) -> {
					if (v instanceof List<?> l && l.size() == 2 && l.get(0) instanceof String sha && SAFE_NAME.matcher(sha + ".jar").matches()
							&& l.get(1) instanceof Number used) {
						NestedRef saved = new NestedRef(sha, used.longValue());
						nestedIndex.merge(String.valueOf(k), saved, (own, other) -> merge && own.launch() >= other.launch() ? own : other);
					}
				});
			}
			return json.get("launch") instanceof Number n ? n.longValue() : 0;
		} catch (IOException | JsonException e) {
			notes.add(merge ? "Cache index was unreadable; saved this launch's alone: " + e.getMessage()
					: "Cache index was unreadable and has been reset: " + e.getMessage());
			return 0;
		}
	}

	private void cleanTmp() {
		// Leftovers from a crashed launch. Recent files may belong to another game instance using the same game
		// directory right now (a client and a server started from one folder), so they are left alone.
		long cutoff = System.currentTimeMillis() - 60 * 60 * 1000L;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(root.resolve("tmp"))) {
			for (Path p : stream) {
				if (Files.getLastModifiedTime(p, LinkOption.NOFOLLOW_LINKS).toMillis() < cutoff) CacheFiles.deleteQuietly(p);
			}
		} catch (IOException e) {
			notes.add("Could not clean temporary cache files: " + e.getMessage());
		}
	}
}
