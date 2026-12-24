package io.github.cmdralph.fabricatedfml.core.forge;

import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/** One of the changes that Forge makes to a class as it loads it, made ahead of time. */
interface ClassPass {
	/** Whether Forge offers a class of that internal name to this change: each of its plugins leaves some packages alone. */
	boolean handles(String name, Side side);

	/**
	 * @param supertypes of the classes that the code names, the superclass first
	 * @return whether the class was changed
	 */
	boolean apply(ClassNode type, Side side, Names.Supertypes supertypes) throws RefusedClassException, WrongSideException;
}
