package io.github.cmdralph.fabricatedfml.tools.api;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.core.link.LinkChecker;

/**
 * Link-checks the platform's own API jar against the unpatched game. What does not resolve is what still has to be
 * provided on Fabric. The recipes in the jar, the class tweaker, the members mixins add and the changed class shapes close gaps
 * when given. Where the jar is our own build of the platform, what our classes in it can't resolve is listed apart.
 */
public final class ApiCheck {
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
	/** Far above what a generated table of members comes to. */
	private static final int MAX_ADDITIONS = 1 << 26;

	private ApiCheck() {
	}

	public static void main(String[] args) {
		try {
			run(System.out, args);
		} catch (InputException e) {
			System.err.println("ApiCheck: " + e.getMessage());
			System.exit(1);
		}
	}

	static void run(PrintStream log, String... args) throws InputException {
		Options options = Options.parse(args);
		ClassTweaks tweaks = tweaks(options.tweaks());
		Map<String, List<String>> additions = additions(options.additions());
		ClassShapes shapes = shapes(options.shapes());
		Inputs inputs = Inputs.read(options);
		UnaryOperator<String> platformName = UnaryOperator.identity();
		if (options.forge() != null) {
			ForgeMappings mappings = ForgeMappings.read(options.forge());
			inputs = ForgeNames.toIntermediary(inputs, mappings);
			platformName = mappings::forgeClass;
		}

		ClassBytesSource game = patched(options.api(), shapes).over(inputs.game()::get, Map.of());
		ClassIndex world = new ClassIndex(game.or(inputs.api()::get).or(inputs.platform()::get).or(inputs.libraries()::get),
				tweaks, shapes.withConstructors(additions));
		LinkChecker checker = new LinkChecker(world);
		Findings findings = new Findings(world, inputs, platformName, options.own());
		int checked = 0;
		int skipped = 0;
		for (Map.Entry<String, byte[]> each : inputs.api().entrySet()) {
			try {
				ClassNode node = new ClassNode();
				new ClassReader(each.getValue()).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
				if (isMixin(node)) {
					skipped++;
					continue;
				}
				findings.add(checker.check(node));
				checked++;
			} catch (RuntimeException e) {
				throw new InputException("Broken class in the API jar: " + each.getKey() + " (" + e.getMessage() + ")", e);
			}
		}

		Map<String, Object> header = new LinkedHashMap<>();
		header.put("platform", options.platformName());
		header.put("api", options.api().getFileName().toString());
		header.put("tweaks", options.tweaks() != null);
		header.put("additions", options.additions() != null);
		header.put("shapes", options.shapes() != null);
		header.put("librariesLeftOut", inputs.leftOut());
		header.put("classesChecked", checked);
		header.put("classesSkipped", skipped);
		write(options.out(), Json.write(findings.toJson(header), true));
		if (options.markdown() != null) write(options.markdown(), findings.toMarkdown(header));
		log.println(options.api().getFileName() + ": " + checked + " classes checked, " + findings.summary());
		log.println("Library jars left out as copies of the game: " + inputs.leftOut());
	}

	/** The game with what the recipes in the jar make of it, where it has any. */
	private static GamePatches patched(Path api, ClassShapes shapes) throws InputException {
		try {
			Map<String, byte[]> files = Jars.read(List.of(api));
			return new GamePatches(files.keySet(), files::get, shapes);
		} catch (IOException e) {
			throw new InputException("Cannot read " + api + " (" + e + ")", e);
		}
	}

	private static boolean isMixin(ClassNode node) {
		List<AnnotationNode> annotations = new ArrayList<>();
		if (node.visibleAnnotations != null) annotations.addAll(node.visibleAnnotations);
		if (node.invisibleAnnotations != null) annotations.addAll(node.invisibleAnnotations);
		return annotations.stream().anyMatch(annotation -> annotation.desc.equals(MIXIN));
	}

	private static String text(Path file) throws InputException {
		if (!Files.isRegularFile(file)) throw new InputException("No such file: " + file);
		try {
			return Files.readString(file);
		} catch (IOException e) {
			throw new InputException("Cannot read " + file + " (" + e + ")", e);
		}
	}

	private static ClassTweaks tweaks(Path file) throws InputException {
		if (file == null) return new ClassTweaks();
		String text = text(file);
		try {
			return ClassTweaks.read(text);
		} catch (IllegalArgumentException | IndexOutOfBoundsException e) {
			throw new InputException("Cannot read the class tweaker " + file + ": " + e.getMessage(), e);
		}
	}

	private static Map<String, List<String>> additions(Path file) throws InputException {
		if (file == null) return Map.of();
		Map<String, List<String>> additions = new LinkedHashMap<>();
		try {
			for (Map.Entry<String, Object> each : Json.parseObject(text(file), MAX_ADDITIONS).entrySet()) {
				if (!strings(each.getValue())) throw new InputException("The additions of " + each.getKey() + " in " + file + " are not a list of names");
				additions.put(each.getKey(), ((List<?>) each.getValue()).stream().map(String.class::cast).toList());
			}
		} catch (JsonException e) {
			throw new InputException("Cannot read the additions " + file + ": " + e.getMessage(), e);
		}
		return additions;
	}

	/** {@link ClassShapes#parse} ignores what it does not know, which would turn a wrong file into an empty table. */
	private static ClassShapes shapes(Path file) throws InputException {
		if (file == null) return new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of());
		String text = text(file);
		try {
			for (Map.Entry<String, Object> each : Json.parseObject(text).entrySet()) {
				boolean known = switch (each.getKey()) {
					case "unsealed" -> strings(each.getValue());
					case "superclasses" -> each.getValue() instanceof Map<?, ?> map && map.values().stream().allMatch(String.class::isInstance);
					case "constructors", "nested" -> each.getValue() instanceof Map<?, ?> map && map.values().stream().allMatch(ApiCheck::strings);
					default -> false;
				};
				if (!known) throw new InputException("Not a table of class shapes: " + file + " (" + each.getKey() + ")");
			}
			return ClassShapes.parse(text);
		} catch (JsonException e) {
			throw new InputException("Cannot read the class shapes " + file + ": " + e.getMessage(), e);
		}
	}

	private static boolean strings(Object value) {
		return value instanceof List<?> list && list.stream().allMatch(String.class::isInstance);
	}

	private static void write(Path file, String text) throws InputException {
		try {
			if (file.getParent() != null) Files.createDirectories(file.getParent());
			Files.writeString(file, text, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new InputException("Cannot write " + file + " (" + e + ")", e);
		}
	}
}
