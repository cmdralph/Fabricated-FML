package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

/**
 * A made-up game, a runtime library with a hook for {@code World.tick} and a field {@code added} for it, and a mod, with
 * mixins compiled against them.
 */
final class OwnMixinGame {
	private static final String WORLD = "net/minecraft/World";
	private static final String TICK = "\"" + WORLD + "\": [\"tick()V\"]";

	private static final Map<String, byte[]> GAME = Compiled.compile(Map.of("net/minecraft/Base", """
			package net.minecraft;
			public class Base {
				protected int inherited;
				public void refresh() { }
			}
			""", WORLD, """
			package net.minecraft;
			public class World extends Base {
				private int count;
				private static int total;
				public void tick() { step("a"); }
				public void step(String what) { }
				public void travel(boolean far, int[] ways) {
					if (far) {
						String from = "here";
						if (ways == null) step("none");
						step(from);
					}
					if (ways == null) step("x");
					count = 1;
				}
			}
			"""), Map.of());
	private static final Map<String, byte[]> CLIENT_ONLY = Compiled.compile(Map.of("net/minecraft/Screen", """
			package net.minecraft;
			public class Screen { }
			"""), Map.of());
	private static final Map<String, byte[]> PLATFORM = Compiled.compile(Map.of(WORLD, """
			package net.minecraft;
			public class World {
				public void tick() { step("first"); step("a"); }
				public void step(String what) { }
			}
			"""), Map.of());

	/** Sources of the annotations and types the mixins are written with, as far as the check reads them. */
	private static final Map<String, byte[]> ANNOTATIONS = Compiled.compile(annotations(), Map.of());

	private static Map<String, String> annotations() {
		Map<String, String> sources = new LinkedHashMap<>();
		String mixin = "org/spongepowered/asm/mixin/";
		add(sources, mixin + "Mixin", "@interface", "Class<?>[] value() default {}; String[] targets() default {}; int priority() default 1000;");
		for (String marker : new String[] {"Shadow", "Unique", "Final", "Mutable", "Pseudo"}) add(sources, mixin + marker, "@interface", "");
		add(sources, mixin + "gen/Accessor", "@interface", "String value() default \"\";");
		add(sources, mixin + "gen/Invoker", "@interface", "String value() default \"\";");
		add(sources, mixin + "injection/At", "@interface", "String value(); String target() default \"\"; int ordinal() default -1; "
				+ "Shift shift() default Shift.NONE; enum Shift { NONE, BEFORE, AFTER, BY }");
		add(sources, mixin + "injection/Inject", "@interface",
				"String[] method(); org.spongepowered.asm.mixin.injection.At[] at(); int require() default -1; int allow() default -1;");
		add(sources, mixin + "injection/callback/CallbackInfo", "class", "");
		add(sources, "com/llamalad7/mixinextras/sugar/Local", "@interface", "boolean argsOnly() default false; int ordinal() default -1;");
		sources.put("com/llamalad7/mixinextras/sugar/ref/LocalRef", "package com.llamalad7.mixinextras.sugar.ref; public interface LocalRef<T> { }");
		return sources;
	}

	private static void add(Map<String, String> sources, String name, String kind, String body) {
		int split = name.lastIndexOf('/');
		sources.put(name, "package " + name.substring(0, split).replace('/', '.') + "; public " + kind + " " + name.substring(split + 1) + " { "
				+ body + " }");
	}

	private static final String IMPORTS = """
			package m;
			import org.spongepowered.asm.mixin.*;
			import org.spongepowered.asm.mixin.gen.*;
			import org.spongepowered.asm.mixin.injection.*;
			import org.spongepowered.asm.mixin.injection.callback.*;
			import com.llamalad7.mixinextras.sugar.Local;
			import net.minecraft.*;
			""";

	/** Where the files are written. */
	private final Path folder;
	/** The simple names of the mixins that each config lists for both sides. */
	private final Map<String, List<String>> configs = new TreeMap<>();
	private final Map<String, String> sources = new LinkedHashMap<>();

	OwnMixinGame(Path folder) {
		this.folder = folder;
		configs.put("test.mixins.json", new ArrayList<>());
		configs.put("seam.mixins.json", new ArrayList<>());
		configs.put("guard.mixins.json", new ArrayList<>());
	}

