package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.lang.module.InvalidModuleDescriptorException;
import java.lang.module.ModuleDescriptor;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.regex.Pattern;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;

/**
 * Makes a {@link JarTree} of a jar, and writes and reads what the platform's own jar bundles, which the build takes from
 * that jar as published.
 */
public final class JarTrees {
	private static final String MODULE_INFO = "module-info.class";
	private static final int MAX_MODULE_INFO = 1 << 20;

	// From the JDK's and FML's way of naming a module after its jar.
	private static final Pattern DASH_VERSION = Pattern.compile("-([.\\d]+)");
	private static final Pattern NON_ALPHANUM = Pattern.compile("[^A-Za-z0-9]");
	private static final Pattern REPEATING_DOTS = Pattern.compile("(\\.)(\\1)+");
	private static final Pattern LEADING_DOTS = Pattern.compile("^\\.");
	private static final Pattern TRAILING_DOTS = Pattern.compile("\\.$");
	private static final Pattern NUMBERLIKE_PARTS = Pattern.compile("(?<=^|\\.)([0-9]+)");
	private static final Pattern KEYWORD_PARTS = Pattern.compile("(?<=^|\\.)(abstract|continue|for|new|switch|assert|default|goto|package"
			+ "|synchronized|boolean|do|if|private|this|break|double|implements|protected|throw|byte|else|import|public|throws|case|enum"
			+ "|instanceof|return|transient|catch|extends|int|short|try|char|final|interface|static|void|class|finally|long|strictfp"
			+ "|volatile|const|float|native|super|while)(?=\\.|$)");

	private JarTrees() {
	}

	/** The tree of a jar that NeoForge's own jar bundles, without what that one bundles. */
	public static JarTree of(SafeArchive archive, String fileName, List<ModFile.Mod> mods) throws IOException {
		return of(archive, fileName, mods, Dialect.NEOFORGE, true, null);
	}

	/**
	 * The tree of one jar, without what it bundles.
	 *
	 * @param fileName the jar's own name, of which a module can be named
	 * @param mods     those it describes; none where it describes none
	 * @param bundled  whether another jar bundles it
	 * @param around   the type of that jar, or null
	 */
	static JarTree of(SafeArchive archive, String fileName, List<ModFile.Mod> mods, Dialect dialect, boolean bundled, String around)
			throws IOException {
		Attributes attributes = Discovery.manifest(archive);
		String type = dialect.type(kind(attributes), !mods.isEmpty(), bundled, around);
		boolean isListed = type != null && dialect.isListed(type);
		JarTree tree;
		if (mods.isEmpty()) {
			tree = JarTree.library(fileName, moduleName(archive, fileName, attributes), Discovery.jarVersion(archive), isListed);
			if (dialect.tellsLibrariesByFileName()) tree = tree.toldApartByFileName();
		} else {
			tree = JarTree.of(fileName, mods, isListed);
		}
		return type != null && dialect.isListedLast(type) ? tree.listedLast() : tree;
	}

	/** What a jar's manifest says the jar is to the platform, or null. */
	static String kind(Attributes manifest) {
		return manifest == null ? null : manifest.getValue("FMLModType");
	}

	/** The name of the Java module that the jar is: its own say, its manifest's, or one made of its file's name. */
	private static String moduleName(SafeArchive archive, String fileName, Attributes attributes) throws ArchiveException {
		byte[] info = archive.read(MODULE_INFO, MAX_MODULE_INFO);
		if (info != null) {
			try {
				return ModuleDescriptor.read(ByteBuffer.wrap(info)).name();
			} catch (InvalidModuleDescriptorException | IllegalArgumentException e) {
				// The platform takes no such jar; the name only has to place it somewhere.
			}
		}
		String named = attributes == null ? null : attributes.getValue("Automatic-Module-Name");
		return named != null ? named : moduleName(fileName);
	}

