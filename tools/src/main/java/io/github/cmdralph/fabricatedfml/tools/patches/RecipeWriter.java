package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.AnalyzerException;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;

/**
 * Writes one of the platform's methods as a {@link Recipe}. Its variables get the slots they have in the game's method, and
 * new ones slots behind those, so that what others inject there finds the variables where it expects them.
 */
final class RecipeWriter {
	/** @param copied how many of the platform's instructions come from the game */
	record Written(MethodNode recipe, int copied, int size) {
	}

	private final String owner;
	private final MethodNode game;
	private final MethodNode platform;
	private final UnaryOperator<Handle> handles;
	private final Alignment alignment;
	private final List<AbstractInsnNode> code;
	private final List<AbstractInsnNode> gameCode;
	private final Map<LabelNode, Integer> positions = new IdentityHashMap<>();
	private final Map<LabelNode, Integer> gamePositions = new IdentityHashMap<>();
	/** The platform's place for each of the game's instructions. */
	private final Map<Integer, Integer> placed = new HashMap<>();
	private final Definitions definitions;
	/** Stores and loads that belong together: one variable, whatever others share its slot. */
	private final Map<Integer, Integer> parent = new HashMap<>();
	private final Map<Integer, Integer> slots = new HashMap<>();
	private final Map<Integer, Integer> votes = new HashMap<>();
	private final Set<Integer> moved = new HashSet<>();
	private int nextSlot;

	/**
	 * @param game    the game's method most of the code is from
	 * @param handles what a handle of the platform's class is called in the game's
	 */
	RecipeWriter(String owner, MethodNode game, MethodNode platform, Alignment alignment, UnaryOperator<Handle> handles) throws AnalyzerException {
		this.owner = owner;
		this.game = game;
		this.platform = platform;
		this.alignment = alignment;
		this.handles = handles;
		code = Recipe.code(platform);
		gameCode = Recipe.code(game);
		positions(platform, positions);
		positions(game, gamePositions);
		for (int i = 0; i < alignment.original.length; i++) {
			if (alignment.original[i] >= 0) placed.put(alignment.original[i], i);
		}
		definitions = new Definitions(owner, platform);
		variables();
	}