	/** A mixin in the config that the runtime library always loads. */
	OwnMixinGame mixin(String name, String source) {
		return mixin("test.mixins.json", name, source);
	}

	/**
	 * @param config {@code test.mixins.json}, always loaded, {@code seam.mixins.json}, loaded with a seam that has the hook,
	 *        or {@code guard.mixins.json}, of the mod itself
	 */
	OwnMixinGame mixin(String config, String name, String source) {
		configs.get(config).add(name);
		sources.put("m/" + name, IMPORTS + source);
		return this;
	}

	/** A mixin that no config lists, in a package of ours. */
	OwnMixinGame unlisted(String name, String source) {
		sources.put("io/github/cmdralph/fabricatedfml/test/mixin/" + name,
				IMPORTS.replace("package m;", "package io.github.cmdralph.fabricatedfml.test.mixin;") + source);
		return this;
	}

	OwnMixinCheck.Result check() throws Exception {
		Map<String, byte[]> against = new TreeMap<>(GAME);
		against.putAll(CLIENT_ONLY);
		against.putAll(ANNOTATIONS);
		Map<String, byte[]> classes = sources.isEmpty() ? Map.of() : Compiled.compile(sources, against);

		Map<String, byte[]> library = new TreeMap<>(classes);
		ClassNode game = node(GAME.get(WORLD + ".class"));
		MethodNode recipe = MethodRecipes.write(WORLD, tick(game), tick(node(PLATFORM.get(WORLD + ".class"))));
		library.put(ClassRecipes.HOOKS + WORLD + ClassRecipes.SUFFIX, ClassRecipes.write(game, List.of(recipe), List.of()));
		FieldNode added = new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "added", "I", null, null);
		library.put(ClassRecipes.MEMBERS + WORLD + ClassRecipes.SUFFIX, ClassRecipes.write(game, List.of(), List.of(added)));
		// Each injector has to find its point, as in our configs.
		configs.forEach((config, names) -> library.put(config, text("{\"package\": \"m\", \"injectors\": {\"defaultRequire\": 1}, \"mixins\": ["
				+ String.join(", ", names.stream().map(name -> "\"" + name + "\"").toList()) + "]}")));

		// The mod's own mixins are in the mod's jar.
		Map<String, byte[]> mod = new TreeMap<>();
		mod.put("guard.mixins.json", library.remove("guard.mixins.json"));
		for (String name : configs.get("guard.mixins.json")) mod.put("m/" + name + ".class", library.remove("m/" + name + ".class"));
		mod.put("fabric.mod.json", text("{\"mixins\": [\"guard.mixins.json\"]}"));
		mod.put("fabricated-fml/runtime.json", text("{\"mixins\": [\"test.mixins.json\"]}"));
		mod.put("fabricated-fml/shapes.json", text("{}"));
		mod.put("fabricated-fml/hooks.json", text("{\"seams\": [{\"id\": \"ticking\", \"triggers\": [\"x/Event\"], \"methods\": {" + TICK + "}}]}"));
		mod.put("fabricated-fml/seams.json", text("{\"seams\": [{\"id\": \"seamed\", \"configs\": [\"seam.mixins.json\"], "
				+ "\"triggers\": [\"x/Other\"], \"methods\": {" + TICK + "}}]}"));

		Map<String, byte[]> client = new TreeMap<>(GAME);
		client.putAll(CLIENT_ONLY);
		// A build names the folders of its classes and resources, one of which may hold nothing and so not be there.
		return OwnMixinCheck.find(List.of(folder("mod", mod), folder.resolve("none")), null, jar("runtime", library), List.of(jar("client", client)),
				List.of(jar("server", GAME)), List.of());
	}

	private Path jar(String name, Map<String, byte[]> files) throws IOException {
		Path jar = folder.resolve(name + ".jar");
		Files.deleteIfExists(jar);
		return Compiled.jar(jar, files);
	}

	private Path folder(String name, Map<String, byte[]> files) throws IOException {
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			Path path = folder.resolve(name).resolve(file.getKey());
			Files.createDirectories(path.getParent());
			Files.write(path, file.getValue());
		}
		return folder.resolve(name);
	}

	private static byte[] text(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}

	private static MethodNode tick(ClassNode node) {
		return node.methods.stream().filter(method -> method.name.equals("tick")).findFirst().orElseThrow();
	}
}
