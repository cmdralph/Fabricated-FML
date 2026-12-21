package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

/** Finds the platform's mods among jars, and what they bundle. Reads bytes only, each jar behind {@link SafeArchive}. */
public final class Discovery {
	private static final String FABRIC_METADATA = "fabric.mod.json";
	private static final int MAX_DEPTH = 8;

	/** A jar that can't be used, before anything is known about its mods. */
	public record Refused(String id, String version, String file, String reason) {
	}

	/** @param parent the jar that bundles it */
	private record Library(Path path, Candidate parent) {
	}

	private final Platform platform;
	private final TranslationCache cache;
	private final List<ModJar> mods = new ArrayList<>();
	private final List<Refused> refused = new ArrayList<>();
	private final List<NestedJars.Found<Library>> bundled = new ArrayList<>();

	public Discovery(Platform platform, TranslationCache cache) {
		this.platform = platform;
		this.cache = cache;
	}

	/** Whether a jar is for this platform and has no Fabric side, which would be the one to use. */
	public static boolean isCandidate(Path jar, Platform platform) {
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			return archive.contains(platform.metadataPath()) && !archive.contains(FABRIC_METADATA);
		} catch (IOException e) {
			return false; // Fabric Loader has already said what is wrong with it
		}
	}

	/** Adds a jar from the mods folder that {@link #isCandidate}. */
	public void add(Path jar) {
		String name = jar.getFileName().toString();
		int modsBefore = mods.size();
		int bundledBefore = bundled.size();
		try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
			String sha = cache.sha256(jar);
			Candidate candidate = candidate(archive, name, false);
			if (candidate == null) return;
			mods.add(new ModJar(candidate, jar, sha));
			nested(archive, sha, name, candidate, 1);
		} catch (IOException e) {
			// Without all of its parts none of them is used.
			mods.subList(modsBefore, mods.size()).clear();
			bundled.subList(bundledBefore, bundled.size()).clear();
			refused.add(new Refused(name, "", name, "the jar can't be used: " + e.getMessage()));
		}
	}

	/** The jar's metadata, or null when that is no use, which is then in {@link #refused}. */
	private Candidate candidate(SafeArchive archive, String source, boolean nested) throws IOException {
		try {
			ModFile file = ModsTomlParser.parse(archive.readText(platform.metadataPath()), jarVersion(archive));
			String unsupported = unsupported(archive, file);
			if (unsupported == null) return new Candidate(file, source, nested);
			refused.add(new Refused(file.first().id(), file.first().version(), source, unsupported));
		} catch (MetadataException e) {
			refused.add(new Refused(source, "", source, e.getMessage()));
		}
		return null;
	}

	/** What the jar relies on that Fabricated-FML doesn't do, so that it would not work as its author means it to. */
	private String unsupported(SafeArchive archive, ModFile file) {
		for (Map.Entry<String, String> entry : platform.unsupported().entrySet()) {
			if (archive.contains(entry.getKey())) return entry.getValue();
		}
		for (ModFile.Mod mod : file.mods()) {
			if (mod.enumExtensions() != null) return "it adds values to enums, which isn't supported yet";
		}
		return null;
	}

	private static String jarVersion(SafeArchive archive) throws IOException {
		if (!archive.contains("META-INF/MANIFEST.MF")) return null;
		try {
			return new Manifest(new ByteArrayInputStream(archive.read("META-INF/MANIFEST.MF"))).getMainAttributes()
					.getValue(Attributes.Name.IMPLEMENTATION_VERSION);
		} catch (ArchiveException e) {
			throw e;
		} catch (IOException e) {
			return null; // a manifest nobody can read names no version
		}
	}

	private void nested(SafeArchive archive, String sha, String source, Candidate parent, int depth) throws IOException {
		if (!archive.contains(NestedJars.METADATA_PATH)) return;
		List<NestedJar> jars;
		try {
			jars = NestedJars.parse(new String(archive.read(NestedJars.METADATA_PATH), StandardCharsets.UTF_8));
		} catch (MetadataException e) {
			throw new ArchiveException(e.getMessage(), e);
		}
		for (NestedJar jar : jars) {
			if (platform.suppliedLibraries().contains(jar.group() + ":" + jar.artifact())) continue;
			if (depth > MAX_DEPTH) throw new ArchiveException("it bundles jars more than " + MAX_DEPTH + " deep");
			if (!archive.contains(jar.path())) throw new ArchiveException("it lists the bundled jar " + jar.path() + ", which isn't there");
			Path stored = cache.nested(sha, jar.path()).orElse(null);
			if (stored == null) stored = cache.storeNested(archive.read(jar.path()), sha, jar.path());
			String name = source + " > " + jar.path().substring(jar.path().lastIndexOf('/') + 1);
			try (SafeArchive inner = SafeArchive.open(stored, ArchiveLimits.DEFAULTS)) {
				Candidate self = parent;
				if (inner.contains(platform.metadataPath()) && !inner.contains(FABRIC_METADATA)) {
					self = candidate(inner, name, true);
					if (self == null) continue;
					mods.add(new ModJar(self, stored, TranslationCache.nestedSha(stored)));
				} else {
					bundled.add(new NestedJars.Found<>(jar, name, new Library(stored, parent)));
				}
				nested(inner, TranslationCache.nestedSha(stored), name, self, depth + 1);
			}
		}
	}

	public List<ModJar> mods() {
		return List.copyOf(mods);
	}

	public List<Refused> refused() {
		return List.copyOf(refused);
	}

	/**
	 * The libraries these jars bundle, one copy of each, for the class path.
	 *
	 * @param broken gets each jar whose copy of a library no other copy can stand in for, with the reason
	 */
	public List<Path> libraries(List<Candidate> loaded, Map<Candidate, String> broken) {
		Set<Candidate> alive = new HashSet<>(loaded);
		NestedJars.Selection<Library> selection = NestedJars.select(bundled.stream().filter(found -> alive.contains(found.handle().parent())).toList());
		selection.unmet().forEach(unmet -> broken.putIfAbsent(unmet.request().handle().parent(), unmet.reason()));
		return selection.chosen().stream().map(found -> found.handle().path()).distinct().toList();
	}
}
