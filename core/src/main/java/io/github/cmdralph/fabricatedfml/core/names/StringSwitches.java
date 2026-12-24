package io.github.cmdralph.fabricatedfml.core.names;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;

import io.github.cmdralph.fabricatedfml.core.Fence;

/**
 * Javac and Kotlin compile a switch over strings to a switch over their hashes, whose cases each ask {@code equals}. A case's
 * string that is renamed has another hash, which has to lead to the case as well. The old one stays and matches nothing.
 * No jump gets a new target, so the frames stay right.
 */
final class StringSwitches {
	private StringSwitches() {
	}

	/**
	 * Adds the hashes of the renamed strings to the method's switches; the strings themselves are renamed with the rest.
	 *
	 * @param renamed what a string of the method will say
	 * @return false where a renamed string may be a case that can't be reached
	 */
	static boolean rekey(MethodNode method, UnaryOperator<String> renamed) {
		boolean isWhole = true;
		boolean isOdd = false;
		for (AbstractInsnNode instruction : method.instructions.toArray()) {
			if (!isHashSwitch(instruction)) continue;
			Map<Integer, LabelNode> cases = new TreeMap<>();
			LabelNode otherwise = read(instruction, cases);
			Map<LabelNode, List<Integer>> blocks = new LinkedHashMap<>();
			cases.forEach((hash, label) -> blocks.computeIfAbsent(label, block -> new ArrayList<>()).add(hash));
			Map<Integer, LabelNode> added = new HashMap<>();
			for (Map.Entry<LabelNode, List<Integer>> block : blocks.entrySet()) {
				Fence.check();
				List<Integer> unread = new ArrayList<>(block.getValue());
				// A case's code goes on until another one starts.
				for (AbstractInsnNode next = block.getKey().getNext(); next != null && next != otherwise && !blocks.containsKey(next); next = next.getNext()) {
					if (!(next instanceof LdcInsnNode ldc) || !(ldc.cst instanceof String text) || !isEquals(next.getNext())) continue;
					if (!block.getValue().contains(text.hashCode())) continue;
					unread.remove(Integer.valueOf(text.hashCode()));
					String now = renamed.apply(text);
					if (now.equals(text)) continue;
					int hash = now.hashCode();
					LabelNode taken = cases.containsKey(hash) ? cases.get(hash) : added.putIfAbsent(hash, block.getKey());
					if (taken != null && taken != block.getKey()) isWhole = false;
				}
				isOdd |= !unread.isEmpty();
			}
			if (added.isEmpty()) continue;
			cases.putAll(added);
			LookupSwitchInsnNode wider = new LookupSwitchInsnNode(otherwise, new int[0], new LabelNode[0]);
			wider.keys.addAll(cases.keySet());
			wider.labels.addAll(cases.values());
			method.instructions.set(instruction, wider);
		}
		return isWhole && !(isOdd && renamesAny(method, renamed));
	}

	/** Whether this switches over what {@code String.hashCode} has just answered. */
	private static boolean isHashSwitch(AbstractInsnNode instruction) {
		if (!(instruction instanceof LookupSwitchInsnNode) && !(instruction instanceof TableSwitchInsnNode)) return false;
		AbstractInsnNode before = instruction.getPrevious();
		while (before != null && before.getOpcode() < 0) before = before.getPrevious();
		return before instanceof MethodInsnNode call && call.owner.equals("java/lang/String") && call.name.equals("hashCode") && call.desc.equals("()I");
	}

	/** Puts the switch's cases into {@code cases}, and returns where it goes otherwise. */
	private static LabelNode read(AbstractInsnNode instruction, Map<Integer, LabelNode> cases) {
		if (instruction instanceof LookupSwitchInsnNode lookup) {
			for (int i = 0; i < lookup.keys.size(); i++) cases.put(lookup.keys.get(i), lookup.labels.get(i));
			return lookup.dflt;
		}
		TableSwitchInsnNode table = (TableSwitchInsnNode) instruction;
		for (int i = 0; i < table.labels.size(); i++) {
			// A table also lists the numbers between its cases.
			if (table.labels.get(i) != table.dflt) cases.put(table.min + i, table.labels.get(i));
		}
		return table.dflt;
	}

	private static boolean isEquals(AbstractInsnNode instruction) {
		return instruction != null && instruction.getOpcode() == Opcodes.INVOKEVIRTUAL && instruction instanceof MethodInsnNode call
				&& call.name.equals("equals") && call.desc.equals("(Ljava/lang/Object;)Z");
	}

	private static boolean renamesAny(MethodNode method, UnaryOperator<String> renamed) {
		for (AbstractInsnNode instruction : method.instructions) {
			if (instruction instanceof LdcInsnNode ldc && ldc.cst instanceof String text && !renamed.apply(text).equals(text)) return true;
		}
		return false;
	}
}
