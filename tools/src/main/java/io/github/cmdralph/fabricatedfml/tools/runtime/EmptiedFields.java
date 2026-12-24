package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The game's own fields that a hooked constructor no longer gives a value. The platform keeps such a value elsewhere, and
 * whatever still reads the field finds it empty: the game's methods that stay its own, and Fabric mods.
 */
final class EmptiedFields {
	/**
	 * @param constructor the hooked one, as {@code <init>(args)V}
	 * @param field       as {@code name:desc}
	 * @param readers     the class's methods that read it, as {@code name(args)ret}
	 */
	record Emptied(String type, String constructor, String field, Set<String> readers) {
		String place() {
			return type + "#" + constructor;
		}

		/** The field as {@code class.name}. */
		String subject() {
			return type + "." + field.substring(0, field.indexOf(':'));
		}

		String problem() {
			return "leaves " + subject() + " empty, which the game's fills and "
					+ (readers.isEmpty() ? "other classes may read" : String.join(" and ", readers.stream().limit(3).toList())
							+ (readers.size() > 3 ? " and " + (readers.size() - 3) + " more read" : readers.size() == 1 ? " reads" : " read"));
		}
	}

	private EmptiedFields() {
	}

	/**
	 * @param before the class as the game has it
	 * @param after  the class with all hooks
	 * @param hooks  the methods that are hooked, as {@code name(args)ret}
	 */
	static List<Emptied> of(ClassNode before, ClassNode after, Set<String> hooks) {
		List<Emptied> emptied = new ArrayList<>();
		Map<String, MethodNode> games = HookedCode.methods(before);
		Map<String, MethodNode> all = HookedCode.methods(after);
		for (String hook : hooks) {
			if (!hook.startsWith("<init>") || !games.containsKey(hook)) continue;
			// What the game's sets on the way, in another method, is a state and not what the object is made with.
			Set<String> lost = written(before.name, hook, games, false);
			lost.removeAll(written(before.name, hook, all, true));
			for (FieldNode field : before.fields) {
				String key = field.name + ":" + field.desc;
				if (!lost.contains(key)) continue;
				Set<String> readers = new TreeSet<>();
				readers(before.name, key, games.values(), readers);
				readers(before.name, key, all.values(), readers);
				if (!readers.isEmpty() || (field.access & Opcodes.ACC_PRIVATE) == 0) emptied.add(new Emptied(before.name, hook, key, readers));
			}
		}
		return emptied;
	}

	/** Whether a mixin gives the field a value in some method of its own. */
	static boolean isWritten(Emptied emptied, UnwrittenFields.Mixin mixin) {
		if (!mixin.target().equals(emptied.type())) return false;
		return mixin.node().methods.stream().anyMatch(method -> written(mixin.node().name, method).contains(emptied.field()));
	}

	/**
	 * The fields of the class that a constructor writes, itself or in another constructor that it calls.
	 *
	 * @param anywhere whether to count what it writes in any other method of the class too
	 */
	private static Set<String> written(String type, String constructor, Map<String, MethodNode> methods, boolean anywhere) {
		Set<String> written = new TreeSet<>();
		Set<String> seen = new LinkedHashSet<>(List.of(constructor));
		Deque<String> waiting = new ArrayDeque<>(seen);
		while (!waiting.isEmpty()) {
			MethodNode method = methods.get(waiting.poll());
			if (method == null) continue;
			written.addAll(written(type, method));
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call && call.owner.equals(type) && (anywhere || call.name.equals("<init>"))
						&& seen.add(call.name + call.desc)) {
					waiting.add(call.name + call.desc);
				}
			}
		}
		return written;
	}

	/** The instance fields of the class that a method gives a value other than a plain null. */
	private static Set<String> written(String type, MethodNode method) {
		Set<String> written = new TreeSet<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() != Opcodes.PUTFIELD || insn.getPrevious().getOpcode() == Opcodes.ACONST_NULL) continue;
			FieldInsnNode put = (FieldInsnNode) insn;
			if (put.owner.equals(type)) written.add(put.name + ":" + put.desc);
		}
		return written;
	}

	private static void readers(String type, String field, Collection<MethodNode> methods, Set<String> readers) {
		for (MethodNode method : methods) {
			if (method.name.equals("<init>")) continue;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn.getOpcode() == Opcodes.GETFIELD && insn instanceof FieldInsnNode get && get.owner.equals(type)
						&& field.equals(get.name + ":" + get.desc)) {
					readers.add(method.name + method.desc);
				}
			}
		}
	}
}
