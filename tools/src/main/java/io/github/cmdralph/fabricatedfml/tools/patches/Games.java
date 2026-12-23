package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.Platform;

/**
 * Everything the generator reads.
 *
 * @param vanilla  the game before any change
 * @param neoforge the platform jar's files
 * @param shapes   the superclasses the platform changes and the classes it unseals, which happens after the recipes are cooked
 */
record Games(Platform platform, ClassIndex vanilla, Map<String, byte[]> neoforge, MemberList members, HookRules rules,
		ClassShapes shapes) {
	static Games of(Platform platform, Map<String, byte[]> neoforge, MemberList members, HookRules rules) {
		return new Games(platform, new ClassIndex(Jars.classes(platform.vanilla)), neoforge, members, rules, platform.shapes.table());
	}

	/** The same with other members. */
	Games with(MemberList other) {
		return new Games(platform, vanilla, neoforge, other, rules, shapes);
	}

	/**
	 * The methods of one of the game's classes that must get a hook: the ones that give added fields their values, and the
	 * constructors that call those of a changed superclass.
	 */
	Set<String> required(String type) {
		Set<String> required = new TreeSet<>(members.filling(type));
		required.addAll(platform.shapes.constructors().getOrDefault(type, List.of()));
		for (String key : rules.always()) {
			if (key.startsWith(type + "#")) required.add(key.substring(type.length() + 1));
		}
		return required;
	}

	/** The classes that have a method which has to have a hook. */
	Set<String> requiring() {
		Set<String> types = new TreeSet<>(members.filling().keySet());
		types.addAll(platform.shapes.constructors().keySet());
		for (String key : rules.always()) types.add(key.substring(0, key.indexOf('#')));
		return types;
	}

	static ClassNode node(byte[] bytes, int parsingOptions) {
		ClassNode node = new ClassNode();
		new ClassReader(bytes).accept(node, parsingOptions);
		return node;
	}
}
