/*
 * Copyright (c) Forge Development LLC and contributors
 * Adapted from CommandTreeCleaner in Forge (LGPL-2.1-only), and here under the GPL-3.0 as NOTICE says.
 */
package io.github.cmdralph.fabricatedfml.forge.network;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;

/**
 * A copy of a command tree with only the arguments whose types pass. Forge's own class for this can't be reached from
 * outside its package.
 */
final class CommandTrees {
	private CommandTrees() {
	}

	static <S> RootCommandNode<S> withArguments(RootCommandNode<S> root, Predicate<ArgumentType<?>> types) {
		Predicate<CommandNode<S>> kept = node -> !(node instanceof ArgumentCommandNode<S, ?> argument) || types.test(argument.getType());
		return (RootCommandNode<S>) copy(root, kept, new HashMap<>());
	}

	private static <S> CommandNode<S> copy(CommandNode<S> node, Predicate<CommandNode<S>> kept, Map<CommandNode<S>, CommandNode<S>> copies) {
		CommandNode<S> existing = copies.get(node);
		if (existing != null) return existing;
		CommandNode<S> result;
		if (node instanceof RootCommandNode<S>) {
			result = new RootCommandNode<>();
		} else {
			ArgumentBuilder<S, ?> builder = node.createBuilder();
			if (node.getRedirect() != null) {
				if (kept.test(node.getRedirect())) {
					builder.forward(copy(node.getRedirect(), kept, copies), node.getRedirectModifier(), node.isFork());
				} else {
					builder.redirect(null);
				}
			}
			result = builder.build();
		}
		copies.put(node, result);
		for (CommandNode<S> child : node.getChildren()) {
			if (kept.test(child)) result.addChild(copy(child, kept, copies));
		}
		return result;
	}
}
