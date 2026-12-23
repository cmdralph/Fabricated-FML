package io.github.cmdralph.fabricatedfml.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Finds vanilla code inside a method the platform added: a vanilla method renamed, moved or split. Such a method is
 * Mojang's code however the patch writes it, so it is never taken.
 */
public final class CopiedCode {
	/** The longest run of instructions two methods may share by chance. */
	public static final int LIMIT = 12;

	private final Map<String, List<String>> vanilla = new LinkedHashMap<>();

	/** @param classes a vanilla class and those nested in the same source file */
	public CopiedCode(List<ClassNode> classes) {
		for (ClassNode node : classes) {
			for (MethodNode method : node.methods) {
				// A lambda's code is read where the lambda is made.
				if ((method.access & Opcodes.ACC_SYNTHETIC) != 0) continue;
				List<String> code = CanonicalCode.withoutLocals(node, method);
				if (code.size() > LIMIT) vanilla.put(node.name.substring(node.name.lastIndexOf('/') + 1) + "." + method.name + method.desc, code);
			}
		}
	}

	/** The vanilla method a method shares more than {@link #LIMIT} instructions in a row with, and how many; else null. */
	public String find(ClassNode owner, MethodNode method) {
		return find(CanonicalCode.withoutLocals(owner, method));
	}

	/** The same for tokens of {@link CanonicalCode}. */
	public String find(List<String> code) {
		if (code.size() <= LIMIT) return null;
		for (Map.Entry<String, List<String>> other : vanilla.entrySet()) {
			int run = longestRun(code, other.getValue());
			if (run > LIMIT) return run + " instructions in a row are those of " + other.getKey();
		}
		return null;
	}

	static int longestRun(List<String> first, List<String> second) {
		int[] runs = new int[second.size() + 1];
		int longest = 0;
		for (String token : first) {
			for (int i = second.size(); i > 0; i--) {
				runs[i] = token.equals(second.get(i - 1)) ? runs[i - 1] + 1 : 0;
				longest = Math.max(longest, runs[i]);
			}
		}
		return longest;
	}
}
