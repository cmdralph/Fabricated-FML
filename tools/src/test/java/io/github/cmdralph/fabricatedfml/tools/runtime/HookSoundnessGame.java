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
import java.util.stream.Collectors;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

/**
 * A made-up game of two sides, the platform's version of some of its classes, a runtime library and our mixins, built as
 * the generator ships them: what differs in a method of both is a hook, what only the platform has is added. Classes are
 * named without a package where they are the game's.
 */
final class HookSoundnessGame {
	private static final String MINECRAFT = "net/minecraft/";
	private static final String IMPORTS = "import net.minecraft.*;\nimport org.spongepowered.asm.mixin.*;\nimport org.spongepowered.asm.mixin.gen.*;\n"
			+ "import org.spongepowered.asm.mixin.injection.*;\n";
	private static final Map<String, byte[]> ANNOTATIONS = Compiled.compile(Map.of(
			"org/spongepowered/asm/mixin/Mixin", "package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value(); int priority() default 1000; }",
			"org/spongepowered/asm/mixin/Shadow", "package org.spongepowered.asm.mixin; public @interface Shadow { }",
			"org/spongepowered/asm/mixin/gen/Accessor", "package org.spongepowered.asm.mixin.gen; public @interface Accessor { String value(); }",
			"org/spongepowered/asm/mixin/injection/Inject",
			"package org.spongepowered.asm.mixin.injection; public @interface Inject { String[] method(); }"),
			Map.of());

	private final Path folder;
	private final Map<String, String> game = new LinkedHashMap<>();
	private final Map<String, String> clientGame = new LinkedHashMap<>();
	private final Map<String, String> platform = new LinkedHashMap<>();
	private final Map<String, String> filled = new LinkedHashMap<>();
	private final Map<String, String> library = new LinkedHashMap<>();
	/** By the jar it goes into; a class of no jar is compiled against and then nowhere. */
	private final Map<String, Map<String, String>> others = new LinkedHashMap<>();
	private final Map<String, String> mixins = new LinkedHashMap<>();
	private final List<String> seams = new ArrayList<>();
	private final List<String> clientLibraries = new ArrayList<>();
	private String needs;

	HookSoundnessGame(Path folder) {
		this.folder = folder;
	}

	/** A class of both sides' game, by simple name, with what is between its braces. */
	HookSoundnessGame game(String name, String body) {
		game.put(MINECRAFT + name, source("net.minecraft", "public class " + name, body));
		return this;
	}

	/** A class that only the client's game has. */
	HookSoundnessGame client(String name, String body) {
		clientGame.put(MINECRAFT + name, source("net.minecraft", "public class " + name, body));
		return this;
	}

	/** The platform's version of a class of the game. */
	HookSoundnessGame platform(String name, String body) {
		platform.put(MINECRAFT + name, source("net.minecraft", "public class " + name, body));
		return this;
	}

	/** A class of the game whose methods give added fields their values where no hook does, as it is then. */
	HookSoundnessGame filled(String name, String body) {
		filled.put(MINECRAFT + name, source("net.minecraft", "public class " + name, body));
		return this;
	}

	/** A class of the runtime library's, {@code lib.<name>}. */
	HookSoundnessGame library(String name, String body) {
		library.put("lib/" + name, source("lib", "public class " + name, body));
		return this;
	}

	/** A class {@code other.<name>} in a jar of the class path, or in none where the jar is null. */
	HookSoundnessGame other(String jar, String name, String body) {
		others.computeIfAbsent(jar, key -> new LinkedHashMap<>()).put("other/" + name, source("other", "public class " + name, body));
		return this;
	}

	/** A jar of the class path that Mojang's client comes with and the server doesn't. */
	HookSoundnessGame clientLibrary(String artifact) {
		clientLibraries.add(artifact);
		return this;
	}