	private static void positions(MethodNode method, Map<LabelNode, Integer> positions) {
		int at = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof LabelNode label) positions.put(label, at);
			else if (insn.getOpcode() >= 0) at++;
		}
	}

	/** Writes the recipe and proves that it makes the platform's code. */
	Written write() throws AnalyzerException {
		for (int round = 0; round < 200; round++) {
			MethodNode recipe = recipe();
			Integer clash = clash(recipe);
			if (clash == null) {
				int copied = 0;
				for (int i = 0; i < code.size(); i++) if (copies(i)) copied++;
				return new Written(recipe, copied, code.size());
			}
			if (!moved.add(clash)) throw new IllegalStateException("A variable has no place");
			slots.put(clash, nextSlot);
			nextSlot += 2;
		}
		throw new IllegalStateException("The variables don't settle");
	}

	// Variables

	private int find(int store) {
		int up = parent.getOrDefault(store, store);
		if (up == store) return store;
		int root = find(up);
		parent.put(store, root);
		return root;
	}

	private void join(Set<Integer> stores) {
		Integer first = null;
		for (int store : stores) {
			if (first == null) first = find(store);
			else parent.put(find(store), first);
		}
	}

	private static int slot(AbstractInsnNode insn) {
		return insn instanceof VarInsnNode var ? var.var : insn instanceof IincInsnNode iinc ? iinc.var : -1;
	}

	private static boolean isStore(AbstractInsnNode insn) {
		return insn.getOpcode() >= Opcodes.ISTORE && insn.getOpcode() <= Opcodes.ASTORE;
	}

	/** The stores an instruction's variable is known by; none where the code is never reached. */
	private Set<Integer> stores(AbstractInsnNode insn) {
		int at = platform.instructions.indexOf(insn);
		if (isStore(insn)) return Set.of(at);
		Set<Integer> stores = definitions.before(at, slot(insn));
		if (!(insn instanceof IincInsnNode) || stores.isEmpty()) return stores;
		Set<Integer> both = new TreeSet<>(stores);
		both.add(at);
		return both;
	}

	private void variables() {
		int parameters = parameters(platform);
		nextSlot = Math.max(game.maxLocals, parameters);
		for (AbstractInsnNode insn : code) {
			if (slot(insn) >= 0) join(stores(insn));
		}
		Map<Integer, Map<Integer, Integer>> wishes = new TreeMap<>();
		for (int i = 0; i < code.size(); i++) {
			AbstractInsnNode insn = code.get(i);
			if (slot(insn) < 0 || stores(insn).isEmpty()) continue;
			int variable = find(stores(insn).iterator().next());
			Map<Integer, Integer> wish = wishes.computeIfAbsent(variable, key -> new TreeMap<>());
			if (alignment.original[i] >= 0) wish.merge(slot(gameCode.get(alignment.original[i])), 1, Integer::sum);
		}
		for (int slot = 0; slot < parameters; slot++) slots.put(find(-1 - slot), slot);
		wishes.forEach((variable, wish) -> {
			if (slots.containsKey(variable)) return;
			int slot = -1;
			for (Map.Entry<Integer, Integer> entry : wish.entrySet()) {
				if (slot < 0 || entry.getValue() > wish.get(slot)) slot = entry.getKey();
			}
			if (slot < 0) {
				moved.add(variable);
				slot = nextSlot;
				nextSlot += 2;
			} else {
				votes.put(variable, wish.get(slot));
			}
			slots.put(variable, slot);
		});
	}

	private static int parameters(MethodNode method) {
		int size = Type.getArgumentsAndReturnSizes(method.desc) >> 2;
		return (method.access & Opcodes.ACC_STATIC) != 0 ? size - 1 : size;
	}

	/** The slot of an instruction's variable in the recipe. */
	private int slotOf(AbstractInsnNode insn) {
		Set<Integer> stores = stores(insn);
		// Code that is never reached can use any.
		return stores.isEmpty() ? slot(insn) : slots.get(find(stores.iterator().next()));
	}

	// The recipe

	private boolean copies(int at) {
		int from = alignment.original[at];
		if (from < 0) return false;
		AbstractInsnNode insn = code.get(at);
		AbstractInsnNode original = gameCode.get(from);
		if (slot(insn) >= 0) return slotOf(insn) == slot(original);
		if (insn instanceof JumpInsnNode jump) return leadsAlike(jump.label, ((JumpInsnNode) original).label);
		if (insn instanceof TableSwitchInsnNode table) return leadAlike(table.dflt, table.labels, ((TableSwitchInsnNode) original).dflt, ((TableSwitchInsnNode) original).labels);
		if (insn instanceof LookupSwitchInsnNode lookup) return leadAlike(lookup.dflt, lookup.labels, ((LookupSwitchInsnNode) original).dflt, ((LookupSwitchInsnNode) original).labels);
		return true;
	}

	private boolean leadAlike(LabelNode fallback, List<LabelNode> labels, LabelNode originalFallback, List<LabelNode> originals) {
		if (labels.size() != originals.size() || !leadsAlike(fallback, originalFallback)) return false;
		for (int i = 0; i < labels.size(); i++) {
			if (!leadsAlike(labels.get(i), originals.get(i))) return false;
		}
		return true;
	}

	private boolean leadsAlike(LabelNode label, LabelNode original) {
		int target = positions.get(label);
		Integer there = placed.get(gamePositions.get(original));
		// The label goes before the copy of what it led to, so that has to be a copy.
		return there != null && there == target && !(code.get(target) instanceof JumpInsnNode) && copiesPlain(target);
	}

	/** Whether an instruction that a jump leads to is copied; jumps aren't asked, as they may lead to one another. */
	private boolean copiesPlain(int at) {
		AbstractInsnNode insn = code.get(at);
		return !(insn instanceof TableSwitchInsnNode) && !(insn instanceof LookupSwitchInsnNode) && copies(at);
	}

	private MethodNode recipe() {
		MethodNode recipe = new MethodNode(platform.access, platform.name, platform.desc, platform.signature,
				platform.exceptions.toArray(String[]::new));
		Map<LabelNode, LabelNode> labels = new IdentityHashMap<>();
		Function<LabelNode, LabelNode> label = old -> labels.computeIfAbsent(old, key -> new LabelNode());
		Set<LabelNode> needed = needed();
		int at = 0;
		int from = -1;
		int to = -1;
		for (AbstractInsnNode insn : platform.instructions) {
			boolean copy = insn.getOpcode() >= 0 && copies(at);
			boolean splits = insn instanceof LabelNode one && needed.contains(one) || insn instanceof FrameNode || insn.getOpcode() >= 0;
			if (from >= 0 && splits && !(copy && alignment.original[at] == to)) {
				recipe.instructions.add(Recipe.copy(game.name + game.desc, from, to));
				from = -1;
			}
			if (insn instanceof LabelNode one) {
				if (needed.contains(one)) recipe.instructions.add(label.apply(one));
			} else if (insn instanceof FrameNode frame) {
				recipe.instructions.add(frame(frame, label));
			} else if (insn.getOpcode() >= 0) {
				if (copy) {
					if (from < 0) from = alignment.original[at];
					to = alignment.original[at] + 1;
				} else {
					recipe.instructions.add(written(insn, label));
				}
				at++;
			}
		}
		if (from >= 0) recipe.instructions.add(Recipe.copy(game.name + game.desc, from, to));
		for (TryCatchBlockNode block : platform.tryCatchBlocks) {
			recipe.tryCatchBlocks.add(new TryCatchBlockNode(label.apply(block.start), label.apply(block.end), label.apply(block.handler), block.type));
		}
		recipe.localVariables = new ArrayList<>();
		for (LocalVariableNode variable : ownVariables()) {
			recipe.localVariables.add(new LocalVariableNode(variable.name, variable.desc, variable.signature, label.apply(variable.start),
					label.apply(variable.end), slots.get(variableAt(variable))));
		}
		recipe.maxStack = Math.max(platform.maxStack, 1);
		recipe.maxLocals = Math.max(nextSlot, platform.maxLocals);
		return recipe;
	}

	/** The labels something other than a copied jump leads to. */
	private Set<LabelNode> needed() {
		Set<LabelNode> needed = new HashSet<>();
		int at = 0;
		for (AbstractInsnNode insn : platform.instructions) {
			if (insn instanceof FrameNode frame) {
				for (List<Object> values : Arrays.asList(frame.local, frame.stack)) {
					if (values != null) values.forEach(value -> {
						if (value instanceof LabelNode label) needed.add(label);
					});
				}
			}
			if (insn.getOpcode() < 0 || copies(at++)) continue;
			if (insn instanceof JumpInsnNode jump) needed.add(jump.label);
			else if (insn instanceof TableSwitchInsnNode table) {
				needed.add(table.dflt);
				needed.addAll(table.labels);
			} else if (insn instanceof LookupSwitchInsnNode lookup) {
				needed.add(lookup.dflt);
				needed.addAll(lookup.labels);
			}
		}
		for (TryCatchBlockNode block : platform.tryCatchBlocks) needed.addAll(List.of(block.start, block.end, block.handler));
		for (LocalVariableNode variable : ownVariables()) needed.addAll(List.of(variable.start, variable.end));
		return needed;
	}

	private Integer variableAt(LocalVariableNode variable) {
		Set<Integer> stores = definitions.before(platform.instructions.indexOf(variable.start), variable.index);
		return stores.isEmpty() ? null : find(stores.iterator().next());
	}

	/** The platform's variables the game doesn't have. */
	private List<LocalVariableNode> ownVariables() {
		List<LocalVariableNode> own = new ArrayList<>();
		if (platform.localVariables == null) return own;
		for (LocalVariableNode variable : platform.localVariables) {
			Integer known = variableAt(variable);
			if (known != null && moved.contains(known)) own.add(variable);
		}
		return own;
	}

	private AbstractInsnNode written(AbstractInsnNode insn, Function<LabelNode, LabelNode> label) {
		if (insn instanceof VarInsnNode var) return new VarInsnNode(var.getOpcode(), slotOf(var));
		if (insn instanceof IincInsnNode iinc) return new IincInsnNode(slotOf(iinc), iinc.incr);
		if (insn instanceof InvokeDynamicInsnNode dynamic) {
			Object[] arguments = dynamic.bsmArgs.clone();
			for (int i = 0; i < arguments.length; i++) {
				if (arguments[i] instanceof Handle handle) arguments[i] = handles.apply(handle);
			}
			return new InvokeDynamicInsnNode(dynamic.name, dynamic.desc, dynamic.bsm, arguments);
		}
		Map<LabelNode, LabelNode> labels = new HashMap<>();
		if (insn instanceof JumpInsnNode jump) labels.put(jump.label, label.apply(jump.label));
		if (insn instanceof TableSwitchInsnNode table) {
			labels.put(table.dflt, label.apply(table.dflt));
			table.labels.forEach(one -> labels.put(one, label.apply(one)));
		}
		if (insn instanceof LookupSwitchInsnNode lookup) {
			labels.put(lookup.dflt, label.apply(lookup.dflt));
			lookup.labels.forEach(one -> labels.put(one, label.apply(one)));
		}
		return insn.clone(labels);
	}

	/** The frame with each variable in its slot. */
	private FrameNode frame(FrameNode frame, Function<LabelNode, LabelNode> label) {
		int at = platform.instructions.indexOf(frame);
		Object[] locals = new Object[nextSlot + 2];
		Arrays.fill(locals, Opcodes.TOP);
		int slot = 0;
		int last = 0;
		for (Object value : frame.local) {
			boolean wide = value == Opcodes.LONG || value == Opcodes.DOUBLE;
			if (value != Opcodes.TOP) {
				Set<Integer> stores = definitions.before(at, slot);
				Set<Integer> variables = new HashSet<>();
				stores.forEach(store -> variables.add(find(store)));
				// Stores of several variables at once: the value is never read again.
				if (variables.size() == 1) {
					int place = slots.get(variables.iterator().next());
					if (locals[place] == Opcodes.TOP) {
						locals[place] = value instanceof LabelNode one ? label.apply(one) : value;
						last = Math.max(last, place + (wide ? 2 : 1));
					}
				}
			}
			slot += wide ? 2 : 1;
		}
		List<Object> local = new ArrayList<>();
		for (int i = 0; i < last; i++) {
			local.add(locals[i]);
			if (locals[i] == Opcodes.LONG || locals[i] == Opcodes.DOUBLE) i++;
		}
		List<Object> stack = new ArrayList<>();
		if (frame.stack != null) frame.stack.forEach(value -> stack.add(value instanceof LabelNode one ? label.apply(one) : value));
		return new FrameNode(Opcodes.F_NEW, local.size(), local.toArray(), stack.size(), stack.toArray());
	}

	// The proof

	/**
	 * Cooks the recipe and compares it with the platform's method, instruction by instruction.
	 *
	 * @return a variable that shares its slot with another at the wrong time, or null when all is the same
	 */
	private Integer clash(MethodNode recipe) throws AnalyzerException {
		MethodNode cooked = new MethodNode(recipe.access, recipe.name, recipe.desc, null, null);
		Recipe.cook(recipe, cooked, key -> key.equals(game.name + game.desc) ? game : null);
		List<AbstractInsnNode> made = Recipe.code(cooked);
		if (made.size() != code.size()) throw new IllegalStateException("The recipe makes " + made.size() + " instructions, not " + code.size());
		Map<LabelNode, Integer> madePositions = new IdentityHashMap<>();
		positions(cooked, madePositions);
		Function<Handle, String> plain = handle -> handle.toString();
		for (int i = 0; i < made.size(); i++) {
			AbstractInsnNode wanted = written(code.get(i), label -> label);
			if (!Alignment.operands(wanted, plain).equals(Alignment.operands(made.get(i), plain))) {
				if (!(wanted instanceof InvokeDynamicInsnNode && copies(i))) throw new IllegalStateException("Instruction " + i + " differs");
			}
			if (!targets(code.get(i), positions).equals(targets(made.get(i), madePositions))) throw new IllegalStateException("Jump " + i + " leads elsewhere");
		}
		Definitions after = new Definitions(owner, cooked);
		Map<Integer, Integer> places = new HashMap<>();
		for (int i = 0; i < made.size(); i++) places.put(cooked.instructions.indexOf(made.get(i)), platform.instructions.indexOf(code.get(i)));
		for (int i = 0; i < made.size(); i++) {
			AbstractInsnNode insn = code.get(i);
			if (slot(insn) < 0 || isStore(insn)) continue;
			Set<Integer> wanted = definitions.before(platform.instructions.indexOf(insn), slot(insn));
			Set<Integer> found = new TreeSet<>();
			for (int store : after.before(cooked.instructions.indexOf(made.get(i)), slot(made.get(i)))) found.add(store < 0 ? store : places.get(store));
			if (wanted.isEmpty() || found.equals(wanted)) continue;
			int own = find(wanted.iterator().next());
			int best = -1;
			for (int store : found) {
				if (find(store) != own && !moved.contains(find(store)) && !isParameter(find(store))) best = find(store);
			}
			// The one that fewer copies depend on goes, but never a parameter.
			boolean canMove = !moved.contains(own) && !isParameter(own);
			if (best < 0 && !canMove) throw new IllegalStateException("A variable's stores differ and none can move");
			if (best < 0 || canMove && votes.getOrDefault(own, 0) < votes.getOrDefault(best, 0)) return own;
			return best;
		}
		return null;
	}

	private boolean isParameter(int variable) {
		for (int slot = 0; slot < parameters(platform); slot++) {
			if (find(-1 - slot) == variable) return true;
		}
		return false;
	}

	private static List<Integer> targets(AbstractInsnNode insn, Map<LabelNode, Integer> positions) {
		List<Integer> targets = new ArrayList<>();
		if (insn instanceof JumpInsnNode jump) targets.add(positions.get(jump.label));
		else if (insn instanceof TableSwitchInsnNode table) {
			targets.add(positions.get(table.dflt));
			table.labels.forEach(label -> targets.add(positions.get(label)));
		} else if (insn instanceof LookupSwitchInsnNode lookup) {
			targets.add(positions.get(lookup.dflt));
			lookup.labels.forEach(label -> targets.add(positions.get(label)));
		}
		return targets;
	}
}
