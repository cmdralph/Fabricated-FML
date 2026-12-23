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
	/** The patched game's files, anonymous classes under their vanilla names. */
	public final Map<String, byte[]> patched;
	/** The classes the platform adds to the game that are neither anonymous nor local. */
	final Set<String> addedClasses = new TreeSet<>();
	/** The game at runtime for what both sides run, and for what only the client runs. */
	final Verification server;
	final Verification client;
	/** The game with the platform's access transformers applied. */
	public final ClassIndex tweaked;
	/** The patched game with the platform's classes: what declares what there, and how widely. */
	public final ClassIndex patchedGame;

	/** What {@link #client} and {@link #server} are built from. */
	private final ClassBytesSource clientClasses;
	private final ClassBytesSource serverClasses;
	private final Set<String> serverPaths;
	private final ClassBytesSource own;
	private final ClassTweaks tweaks;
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
		this.vanilla = vanilla;
		this.serverPaths = serverPaths;
		this.patched = NestedClasses.align(vanilla, patched);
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
		ClassBytesSource both = name -> serverPaths.contains(name + ".class") ? vanilla.get(name + ".class") : null;
		clientClasses = Jars.classes(vanilla).or(own).or(added);
		serverClasses = both.or(own).or(added);
		client = new Verification(new ClassIndex(clientClasses));
		server = new Verification(new ClassIndex(serverClasses));
		tweaks = PlatformTweaks.read(vanilla, neoforge).tweaks();
		tweaked = new ClassIndex(Jars.classes(vanilla), tweaks, Map.of());
		injected = PlatformTweaks.injected(neoforge);
		for (List<String> types : injected.values()) {
			for (String type : types) {
				String name = type.contains("<") ? type.substring(0, type.indexOf('<')) : type;
				byte[] bytes = neoforge.get(name + ".class");
				if (bytes != null) NestedClasses.node(bytes, ClassReader.SKIP_CODE).methods.forEach(method -> bridged.add(method.name + method.desc));
			}
		}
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
		ClassBytesSource classes = Jars.classes(vanilla).or(own).or(name -> added.contains(name) ? patched.get(name + ".class") : null);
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
			Path file = patches.resolve(outer + ".java.patch");
			text = PatchText.parse(Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "");
			texts.put(outer, text);
		}
		return text;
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
