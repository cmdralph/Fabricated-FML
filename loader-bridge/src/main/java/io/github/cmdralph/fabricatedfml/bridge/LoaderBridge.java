package io.github.cmdralph.fabricatedfml.bridge;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinLevel;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.fabricmc.loader.api.metadata.version.VersionInterval;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.game.GameProvider;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.fabricmc.loader.impl.launch.FabricMixinVersions;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import net.fabricmc.loader.impl.metadata.ModMetadataParser;
import net.fabricmc.loader.impl.metadata.VersionOverrides;

/**
 * Everything that touches Fabric Loader's internals.
 *
 * <p>It works while Loader creates its language adapters: mods are resolved and on the class path, but entrypoints,
 * class tweakers and mixin configs are still to be read from {@code FabricLoaderImpl.mods}. Loader iterates that list at
 * the time, so {@link #add} puts a new one in its place.
 */
public final class LoaderBridge {
	/** A mod for Loader to load: its {@code fabric.mod.json}, and its jars, the first one's files winning. */
	public record Addition(String metadata, List<Path> jars) {
		public Addition {
			jars = List.copyOf(jars);
		}
	}

	private final FabricLoaderImpl loader = FabricLoaderImpl.INSTANCE;
	private List<Path> modRoots;
	/** Why a file of a mod in {@link #mods} could not be read, if one couldn't. */
	private volatile IOException unreadable;
	/** How a Fabric mod's jar is opened: another only in the tests, which count. */
	Opening opening = path -> SafeArchive.open(path, ArchiveLimits.DEFAULTS);

	/** As {@link SafeArchive#open}. */
	interface Opening {
		SafeArchive open(Path jar) throws IOException;
	}

	public boolean isClient() {
		return loader.getEnvironmentType() == EnvType.CLIENT;
	}

	public Path gameDir() {
		return loader.getGameDir();
	}

	public Path configDir() {
		return loader.getConfigDir();
	}

	/** Where Loader looks for mods. */
	public Path modsDir() {
		String set = System.getProperty("fabric.modsFolder");
		return set == null ? gameDir().resolve("mods") : Path.of(set);
	}

	/** The versions of the mods Loader has resolved, by id and by every id they provide. */
	public Map<String, String> installed() {
		Map<String, String> versions = new TreeMap<>();
		for (ModContainer mod : loader.getAllMods()) {
			String version = mod.getMetadata().getVersion().getFriendlyString();
			versions.put(mod.getMetadata().getId(), version);
			for (String provided : mod.getMetadata().getProvides()) versions.putIfAbsent(provided, version);
		}
		return versions;
	}

	/** The jar the Mixin that Fabric Loader runs comes from. */
	public Path mixinJar() {
		return jarOf("org.spongepowered.asm.mixin.Mixins", FabricLoaderImpl.class.getClassLoader());
	}

	/** The jar {@code loader} reads a class from, without initialising the class. */
	static Path jarOf(String type, ClassLoader loader) {
		try {
			return Path.of(Class.forName(type, false, loader).getProtectionDomain().getCodeSource().getLocation().toURI());
		} catch (ClassNotFoundException | URISyntaxException e) {
			throw new IllegalStateException("Fabricated-FML can't find the jar of " + type, e);
		}
	}

	/** A file inside a loaded mod. */
	public Path file(String modId, String path) {
		return FabricLoader.getInstance().getModContainer(modId).flatMap(mod -> mod.findPath(path))
				.orElseThrow(() -> new IllegalStateException(modId + " has no " + path));
	}

	/** The jar a mod was installed as. */
	public Path jar(String modId) {
		return FabricLoader.getInstance().getModContainer(modId).orElseThrow().getOrigin().getPaths().get(0);
	}

	/** The jars of the installed mods that aren't inside another, without the game and Java. */
	public Set<Path> jars() throws IOException {
		Set<Path> jars = new HashSet<>();
		for (ModContainer mod : loader.getAllMods()) {
			if (mod.getMetadata().getType().equals("builtin") || mod.getOrigin().getKind() != ModOrigin.Kind.PATH) continue;
			for (Path path : mod.getOrigin().getPaths()) if (Files.exists(path)) jars.add(path.toRealPath());
		}
		return jars;
	}

	/** The mixin configs of every installed mod, with the mod each belongs to. */
	public Map<String, String> mixinConfigs() {
		Map<String, String> configs = new TreeMap<>();
		for (ModContainerImpl mod : loader.getModsInternal()) {
			for (String config : mod.getMetadata().getMixinConfigs(loader.getEnvironmentType())) configs.put(config, mod.getMetadata().getId());
		}
		return configs;
	}

