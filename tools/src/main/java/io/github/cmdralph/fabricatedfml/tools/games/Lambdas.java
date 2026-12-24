package io.github.cmdralph.fabricatedfml.tools.games;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Says which lambda's body of a patched class is which of the plain class's. Forge compiles its classes again, which names
 * the bodies {@code lambda$…}, while the plain game has Intermediary's names, so no name pairs them: what makes them does.
 * Methods of one name and descriptor make their lambdas in the same order, apart from those that a patch adds or removes,
 * and a lambda's body pairs those inside it in the same way. A body that a patch moves elsewhere is paired when no other
 * body left on either side makes the same kind of lambda with its descriptor, or else the same kind of lambda at all.
 */
final class Lambdas {
	private static final String FACTORY = "java/lang/invoke/LambdaMetafactory";

	/**
	 * @param paired      for each body of the patched class that has another name, or the same, the plain class's one
	 * @param plainOnly   bodies of the plain class that no body of the patched one answers
	 * @param patchedOnly bodies of the patched class that are new
	 */
	record Pairs(Map<String, String> paired, List<String> plainOnly, List<String> patchedOnly) {
		boolean isEmpty() {
			return paired.isEmpty() && plainOnly.isEmpty() && patchedOnly.isEmpty();
		}
	}

	/** A lambda as a method makes it: what it makes, and the body. */
	private record Made(String shape, String body) {
	}

	private final Map<String, MethodNode> plain;
	private final Map<String, MethodNode> patched;
	private final String plainName;
	private final String patchedName;
	private final Map<String, String> paired = new TreeMap<>();
	/** The plain bodies that are paired. */
	private final Map<String, String> taken = new TreeMap<>();
	private final Deque<List<MethodNode>> pending = new ArrayDeque<>();

	private Lambdas(ClassNode plain, ClassNode patched) {
		this.plain = methods(plain);
		this.patched = methods(patched);
		plainName = plain.name;
		patchedName = patched.name;
	}

	/** Pairs the bodies of two forms of one class, each named by its name and descriptor. */
	static Pairs pair(ClassNode plain, ClassNode patched) {
		return new Lambdas(plain, patched).run();
	}

	private static Map<String, MethodNode> methods(ClassNode type) {
		Map<String, MethodNode> methods = new LinkedHashMap<>();
		for (MethodNode method : type.methods) methods.put(method.name + method.desc, method);
		return methods;
	}

	private Pairs run() {
		Map<String, Made> plainBodies = bodies(plain, plainName);
		Map<String, Made> patchedBodies = bodies(patched, patchedName);
		for (Map.Entry<String, MethodNode> method : plain.entrySet()) {
			MethodNode other = patched.get(method.getKey());
			if (other != null && !plainBodies.containsKey(method.getKey()) && !patchedBodies.containsKey(method.getKey())) {
				pending.add(List.of(method.getValue(), other));
			}
		}
		follow();
		moved(plainBodies, patchedBodies, true);
		moved(plainBodies, patchedBodies, false);

		List<String> plainOnly = new ArrayList<>(new TreeSet<>(plainBodies.keySet()));
		plainOnly.removeAll(taken.keySet());
		List<String> patchedOnly = new ArrayList<>(new TreeSet<>(patchedBodies.keySet()));
		patchedOnly.removeAll(paired.keySet());
		return new Pairs(paired, plainOnly, patchedOnly);
	}

	/** Pairs what the paired methods make, and what those bodies make in turn. */
	private void follow() {
		while (!pending.isEmpty()) {
			List<MethodNode> pair = pending.pop();
			align(made(pair.get(0), plainName, plain), made(pair.get(1), patchedName, patched));
		}
	}

	/** Every body that some method of the class makes a lambda of. */
	private static Map<String, Made> bodies(Map<String, MethodNode> methods, String owner) {
		Map<String, Made> bodies = new LinkedHashMap<>();
		for (MethodNode method : methods.values()) {
			for (Made made : made(method, owner, methods)) bodies.putIfAbsent(made.body(), made);
		}
		return bodies;
	}

	/** The lambdas a method makes of bodies of its own class, in order. A method reference is none. */
	private static List<Made> made(MethodNode method, String owner, Map<String, MethodNode> methods) {
		List<Made> made = new ArrayList<>();
		for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
			if (!(insn instanceof InvokeDynamicInsnNode dynamic) || !dynamic.bsm.getOwner().equals(FACTORY) || dynamic.bsmArgs.length < 3
					|| !(dynamic.bsmArgs[1] instanceof Handle body) || !body.getOwner().equals(owner)) {
				continue;
			}
			MethodNode target = methods.get(body.getName() + body.getDesc());
			if (target == null || (target.access & Opcodes.ACC_SYNTHETIC) == 0) continue;
			// What is caught may differ, what is made of it doesn't.
			String shape = Type.getReturnType(dynamic.desc).getInternalName() + '.' + dynamic.name + dynamic.bsmArgs[2];
			made.add(new Made(shape, body.getName() + body.getDesc()));
		}
		return made;
	}

	/** Pairs what two methods make along the longest run of shapes that both have in the same order. */
	private void align(List<Made> one, List<Made> other) {
		int[][] longest = new int[one.size() + 1][other.size() + 1];
		for (int i = one.size() - 1; i >= 0; i--) {
			for (int j = other.size() - 1; j >= 0; j--) {
				longest[i][j] = one.get(i).shape().equals(other.get(j).shape()) ? longest[i + 1][j + 1] + 1
						: Math.max(longest[i + 1][j], longest[i][j + 1]);
			}
		}
		for (int i = 0, j = 0; i < one.size() && j < other.size();) {
			if (one.get(i).shape().equals(other.get(j).shape())) {
				take(one.get(i++).body(), other.get(j++).body());
			} else if (longest[i + 1][j] >= longest[i][j + 1]) {
				i++;
			} else {
				j++;
			}
		}
	}

	/**
	 * Pairs bodies that are left when only one on each side looks like the other, and follows what they make, until nothing
	 * more pairs.
	 *
	 * @param described whether the descriptors have to be the same, as well as the kind of lambda
	 */
	private void moved(Map<String, Made> plainBodies, Map<String, Made> patchedBodies, boolean described) {
		int before;
		do {
			before = paired.size();
			Map<String, List<String>> one = left(plainBodies, taken, described);
			Map<String, List<String>> other = left(patchedBodies, paired, described);
			one.forEach((like, bodies) -> {
				List<String> others = other.get(like);
				if (bodies.size() == 1 && others != null && others.size() == 1) take(bodies.get(0), others.get(0));
			});
			follow();
		} while (paired.size() > before);
	}

	private static Map<String, List<String>> left(Map<String, Made> bodies, Map<String, String> done, boolean described) {
		Map<String, List<String>> left = new TreeMap<>();
		bodies.forEach((body, made) -> {
			if (done.containsKey(body)) return;
			String like = described ? made.shape() + body.substring(body.indexOf('(')) : made.shape();
			left.computeIfAbsent(like, key -> new ArrayList<>()).add(body);
		});
		return left;
	}

	private void take(String one, String other) {
		if (taken.containsKey(one) || paired.containsKey(other)) return;
		taken.put(one, other);
		paired.put(other, one);
		pending.add(List.of(plain.get(one), patched.get(other)));
	}
}
