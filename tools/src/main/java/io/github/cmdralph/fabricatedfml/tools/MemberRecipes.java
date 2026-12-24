package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.AnalyzerException;

import io.github.cmdralph.fabricatedfml.core.patch.ClassPatcher;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.Recipe;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;

/**
 * Writes a class's taken members as a file of {@link ClassRecipes}: the added fields, methods and constructors as the
 * platform has them, and for each of the game's constructors, or its static initialiser, that gives an added field its
 * value, the game's method with only that code added. An enum that gets constants also gets the platform's list of them. The
 * anonymous classes and switch tables the code uses become classes of their own beside the target and in its nest.
 *
 * <p>The added lambdas get names that can't meet the game's, or those of the methods the platform changes.
 */
final class MemberRecipes {
	private static final String LAMBDA = "ffml$member$";
	private static final String HELPER = "$ffml$";

	/** @param helpers the classes that go beside the target, by internal name */
	record Written(byte[] recipes, Map<String, byte[]> helpers) {
	}

	private final ClassMembers members;
	private final ClassNode target;
	/** The new names of the helpers and lambdas, as {@link SimpleRemapper} takes them. */
	private final Map<String, String> renames = new LinkedHashMap<>();
	private final Map<String, String> helpers = new LinkedHashMap<>();

	private MemberRecipes(ClassMembers members) {
		this.members = members;
		this.target = members.vanilla;
		for (String helper : members.helpers) helpers.put(helper, target.name + HELPER + (helpers.size() + 1));
		renames.putAll(helpers);
	}

	static Written write(ClassMembers members) {
		MemberRecipes writer = new MemberRecipes(members);
		try {
			byte[] recipes = writer.recipes();
			Map<String, byte[]> classes = new TreeMap<>();
			writer.helpers.forEach((original, renamed) -> classes.put(renamed, writer.helper(original)));
			return new Written(recipes, classes);
		} catch (AnalyzerException e) {
			throw new IllegalStateException("No recipes for the members of " + members.vanilla.name, e);
		}
	}

	private byte[] recipes() throws AnalyzerException {
		Map<String, MethodNode> lambdas = new LinkedHashMap<>();
		List<MethodNode> used = new ArrayList<>(members.lambdas);
		members.constructors.values().forEach(used::addAll);
		members.fields.forEach(field -> members.valueCode(field.name).forEach(code -> used.addAll(code.subList(1, code.size()))));
		for (MethodNode lambda : used) {
			if (lambdas.putIfAbsent(lambda.name + lambda.desc, lambda) == null) {
				renames.put(target.name + "." + lambda.name + lambda.desc, LAMBDA + (lambdas.size() - 1));
			}
		}

		// Everything of the platform's is renamed in one go, each value's code as a method of its own.
		ClassNode platforms = new ClassNode();
		platforms.visit(members.patched.version, target.access, target.name, null, target.superName, null);
		for (MethodNode method : members.methods) platforms.methods.add(copy(method, methodAccess(method.access)));
		for (MethodNode constructor : members.constructors.keySet()) platforms.methods.add(copy(constructor, constructor.access));
		lambdas.values().forEach(lambda -> platforms.methods.add(copy(lambda, lambda.access)));
		int recipes = platforms.methods.size();
		List<ClassMembers.Insertion> values = members.values.values().stream().flatMap(List::stream).toList();
		for (ClassMembers.Insertion value : values) {
			MethodNode holder = new MethodNode(Opcodes.ACC_STATIC, "ffml$value", "()V", null, null);
			value.value().forEach(insn -> holder.instructions.add(insn.clone(Map.of())));
			platforms.methods.add(holder);
		}
		ClassNode renamed = new ClassNode();
		platforms.accept(new ClassRemapper(renamed, new SimpleRemapper(Opcodes.ASM9, renames)));

		List<MethodNode> all = new ArrayList<>(renamed.methods.subList(0, recipes));
		Map<String, Map<ClassMembers.Insertion, MethodNode>> byMethod = new TreeMap<>();
		for (int i = 0; i < values.size(); i++) {
			byMethod.computeIfAbsent(values.get(i).method(), key -> new TreeMap<>(ClassMembers.Insertion.ORDER
					.thenComparing(ClassMembers.Insertion::field))).put(values.get(i), renamed.methods.get(recipes + i));
		}
		for (Map.Entry<String, Map<ClassMembers.Insertion, MethodNode>> method : byMethod.entrySet()) {
			all.add(initialised(members.gameMethod(method.getKey()), method.getValue()));
		}
		if (!members.constants().isEmpty()) {
			MethodNode list = MethodRecipes.write(target.name, EnumConstants.list(members.game()), EnumConstants.list(members.patched));
			// A synthetic recipe goes only with one that names it, and the initialiser's call is code of the game's.
			list.access &= ~Opcodes.ACC_SYNTHETIC;
			all.add(list);
		}
		// Our own code may give a field its value later than a final one can take it.
		Stream<FieldNode> declared = members.declared.stream()
				.map(field -> new FieldNode(field.access & ~Opcodes.ACC_FINAL, field.name, field.desc, field.signature, null));
		return ClassRecipes.write(members.game(), all, Stream.concat(members.fields.stream(), declared).toList());
	}