	/** Throws when a file of {@link #mods} could not be read, which then looked as if it weren't there. */
	public void checkReads() throws IOException {
		if (unreadable != null) throw new IOException("Could not read a file of an installed mod: " + unreadable.getMessage(), unreadable);
	}

	/** What the checks need of every installed Fabric mod. */
	public List<Installed> mods() {
		List<Installed> mods = new ArrayList<>();
		for (ModContainerImpl mod : loader.getModsInternal()) {
			if (!mod.getMetadata().getType().equals("builtin")) mods.add(installed(mod, loader.getEnvironmentType()));
		}
		return mods;
	}

	Installed installed(ModContainerImpl mod, EnvType side) {
		Function<String, byte[]> files = path -> {
			try {
				Path file = mod.findPath(path).orElse(null);
				return file == null || !Files.isRegularFile(file) ? null : Files.readAllBytes(file);
			} catch (IOException e) {
				unreadable = e;
				return null;
			}
		};
		LoaderModMetadata metadata = mod.getMetadata();
		return new Installed(metadata.getId(), List.copyOf(metadata.getMixinConfigs(side)), metadata.getClassTweaker(), files, mixinLevel(metadata),
				onClassPath(mod, files));
	}

	/**
	 * A mod's files as Java's class loader gives them: from a multi-release jar, the copy for this version of Java. Which have
	 * one is worked out when a file is first asked for, and the mod's jar is opened again only for those, as that takes a
	 * while.
	 *
	 * @param plain a file as Fabric Loader reads it, which is the same for all others
	 */
	private Function<String, byte[]> onClassPath(ModContainerImpl mod, Function<String, byte[]> plain) {
		AtomicReference<Set<String>> versioned = new AtomicReference<>();
		return name -> {
			Set<String> names = versioned.get();
			if (names == null) versioned.set(names = versioned(mod));
			if (names.contains(name)) {
				for (Path path : mod.getCodeSourcePaths()) {
					if (!Files.isRegularFile(path)) continue;
					try (SafeArchive jar = opening.open(path)) {
						if (jar.isOnClassPath(name)) return jar.readFromClassPath(name);
					} catch (IOException e) {
						// As below.
					}
				}
			}
			return plain.apply(name);
		};
	}

	/** The names under which Java takes another copy than the plain one out of one of the mod's jars. */
	private Set<String> versioned(ModContainerImpl mod) {
		Set<String> names = new HashSet<>();
		if (mod.findPath("META-INF/versions").isEmpty()) return names;
		for (Path path : mod.getCodeSourcePaths()) {
			if (!Files.isRegularFile(path)) continue;
			try (SafeArchive jar = opening.open(path)) {
				names.addAll(jar.versionedNames());
			} catch (IOException e) {
				// A jar that Loader takes and we don't: it goes by what Loader reads.
			}
		}
		return names;
	}

	/**
	 * The {@link MixinLevel} by whose rules Loader has Mixin run a mod's mixins: that of the lowest Loader the mod, as
	 * Loader's overrides have it, holds out for, as {@code FabricMixinBootstrap.getMixinCompat} works it out. Which Loader
	 * each level takes is asked of the running one, which may be older than ours and not know the newest.
	 */
	static int mixinLevel(ModMetadata mod) {
		List<VersionInterval> accepted = List.of(VersionInterval.INFINITE);
		for (ModDependency dependency : mod.getDependencies()) {
			if (!dependency.getModId().equals("fabricloader") && !dependency.getModId().equals("fabric-loader")) continue;
			if (dependency.getKind() == ModDependency.Kind.DEPENDS) {
				accepted = VersionInterval.and(accepted, dependency.getVersionIntervals());
			} else if (dependency.getKind() == ModDependency.Kind.BREAKS) {
				accepted = VersionInterval.and(accepted, VersionInterval.not(dependency.getVersionIntervals()));
			}
		}
		// In order, so the first begins lowest. A mod that accepts none never gets this far: Loader stops the launch.
		Version lowest = accepted.isEmpty() ? null : accepted.get(0).getMin();
		if (lowest == null) return MixinLevel.OLDEST;
		for (MixinLevel.Since since : MixinLevel.LOADERS) {
			String loader = FabricMixinVersions.getMinLoaderVersion(since.level());
			if (loader == null) continue;
			try {
				if (lowest.compareTo(SemanticVersion.parse(loader)) >= 0) return since.level();
			} catch (VersionParsingException e) {
				throw new IllegalStateException(e);
			}
		}
		return MixinLevel.OLDEST;
	}

	/** The game's classes as they are before any transformation. They can't be loaded yet. */
	public ClassBytesSource gameClasses() {
		return roots(FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getRootPaths());
	}

	/** The jars, or folders, the game's classes are read from. */
	public List<Path> gameJars() {
		return FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getOrigin().getPaths();
	}

