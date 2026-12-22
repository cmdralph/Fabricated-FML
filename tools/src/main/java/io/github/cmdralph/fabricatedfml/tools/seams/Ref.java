package io.github.cmdralph.fabricatedfml.tools.seams;

/**
 * A use of a method or a field by an instruction or a method handle.
 *
 * @param opcode the instruction's, or the one a handle stands for
 * @param desc   the method's or the field's descriptor
 */
record Ref(int opcode, String owner, String name, String desc) implements Comparable<Ref> {
	boolean isMethod() {
		return desc.startsWith("(");
	}

	boolean isConstructor() {
		return name.equals("<init>");
	}

	/** As seams name a hook: {@code owner.name(args)ret}, or {@code owner.name:desc} for a field. */
	@Override
	public String toString() {
		return owner + "." + name + (isMethod() ? desc : ":" + desc);
	}

	@Override
	public int compareTo(Ref other) {
		int order = toString().compareTo(other.toString());
		return order != 0 ? order : Integer.compare(opcode, other.opcode);
	}
}