	static String moduleName(String fileName) {
		int dot = fileName.lastIndexOf('.');
		String name = dot > 0 ? fileName.substring(0, dot) : fileName;
		if (DASH_VERSION.matcher(name).find()) name = DASH_VERSION.matcher(name).replaceAll("");
		name = NON_ALPHANUM.matcher(name).replaceAll(".");
		name = REPEATING_DOTS.matcher(name).replaceAll(".");
		name = LEADING_DOTS.matcher(name).replaceAll("");
		name = TRAILING_DOTS.matcher(name).replaceAll("");
		name = NUMBERLIKE_PARTS.matcher(name).replaceAll("_$1");
		return KEYWORD_PARTS.matcher(name).replaceAll("_$1");
	}

	/** What a jar bundles, at any depth, as text that {@link #platform} reads. */
	public static String write(JarTree jar) {
		return Json.write(Map.of("jars", written(jar)), true) + "\n";
	}

	private static List<Object> written(JarTree jar) {
		List<Object> jars = new ArrayList<>();
		for (JarTree.Bundled one : jar.bundled()) {
			NestedJar entry = one.entry();
			Map<String, Object> written = new LinkedHashMap<>();
			written.put("group", entry.group());
			written.put("artifact", entry.artifact());
			written.put("range", entry.range());
			written.put("version", entry.version());
			written.put("path", entry.path());
			written.put("obfuscated", entry.obfuscated());
			written.put("name", one.jar().name());
			if (one.jar().mods().isEmpty()) written.put("module", one.jar().id());
			else written.put("mods", one.jar().mods().stream().map(ModFile.Mod::id).toList());
			written.put("jarVersion", one.jar().version());
			written.put("game", one.jar().game());
			written.put("jars", written(one.jar()));
			jars.add(written);
		}
		return jars;
	}

	/**
	 * The platform's own jar, which is a file in the platform's list with what it bundles.
	 *
	 * @param id      the platform's mod id
	 * @param bundled what {@link #write} made of the jar
	 */
	public static JarTree platform(String id, String bundled) throws JsonException {
		JarTree platform = JarTree.of(id, List.of(mod(id, "")), true);
		read(platform, Json.parseObject(bundled).get("jars"));
		return platform;
	}

	private static void read(JarTree into, Object jars) throws JsonException {
		for (Object one : Json.asList(jars)) {
			if (!(one instanceof Map<?, ?> jar)) throw new JsonException("A bundled jar is no object");
			boolean game = Boolean.TRUE.equals(jar.get("game"));
			String name = text(jar, "name");
			String version = text(jar, "jarVersion");
			JarTree tree = jar.get("mods") == null ? JarTree.library(name, text(jar, "module"), version, game)
					: JarTree.of(name, Json.asList(jar.get("mods")).stream().map(mod -> mod(String.valueOf(mod), version)).toList(), game);
			into.bundle(new NestedJar(text(jar, "group"), text(jar, "artifact"), text(jar, "range"), text(jar, "version"), text(jar, "path"),
					Boolean.TRUE.equals(jar.get("obfuscated"))), tree);
			read(tree, jar.get("jars"));
		}
	}

	private static String text(Map<?, ?> jar, String key) throws JsonException {
		if (jar.get(key) instanceof String text) return text;
		throw new JsonException("A bundled jar has no " + key);
	}

	/** A mod of which only these count here. */
	private static ModFile.Mod mod(String id, String version) {
		return new ModFile.Mod(id, version, id, "", "", "", null, null, List.of());
	}

	/** As {@link #mods(String, String)}, in the platform's dialect. */
	static List<ModFile.Mod> mods(Platform platform, SafeArchive archive, String description) throws IOException {
		try {
			return platform.parseMetadata(description, Discovery.manifest(archive), archive::isOnClassPath).mods();
		} catch (MetadataException e) {
			return List.of();
		}
	}

	/** The mods a NeoForge jar describes; none where it describes none, or not so that they can be read. */
	public static List<ModFile.Mod> mods(String description, String jarVersion) {
		try {
			return ModsTomlParser.parse(description, jarVersion).mods();
		} catch (MetadataException e) {
			return List.of();
		}
	}
}
