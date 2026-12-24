package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/** Everything taking the platform's members reads: the two games, the platform's jar and its patches. */
public final class Platform {
	/** The game's files, client and server together. */
	public final Map<String, byte[]> vanilla;
	/** The patched game's files with what the platform changes at launch, anonymous classes under their vanilla names. */
	public final Map<String, byte[]> patched;
	/** The getters of the platform's making that it asks in place of a field, as {@code class.name(args)ret}. */
	public final Set<String> getters;
	/** The methods that ask one of the game's own getters in place of the field it returns, as {@code class#name(args)ret}. */
	public final Set<String> asking;
	/** Which platform this is. */
	public final PlatformKind kind;
	/** The classes the platform adds to the game that are neither anonymous nor local. */
	final Set<String> addedClasses = new TreeSet<>();
	/** The game at runtime for what both sides run, and for what only the client runs. */
	final Verification server;
	final Verification client;
	/** The game with the platform's access transformers applied. */
	public final ClassIndex tweaked;
	/** The patched game with the platform's classes: what declares what there, and how widely. */
	public final ClassIndex patchedGame;
	/** The superclasses the platform changes and the classes it unseals, as the game at runtime has them. */
	public final Shapes shapes;

	/** What {@link #client} and {@link #server} are built from. */
	private final ClassBytesSource clientClasses;
	private final ClassBytesSource serverClasses;
	private final Set<String> serverPaths;
	private final ClassBytesSource own;
	private final ClassTweaks tweaks;
	/** Whether a method, as {@code class#name(args)ret}, stays the game's. */
	private final Predicate<String> kept;
	private final Map<String, List<String>> injected;
	private final Set<String> bridged = new TreeSet<>();
	private final Path patches;
	private final Map<String, PatchText> texts = new HashMap<>();

	/**
	 * @param serverPaths the files of the dedicated server's classes
	 * @param neoforge    the platform jar's files
	 * @param patches     the platform's patch folder
	 */
	public Platform(Map<String, byte[]> vanilla, Set<String> serverPaths, Map<String, byte[]> patched, Map<String, byte[]> neoforge, Path patches)
			throws IOException, MetadataException {
		this(vanilla, serverPaths, patched, neoforge, patches, method -> false);
	}

	/** @param kept whether a method, as {@code class#name(args)ret}, stays the game's, whatever the platform does with it */
	public Platform(Map<String, byte[]> vanilla, Set<String> serverPaths, Map<String, byte[]> patched, Map<String, byte[]> neoforge, Path patches,
			Predicate<String> kept) throws IOException, MetadataException {
		this(PlatformKind.NEOFORGE, vanilla, serverPaths, patched, neoforge, patches, kept);
	}

	/**
	 * @param patched  the patched game's files, as {@link PlatformInputs} gives them
	 * @param neoforge the files of the platform's jars
	 */
	public Platform(PlatformKind kind, Map<String, byte[]> vanilla, Set<String> serverPaths, Map<String, byte[]> patched,
			Map<String, byte[]> neoforge, Path patches, Predicate<String> kept) throws IOException, MetadataException {
		this.kind = kind;
		this.kept = kept;
		this.vanilla = vanilla;
		this.serverPaths = serverPaths;
		PatchedClasses prepared = PatchedClasses.of(vanilla, patched, neoforge);
		this.patched = NestedClasses.align(vanilla, prepared.files());
		getters = prepared.getters();
		asking = new TreeSet<>(prepared.asked().keySet());
		if (kind.changedAhead()) asking.addAll(FieldGetters.asked(vanilla, this.patched).keySet());
		this.patches = patches;
		for (String path : this.patched.keySet()) {
			if (!path.endsWith(".class") || vanilla.containsKey(path)) continue;
			String name = path.substring(0, path.length() - 6);
			if (PlatformTweaks.TWEAKABLE.test(name) && !NestedClasses.isNumbered(name)) addedClasses.add(name);
		}
		own = Jars.classes(neoforge);
		patchedGame = new ClassIndex(Jars.classes(this.patched).or(own));
		// Anonymous ones count too: the verifier has to know what they extend.
		ClassBytesSource added = name -> PlatformTweaks.TWEAKABLE.test(name) && !vanilla.containsKey(name + ".class")
				? this.patched.get(name + ".class") : null;
		shapes = Shapes.of(vanilla, Jars.classes(this.patched).or(own), kept);
		ClassBytesSource shaped = shaped();
		ClassBytesSource both = name -> serverPaths.contains(name + ".class") ? shaped.read(name) : null;
		clientClasses = shaped.or(own).or(added);
		serverClasses = both.or(own).or(added);
		client = new Verification(new ClassIndex(clientClasses));
		server = new Verification(new ClassIndex(serverClasses));
		tweaks = PlatformTweaks.read(kind, vanilla, this.patched, neoforge).tweaks();
		tweaked = new ClassIndex(Jars.classes(vanilla), tweaks, Map.of());
		injected = PlatformTweaks.injected(kind, vanilla, this.patched, neoforge);
		for (List<String> types : injected.values()) {
			for (String type : types) {
				String name = type.contains("<") ? type.substring(0, type.indexOf('<')) : type;
				byte[] bytes = neoforge.get(name + ".class");
				if (bytes != null) NestedClasses.node(bytes, ClassReader.SKIP_CODE).methods.forEach(method -> bridged.add(method.name + method.desc));
			}
		}
	}

