package io.github.cmdralph.fabricatedfml.core.forge;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Makes the methods that {@code @SubscribeEvent} marks public, and their classes: EventBus finds them by reflection and
 * calls them from classes of its own. Ported from EventBus's {@code EventAccessTransformer} (see NOTICE).
 */
final class SubscriberAccess implements ClassPass {
	private static final String SUBSCRIBE = "Lnet/minecraftforge/eventbus/api/SubscribeEvent;";

	@Override
	public boolean handles(String name, Side side) {
		return EventClasses.isOfTheBus(name);
	}

	@Override
	public boolean apply(ClassNode type, Side side, Names.Supertypes supertypes) throws RefusedClassException {
		boolean changed = false;
		for (MethodNode method : type.methods) {
			if (method.visibleAnnotations == null || method.visibleAnnotations.stream().noneMatch(annotation -> annotation.desc.equals(SUBSCRIBE))) {
				continue;
			}
			if ((method.access & Opcodes.ACC_PRIVATE) != 0) {
				throw new RefusedClassException(
						"Illegal private member with @SubscribeEvent annotation: " + type.name.replace('/', '.') + "." + method.name);
			}
			int owner = opened(type.access);
			int own = opened(method.access);
			changed |= owner != type.access || own != method.access;
			type.access = owner;
			method.access = own;
		}
		return changed;
	}

	private static int opened(int access) {
		return access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC;
	}
}
