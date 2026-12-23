package net.neoforged.neoforge.network.filters;

import java.util.function.Predicate;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.tree.RootCommandNode;

/** In NeoForge's package for its cleaner of command trees, which isn't open outside it. */
public final class CommandTrees {
	private CommandTrees() {
	}

	/** A copy of the tree without the arguments whose type the predicate doesn't keep, and what hangs on them. */
	public static <S> RootCommandNode<S> keep(RootCommandNode<S> root, Predicate<ArgumentType<?>> types) {
		return CommandTreeCleaner.cleanArgumentTypes(root, types);
	}
}
