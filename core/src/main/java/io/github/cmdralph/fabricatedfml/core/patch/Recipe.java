package io.github.cmdralph.fabricatedfml.core.patch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * A method as the platform has it, written down without the game's code: the instructions the platform adds, and between
 * them which ones to copy from the game's own methods. Such a method is no code to run; {@link #cook} makes it some.
 *
 * <p>A copy is an {@code invokedynamic} named {@value #COPY} with the first instruction, the one after the last, and the
 * game's method, counting only real instructions. Jumps inside the copied code lead to wherever the instruction they
 * lead to was copied. A copy may put variables in other slots, for a method the game lacks: its table is the platform's, and
 * so are its slots. Everything else (labels, handlers, frames, sizes) is the recipe's own.
 *
 * <p>So is the table of local variables, which says what the platform's says. Where one is the game's, its name there is a
 * reference to the game's table ({@link #gameName}), as no name of the game's is written down. What the platform renamed has
 * the game's name, over the copied code.
 */
public final class Recipe {
	public static final String COPY = "copy";
	/** What a reference starts with: no name in a class file can. */
	private static final char GAMES = ';';
	private static final Handle NOBODY = new Handle(Opcodes.H_INVOKESTATIC, "io/github/cmdralph/fabricatedfml/core/patch/Recipe", COPY, "()V", false);

	private final MethodNode recipe;
	private final Function<String, Original> game;
	private final Map<String, Source> sources = new HashMap<>();
	private final InsnList out = new InsnList();
	private final LabelNode head = new LabelNode();
	private int line = -1;

	private Recipe(MethodNode recipe, Function<String, Original> game) {
		this.recipe = recipe;
		this.game = game;
	}

	/** The instruction that stands for a copy. */
	public static InvokeDynamicInsnNode copy(String method, int from, int to) {
		return new InvokeDynamicInsnNode(COPY, "()V", NOBODY, method, from, to);
	}

	/**
	 * The same with variables in other slots.
	 *
	 * @param slots the slot each gets, by the one it has in the game's method; one that isn't there keeps its own
	 */
	public static InvokeDynamicInsnNode copy(String method, int from, int to, Map<Integer, Integer> slots) {
		String moved = new TreeMap<>(slots).entrySet().stream().filter(slot -> !slot.getKey().equals(slot.getValue()))
				.map(slot -> slot.getKey() + ">" + slot.getValue()).collect(Collectors.joining(" "));
		return moved.isEmpty() ? copy(method, from, to) : new InvokeDynamicInsnNode(COPY, "()V", NOBODY, method, from, to, moved);
	}

	/** What {@link #copy(String, int, int, Map)} was given, but for the slots that stay. */
	private static Map<Integer, Integer> slots(InvokeDynamicInsnNode copy) {
		if (copy.bsmArgs.length < 4) return Map.of();
		Map<Integer, Integer> slots = new HashMap<>();
		for (String slot : ((String) copy.bsmArgs[3]).split(" ")) {
			int to = slot.indexOf('>');
			slots.put(Integer.valueOf(slot.substring(0, to)), Integer.valueOf(slot.substring(to + 1)));
		}
		return slots;
	}

	/**
	 * A name for a recipe's table that is read from the game's class.
	 *
	 * @param method the method the recipe copies from whose table has it, or null for the one the recipe is for
	 * @param index  of the entry there
	 */
	public static String gameName(String method, int index) {
		return GAMES + Integer.toString(index) + (method == null ? "" : " " + method);
	}

	/** The real instructions of a method, in order: what a copy counts. */
	public static List<AbstractInsnNode> code(MethodNode method) {
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() >= 0) code.add(insn);
		}
		return code;
	}

	/**
	 * Replaces a method's code by what a recipe makes of it. The names, access, annotations and the rest stay.
	 *
	 * @param target the method to fill; it may be one of the sources
	 * @param game   the game's methods by name and descriptor, before any change
	 * @throws IllegalArgumentException if the recipe doesn't fit the game
	 */
	public static void cook(MethodNode recipe, MethodNode target, Function<String, MethodNode> game) {
		cookFound(recipe, target, key -> {
			MethodNode method = game.apply(key);
			return method == null ? null : Original.of(method);
		});
	}

	/**
	 * What someone else added to another method that is copied from, by the instruction it goes with ({@link Original}); -1
	 * for none.
	 *
	 * @param source the other method
	 * @param along  such an instruction that is copied, and what was added with it
	 * @param left   one that isn't
	 */
	record Borrowed(String source, int along, int left) {
	}

	/** @return the other methods copied from to which someone else has added something */
	static List<Borrowed> cookFound(MethodNode recipe, MethodNode target, Function<String, Original> game) {
		return new Recipe(recipe, game).into(target);
	}

	private List<Borrowed> into(MethodNode target) {
		Map<LabelNode, LabelNode> labels = new HashMap<>();
		for (AbstractInsnNode insn : recipe.instructions) {
			if (insn instanceof LabelNode label) labels.put(label, new LabelNode());
		}
		out.add(head);
		for (AbstractInsnNode insn : recipe.instructions) {
			if (insn instanceof InvokeDynamicInsnNode dynamic && isCopy(dynamic)) {
				source((String) dynamic.bsmArgs[0]).copy((Integer) dynamic.bsmArgs[1], (Integer) dynamic.bsmArgs[2], slots(dynamic));
			} else {
				out.add(insn.clone(labels));
			}
		}
		String key = target.name + target.desc;
		// Whether or not anything is copied from it, nobody else's code in it may get lost.
		if (game.apply(key) != null) source(key);
		List<Borrowed> borrowed = new ArrayList<>();
		for (Source source : sources.values()) {
			source.checkJumps();
			Borrowed added = source.added();
			if (!source.name.equals(key)) {
				if (added.along() >= 0 || added.left() >= 0) borrowed.add(added);
			} else if (added.left() >= 0) {
				throw new IllegalArgumentException("What was added after instruction " + added.left() + " of " + key + " would be lost");
			}
		}
		List<TryCatchBlockNode> handlers = new ArrayList<>();
		for (TryCatchBlockNode block : recipe.tryCatchBlocks) {
			handlers.add(new TryCatchBlockNode(labels.get(block.start), labels.get(block.end), labels.get(block.handler), block.type));
		}
		List<LocalVariableNode> variables = new ArrayList<>();
		if (recipe.localVariables != null) {
			for (LocalVariableNode variable : recipe.localVariables) {
				String name = name(variable.name, key);
				if (name == null) continue;
				variables.add(new LocalVariableNode(name, variable.desc, variable.signature, labels.get(variable.start),
						labels.get(variable.end), variable.index));
			}
		}
		Source own = sources.get(key);
		if (own != null) own.variables(variables);
		target.instructions = out;
		target.tryCatchBlocks = handlers;
		target.localVariables = variables;
		target.visibleLocalVariableAnnotations = null;
		target.invisibleLocalVariableAnnotations = null;
		target.maxStack = Math.max(target.maxStack, recipe.maxStack);
		target.maxLocals = recipe.maxLocals;
		return borrowed;
	}

	public static boolean isCopy(InvokeDynamicInsnNode dynamic) {
		return dynamic.name.equals(COPY) && dynamic.bsm.equals(NOBODY);
	}

	/** What a name of the recipe's table stands for; null where the game's class has no table that says. */
	private String name(String written, String target) {
		if (written.isEmpty() || written.charAt(0) != GAMES) return written;
		int space = written.indexOf(' ');
		int index = Integer.parseInt(written.substring(1, space < 0 ? written.length() : space));
		List<LocalVariableNode> table = source(space < 0 ? target : written.substring(space + 1)).method.localVariables;
		return table == null || index < 0 || index >= table.size() ? null : table.get(index).name;
	}

	private Source source(String method) {
		return sources.computeIfAbsent(method, key -> {
			Original found = game.apply(key);
			if (found == null) throw new IllegalArgumentException("The game has no method " + key);
			return new Source(key, found);
		});
	}

	/** A method of the game that is copied from. */
	private final class Source {
		private final String name;
		private final MethodNode method;
		private final int[] starts;
		private final List<AbstractInsnNode> code;
		private final Map<LabelNode, Integer> positions = new HashMap<>();
		private final int[] lines;
		/** The label before the first copy of an instruction, for jumps to it. */
		private final Map<Integer, LabelNode> before = new HashMap<>();
		private final Map<Integer, LabelNode> after = new HashMap<>();
		private final Map<Integer, LabelNode> wanted = new HashMap<>();

		Source(String name, Original original) {
			this.name = name;
			this.method = original.method();
			this.starts = original.starts();
			this.code = code(method);
			this.lines = new int[code.size()];
			int at = 0;
			int current = -1;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof LabelNode label) positions.put(label, at);
				else if (insn instanceof LineNumberNode number) current = number.line;
				else if (insn.getOpcode() >= 0) lines[at++] = current;
			}
		}

		void copy(int from, int to, Map<Integer, Integer> slots) {
			if (from < 0 || to >= starts.length || from >= to) throw new IllegalArgumentException("No instructions " + from + " to " + to + " in " + name);
			for (int i = starts[from]; i < starts[to]; i++) {
				if (!before.containsKey(i)) {
					LabelNode label = wanted.computeIfAbsent(i, key -> new LabelNode());
					before.put(i, label);
					out.add(label);
				}
				if (lines[i] >= 0 && lines[i] != line) {
					line = lines[i];
					LabelNode start = new LabelNode();
					out.add(start);
					out.add(new LineNumberNode(line, start));
				}
				out.add(in(slots, code.get(i).clone(targets(code.get(i)))));
				LabelNode end = new LabelNode();
				after.put(i, end);
				out.add(end);
			}
		}

		private static AbstractInsnNode in(Map<Integer, Integer> slots, AbstractInsnNode insn) {
			if (insn instanceof VarInsnNode var) var.var = slots.getOrDefault(var.var, var.var);
			else if (insn instanceof IincInsnNode iinc) iinc.var = slots.getOrDefault(iinc.var, iinc.var);
			return insn;
		}

		private Map<LabelNode, LabelNode> targets(AbstractInsnNode insn) {
			Map<LabelNode, LabelNode> targets = new HashMap<>();
			if (insn instanceof JumpInsnNode jump) target(jump.label, targets);
			else if (insn instanceof TableSwitchInsnNode table) {
				target(table.dflt, targets);
				table.labels.forEach(label -> target(label, targets));
			} else if (insn instanceof LookupSwitchInsnNode lookup) {
				target(lookup.dflt, targets);
				lookup.labels.forEach(label -> target(label, targets));
			}
			return targets;
		}

		private void target(LabelNode label, Map<LabelNode, LabelNode> targets) {
			targets.put(label, wanted.computeIfAbsent(positions.get(label), key -> new LabelNode()));
		}

		/** What someone else put into the method goes with one of its instructions, as {@link Original} says. */
		Borrowed added() {
			int along = -1;
			int left = -1;
			for (int i = 0; i + 1 < starts.length; i++) {
				if (starts[i + 1] - starts[i] <= 1) continue;
				if (before.containsKey(starts[i])) along = i;
				else left = i;
			}
			return new Borrowed(name, along, left);
		}

		void checkJumps() {
			for (Integer position : wanted.keySet()) {
				if (!before.containsKey(position)) {
					throw new IllegalArgumentException("A jump leads to instruction " + position + " of " + name + ", which isn't copied");
				}
			}
		}

		/**
		 * The game's variables that copied code still uses, over the copies of what they cover, where the recipe's table
		 * says nothing of their slots.
		 */
		void variables(List<LocalVariableNode> variables) {
			if (method.localVariables == null) return;
			List<LocalVariableNode> written = List.copyOf(variables);
			for (LocalVariableNode variable : method.localVariables) {
				List<Integer> copied = new ArrayList<>();
				boolean used = false;
				int last = Math.min(positions.get(variable.end), code.size());
				// A variable is first stored just before its range.
				int first = positions.get(variable.start);
				for (int i = first; i < last; i++) {
					if (!before.containsKey(i)) continue;
					copied.add(i);
					used |= uses(code.get(i), variable.index);
				}
				boolean stored = first > 0 && before.containsKey(first - 1) && uses(code.get(first - 1), variable.index);
				used |= first == 0 || stored;
				if (used) stretches(variable, copied, first == 0 ? head : stored ? after.get(first - 1) : null, written, variables);
			}
		}

		/**
		 * A variable over the copies of the instructions it covers, in one stretch for as long as they follow one another as
		 * in the game. A recipe may copy pieces in another order, and one stretch over all could then end before it starts.
		 *
		 * @param known from where on the variable has its value, or null. What the platform puts between there and the first copy
		 *              belongs to the first stretch: Mixin asks for a variable's name where it was last loaded, stored or in a frame.
		 */
		private void stretches(LocalVariableNode variable, List<Integer> copied, LabelNode known, List<LocalVariableNode> written,
				List<LocalVariableNode> variables) {
			copied.sort(Comparator.comparingInt(i -> out.indexOf(before.get(i))));
			int from = 0;
			for (int next = 1; next <= copied.size(); next++) {
				if (next < copied.size() && copied.get(next) > copied.get(next - 1)) continue;
				LabelNode start = before.get(copied.get(from));
				Set<AbstractInsnNode> own = new HashSet<>();
				for (int i : copied.subList(from, next)) own.add(real(before.get(i)));
				if (from == 0 && known != null && out.indexOf(known) < out.indexOf(start)) {
					start = known;
					own.add(real(known));
				}
				unwritten(variable, start, after.get(copied.get(next - 1)), own, written, variables);
				from = next;
			}
		}

		/**
		 * A stretch of a variable but for where the recipe's table has something in its slot. Between two of those the slot is the
		 * variable's only where some of its code is: one stretch may span other code that was put in between.
		 *
		 * @param own the instructions that the variable is there for
		 */
		private void unwritten(LocalVariableNode variable, LabelNode start, LabelNode end, Set<AbstractInsnNode> own,
				List<LocalVariableNode> written, List<LocalVariableNode> variables) {
			List<LocalVariableNode> there = new ArrayList<>(written);
			there.removeIf(one -> one.index >= variable.index + size(variable) || variable.index >= one.index + size(one));
			there.sort(Comparator.comparingInt(one -> out.indexOf(one.start)));
			LabelNode from = start;
			for (LocalVariableNode one : there) {
				if (out.indexOf(one.start) >= out.indexOf(end)) break;
				stretch(variable, from, one.start, own, variables);
				if (out.indexOf(one.end) > out.indexOf(from)) from = one.end;
			}
			stretch(variable, from, end, own, variables);
		}

		/** Java refuses a class that names one variable twice over the same code, as the pieces of two loops can. */
		private void stretch(LocalVariableNode variable, LabelNode start, LabelNode end, Set<AbstractInsnNode> own,
				List<LocalVariableNode> variables) {
			boolean covers = false;
			for (AbstractInsnNode insn = start; !covers && out.indexOf(insn) < out.indexOf(end); insn = insn.getNext()) covers = own.contains(insn);
			if (!covers || variables.stream().anyMatch(one -> one.index == variable.index && one.name.equals(variable.name)
					&& real(one.start) == real(start) && real(one.end) == real(end))) return;
			variables.add(new LocalVariableNode(variable.name, variable.desc, variable.signature, start, end, variable.index));
		}

		/** The instruction a label is at, or null for the end of the code. */
		private static AbstractInsnNode real(AbstractInsnNode label) {
			AbstractInsnNode insn = label;
			while (insn != null && insn.getOpcode() < 0) insn = insn.getNext();
			return insn;
		}

		private static int size(LocalVariableNode variable) {
			return Type.getType(variable.desc).getSize();
		}

		private static boolean uses(AbstractInsnNode insn, int slot) {
			return insn instanceof VarInsnNode var && var.var == slot || insn instanceof IincInsnNode iinc && iinc.var == slot;
		}
	}
}
