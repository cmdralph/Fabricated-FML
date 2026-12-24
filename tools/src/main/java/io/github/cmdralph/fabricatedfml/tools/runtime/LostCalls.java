package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;
import io.github.cmdralph.fabricatedfml.tools.PlatformKind;
import io.github.cmdralph.fabricatedfml.tools.VersionRange;
import io.github.cmdralph.fabricatedfml.tools.patches.HookRules;

/**
 * Finds what the platform's version of a method of the game's calls and ours doesn't, of the platform's own methods and of
 * those it adds to the game's classes: neither the method with our hooks names it, nor any code of our own, nor a method that
 * the platform adds and either of them calls. Finds too which members of the platform's the game's classes lack, as
 * {@link MissingMembers} says. Each must have its reason in a file, where {@code #} starts a comment and a line is one of
 *
 * <pre>
 * [&lt;first&gt;-&lt;last&gt;] &lt;package&gt;/         whatever the game's classes under it call
 * [&lt;first&gt;-&lt;last&gt;] &lt;class&gt;#&lt;name&gt;    whatever its methods of that name call
 * [&lt;first&gt;-&lt;last&gt;] &lt;owner&gt;.&lt;name&gt;    this member, whoever calls it, or that isn't there
 * </pre>
 *
 * The range is optional, and a line that finds nothing fails the build too. A call that a rule of the hooks redirects is
 * no loss.
 *
 * <p>Arguments: the file to write when all is well, the file of reasons, the rules of the hooks, the game's version, the
 * runtime library, the game as the platform has it, then the game's jars. {@code --platform forge} goes before them for a
 * Forge version.
 */
public final class LostCalls {
	static final String OURS = "io/github/cmdralph/";
	/** What an older compiler makes for nested classes to reach their outer one's private members. */
	private static final String ACCESSOR = "#access$";
	private static final Set<String> OF_EVERY_OBJECT = Stream.of(Object.class.getMethods()).map(Method::getName).collect(Collectors.toSet());

	private LostCalls() {
	}

	public static void main(String[] given) throws IOException {
		LeadingOptions options = LeadingOptions.of(given, Set.of("platform"));
		String platform = options.named().getOrDefault("platform", "neoforge");
		String[] args = options.rest();
		Map<String, byte[]> library = Jars.read(List.of(Path.of(args[4])));
		Map<String, byte[]> patched = Jars.read(List.of(Path.of(args[5])));
		Map<String, byte[]> game = Jars.read(Stream.of(args).skip(6).map(Path::of).toList());
		Map<String, Set<String>> lost = find(library, patched, game, HookRules.parse(Files.readString(Path.of(args[2])), args[3]), code(platform));
		Set<String> missing = MissingMembers.find(library, NestedClasses.align(game, patched), game);
		List<String> wrong = unexplained(lost, missing, Files.readAllLines(Path.of(args[1])), args[3]);
		if (!wrong.isEmpty()) {
			System.err.println("What " + (platform.equals("forge") ? "Forge" : "NeoForge") + " calls in these methods of the game, nothing of "
					+ "ours does, or the game's classes lack a member of its (see " + args[1] + "):\n  " + String.join("\n  ", wrong));
			System.exit(1);
		}
		Files.writeString(Path.of(args[0]), "");
	}

	/** The package of a platform's own classes. */
	static String code(String platform) {
		return switch (platform) {
			case "neoforge" -> PlatformKind.NEOFORGE.code();
			case "forge" -> PlatformKind.FORGE_CODE;
			default -> throw new IllegalArgumentException("--platform is neoforge or forge, not " + platform);
		};
	}

