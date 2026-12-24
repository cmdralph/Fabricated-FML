package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.mixin.Additions;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Finds the classes of the game that get a default method of the same name and descriptor from two interfaces, the platform's
 * and Fabric API's. Java throws an IncompatibleClassChangeError at the first call of such a method, so a mixin of ours has to
 * say which one it is. Whatever it chooses, a mod's class that overrides the method overrides both. What the recipes in the
 * runtime library give the game's classes counts as theirs, and so do the interfaces its class tweaker adds to them, which
 * the game on the class path may not have yet.
 *
 * <p>Arguments: the file to write when there is none, the runtime library, then the class path with the game and Fabric API.
 */
public final class DefaultClashes {
	private final Map<String, ClassNode> classes = new HashMap<>();
	private final Map<String, Set<String>> interfaces = new HashMap<>();
	private final Map<String, Set<String>> methods = new HashMap<>();
	private final Map<String, Map<String, Set<String>>> defaults = new HashMap<>();

	/** @param files the classes by path; what the mixins among them add to others is taken as added */
	DefaultClashes(Map<String, byte[]> files) {
		List<ClassNode> mixins = new ArrayList<>();
		files.forEach((path, data) -> {
			if (path.endsWith(ClassRecipes.SUFFIX) && (path.startsWith(ClassRecipes.MEMBERS) || path.startsWith(ClassRecipes.HOOKS))) {
				recipes(data);
			}
			// Classes for newer versions of Java are in there too.
			if (!path.endsWith(".class") || path.startsWith("META-INF/")) return;
			ClassNode node = new ClassNode();
			new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
			classes.put(node.name, node);
			if (OurMixins.isMixin(node)) mixins.add(node);
		});
		if (files.containsKey(RuntimeJar.TWEAKS)) injected(new String(files.get(RuntimeJar.TWEAKS), StandardCharsets.UTF_8));
		for (ClassNode mixin : mixins) {
			Additions.of(mixin.name, files.get(mixin.name + ".class")).forEach((target, added) -> added.forEach(member -> {
				if (member.contains("(")) methods.computeIfAbsent(target, key -> new TreeSet<>()).add(member);
				else if (!member.contains(":")) interfaces.computeIfAbsent(target, key -> new TreeSet<>()).add(member);
			}));
		}
	}

	private void injected(String tweaker) {
		ClassTweaks tweaks = ClassTweaks.read(tweaker);
		tweaker.lines().map(line -> line.split("\t")).filter(words -> words[0].equals("inject-interface")).forEach(words ->
				interfaces.computeIfAbsent(words[1], key -> new TreeSet<>()).addAll(tweaks.interfacesOf(words[1])));
	}

	private void recipes(byte[] file) {
		ClassNode node = new ClassNode();
		new ClassReader(file).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
		for (MethodNode method : node.methods) {
			if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0 || method.name.startsWith("<")) continue;
			methods.computeIfAbsent(node.name, key -> new TreeSet<>()).add(method.name + method.desc);
		}
	}

	public static void main(String[] args) throws IOException {
		List<Path> jars = new ArrayList<>();
		for (int i = 1; i < args.length; i++) {
			if (Files.isRegularFile(Path.of(args[i]))) jars.add(Path.of(args[i]));
		}
		List<String> found = new DefaultClashes(Jars.read(jars)).find();
		if (!found.isEmpty()) {
			System.err.println("Two interfaces give the same default method, which only a mixin of ours can settle:\n  " + String.join("\n  ", found));
			System.exit(1);
		}
		Files.writeString(Path.of(args[0]), "");
	}

	/** Each as {@code class#method: interface, interface}, for the topmost class that has it. */
	List<String> find() {
		List<String> found = new ArrayList<>();
		for (String name : new TreeSet<>(classes.keySet())) {
			if (OurMixins.isMixin(classes.get(name))) continue;
			clashes(name).forEach((method, from) -> {
				if (parents(name).stream().noneMatch(parent -> clashes(parent).containsKey(method))) {
					found.add(name + "#" + method + ": " + String.join(", ", from));
				}
			});
		}
		return found;
	}

	private Map<String, Set<String>> clashes(String name) {
		Map<String, Set<String>> clashes = new TreeMap<>();
		inherited(name).forEach((method, from) -> {
			if (from.stream().filter(each -> isDefault(each, method)).count() > 1) clashes.put(method, from);
		});
		return clashes;
	}

	/** The interfaces a class or interface takes each method from, most specific ones only; none where a class has it. */
	private Map<String, Set<String>> inherited(String name) {
		Map<String, Set<String>> known = defaults.get(name);
		if (known != null) return known;
		Map<String, Set<String>> result = new TreeMap<>();
		defaults.put(name, result);
		ClassNode node = classes.get(name);
		if (node == null) return result;
		boolean isInterface = (node.access & Opcodes.ACC_INTERFACE) != 0;
		for (String parent : parents(name)) {
			inherited(parent).forEach((method, from) -> result.computeIfAbsent(method, key -> new TreeSet<>()).addAll(from));
		}
		result.forEach((method, from) -> from.removeIf(each -> from.stream().anyMatch(other -> !other.equals(each) && extendsInterface(other, each))));
		if (!isInterface) {
			for (String at = name; at != null && classes.containsKey(at); at = classes.get(at).superName) result.keySet().removeAll(own(at));
			return result;
		}
		for (String method : own(name)) result.put(method, new TreeSet<>(Set.of(name)));
		return result;
	}

	private boolean extendsInterface(String name, String wanted) {
		return parents(name).stream().anyMatch(parent -> parent.equals(wanted) || extendsInterface(parent, wanted));
	}

	private Set<String> parents(String name) {
		ClassNode node = classes.get(name);
		Set<String> parents = new LinkedHashSet<>();
		if (node == null) return parents;
		if (node.superName != null && (node.access & Opcodes.ACC_INTERFACE) == 0) parents.add(node.superName);
		parents.addAll(node.interfaces);
		parents.addAll(interfaces.getOrDefault(name, Set.of()));
		return parents;
	}

	/** The methods calls to an object can end at: its class's own and those mixins add. */
	private Set<String> own(String name) {
		Set<String> own = new TreeSet<>(methods.getOrDefault(name, Set.of()));
		for (MethodNode method : classes.get(name).methods) {
			if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && !method.name.startsWith("<")) own.add(method.name + method.desc);
		}
		return own;
	}

	private boolean isDefault(String owner, String method) {
		return methods.getOrDefault(owner, Set.of()).contains(method) || classes.get(owner).methods.stream()
				.anyMatch(each -> (each.name + each.desc).equals(method) && (each.access & Opcodes.ACC_ABSTRACT) == 0);
	}
}