	/**
	 * Nothing compiled against the platform overrides what it makes final, and a Fabric mod's subclass of the game's class
	 * with the same method must still load.
	 */
	private int methodAccess(int access) {
		boolean overridable = (access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && (target.access & Opcodes.ACC_INTERFACE) == 0;
		return overridable ? access & ~Opcodes.ACC_FINAL : access;
	}

	private static MethodNode copy(MethodNode method, int access) {
		MethodNode copy = new MethodNode(access, method.name, method.desc, method.signature, method.exceptions.toArray(String[]::new));
		method.accept(copy);
		return copy;
	}

	/**
	 * The recipe for one of the game's methods with the values added to it.
	 *
	 * @param game   the game's method; null for a static initialiser the game doesn't have
	 * @param values what goes in, in its order, each with the code of its value
	 */
	private MethodNode initialised(MethodNode game, Map<ClassMembers.Insertion, MethodNode> values) throws AnalyzerException {
		MethodNode result = game == null ? new MethodNode(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null) : copy(game, game.access);
		List<AbstractInsnNode> code = Recipe.code(result);
		Map<Placement.Place, InsnList> places = new LinkedHashMap<>();
		int longest = 0;
		for (Map.Entry<ClassMembers.Insertion, MethodNode> value : values.entrySet()) {
			ClassMembers.Insertion insertion = value.getKey();
			Placement.Place place = insertion.place();
			// One list for all that goes to the same spot, whatever put it there.
			InsnList list = places.computeIfAbsent(new Placement.Place(place.before(), place.atTarget(), true), key -> new InsnList());
			FieldNode field = members.fields.stream().filter(one -> one.name.equals(insertion.field())).findFirst().orElseThrow();
			boolean isStatic = (field.access & Opcodes.ACC_STATIC) != 0;
			if (!isStatic) list.add(new VarInsnNode(Opcodes.ALOAD, 0));
			longest = Math.max(longest, insertion.value().size());
			list.add(value.getValue().instructions);
			list.add(new FieldInsnNode(isStatic ? Opcodes.PUTSTATIC : Opcodes.PUTFIELD, target.name, field.name, field.desc));
		}
		if (game == null) {
			places.values().forEach(result.instructions::add);
			result.instructions.add(new InsnNode(Opcodes.RETURN));
			result.maxStack = ClassMembers.stack(longest);
			return result;
		}
		Set<Integer> read = new TreeSet<>();
		AbstractInsnNode last = null;
		for (InsnList list : places.values()) {
			for (AbstractInsnNode insn : list) {
				if (insn instanceof VarInsnNode var) read.add(var.var);
				last = insn;
			}
		}
		places.forEach((place, list) -> {
			if (place.atTarget()) result.instructions.insertBefore(code.get(place.before()), list);
			else if (place.before() > 0) result.instructions.insert(code.get(place.before() - 1), list);
			else result.instructions.insert(list);
		});
		result.maxStack += ClassMembers.stack(longest);
		ValueFrames.keep(target.name, result, read, last);
		return MethodRecipes.write(target.name, game, result);
	}

	private byte[] helper(String original) {
		ClassNode node = members.helper(original);
		String nestHost = target.nestHostClass != null ? target.nestHostClass : target.name;
		if (NestedClasses.isSwitchMap(node)) return SwitchMaps.only(node, helpers.get(original), members.switches.get(original), nestHost);
		ClassNode copy = new ClassNode();
		node.accept(copy);
		// It was made by a method of the platform's class, which isn't how the game's knows it.
		copy.outerClass = null;
		copy.outerMethod = null;
		copy.outerMethodDesc = null;
		copy.nestHostClass = nestHost;
		copy.nestMembers = null;
		copy.innerClasses.removeIf(inner -> helpers.containsKey(inner.name));
		helpers.keySet().forEach(other -> copy.innerClasses.add(new InnerClassNode(other, null, null, Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC)));
		return AddedClasses.write(copy, renames);
	}

	/**
	 * Proves that the file makes a class of the game that has every taken member and passes the verifier as a whole.
	 *
	 * @throws IllegalStateException if it doesn't
	 */
	static void prove(Platform platform, ClassMembers members, Written written) {
		String name = members.vanilla.name;
		ClassNode node = NestedClasses.node(platform.vanilla.get(name + ".class"), ClassReader.EXPAND_FRAMES);
		Map<String, String> refused = new ClassPatcher(node).apply(ClassRecipes.read(written.recipes()), method -> true);
		if (!refused.isEmpty()) throw new IllegalStateException("The recipes for the members of " + name + " don't apply: " + refused);
		Set<String> there = node.methods.stream().map(method -> method.name + method.desc).collect(Collectors.toSet());
		List<String> missing = new ArrayList<>();
		members.methods.forEach(method -> missing.add(method.name + method.desc));
		members.constructors.keySet().forEach(method -> missing.add(method.name + method.desc));
		missing.removeAll(there);
		if (!missing.isEmpty()) throw new IllegalStateException("The recipes for " + name + " don't bring " + missing);
		Verification verification = platform.verification(platform.onServer(name), path -> written.helpers().get(path));
		// The class has the platform's interfaces at runtime, and may call what one of them brings as its own.
		node.interfaces = platform.interfaces(node);
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		Set<String> errors = verification.errors(writer.toByteArray());
		errors.removeAll(verification.errors(platform.vanilla.get(name + ".class")));
		if (!errors.isEmpty()) throw new IllegalStateException(name + " with its members doesn't verify: " + errors.iterator().next());
	}
}
