package io.github.cmdralph.fabricatedfml.core.forge;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Makes the changes that Forge's launch plugins and EventBus make to classes while they load, on the bytes of a jar:
 * Fabric Loader has nothing that would make them later. Safe to use from several threads. One for each jar, as it keeps what
 * that jar's classes depend on.
 */
public final class ForgePasses {
	/** In the order of Forge's plugins, so that a private listener is refused even where its method would be taken out. */
	private static final List<ClassPass> PASSES = List.of(new EventClasses(), new SubscriberAccess(), new ObjectHolders(),
			new EnumFactories(), new CapabilityTokens(), new DistCleaner());

	private final Side side;
	private final Names.Supertypes supertypes;
	private final Set<String> asked = ConcurrentHashMap.newKeySet();

	/**
	 * @param supertypes knows the classes of the jar, of the other mods, of Forge and of EventBus, by the names that the jar
	 *                   uses, and gives the superclass first
	 */
	public ForgePasses(Side side, Names.Supertypes supertypes) {
		this.side = side;
		this.supertypes = name -> {
			asked.add(name);
			return supertypes.of(name);
		};
	}

	/**
	 * The classes whose superclasses were asked for so far, in order, by the names that the jar uses; those that nobody knows
	 * among them. What was made of a class depends on them: a copy of the jar has to be written again when one of those that
	 * aren't the jar's own changes, appears or goes.
	 */
	public Set<String> asked() {
		return new TreeSet<>(asked);
	}

	/** The class as Forge would define it, or {@code data} itself when Forge leaves it as it is. */
	public byte[] apply(byte[] data) throws RefusedClassException, WrongSideException {
		// Read under the limits that hold for every class of a jar.
		ClassNode type = ((ClassBytesSource) name -> data).readNode("", 0);
		if (type == null) throw new RefusedClassException("A class is too large or broken to be read");
		if (!apply(type)) return data;
		try {
			// Frames that are there stay right, and what adds jumps writes its own.
			ClassWriter writer = new ClassWriter(0);
			type.accept(writer);
			return writer.toByteArray();
		} catch (RuntimeException | StackOverflowError e) {
			throw broken(type, e);
		}
	}

	/**
	 * {@link #apply(byte[])} for a class that is parsed already, such as one of the game's that a mixin plugin is given.
	 * After an exception the tree is partly changed and of no use.
	 *
	 * @return whether the class was changed
	 */
	public boolean apply(ClassNode type) throws RefusedClassException, WrongSideException {
		boolean changed = false;
		try {
			for (ClassPass pass : PASSES) {
				if (pass.handles(type.name, side)) changed |= pass.apply(type, side, supertypes);
			}
		} catch (RuntimeException | StackOverflowError e) {
			// Annotations and signatures that no compiler writes.
			throw broken(type, e);
		}
		return changed;
	}

	private static RefusedClassException broken(ClassNode type, Throwable cause) {
		return new RefusedClassException("The class " + type.name.replace('/', '.') + " can't be changed: " + cause.getMessage(), cause);
	}
}
