package io.github.cmdralph.fabricatedfml.neoforge;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

/**
 * Whether a class has its own version of a method that the game or NeoForge gives it, found out once for each class. Our
 * mixins ask this where NeoForge's code calls such a method and the game's, which stays, doesn't.
 */
public final class Overrides extends ClassValue<Boolean> {
	private final Class<?> given;
	private final String name;
	private final MethodType type;

	/** @param given the class or interface whose method is the one to have been replaced */
	public Overrides(Class<?> given, String name, MethodType type) {
		this.given = given;
		this.name = name;
		this.type = type;
	}

	@Override
	protected Boolean computeValue(Class<?> of) {
		try {
			// Only this method is looked for: listing all would load every type any of them names.
			MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(of, MethodHandles.lookup());
			// The handle itself names the class for a default method of an interface; the method it stands for doesn't.
			Method found = lookup.revealDirect(lookup.findVirtual(of, name, type)).reflectAs(Method.class, lookup);
			return found.getDeclaringClass() != given;
		} catch (NoSuchMethodException e) {
			return false;
		} catch (IllegalAccessException e) {
			throw new IllegalStateException("Couldn't look for " + name + " in " + of, e);
		}
	}
}
