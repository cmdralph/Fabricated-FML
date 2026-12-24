package io.github.cmdralph.fabricatedfml.tools.patches;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.patch.ClassPatcher;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.AddedMembers;
import io.github.cmdralph.fabricatedfml.tools.Fixtures;
import io.github.cmdralph.fabricatedfml.tools.Platform;

/**
 * A small game and platform written as sources with marked lines, what the generator makes of them, and the game cooked
 * with that, ready to run.
 */
final class Built {
	private final Fixtures fixtures = new Fixtures();
	/** Sources that are a library's: neither side knows them. */
	private final Set<String> libraries = new TreeSet<>();
	private final Set<String> clientOnly = new TreeSet<>();
	/** Classes whose patch is not written down: what differs there, a compiler made differ. */
	private final Set<String> unpatched = new TreeSet<>();
	private final Map<String, Map<String, List<String>>> members = new TreeMap<>();
	private final List<Map<String, String>> byHand = new ArrayList<>();
	private final Map<String, byte[]> nested = new TreeMap<>();
	private String rules = "";

	private Games games;
	private Map<String, byte[]> vanilla;
	private Map<String, byte[]> patched;
	Hooks.Result result;
	/** The members as the build takes them; null where the test names them itself. */
	AddedMembers.Result taken;

	Built add(String name, String source) {
		fixtures.add(name, source);
		return this;
	}

	/** A jar inside the platform's. */
	Built nested(String name, byte[] jar) {
		nested.put("META-INF/jarjar/" + name, jar);
		return this;
	}

	Built library(String name, String source) {
		libraries.add(name);
		return add(name, source);
	}

	Built clientOnly(String name) {
		clientOnly.add(name);
		return this;
	}

	Built unpatched(String name) {
		unpatched.add(name);
		return this;
	}

	/** @param member {@code name:desc}, {@code name(args)ret} or {@code <init>(args)V} */
	Built member(String type, String member) {
		String kind = member.startsWith("<init>") ? "constructors" : member.contains("(") ? "methods" : "fields";
		members.computeIfAbsent(type, key -> new TreeMap<>()).computeIfAbsent(kind, key -> new ArrayList<>()).add(type + "#" + member);
		return this;
	}

	Built byHand(String type, String member) {
		byHand.add(Map.of("key", type + "#" + member, "reason", "by-hand"));
		return this;
	}

	Built rules(String text) {
		rules = text;
		return this;
	}

	/** Takes the members and then writes the hooks from their listing, as the build does. */
	Built build(Path folder) throws Exception {
		Path patches = sources(folder);
		Map<String, byte[]> neoforge = Fixtures.platformJar(patched, "", "{}");
		neoforge.putAll(nested);
		Set<String> own = new TreeSet<>();
		byHand.forEach(entry -> own.add(entry.get("key")));
		// Each of the build's two programs reads the rules anew.
		HookRules first = HookRules.parse(rules, "26.3");
		taken = Members.take(Games.of(platform(neoforge, patches, first), neoforge, null, first), own, patches);
		HookRules second = HookRules.parse(rules, "26.3");
		games = Games.of(platform(neoforge, patches, second), neoforge, MemberList.parse(Json.write(taken.listing(), false)), second);
		result = Hooks.generate(games, patches);
		return this;
	}

	private Path sources(Path folder) throws Exception {
		vanilla = fixtures.vanilla();
		patched = fixtures.patched();
		Path patches = fixtures.patches(folder.resolve("patches"));
		for (String name : unpatched) patches.resolve(name + ".java.patch").toFile().delete();
		return patches;
	}

	private Platform platform(Map<String, byte[]> neoforge, Path patches, HookRules kept) throws Exception {
		Map<String, byte[]> game = gameOf(vanilla);
		Set<String> server = new TreeSet<>(game.keySet());
		clientOnly.forEach(name -> server.remove(name + ".class"));
		return new Platform(game, server, gameOf(patched), neoforge, patches, kept::game);
	}

	Built generate(Path folder) throws Exception {
		Path patches = sources(folder);
		Map<String, byte[]> neoforge = Fixtures.platformJar(patched, "", "{}");
		neoforge.putAll(nested);
		HookRules parsed = HookRules.parse(rules, "26.3");
		Platform platform = platform(neoforge, patches, parsed);
		List<Map<String, Object>> classes = new ArrayList<>();
		members.forEach((type, kinds) -> {
			Map<String, Object> entry = new TreeMap<>(kinds);
			entry.put("target", type);
			classes.add(entry);
		});
		String listing = Json.write(Map.of("classes", classes, "added-classes", List.of(), "left-out", byHand, "tweaks", List.of()), false);
		games = Games.of(platform, neoforge, MemberList.parse(listing), parsed);
		result = Hooks.generate(games, patches);
		return this;
	}

	private Map<String, byte[]> gameOf(Map<String, byte[]> files) {
		Map<String, byte[]> game = new TreeMap<>(files);
		libraries.forEach(name -> game.remove(name + ".class"));
		game.keySet().removeIf(path -> path.startsWith("net/neoforged/"));
		return game;
	}

