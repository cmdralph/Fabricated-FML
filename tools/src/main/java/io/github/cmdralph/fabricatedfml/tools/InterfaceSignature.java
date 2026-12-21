package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;

/**
 * Turns the platform's way of writing an injected interface, Java source without spaces to speak of such as
 * {@code a/b/Tag<E, T>} or {@code java/lang/Comparable<ResourceKey<?>>}, into a class tweaker's: the name followed by type
 * arguments as a class signature writes them, {@code a/b/Tag<TE;TT;>}.
 */
final class InterfaceSignature {
	private final String text;
	private final String target;
	private final Set<String> variables;
	private final List<String> classes;
	private int at;

	private InterfaceSignature(String text, String target, Set<String> variables, List<String> classes) {
		this.text = text.replace(" extends ", "+").replace(" super ", "-").replace(" ", "");
		this.target = target;
		this.variables = variables;
		this.classes = classes;
	}

	/**
	 * @param target    the class the interface is added to
	 * @param signature that class's generic signature, or null
	 * @param classes   the game's classes, to find the ones an argument names without a package
	 * @throws IllegalArgumentException when an argument names a type that can't be told or a variable the target lacks
	 */
	static String of(String type, String target, String signature, List<String> classes) {
		Set<String> variables = new HashSet<>();
		if (signature != null) {
			new SignatureReader(signature).accept(new SignatureVisitor(org.objectweb.asm.Opcodes.ASM9) {
				@Override
				public void visitFormalTypeParameter(String name) {
					variables.add(name);
				}
			});
		}
		InterfaceSignature reader = new InterfaceSignature(type, target, variables, classes);
		String name = reader.name();
		String arguments = reader.arguments();
		if (reader.at != reader.text.length()) throw new IllegalArgumentException("unreadable type " + type);
		return name + arguments;
	}

	private String name() {
		int start = at;
		while (at < text.length() && "<>,[+-?".indexOf(text.charAt(at)) < 0) at++;
		return text.substring(start, at);
	}

	private String arguments() {
		if (at >= text.length() || text.charAt(at) != '<') return "";
		List<String> arguments = new ArrayList<>();
		do {
			at++;
			arguments.add(argument());
		} while (at < text.length() && text.charAt(at) == ',');
		if (at >= text.length() || text.charAt(at) != '>') throw new IllegalArgumentException("unreadable type " + text);
		at++;
		return "<" + String.join("", arguments) + ">";
	}

	private String argument() {
		String bound = "";
		if (text.startsWith("?", at)) {
			at++;
			if (!text.startsWith("+", at) && !text.startsWith("-", at)) return "*";
			bound = text.substring(at, ++at);
		}
		String name = name();
		String type;
		if (variables.contains(name)) {
			type = "T" + name + ";";
		} else {
			String found = resolve(name);
			type = "L" + found + arguments() + ";";
		}
		while (text.startsWith("[]", at)) {
			at += 2;
			type = "[" + type;
		}
		return bound + type;
	}

	/** The internal name a name in the source stands for: as written, the target, its package's, or the only one. */
	private String resolve(String name) {
		if (name.indexOf('/') >= 0) return name;
		if (name.indexOf('.') >= 0) return name.replace('.', '/');
		if (target.endsWith("/" + name) || target.endsWith("$" + name)) return target;
		String neighbour = target.substring(0, target.lastIndexOf('/') + 1) + name;
		if (classes.contains(neighbour)) return neighbour;
		List<String> named = classes.stream().filter(other -> other.endsWith("/" + name)).toList();
		if (named.size() == 1) return named.get(0);
		if (named.isEmpty() && ClassLoader.getSystemResource("java/lang/" + name + ".class") != null) return "java/lang/" + name;
		throw new IllegalArgumentException("no type " + name + " that " + target + " declares or the game has once");
	}
}
