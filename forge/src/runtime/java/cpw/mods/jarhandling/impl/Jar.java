package cpw.mods.jarhandling.impl;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.module.ModuleDescriptor;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSigner;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import cpw.mods.jarhandling.JarMetadata;
import cpw.mods.jarhandling.SecureJar;

/**
 * One jar or folder, read with the JDK's file systems. SecureJarHandler's own needs its union file system, which only
 * ModLauncher installs, and Fabric Loader is what starts the game here. Signatures are not checked: the jars that are read
 * are translations, which no signature covers.
 */
public final class Jar implements SecureJar {
	private static final CodeSigner[] NOBODY = new CodeSigner[0];

	private final Path path;
	/** The folder that the jar's files are below, which holds none if there is nothing at {@link #path}. */
	private final Path root;
	private final BiPredicate<String, String> filter;
	private final Manifest manifest;
	private final JarMetadata metadata;
	private final ModuleDataProvider data = new Data();
	private Set<String> packages;
	private List<Provider> providers;

	public Jar(Supplier<Manifest> defaultManifest, Function<SecureJar, JarMetadata> metadata, BiPredicate<String, String> filter, Path... paths) {
		if (paths.length != 1) throw new UnsupportedOperationException("A mod file of several paths, as only a development setup has: " + List.of(paths));
		this.path = paths[0];
		this.filter = filter;
		try {
			this.root = Files.isRegularFile(path)
					? FileSystems.newFileSystem(path, Map.of("releaseVersion", "runtime")).getPath("/") : path;
			Path file = root.resolve("META-INF/MANIFEST.MF");
			if (Files.exists(file)) {
				try (InputStream in = Files.newInputStream(file)) {
					this.manifest = new Manifest(in);
				}
			} else {
				this.manifest = defaultManifest.get();
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		// Last, as it asks this jar about itself.
		this.metadata = metadata.apply(this);
	}

	@Override
	public ModuleDataProvider moduleDataProvider() {
		return data;
	}

	@Override
	public Path getPrimaryPath() {
		return path;
	}

	@Override
	public CodeSigner[] getManifestSigners() {
		return NOBODY;
	}

	@Override
	public Status verifyPath(Path file) {
		return Status.NONE;
	}

	@Override
	public Status getFileStatus(String name) {
		return Status.NONE;
	}

	@Override
	public Attributes getTrustedManifestEntries(String name) {
		return null;
	}

	@Override
	public boolean hasSecurityData() {
		return false;
	}

	@Override
	public synchronized Set<String> getPackages() {
		if (packages == null) {
			try (Stream<Path> files = Files.walk(root)) {
				packages = files.filter(file -> file.toString().endsWith(".class") && Files.isRegularFile(file)).map(root::relativize)
						.filter(file -> file.getParent() != null && !file.startsWith("META-INF") && keeps(file))
						.map(file -> file.getParent().toString().replace('/', '.')).collect(Collectors.toSet());
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
		return packages;
	}

	@Override
	public synchronized List<Provider> getProviders() {
		if (providers == null) {
			Path services = root.resolve("META-INF/services");
			if (!Files.isDirectory(services)) return providers = List.of();
			try (Stream<Path> files = Files.list(services)) {
				providers = files.filter(file -> Files.isRegularFile(file) && keeps(root.relativize(file)))
						.map(file -> Provider.fromPath(file, filter)).toList();
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
		return providers;
	}

	private boolean keeps(Path file) {
		return filter == null || filter.test(file.toString(), root.toString());
	}

	@Override
	public String name() {
		return metadata.name();
	}

	@Override
	public Path getPath(String first, String... rest) {
		Path result = below(root, first);
		for (String next : rest) result = below(result, next);
		return result;
	}

	private static Path below(Path folder, String name) {
		int start = 0;
		while (start < name.length() && name.charAt(start) == '/') start++;
		return folder.resolve(name.substring(start));
	}

	@Override
	public Path getRootPath() {
		return root;
	}

	@Override
	public String toString() {
		return "Jar[" + path + "]";
	}

	private final class Data implements ModuleDataProvider {
		@Override
		public String name() {
			return metadata.name();
		}

		@Override
		public ModuleDescriptor descriptor() {
			return metadata.descriptor();
		}

		@Override
		public URI uri() {
			return root.toUri();
		}

		@Override
		public Optional<URI> findFile(String name) {
			Path file = getPath(name);
			return Files.exists(file) ? Optional.of(file.toUri()) : Optional.empty();
		}

		@Override
		public Optional<InputStream> open(String name) {
			Path file = getPath(name);
			if (!Files.isRegularFile(file)) return Optional.empty();
			try {
				return Optional.of(Files.newInputStream(file));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}

		@Override
		public Manifest getManifest() {
			return manifest;
		}

		@Override
		public CodeSigner[] verifyAndGetSigners(String name, byte[] bytes) {
			return NOBODY;
		}
	}
}
