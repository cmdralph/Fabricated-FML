package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
import org.objectweb.asm.tree.MethodInsnNode;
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
	/**
	 * @param written the platform's instructions that the recipe writes; the others are copied from the game
	 * @param torn    whether a variable of the game's would end before it starts, as its code was copied in another order
	 */
	record Written(MethodNode recipe, Set<AbstractInsnNode> written, boolean torn) {
	}

	/** Where a call that the platform adds goes, as {@code class.name}, or null to leave it. */
	@FunctionalInterface
	interface Calls {
		String redirect(String owner, String name, String desc);
	}

	private final String owner;
	/** The game's method of the same name and descriptor, or null. */
	private final MethodNode own;
	/** The game's methods to copy from. */
	private final List<MethodNode> sources;
	private final MethodNode platform;
	private final UnaryOperator<Handle> handles;
	private final Calls calls;
	private final Matching matching;
	private final List<AbstractInsnNode> code;
	private final List<List<AbstractInsnNode>> sourceCode = new ArrayList<>();
	private final Map<LabelNode, Integer> positions = new IdentityHashMap<>();
	private final Map<LabelNode, Integer> sourcePositions = new IdentityHashMap<>();
	/** For each source, the platform's place for each of its instructions. */
	private final List<Map<Integer, Integer>> placed = new ArrayList<>();
	private final Definitions definitions;
	/** The {@code new} instructions that a frame names: a recipe can only be read back when it writes those itself. */
	private final Set<AbstractInsnNode> named = new HashSet<>();
	/** Stores and loads that belong together: one variable, whatever others share its slot. */
	private final Map<Integer, Integer> parent = new HashMap<>();
	private final Map<Integer, Integer> slots = new HashMap<>();
	private final Map<Integer, Integer> votes = new HashMap<>();
	private final Set<Integer> moved = new HashSet<>();
	private int nextSlot;
	/** The platform's entries of the game's variables that the game's table alone gets wrong, so the recipe refers to it. */
	private final Set<LocalVariableNode> referred = Collections.newSetFromMap(new IdentityHashMap<>());
	/** What the last proof made of the recipe. */
	private MethodNode cooked;

	/**
	 * @param own      the game's method of the same name and descriptor, one of the sources, or null
	 * @param matching which instructions of the sources the platform's could be copied from
	 * @param handles  what a handle of the platform's class is called in the game's
	 * @param calls    applied to the calls that are written, not to copied ones
	 */
	RecipeWriter(String owner, MethodNode own, List<MethodNode> sources, MethodNode platform, Matching matching, UnaryOperator<Handle> handles,
			Calls calls) throws AnalyzerException {
		this.owner = owner;
		this.own = own;
		this.sources = sources;
		this.platform = platform;
		this.matching = matching;
		this.handles = handles;
		this.calls = calls;
		code = Recipe.code(platform);
		positions(platform, positions);
		for (MethodNode source : sources) {
			sourceCode.add(Recipe.code(source));
			positions(source, sourcePositions);
			placed.add(new HashMap<>());
		}
		for (int i = 0; i < code.size(); i++) {
			if (matching.source()[i] >= 0) placed.get(matching.source()[i]).put(matching.index()[i], i);
		}
		definitions = new Definitions(owner, platform);
		named();
		variables();
	}

	/** The source's instruction an instruction of the platform's is matched with, or null. */
	private AbstractInsnNode original(int at) {
		return matching.source()[at] < 0 ? null : sourceCode.get(matching.source()[at]).get(matching.index()[at]);
	}

	private void named() {
		for (AbstractInsnNode insn : platform.instructions) {
			if (!(insn instanceof FrameNode frame)) continue;
			for (List<Object> values : Arrays.asList(frame.local, frame.stack)) {
				if (values == null) continue;
				for (Object value : values) {
					if (value instanceof LabelNode label) named.add(code.get(positions.get(label)));
				}
			}
		}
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
				if (refer()) continue;
				Set<AbstractInsnNode> written = new HashSet<>();
				for (int i = 0; i < code.size(); i++) {
					if (!copies(i)) written.add(code.get(i));
				}
				return new Written(recipe, written, torn(cooked));
			}
			if (!moved.add(clash)) throw new IllegalStateException("A variable has no place");
			slots.put(clash, nextSlot);
			nextSlot += 2;
		}
		throw new IllegalStateException("The variables don't settle");
	}

	private static boolean torn(MethodNode method) {
		return method.localVariables.stream()
				.anyMatch(variable -> method.instructions.indexOf(variable.end) < method.instructions.indexOf(variable.start));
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
		nextSlot = Math.max(own == null ? 0 : own.maxLocals, parameters);
		for (int i = 0; i < code.size(); i++) {
			if (matching.source()[i] >= 0) nextSlot = Math.max(nextSlot, sources.get(matching.source()[i]).maxLocals);
		}
		for (AbstractInsnNode insn : code) {
			if (slot(insn) >= 0) join(stores(insn));
		}
		// A variable that is read no more may have several stores that only a frame brings together.
		for (AbstractInsnNode insn : platform.instructions) {
			if (insn instanceof FrameNode frame) framed(frame).keySet().forEach(slot -> join(definitions.before(at(platform, frame), slot)));
		}
		Map<Integer, Map<Integer, Integer>> wishes = new TreeMap<>();
		// What the first source says about a variable's slot counts before what the others say.
		Map<Integer, Map<Integer, Integer>> others = new TreeMap<>();
		Map<Integer, Integer> platforms = new HashMap<>();
		for (int i = 0; i < code.size(); i++) {
			AbstractInsnNode insn = code.get(i);
			if (slot(insn) < 0 || stores(insn).isEmpty()) continue;
			int variable = find(stores(insn).iterator().next());
			wishes.computeIfAbsent(variable, key -> new TreeMap<>());
			platforms.put(variable, slot(insn));
			AbstractInsnNode original = original(i);
			if (original != null) {
				(matching.source()[i] == 0 ? wishes : others).computeIfAbsent(variable, key -> new TreeMap<>()).merge(slot(original), 1, Integer::sum);
			}
		}
		others.forEach((variable, wish) -> {
			if (wishes.get(variable).isEmpty()) wishes.put(variable, wish);
		});
		for (int slot = 0; slot < parameters; slot++) slots.put(find(-1 - slot), slot);
		if (own == null) {
			// No mixin knows the method from the game. Those made for the platform find in it what they look for only where a slot
			// that is free is taken again as there: Mixin goes on naming what was in one that isn't.
			platforms.forEach(slots::putIfAbsent);
			nextSlot = Math.max(parameters, platform.maxLocals);
			return;
		}
		wishes.forEach((variable, wish) -> {
			if (slots.containsKey(variable)) return;
			// A parameter that gets another value stays where it is: mixins take the arguments from there.
			if (platforms.get(variable) < parameters) {
				slots.put(variable, platforms.get(variable));
				return;
			}
			int slot = -1;
			for (Map.Entry<Integer, Integer> entry : wish.entrySet()) {
				// A parameter's slot is taken all along; the platform may have more parameters than the game.
				if (entry.getKey() >= parameters && (slot < 0 || entry.getValue() > wish.get(slot))) slot = entry.getKey();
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
		AbstractInsnNode original = original(at);
		if (original == null || named.contains(code.get(at))) return false;
		AbstractInsnNode insn = code.get(at);
		int source = matching.source()[at];
		if (slot(insn) >= 0) return own == null || slotOf(insn) == slot(original);
		if (insn instanceof JumpInsnNode jump) return leadsAlike(source, jump.label, ((JumpInsnNode) original).label);
		if (insn instanceof TableSwitchInsnNode table) {
			return leadAlike(source, table.dflt, table.labels, ((TableSwitchInsnNode) original).dflt, ((TableSwitchInsnNode) original).labels);
		}
		if (insn instanceof LookupSwitchInsnNode lookup) {
			return leadAlike(source, lookup.dflt, lookup.labels, ((LookupSwitchInsnNode) original).dflt, ((LookupSwitchInsnNode) original).labels);
		}
		return true;
	}

	private boolean leadAlike(int source, LabelNode fallback, List<LabelNode> labels, LabelNode originalFallback, List<LabelNode> originals) {
		if (labels.size() != originals.size() || !leadsAlike(source, fallback, originalFallback)) return false;
		for (int i = 0; i < labels.size(); i++) {
			if (!leadsAlike(source, labels.get(i), originals.get(i))) return false;
		}
		return true;
	}

	private boolean leadsAlike(int source, LabelNode label, LabelNode original) {
		int target = positions.get(label);
		Integer there = placed.get(source).get(sourcePositions.get(original));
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
		int source = -1;
		int from = -1;
		int to = -1;
		Map<Integer, Integer> places = new HashMap<>();
		for (AbstractInsnNode insn : platform.instructions) {
			boolean copy = insn.getOpcode() >= 0 && copies(at);
			boolean splits = insn instanceof LabelNode one && needed.contains(one) || insn instanceof FrameNode || insn.getOpcode() >= 0;
			if (from >= 0 && splits && !(copy && matching.source()[at] == source && matching.index()[at] == to && fits(at, places))) {
				recipe.instructions.add(copy(source, from, to, places));
				from = -1;
				places.clear();
			}
			if (insn instanceof LabelNode one) {
				if (needed.contains(one)) recipe.instructions.add(label.apply(one));
			} else if (insn instanceof FrameNode frame) {
				recipe.instructions.add(frame(frame, label));
			} else if (insn.getOpcode() >= 0) {
				if (copy) {
					if (from < 0) {
						source = matching.source()[at];
						from = matching.index()[at];
					}
					to = matching.index()[at] + 1;
					if (slot(insn) >= 0) places.put(slot(original(at)), slotOf(insn));
				} else {
					recipe.instructions.add(redirected(written(insn, label)));
				}
				at++;
			}
		}
		if (from >= 0) recipe.instructions.add(copy(source, from, to, places));
		for (TryCatchBlockNode block : platform.tryCatchBlocks) {
			recipe.tryCatchBlocks.add(new TryCatchBlockNode(label.apply(block.start), label.apply(block.end), label.apply(block.handler), block.type));
		}
		recipe.localVariables = new ArrayList<>();
		for (LocalVariableNode variable : table()) {
			recipe.localVariables.add(new LocalVariableNode(variable.name, variable.desc, variable.signature, label.apply(variable.start),
					label.apply(variable.end), variable.index));
		}
		recipe.maxStack = Math.max(platform.maxStack, 1);
		recipe.maxLocals = Math.max(nextSlot, platform.maxLocals);
		return recipe;
	}

	/** Whether one copy can hold an instruction besides those that need its variables in these places. */
	private boolean fits(int at, Map<Integer, Integer> places) {
		if (slot(code.get(at)) < 0) return true;
		int place = slotOf(code.get(at));
		return places.getOrDefault(slot(original(at)), place) == place;
	}

	private AbstractInsnNode copy(int source, int from, int to, Map<Integer, Integer> places) {
		MethodNode method = sources.get(source);
		return Recipe.copy(method.name + method.desc, from, to, places);
	}

	/** A written call, to where the rules send it. */
	private AbstractInsnNode redirected(AbstractInsnNode insn) {
		if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESPECIAL) return insn;
		String target = calls.redirect(call.owner, call.name, call.desc);
		if (target == null) return insn;
		int dot = target.lastIndexOf('.');
		String desc = call.getOpcode() == Opcodes.INVOKESTATIC ? call.desc : "(L" + call.owner + ";" + call.desc.substring(1);
		return new MethodInsnNode(Opcodes.INVOKESTATIC, target.substring(0, dot), target.substring(dot + 1), desc, false);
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
		for (LocalVariableNode variable : table()) needed.addAll(List.of(variable.start, variable.end));
		return needed;
	}

	private Integer variableAt(LocalVariableNode variable) {
		Set<Integer> stores = definitions.before(platform.instructions.indexOf(variable.start), variable.index);
		return stores.isEmpty() ? null : find(stores.iterator().next());
	}

	/**
	 * The entries of the platform's table that the recipe's gets, at the slots it uses. Of the game's variables, those that
	 * are {@link #referred} to, with a reference for a name; of the platform's own, the moved ones, or all of a method the game
	 * lacks. What the platform only renamed is left to the game's table.
	 */
	private List<LocalVariableNode> table() {
		List<LocalVariableNode> table = new ArrayList<>();
		if (platform.localVariables == null) return table;
		Set<MethodNode> referable = referable();
		for (LocalVariableNode variable : platform.localVariables) {
			Integer known = variableAt(variable);
			if (known == null) continue;
			String name = gameName(variable.name, referable);
			if (name == null ? own != null && !moved.contains(known) : !referred.contains(variable)) continue;
			table.add(new LocalVariableNode(name == null ? variable.name : name, variable.desc, variable.signature, variable.start,
					variable.end, slots.get(known)));
		}
		return table;
	}

	/** Refers to the game's table wherever the last proof's table was wrong without it; true when that added any. */
	private boolean refer() {
		if (platform.localVariables == null) return false;
		List<AbstractInsnNode> points = points(platform);
		List<AbstractInsnNode> made = points(cooked);
		Set<MethodNode> referable = referable();
		boolean added = false;
		for (LocalVariableNode variable : platform.localVariables) {
			Integer known = variableAt(variable);
			if (known == null || referred.contains(variable) || gameName(variable.name, referable) == null) continue;
			if (!given(variable, slots.get(known), points, made)) added |= referred.add(variable);
		}
		return added;
	}

	/** Where Mixin asks for a variable's name: at the instructions and the frames. */
	private static List<AbstractInsnNode> points(MethodNode method) {
		return Arrays.stream(method.instructions.toArray()).filter(insn -> insn.getOpcode() >= 0 || insn instanceof FrameNode).toList();
	}

	/** Whether the cooked table says at the slot what one of the platform's entries does, wherever that holds. */
	private boolean given(LocalVariableNode variable, int slot, List<AbstractInsnNode> points, List<AbstractInsnNode> made) {
		int start = platform.instructions.indexOf(variable.start);
		int end = platform.instructions.indexOf(variable.end);
		for (int i = 0; i < points.size(); i++) {
			int at = platform.instructions.indexOf(points.get(i));
			if (at < start || at >= end) continue;
			int there = cooked.instructions.indexOf(made.get(i));
			boolean found = false;
			for (LocalVariableNode other : cooked.localVariables) {
				if (other.index != slot || cooked.instructions.indexOf(other.start) > there || cooked.instructions.indexOf(other.end) < there) continue;
				if (!other.name.equals(variable.name) || !other.desc.equals(variable.desc) || !Objects.equals(other.signature, variable.signature)) {
					return false;
				}
				found = true;
			}
			if (!found) return false;
		}
		return true;
	}

	/** The game's methods whose tables a recipe can refer to: its own, and those it copies from. */
	private Set<MethodNode> referable() {
		Set<MethodNode> referable = new LinkedHashSet<>();
		if (own != null) referable.add(own);
		for (int i = 0; i < code.size(); i++) {
			if (copies(i)) referable.add(sources.get(matching.source()[i]));
		}
		return referable;
	}

	/** A reference to an entry of one of these methods' tables that has a name, or null where none has. */
	private String gameName(String name, Set<MethodNode> referable) {
		for (MethodNode method : referable) {
			if (method.localVariables == null) continue;
			for (int i = 0; i < method.localVariables.size(); i++) {
				if (method.localVariables.get(i).name.equals(name)) return Recipe.gameName(method == own ? null : method.name + method.desc, i);
			}
		}
		return null;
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

	/** Where a frame holds: at the instruction it is for, as a jump may lead to a label between the two. */
	private static int at(MethodNode method, AbstractInsnNode frame) {
		AbstractInsnNode insn = frame;
		while (insn.getOpcode() < 0) insn = insn.getNext();
		return method.instructions.indexOf(insn);
	}

	/** What a frame says each slot holds, by slot; a slot it says nothing of is left out. */
	private static Map<Integer, Object> framed(FrameNode frame) {
		Map<Integer, Object> values = new TreeMap<>();
		int slot = 0;
		for (Object value : frame.local) {
			if (value != Opcodes.TOP) values.put(slot, value);
			slot += value == Opcodes.LONG || value == Opcodes.DOUBLE ? 2 : 1;
		}
		return values;
	}

	/**
	 * The frame with each variable in its slot. It keeps those that are read no more: Mixin takes the variables that are
	 * there from the frames, so a mod may pick one that the platform's frames have.
	 */
	private FrameNode frame(FrameNode frame, Function<LabelNode, LabelNode> label) {
		int at = at(platform, frame);
		Object[] locals = new Object[nextSlot + 2];
		Arrays.fill(locals, Opcodes.TOP);
		int last = 0;
		for (Map.Entry<Integer, Object> entry : framed(frame).entrySet()) {
			Object value = entry.getValue();
			Set<Integer> stores = definitions.before(at, entry.getKey());
			if (stores.isEmpty()) continue;
			int place = slots.get(find(stores.iterator().next()));
			if (locals[place] != Opcodes.TOP) continue;
			locals[place] = value instanceof LabelNode one ? label.apply(one) : value;
			last = Math.max(last, place + (value == Opcodes.LONG || value == Opcodes.DOUBLE ? 2 : 1));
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
		cooked = new MethodNode(recipe.access, recipe.name, recipe.desc, null, null);
		Recipe.cook(recipe, cooked, this::source);
		List<AbstractInsnNode> made = Recipe.code(cooked);
		if (made.size() != code.size()) throw new IllegalStateException("The recipe makes " + made.size() + " instructions, not " + code.size());
		Map<LabelNode, Integer> madePositions = new IdentityHashMap<>();
		positions(cooked, madePositions);
		Function<Handle, String> plain = handle -> handle.toString();
		for (int i = 0; i < made.size(); i++) {
			AbstractInsnNode wanted = written(code.get(i), label -> label);
			if (!copies(i)) wanted = redirected(wanted);
			if (!Alignment.operands(wanted, plain).equals(Alignment.operands(made.get(i), plain))) {
				throw new IllegalStateException("Instruction " + i + " differs");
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
			Set<Integer> found = found(after, cooked.instructions.indexOf(made.get(i)), slot(made.get(i)), places);
			if (!wanted.isEmpty() && !found.equals(wanted)) return toMove(wanted, found);
		}
		return clashAtFrames(after, places);
	}

	/** The same of what the frames say is there, read or not; the two methods have the same frames in the same order. */
	private Integer clashAtFrames(Definitions after, Map<Integer, Integer> places) {
		List<AbstractInsnNode> madeFrames = frames(cooked);
		List<AbstractInsnNode> frames = frames(platform);
		for (int i = 0; i < frames.size(); i++) {
			int at = at(platform, frames.get(i));
			int madeAt = at(cooked, madeFrames.get(i));
			for (int slot : framed((FrameNode) frames.get(i)).keySet()) {
				Set<Integer> wanted = definitions.before(at, slot);
				if (wanted.isEmpty()) continue;
				int place = slots.get(find(wanted.iterator().next()));
				Set<Integer> found = found(after, madeAt, place, places);
				// The slot of a wide variable before it may have overwritten it on one of the ways here.
				if (!after.holds(madeAt, place) || !found.equals(wanted)) return toMove(wanted, found);
			}
		}
		return null;
	}

	private static List<AbstractInsnNode> frames(MethodNode method) {
		return Arrays.stream(method.instructions.toArray()).filter(FrameNode.class::isInstance).toList();
	}

	/** The stores that reach a slot of the cooked method, by their places in the platform's. */
	private static Set<Integer> found(Definitions after, int at, int slot, Map<Integer, Integer> places) {
		Set<Integer> found = new TreeSet<>();
		for (int store : after.before(at, slot)) found.add(store < 0 ? store : places.get(store));
		return found;
	}

	/** Which of two variables that share a slot gets another. */
	private int toMove(Set<Integer> wanted, Set<Integer> found) {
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

	private MethodNode source(String key) {
		if (own != null && key.equals(own.name + own.desc)) return own;
		for (MethodNode source : sources) {
			if (key.equals(source.name + source.desc)) return source;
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
