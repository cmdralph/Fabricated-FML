package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.patch.ClassPatcher;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;

/** A small game with the recipes of a run applied, as the launcher applies them, to look at and to run. */
final class Applied extends ClassLoader {
	/** The class files the game would then have, by internal name. */
	private final Map<String, byte[]> classes = new TreeMap<>();

	Applied(AddedMembers.Result result, Fixtures game) {
		super(Applied.class.getClassLoader());
		game.patched().forEach((path, bytes) -> {
			if (path.startsWith("net/neoforged/")) classes.put(strip(path), bytes);
		});
		game.vanilla().forEach((path, bytes) -> classes.put(strip(path), bytes));
		classes.putAll(result.classes());
		result.recipes().forEach((name, file) -> {
			ClassNode node = NestedClasses.node(classes.get(name), ClassReader.EXPAND_FRAMES);
			assertEquals(Map.of(), new ClassPatcher(node).apply(ClassRecipes.read(file), method -> true), name);
			// What the shape table does for the classes nested in the game's.
			result.classes().forEach((other, bytes) -> {
				if (!name.equals(NestedClasses.node(bytes, ClassReader.SKIP_CODE).nestHostClass)) return;
				if (node.nestMembers == null) node.nestMembers = new ArrayList<>();
				node.nestMembers.add(other);
			});
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			classes.put(name, writer.toByteArray());
		});
		// And for the superclasses the platform changes.
		ClassShapes shapes = Shapes.of(game.vanilla(), Jars.classes(game.patched()), method -> false).table();
		shapes.superclasses().keySet().forEach(name -> {
			ClassNode node = NestedClasses.node(classes.get(name), ClassReader.EXPAND_FRAMES);
			shapes.apply(node);
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			classes.put(name, writer.toByteArray());
		});
	}

	private static String strip(String path) {
		return path.substring(0, path.length() - ".class".length());
	}

	ClassNode node(String name) {
		assertNotNull(classes.get(name), () -> name + " is not among " + classes.keySet());
		return NestedClasses.node(classes.get(name), 0);
	}

	@Override
	protected Class<?> findClass(String name) throws ClassNotFoundException {
		byte[] bytes = classes.get(name.replace('.', '/'));
		if (bytes == null) throw new ClassNotFoundException(name);
		return defineClass(name, bytes, 0, bytes.length);
	}

	/** @param name by internal name */
	Class<?> game(String name) {
		try {
			return Class.forName(name.replace('/', '.'), true, this);
		} catch (ClassNotFoundException e) {
			throw new AssertionError(e);
		}
	}

	/** A new object, from the constructor that takes as many arguments as given and accepts them. */
	Object make(String name, Object... arguments) {
		for (var constructor : game(name).getDeclaredConstructors()) {
			if (!fits(constructor.getParameterTypes(), arguments)) continue;
			try {
				constructor.setAccessible(true);
				return constructor.newInstance(arguments);
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		}
		throw new AssertionError(name + " has no constructor for " + List.of(arguments));
	}

	private static boolean fits(Class<?>[] parameters, Object[] arguments) {
		if (parameters.length != arguments.length) return false;
		for (int i = 0; i < parameters.length; i++) {
			Class<?> wanted = parameters[i].isPrimitive() ? java.lang.invoke.MethodType.methodType(parameters[i]).wrap().returnType() : parameters[i];
			if (!wanted.isInstance(arguments[i])) return false;
		}
		return true;
	}

	/** The value of a field of an object or, of a class, a static one. */
	static Object get(Object from, String name) {
		boolean isStatic = from instanceof Class;
		for (Class<?> type = isStatic ? (Class<?>) from : from.getClass(); type != null; type = type.getSuperclass()) {
			try {
				Field field = type.getDeclaredField(name);
				field.setAccessible(true);
				return field.get(isStatic ? null : from);
			} catch (NoSuchFieldException e) {
				// A class above may declare it.
			} catch (IllegalAccessException e) {
				throw new AssertionError(e);
			}
		}
		throw new AssertionError("No field " + name);
	}

	/** Calls the method of the name that takes these arguments. */
	static Object call(Object on, String name, Object... arguments) {
		for (Class<?> type = on instanceof Class<?> at ? at : on.getClass(); type != null; type = type.getSuperclass()) {
			for (var method : type.getDeclaredMethods()) {
				if (!method.getName().equals(name) || method.isBridge() || !fits(method.getParameterTypes(), arguments)) continue;
				try {
					method.setAccessible(true);
					return method.invoke(on instanceof Class ? null : on, arguments);
				} catch (IllegalAccessException | InvocationTargetException e) {
					throw new AssertionError(e);
				}
			}
		}
		throw new AssertionError("No method " + name);
	}
}