	/** The methods the listing has for a class, each as {@code name(args)ret kind}. */
	List<String> listed(String type) {
		List<String> listed = new ArrayList<>();
		for (Object one : (List<?>) result.listing().get("classes")) {
			Map<?, ?> entry = (Map<?, ?>) one;
			if (!entry.get("class").equals(type)) continue;
			for (Object method : (List<?>) entry.get("methods")) listed.add(((Map<?, ?>) method).get("method") + " " + ((Map<?, ?>) method).get("kind"));
		}
		return listed;
	}

	/** What the platform's own list opens, which ships beside the hooks. */
	String opened() {
		return games.platform().tweaks().write("official");
	}

	/** What is left out, each as {@code class#name(args)ret reason}. */
	List<String> leftOut() {
		return ((List<?>) result.listing().get("left-out")).stream().map(one -> (Map<?, ?>) one)
				.map(left -> left.get("key") + " " + left.get("reason")).toList();
	}

	/** Why something is left out. */
	String detail(String key) {
		return ((List<?>) result.listing().get("left-out")).stream().map(one -> (Map<?, ?>) one).filter(left -> left.get("key").equals(key))
				.map(left -> String.valueOf(left.get("detail"))).findFirst().orElseThrow();
	}

	/** A class's recipe file, read as a class. */
	ClassNode recipe(String type) {
		return Games.node(result.recipes().get(type), 0);
	}

	/** The class as the platform has it. */
	ClassNode platforms(String type) {
		return Games.node(patched.get(type + ".class"), 0);
	}

	/** The game's class as it is at run time: hooks, then members, then the new superclass. */
	ClassNode cooked(String type) {
		ClassNode node = Games.node(vanilla.get(type + ".class"), 0);
		ClassPatcher patcher = new ClassPatcher(node);
		byte[] recipes = result.recipes().get(type);
		if (recipes != null) assertEquals(Map.of(), patcher.apply(ClassRecipes.read(recipes), method -> true));
		if (taken != null && taken.recipes().containsKey(type)) {
			assertEquals(Map.of(), patcher.apply(ClassRecipes.read(taken.recipes().get(type)), method -> true));
		}
		ClassNode after = patched.containsKey(type + ".class") ? Games.node(patched.get(type + ".class"), 0) : null;
		Map<String, List<String>> added = members.getOrDefault(type, Map.of());
		if (!added.isEmpty()) {
			Set<String> names = new TreeSet<>();
			added.values().forEach(list -> list.forEach(member -> names.add(member.substring(type.length() + 1))));
			after.fields.stream().filter(field -> names.contains(field.name + ":" + field.desc))
					.filter(field -> node.fields.stream().noneMatch(one -> one.name.equals(field.name))).forEach(node.fields::add);
			after.methods.stream().filter(method -> names.contains(method.name + method.desc))
					.filter(method -> node.methods.stream().noneMatch(one -> one.name.equals(method.name) && one.desc.equals(method.desc)))
					.forEach(node.methods::add);
		}
		if (after != null) node.version = after.version;
		games.shapes().apply(node);
		return node;
	}

	/** Loads the cooked game, which the JVM verifies as it does. */
	private ClassLoader loader() {
		return new ClassLoader(ClassLoader.getPlatformClassLoader()) {
			@Override
			protected Class<?> findClass(String name) throws ClassNotFoundException {
				String type = name.replace('.', '/');
				byte[] bytes;
				if (result.helpers().containsKey(type)) {
					bytes = result.helpers().get(type);
				} else if (taken != null && taken.classes().containsKey(type)) {
					bytes = taken.classes().get(type);
				} else if (vanilla.containsKey(type + ".class") && !type.startsWith("net/neoforged/") && !libraries.contains(type)) {
					ClassWriter writer = new ClassWriter(0);
					cooked(type).accept(writer);
					bytes = writer.toByteArray();
				} else {
					bytes = patched.get(type + ".class");
				}
				if (bytes == null) throw new ClassNotFoundException(name);
				return defineClass(name, bytes, 0, bytes.length);
			}
		};
	}

	private ClassLoader shared;

	/** One loader for all the calls, so that the types of what is passed around are the same. */
	ClassLoader shared() {
		if (shared == null) shared = loader();
		return shared;
	}

	/** Calls a static method of the cooked game by its name. */
	Object call(String type, String method, Object... arguments) throws Exception {
		return invoke(shared().loadClass(type.replace('/', '.')), null, method, arguments);
	}

	/** Makes an object of a cooked class with its constructor of no arguments. */
	Object make(String type) throws Exception {
		Constructor<?> constructor = shared().loadClass(type.replace('/', '.')).getDeclaredConstructor();
		constructor.setAccessible(true);
		return constructor.newInstance();
	}

	static Object invoke(Class<?> type, Object on, String name, Object... arguments) throws Exception {
		for (Method method : type.getDeclaredMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == arguments.length && !method.isBridge()) {
				method.setAccessible(true);
				try {
					return method.invoke(on, arguments);
				} catch (InvocationTargetException e) {
					throw new IOException(name + " threw", e.getCause());
				}
			}
		}
		throw new NoSuchMethodException(type.getName() + "." + name);
	}
}