	/** A mixin of ours, always loaded: the annotation's target and the class. */
	HookSoundnessGame mixin(String name, String source) {
		mixins.put("m/" + name, "package m;\n" + IMPORTS + source);
		return this;
	}

	/** Hooks that are always there, each as {@code Class#name(args)ret}. */
	HookSoundnessGame certain(String... hooks) {
		return seam(List.of(), hooks);
	}

	/** Hooks that come where a mod hits one of the triggers. */
	HookSoundnessGame seam(List<String> triggers, String... hooks) {
		Map<String, List<String>> methods = new TreeMap<>();
		for (String hook : hooks) {
			methods.computeIfAbsent(MINECRAFT + hook.substring(0, hook.indexOf('#')), key -> new ArrayList<>()).add(hook.substring(hook.indexOf('#') + 1));
		}
		seams.add("{\"id\": \"seam" + seams.size() + "\", \"triggers\": " + array(triggers) + ", \"methods\": {" + methods.entrySet().stream()
				.map(entry -> "\"" + entry.getKey() + "\": " + array(entry.getValue())).collect(Collectors.joining(", ")) + "}}");
		return this;
	}

	/** That one hook relies on another, both as {@code Class#name(args)ret}. */
	HookSoundnessGame needs(String hook, String on) {
		needs = "{\"" + MINECRAFT + hook + "\": [[\"" + MINECRAFT + on + "\"]]}";
		return this;
	}

	HookSoundness.Result check(String... allowed) throws Exception {
		Map<String, String> games = new LinkedHashMap<>(game);
		games.putAll(clientGame);
		Map<String, byte[]> client = Compiled.compile(games, Map.of());
		Map<String, byte[]> server = new TreeMap<>(client);
		clientGame.keySet().forEach(name -> server.remove(name + ".class"));

		// The platform's classes stand for the game's while its code is compiled.
		Map<String, String> sources = new LinkedHashMap<>(platform);
		sources.putAll(library);
		others.values().forEach(sources::putAll);
		Map<String, byte[]> against = new TreeMap<>(client);
		platform.keySet().forEach(name -> against.remove(name + ".class"));
		Map<String, byte[]> made = sources.isEmpty() ? Map.of() : Compiled.compile(sources, against);

		Map<String, byte[]> runtime = new TreeMap<>();
		made.forEach((path, data) -> {
			if (path.startsWith("lib/")) runtime.put(path, data);
		});
		Map<String, byte[]> values = filled.isEmpty() ? Map.of() : Compiled.compile(filled, against);
		for (String name : platform.keySet()) {
			byte[] own = values.get(name + ".class");
			recipes(name, node(client.get(name + ".class")), node(made.get(name + ".class")), own == null ? null : node(own), runtime);
		}
		if (needs != null) runtime.put(GamePatches.NEEDS, text(needs));

		Map<String, byte[]> mod = new TreeMap<>();
		if (!mixins.isEmpty()) {
			Map<String, byte[]> seen = new TreeMap<>(client);
			seen.putAll(made);
			seen.putAll(ANNOTATIONS);
			runtime.putAll(Compiled.compile(mixins, seen));
			runtime.put("test.mixins.json", text("{\"package\": \"m\", \"mixins\": "
					+ array(mixins.keySet().stream().map(name -> name.substring(2)).toList()) + "}"));
		}
		mod.put("fabric.mod.json", text("{}"));
		mod.put("fabricated-fml/runtime.json", text("{\"mixins\": " + array(mixins.isEmpty() ? List.of() : List.of("test.mixins.json")) + "}"));
		mod.put("fabricated-fml/shapes.json", text("{}"));
		mod.put("fabricated-fml/hooks.json", text("{\"seams\": [" + String.join(", ", seams) + "]}"));
		mod.put("fabricated-fml/seams.json", text("{\"seams\": []}"));

		List<Path> classpath = new ArrayList<>();
		for (Map.Entry<String, Map<String, String>> jar : others.entrySet()) {
			if (jar.getKey() == null) continue;
			Map<String, byte[]> files = new TreeMap<>();
			jar.getValue().keySet().forEach(name -> files.put(name + ".class", made.get(name + ".class")));
			classpath.add(jar(jar.getKey() + "-1.0", files));
		}
		StringBuilder manifest = new StringBuilder("{\"libraries\": [{\"name\": \"com.example:served:1.0\"}");
		clientLibraries.forEach(artifact -> manifest.append(", {\"name\": \"com.example:").append(artifact).append(":1.0\"}"));
		Path versions = Files.writeString(folder.resolve("version.json"), manifest.append("]}"));
		Path bundle = jar("bundle", Map.of("META-INF/libraries.list", text("0\tcom.example:served:1.0\tserved-1.0.jar\n")));

		HookSoundness.Inputs inputs = new HookSoundness.Inputs(List.of(jar("mod", mod)), null, jar("runtime", runtime), List.of(jar("client", client)),
				List.of(jar("server", server)), classpath, bundle, versions);
		return HookSoundness.find(inputs, new UnsoundList(List.of(allowed), "26.1.2"));
	}

