package net.minecraftforge.eventbus;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraftforge.eventbus.internal.Cache;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

/**
 * The listener factory of the buses that FML and Forge build. ModLauncher's makes a listener's class as part of the game's,
 * which needs a launch plugin, and the plain factory's classes can't reach a mod's class that isn't public. This one
 * defines them in the listener's own package.
 */
public class ModLauncherFactory extends ClassLoaderFactory {
	/** By this name the bus clears what a factory holds. */
	private static final Cache<Method, Class<?>> PENDING = Cache.create();
	private static final AtomicInteger MADE = new AtomicInteger();

	@Override
	protected Class<?> createWrapper(Method callback) {
		return PENDING.computeIfAbsent(callback, ModLauncherFactory::define);
	}

	private static Class<?> define(Method callback) {
		Class<?> listener = callback.getDeclaringClass();
		ClassNode node = new ClassNode();
		transformNode(listener.getName() + "$$Listener" + MADE.incrementAndGet(), callback, node);
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		node.accept(writer);
		try {
			return MethodHandles.privateLookupIn(listener, MethodHandles.lookup()).defineClass(writer.toByteArray());
		} catch (IllegalAccessException e) {
			throw new IllegalStateException("No listener can be made for " + callback, e);
		}
	}
}