	/** The classes Fabric Loader patched itself, by their names with dots: what it loads instead of those of {@link #gameClasses}. */
	public Map<String, byte[]> patchedByLoader() throws ReflectiveOperationException {
		return GameClasses.patchedByLoader(loader.getGameProvider().getEntrypointTransformer());
	}

	/**
	 * Puts the classes of a jar in place of the game's, for Fabric Loader to tweak and mix into as if they were the game's.
	 * To be called before any of them is loaded.
	 */
	public void replaceGameClasses(Path jar) throws IOException, ReflectiveOperationException {
		GameClasses.replace(loader.getGameProvider().getEntrypointTransformer(), jar, FabricLauncherBase.getLauncher()::isClassLoaded);
	}

	/** Whether the game has classes in a package, or in one below it. */
	public boolean gameHasPackage(String name) {
		return hasPackage(FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getRootPaths(), name);
	}

	/** Whether a Fabric mod has classes in a package, or in one below it. */
	public boolean modHasPackage(String name) {
		return hasPackage(modRoots(), name);
	}

	/** A mod chose the name, so it may be anything, half a character included: file systems refuse those each in their own way. */
	static boolean hasPackage(List<Path> roots, String name) {
		if (name.isEmpty() || name.startsWith(".") || name.endsWith(".") || name.contains("..") || name.contains("/") || name.contains("\\")) return false;
		try {
			return roots.stream().anyMatch(root -> Files.isDirectory(root.resolve(name.replace('.', '/'))));
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	/** The classes of every installed Fabric mod. */
	public ClassBytesSource modClasses() {
		return roots(modRoots());
	}

	private List<Path> modRoots() {
		if (modRoots == null) {
			List<Path> roots = new ArrayList<>();
			for (ModContainer mod : loader.getAllMods()) {
				if (!mod.getMetadata().getId().equals("minecraft") && !mod.getMetadata().getType().equals("builtin")) roots.addAll(mod.getRootPaths());
			}
			modRoots = roots;
		}
		return modRoots;
	}

	static ClassBytesSource roots(List<Path> roots) {
		return new ClassBytesSource() {
			@Override
			public byte[] read(String name) throws IOException {
				Path file = file(roots, name);
				return file == null ? null : Files.readAllBytes(file);
			}

			@Override
			public boolean contains(String name) {
				// One that may not be read is there: who reads it learns that.
				return file(roots, name) != null;
			}
		};
	}

	/** The file a class is read from, or null. */
	private static Path file(List<Path> roots, String name) {
		for (Path root : roots) {
			Path file;
			try {
				file = root.resolve(name + ".class");
			} catch (IllegalArgumentException e) {
				return null; // no file has such a name
			}
			if (Files.isRegularFile(file)) return file;
		}
		return null;
	}

	/**
	 * The classes of the game's libraries and of Loader's own, without opening them to anyone. A client has them all on
	 * its launch class path; those a server brings along are with the game provider until the game starts.
	 */
	public Libraries libraries() throws ReflectiveOperationException {
		return new Libraries(libraryJars());
	}

	/** The jars of {@link #libraries}, in the order in which a class is looked up. */
	public List<Path> libraryJars() throws ReflectiveOperationException {
		Set<Path> jars = new LinkedHashSet<>(FabricLauncherBase.getLauncher().getClassPath());
		GameProvider provider = loader.getGameProvider();
		for (String name : List.of("logJars", "miscGameLibraries")) {
			Field field = provider.getClass().getDeclaredField(name);
			field.setAccessible(true);
			for (Object jar : (Collection<?>) field.get(provider)) jars.add((Path) jar);
		}
		return jars.stream().filter(Files::isRegularFile).toList();
	}

	/** Reads classes out of jars. */
	public static final class Libraries implements ClassBytesSource, AutoCloseable {
		private final List<ZipFile> jars = new ArrayList<>();

		Libraries(Collection<Path> classPath) {
			for (Path path : classPath) {
				try {
					jars.add(new ZipFile(path.toFile()));
				} catch (IOException e) {
					// Not a jar: the game's own class loader finds no class in it either.
				}
			}
		}

		/** The internal names of all classes. */
		public Set<String> names() {
			Set<String> names = new HashSet<>();
			for (ZipFile jar : jars) {
				jar.stream().map(ZipEntry::getName).filter(name -> name.endsWith(".class"))
						.forEach(name -> names.add(name.substring(0, name.length() - ".class".length())));
			}
			return names;
		}

		@Override
		public synchronized byte[] read(String internalName) throws IOException {
			for (ZipFile jar : jars) {
				ZipEntry entry = jar.getEntry(internalName + ".class");
				if (entry != null) return jar.getInputStream(entry).readAllBytes();
			}
			return null;
		}

		@Override
		public synchronized boolean contains(String internalName) {
			return jars.stream().anyMatch(jar -> jar.getEntry(internalName + ".class") != null);
		}

		@Override
		public void close() {
			for (ZipFile jar : jars) {
				try {
					jar.close();
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
			}
		}
	}

	/**
	 * Gives the packages of a jar that is to be on the class path the version its manifest names, which a mod language
	 * reads of its own classes: Knot defines every package without one. To be called before a class of theirs is loaded.
	 */
	public void definePackages(Collection<String> packages, String version) throws ReflectiveOperationException {
		definePackages(FabricLauncherBase.getLauncher().getTargetClassLoader(), packages, version);
	}

	static void definePackages(ClassLoader target, Collection<String> packages, String version) throws ReflectiveOperationException {
		Method define = target.getClass().getDeclaredMethod("definePackageFwd", String.class, String.class, String.class, String.class,
				String.class, String.class, String.class, URL.class);
		define.setAccessible(true);
		for (String name : packages) {
			// One that another jar has too keeps what it was defined with.
			if (target.getDefinedPackage(name) == null) define.invoke(target, name, null, null, null, null, version, null, null);
		}
	}

	/** Hands mods to Loader, which reads their entrypoints, class tweakers and mixin configs as it does for its own. */
	public void add(List<Addition> additions) throws ReflectiveOperationException {
		List<ModContainerImpl> added = new ArrayList<>();
		Set<String> ids = new HashSet<>(installed().keySet());
		Set<String> configs = new HashSet<>(mixinConfigs().keySet());
		for (Addition addition : additions) {
			ModContainerImpl mod = container(addition);
			LoaderModMetadata metadata = mod.getMetadata();
			if (!ids.add(metadata.getId())) throw new IllegalStateException("There already is a mod " + metadata.getId());
			for (String config : metadata.getMixinConfigs(loader.getEnvironmentType())) {
				if (!configs.add(config)) throw new IllegalStateException("Two mods have a mixin config " + config);
			}
			added.add(mod);
		}

		Field modsField = FabricLoaderImpl.class.getDeclaredField("mods");
		Field mapField = FabricLoaderImpl.class.getDeclaredField("modMap");
		Field adaptersField = FabricLoaderImpl.class.getDeclaredField("adapterMap");
		modsField.setAccessible(true);
		mapField.setAccessible(true);
		adaptersField.setAccessible(true);
		@SuppressWarnings("unchecked")
		List<ModContainerImpl> mods = new ArrayList<>((List<ModContainerImpl>) modsField.get(loader));
		@SuppressWarnings("unchecked")
		Map<String, ModContainerImpl> byId = (Map<String, ModContainerImpl>) mapField.get(loader);
		@SuppressWarnings("unchecked")
		Map<String, LanguageAdapter> adapters = (Map<String, LanguageAdapter>) adaptersField.get(loader);

		for (ModContainerImpl mod : added) {
			byId.put(mod.getMetadata().getId(), mod);
			for (String provided : mod.getMetadata().getProvides()) byId.putIfAbsent(provided, mod);
			for (Path path : mod.getCodeSourcePaths()) FabricLauncherBase.getLauncher().addToClassPath(path);
		}
		mods.addAll(added);
		modsField.set(loader, mods);
		for (ModContainerImpl mod : added) {
			// Loader's loop over the old list never reaches these.
			for (Map.Entry<String, String> adapter : mod.getMetadata().getLanguageAdapterDefinitions().entrySet()) {
				if (adapters.containsKey(adapter.getKey())) throw new IllegalStateException("There already is a language adapter " + adapter.getKey());
				Class<?> type = Class.forName(adapter.getValue(), true, FabricLauncherBase.getLauncher().getTargetClassLoader());
				adapters.put(adapter.getKey(), (LanguageAdapter) type.getDeclaredConstructor().newInstance());
			}
		}
	}

	private ModContainerImpl container(Addition addition) throws ReflectiveOperationException {
		LoaderModMetadata metadata;
		try {
			metadata = ModMetadataParser.parseMetadata(new ByteArrayInputStream(addition.metadata().getBytes(StandardCharsets.UTF_8)),
					addition.jars().get(0).toString(), List.of(), new VersionOverrides(), new DependencyOverrides(configDir()), false);
		} catch (Exception e) {
			throw new IllegalStateException("Fabric Loader refused the metadata made for " + addition.jars(), e);
		}
		Method create = ModCandidateImpl.class.getDeclaredMethod("createPlain", List.class, LoaderModMetadata.class, boolean.class, Collection.class);
		create.setAccessible(true);
		return new ModContainerImpl((ModCandidateImpl) create.invoke(null, addition.jars(), metadata, false, List.of()));
	}
}