	private static void recipes(String name, ClassNode game, ClassNode platform, ClassNode filled, Map<String, byte[]> runtime) throws Exception {
		Map<String, MethodNode> games = HookedCode.methods(game);
		List<MethodNode> hooks = new ArrayList<>();
		List<MethodNode> members = new ArrayList<>();
		for (MethodNode method : platform.methods) {
			MethodNode own = games.get(method.name + method.desc);
			if (own != null) {
				if (!code(own).equals(code(method))) hooks.add(MethodRecipes.write(name, own, method));
			} else if ((method.access & Opcodes.ACC_SYNTHETIC) != 0) {
				hooks.add(method);
			} else {
				members.add(method);
			}
		}
		for (MethodNode method : filled == null ? List.<MethodNode>of() : filled.methods) {
			MethodNode own = games.get(method.name + method.desc);
			if (own != null && !code(own).equals(code(method))) members.add(MethodRecipes.write(name, own, method));
		}
		List<FieldNode> fields = platform.fields.stream()
				.filter(field -> game.fields.stream().noneMatch(one -> one.name.equals(field.name) && one.desc.equals(field.desc))).toList();
		if (!hooks.isEmpty()) runtime.put(ClassRecipes.HOOKS + name + ClassRecipes.SUFFIX, ClassRecipes.write(game, hooks, List.of()));
		if (!members.isEmpty() || !fields.isEmpty()) {
			runtime.put(ClassRecipes.MEMBERS + name + ClassRecipes.SUFFIX, ClassRecipes.write(game, members, fields));
		}
	}

	/** What a method does, as far as it tells one of these sources from another. */
	private static String code(MethodNode method) {
		StringBuilder code = new StringBuilder();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() < 0) continue;
			code.append(insn.getOpcode());
			if (insn instanceof MethodInsnNode call) code.append(call.owner).append(call.name).append(call.desc);
			if (insn instanceof FieldInsnNode field) code.append(field.owner).append(field.name);
			if (insn instanceof TypeInsnNode type) code.append(type.desc);
			if (insn instanceof LdcInsnNode load) code.append(load.cst);
			code.append(';');
		}
		return code.toString();
	}

	private static String source(String in, String head, String body) {
		return "package " + in + ";\n" + (in.equals("net.minecraft") ? "" : "import net.minecraft.*;\n") + head + " {\n" + body + "\n}";
	}

	private static String array(List<String> texts) {
		return texts.stream().map(text -> "\"" + text + "\"").collect(Collectors.joining(", ", "[", "]"));
	}

	private Path jar(String name, Map<String, byte[]> files) throws IOException {
		Path jar = folder.resolve(name + ".jar");
		Files.deleteIfExists(jar);
		return Compiled.jar(jar, files);
	}

	private static byte[] text(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}
}