	/** The game's classes with the superclasses they have at runtime. */
	private ClassBytesSource shaped() {
		return shapes.table().over(Jars.classes(vanilla));
	}

	/** Whether a method, as {@code class#name(args)ret}, stays the game's. */
	boolean kept(String method) {
		return kept.test(method);
	}

	/** The superclass a class of the game has at runtime. */
	public String superName(ClassNode vanillaClass) {
		return shapes.table().superclasses().getOrDefault(vanillaClass.name, vanillaClass.superName);
	}

	/** As {@link #server} or {@link #client}, with more classes in the game. */
	Verification verification(boolean onServer, ClassBytesSource more) {
		return new Verification(new ClassIndex((onServer ? serverClasses : clientClasses).or(more)));
	}

	/**
	 * The game as it is after the change: vanilla with the platform's access changes and injected interfaces, the platform's
	 * classes, the added classes and the members taken.
	 *
	 * @param members what is added to classes, written as {@link ClassIndex} takes it
	 */
	ClassIndex atRuntime(Set<String> added, Map<String, List<String>> members) {
		ClassBytesSource classes = shaped().or(own).or(name -> added.contains(name) ? patched.get(name + ".class") : null);
		return new ClassIndex(classes, tweaks, members);
	}

	/** The class tweaks the platform brings: its access transformers and injected interfaces. */
	public ClassTweaks tweaks() {
		ClassTweaks copy = new ClassTweaks();
		copy.addAll(tweaks);
		return copy;
	}

	/** Whether the dedicated server has this class, or the class it is nested in. */
	public boolean onServer(String name) {
		return serverPaths.contains(name + ".class") || serverPaths.contains(NestedClasses.outer(name) + ".class");
	}

	/** Whether an interface the platform adds to a game class declares this method. */
	boolean declaredByInjected(String nameAndDesc) {
		return bridged.contains(nameAndDesc);
	}

	/** A class's interfaces at runtime: vanilla's and the injected ones. */
	public List<String> interfaces(ClassNode vanillaClass) {
		List<String> interfaces = new ArrayList<>(vanillaClass.interfaces);
		for (String type : injected.getOrDefault(vanillaClass.name, List.of())) {
			interfaces.add(type.contains("<") ? type.substring(0, type.indexOf('<')) : type);
		}
		return interfaces;
	}

	/** The patch of a class's source file; one that writes nothing when the platform doesn't patch the file. */
	PatchText patch(String name) throws IOException {
		String outer = NestedClasses.outer(name);
		PatchText text = texts.get(outer);
		if (text == null) {
			Path file = patchFile(patches, outer);
			text = PatchText.parse(Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "", kind.sources());
			texts.put(outer, text);
		}
		return text;
	}

	/**
	 * Where the patch of a class's source file is, if there is one.
	 *
	 * @param folder the platform's patch folder
	 */
	public Path patchFile(Path folder, String name) {
		return folder.resolve(NestedClasses.outer(kind.sources().type(NestedClasses.outer(name))) + ".java.patch");
	}

	/** A vanilla class and the classes nested in the same source file. */
	public List<ClassNode> nest(String name) {
		String outer = NestedClasses.outer(name);
		Map<String, ClassNode> nest = new LinkedHashMap<>();
		vanilla.forEach((path, bytes) -> {
			if (path.equals(outer + ".class") || path.startsWith(outer + "$") && path.endsWith(".class")) {
				nest.put(path, NestedClasses.node(bytes, ClassReader.SKIP_DEBUG));
			}
		});
		return List.copyOf(nest.values());
	}
}
