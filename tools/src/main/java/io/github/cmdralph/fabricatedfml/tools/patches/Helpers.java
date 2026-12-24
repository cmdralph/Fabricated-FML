package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.tools.CopiedCode;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;
import io.github.cmdralph.fabricatedfml.tools.References;
import io.github.cmdralph.fabricatedfml.tools.SwitchMaps;

/**
 * The classes a compiler numbers, for one source file. The patched classes are given the names their code has in the game:
 * the anonymous and local classes the platform writes itself become helper classes under names of their own, and a switch
 * over an enum reads the game's table where that has the same cases, else a helper with the platform's.
 */
final class Helpers {
	static final String MARK = "$ffmlhook$";

	private final Games games;
	private final String outer;
	/** The platform's numbered classes the game lacks, to their names here. */
	private final Map<String, String> anonymous = new LinkedHashMap<>();
	/** The same for every switch table of the patched source file, used where the game's has other cases. */
	private final Map<String, String> tables = new LinkedHashMap<>();
	/** The platform's name of each helper. */
	private final Map<String, String> platformNames = new TreeMap<>();
	private final Map<String, ClassNode> gameTables = new TreeMap<>();
	private final Accessors accessors;

	/**
	 * @param patched the numbered classes of the patched source file
	 * @param vanilla the numbered classes of the game's
	 */
	Helpers(Games games, String outer, Collection<String> patched, Collection<String> vanilla) {
		this.games = games;
		this.outer = outer;
		accessors = new Accessors(games, outer);
		int number = 0;
		for (String name : new TreeSet<>(patched)) {
			boolean table = isTable(name);
			if (!table && games.platform().vanilla.containsKey(name + ".class")) continue;
			String helper = outer + MARK + ++number;
			(table ? tables : anonymous).put(name, helper);
			platformNames.put(helper, name);
		}
		for (String name : new TreeSet<>(vanilla)) {
			ClassNode node = Games.node(games.platform().vanilla.get(name + ".class"), 0);
			if (NestedClasses.isSwitchMap(node)) gameTables.put(name, node);
		}
	}

	/** The class with a switch's table that code under the game's names reads, or null for one there is none of. */
	ClassNode table(String name) {
		String helper = platformNames.get(name);
		byte[] bytes = helper != null ? games.platform().patched.get(helper + ".class") : games.platform().vanilla.get(name + ".class");
		return bytes == null ? null : Games.node(bytes, 0);
	}

	private boolean isTable(String name) {
		return NestedClasses.isSwitchMap(Games.node(games.platform().patched.get(name + ".class"), ClassReader.SKIP_CODE));
	}

	/** A class of the patched source file, with frames in full, under the names its code has in the game. */
	ClassNode normalised(String name) {
		ClassNode node = Games.node(games.platform().patched.get(name + ".class"), ClassReader.EXPAND_FRAMES);
		for (MethodNode method : node.methods) {
			accessors.apply(method);
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC && field.desc.equals("[I")
						&& tables.containsKey(field.owner)) {
					field.owner = table(field.owner, field.name);
				}
			}
		}
		if (anonymous.isEmpty()) return node;
		ClassNode renamed = new ClassNode();
		node.accept(new ClassRemapper(renamed, new SimpleRemapper(Opcodes.ASM9, anonymous)));
		return renamed;
	}

	/** The game's table with the same cases for a field, or the helper that stands for the platform's. */
	private String table(String platformTable, String field) {
		Set<String> cases = SwitchMaps.cases(Games.node(games.platform().patched.get(platformTable + ".class"), 0), field);
		for (Map.Entry<String, ClassNode> table : gameTables.entrySet()) {
			if (has(table.getValue(), field) && SwitchMaps.cases(table.getValue(), field).equals(cases)) return table.getKey();
		}
		return tables.get(platformTable);
	}

	private static boolean has(ClassNode table, String field) {
		for (FieldNode one : table.fields) {
			if (one.name.equals(field)) return true;
		}
		return false;
	}

	/** Puts the constructor of the superclass the game has into a constructor that calls the platform's. */
	static void gameSuperCalls(ClassNode platform, String gameSuper) {
		if (platform.superName == null || platform.superName.equals(gameSuper)) return;
		for (MethodNode method : platform.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodInsnNode call = io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes.superCall(method, platform.superName);
			if (call != null) call.owner = gameSuper;
		}
	}

	/** The helpers that code uses, and those they use, each with the fields read of it. */
	Map<String, Set<String>> used(List<MethodNode> code) {
		Map<String, Set<String>> used = new TreeMap<>();
		Deque<MethodNode> waiting = new ArrayDeque<>(code);
		while (!waiting.isEmpty()) {
			for (References.Reference reference : References.of(waiting.poll())) {
				String owner = reference.owner();
				if (!platformNames.containsKey(owner)) continue;
				boolean table = tables.containsValue(owner);
				if (!used.containsKey(owner)) {
					used.put(owner, new TreeSet<>());
					if (!table) waiting.addAll(anonymousClass(owner).methods);
				}
				if (table && reference.name() != null) used.get(owner).add(reference.name());
			}
		}
		return used;
	}

	boolean isTableHelper(String helper) {
		return tables.containsValue(helper);
	}

	/** The fields the platform's table of a helper has. */
	Set<String> tableFields(String helper) {
		Set<String> fields = new TreeSet<>();
		Games.node(games.platform().patched.get(platformNames.get(helper) + ".class"), ClassReader.SKIP_CODE).fields
				.forEach(field -> fields.add(field.name));
		return fields;
	}

	/** An anonymous or local class of the platform's as a helper: nested in the outermost class and nowhere else. */
	ClassNode anonymousClass(String helper) {
		ClassNode node = normalised(platformNames.get(helper));
		node.outerClass = null;
		node.outerMethod = null;
		node.outerMethodDesc = null;
		node.nestHostClass = outer;
		return node;
	}

	/** @param fields those of a table that are read */
	byte[] bytes(String helper, Set<String> fields) {
		if (isTableHelper(helper)) {
			return SwitchMaps.only(Games.node(games.platform().patched.get(platformNames.get(helper) + ".class"), 0), helper, fields, outer);
		}
		ClassWriter writer = new ClassWriter(0);
		anonymousClass(helper).accept(writer);
		return writer.toByteArray();
	}

	/** The run of the game's code in one of the helpers, or null: then it is the platform's own and can be copied. */
	String vanillaCode(Collection<String> helpers, CopiedCode copied) {
		List<String> ordered = new ArrayList<>(helpers);
		for (String helper : ordered) {
			if (isTableHelper(helper)) continue;
			ClassNode node = anonymousClass(helper);
			for (MethodNode method : node.methods) {
				String run = copied.find(node, method);
				if (run != null) return platformNames.get(helper) + "." + method.name + method.desc + ": " + run;
			}
		}
		return null;
	}
}