	/**
	 * By the game's method, as {@code class#name(args)ret}, the platform's members that are called there no more.
	 *
	 * @param code the package of the platform's own classes
	 */
	static Map<String, Set<String>> find(Map<String, byte[]> library, Map<String, byte[]> patched, Map<String, byte[]> game,
			HookRules rules, String code) throws IOException {
		Set<String> ours = new HashSet<>();
		for (Map.Entry<String, byte[]> file : library.entrySet()) {
			if (!file.getKey().startsWith(OURS) || !file.getKey().endsWith(".class")) continue;
			for (MethodNode method : MovedCalls.node(file.getValue()).methods) ours.addAll(MovedCalls.calls(method));
		}
		GamePatches patches = new GamePatches(library.keySet(), library::get, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		Map<String, ClassNode> read = new HashMap<>();
		Function<String, ClassNode> nodes = name -> read.computeIfAbsent(name, one -> MovedCalls.node(game.get(one + ".class")));
		Map<String, ClassNode> made = new HashMap<>();
		Function<String, ClassNode> ready = name -> made.computeIfAbsent(name, one -> patched(patches, one, game.get(one + ".class")));
		ours.addAll(ofAdded(ours, library, nodes, ready));
		Map<String, Set<String>> lost = new TreeMap<>();
		for (Map.Entry<String, byte[]> file : NestedClasses.align(game, patched).entrySet()) {
			byte[] before = game.get(file.getKey());
			if (before == null || !file.getKey().endsWith(".class")) continue;
			ClassNode theirs = MovedCalls.node(file.getValue());
			for (MethodNode method : theirs.methods) {
				// What a lambda calls counts for the method that makes it.
				if ((method.access & Opcodes.ACC_SYNTHETIC) != 0) continue;
				String key = method.name + method.desc;
				Set<String> calls = new TreeSet<>();
				for (String call : MovedCalls.calls(theirs, key).keySet()) {
					// The constructor of a superclass is no call: whether the class has it is a matter of the added members.
					if (call.startsWith(theirs.superName + "#<init>(") || call.contains(ACCESSOR)) continue;
					if ((call.startsWith(code) || added(call, nodes)) && !ours.contains(call) && !redirected(rules, call)) calls.add(call);
				}
				if (calls.isEmpty()) continue;
				Map<String, Integer> left = MovedCalls.calls(ready.apply(theirs.name), key);
				if (left != null) {
					calls.removeAll(left.keySet());
					calls.removeAll(ofAdded(left.keySet(), library, nodes, ready));
				}
				if (!calls.isEmpty()) lost.put(theirs.name + "#" + key, calls);
			}
		}
		return lost;
	}

	private static ClassNode patched(GamePatches patches, String type, byte[] vanilla) {
		try {
			return MovedCalls.node(patches.patch(type, vanilla, one -> true).bytes());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** What the added methods call that are among these calls, and those that these call in turn. */
	private static Set<String> ofAdded(Set<String> from, Map<String, byte[]> library, Function<String, ClassNode> game, Function<String, ClassNode> ready) {
		Set<String> calls = new HashSet<>();
		Deque<String> waiting = new ArrayDeque<>(from);
		while (!waiting.isEmpty()) {
			String call = waiting.poll();
			String type = call.substring(0, call.indexOf('#'));
			String method = call.substring(call.indexOf('#') + 1);
			if (!library.containsKey(ClassRecipes.MEMBERS + type + ClassRecipes.SUFFIX) || MovedCalls.calls(game.apply(type), method) != null) continue;
			Map<String, Integer> next = MovedCalls.calls(ready.apply(type), method);
			if (next == null) continue;
			for (String one : next.keySet()) {
				if (calls.add(one)) waiting.add(one);
			}
		}
		return calls;
	}

	/** Whether a method called through a class of the game's is none that the game has. */
	private static boolean added(String call, Function<String, ClassNode> game) {
		String method = call.substring(call.indexOf('#') + 1);
		String type = call.substring(0, call.indexOf('#'));
		// What an anonymous class takes from around it is its own affair.
		if (OF_EVERY_OBJECT.contains(method.substring(0, method.indexOf('('))) || NestedClasses.isNumbered(type)) return false;
		Deque<String> waiting = new ArrayDeque<>(List.of(type));
		while (!waiting.isEmpty()) {
			ClassNode node = game.apply(waiting.poll());
			// A class of Java's or of a library may have the method.
			if (node == null) return false;
			if (node.methods.stream().anyMatch(one -> method.equals(one.name + one.desc))) return false;
			if (!node.superName.equals("java/lang/Object")) waiting.add(node.superName);
			waiting.addAll(node.interfaces);
		}
		return true;
	}

	private static boolean redirected(HookRules rules, String call) {
		int name = call.indexOf('#');
		int desc = call.indexOf('(');
		return rules.redirect(call.substring(0, name), call.substring(name + 1, desc), call.substring(desc)) != null;
	}

	/** The losses without a reason, then the missing members, then the reasons without a loss. */
	static List<String> unexplained(Map<String, Set<String>> lost, Set<String> missing, List<String> reasons, String minecraft) {
		Set<String> unused = new LinkedHashSet<>();
		for (String raw : reasons) {
			String line = raw.replaceAll("(^|\\s)#.*", "").strip();
			if (line.isEmpty()) continue;
			String[] words = line.split("\\s+");
			boolean ranged = VersionRange.is(words[0]);
			if (words.length != (ranged ? 2 : 1)) throw new IllegalArgumentException("Not a reason: " + raw);
			if (!ranged || VersionRange.covers(words[0], minecraft)) unused.add(words[words.length - 1]);
		}
		Set<String> known = Set.copyOf(unused);
		List<String> wrong = new ArrayList<>();
		lost.forEach((method, calls) -> {
			List<String> left = new ArrayList<>();
			for (String call : calls) {
				String member = call.substring(0, call.indexOf('(')).replace('#', '.');
				List<String> found = known.stream().filter(one -> one.endsWith("/") ? method.startsWith(one)
						: one.equals(member) || one.equals(method.substring(0, method.indexOf('(')))).toList();
				found.forEach(unused::remove);
				if (found.isEmpty()) left.add(member);
			}
			if (!left.isEmpty()) wrong.add(method + ": " + String.join(", ", new TreeSet<>(left)));
		});
		for (String member : missing) {
			String name = member.replaceAll("[(:].*", "").replace('#', '.');
			List<String> found = known.stream().filter(one -> one.endsWith("/") ? name.startsWith(one) : one.equals(name)).toList();
			found.forEach(unused::remove);
			if (found.isEmpty()) wrong.add(member + " is missing");
		}
		for (String one : unused) wrong.add("nothing is lost by " + one);
		return wrong;
	}
}
