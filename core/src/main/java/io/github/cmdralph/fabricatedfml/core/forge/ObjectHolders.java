package io.github.cmdralph.fabricatedfml.core.forge;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Takes {@code final} from the fields that {@code @ObjectHolder} marks, which Forge writes to once the registries are filled.
 * Ported from Forge's {@code ObjectHolderDefinalize} (see NOTICE); what that does to six classes of the game, whole, belongs
 * to the changes to the game.
 */
final class ObjectHolders implements ClassPass {
	private static final String HOLDER = "Lnet/minecraftforge/registries/ObjectHolder;";
	private static final String FORGE = "net/minecraftforge/";
	private static final int CONSTANT = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;

	@Override
	public boolean handles(String name, Side side) {
		// Of Forge's own classes only its tests and one recipe have holders.
		if (name.startsWith(FORGE)) return name.substring(FORGE.length()).contains("debug") || name.equals(FORGE + "common/crafting/ConditionalRecipe");
		return !name.startsWith("net/minecraft/") && !name.startsWith("com/mojang/");
	}

	@Override
	public boolean apply(ClassNode type, Side side, Names.Supertypes supertypes) {
		boolean changed = false;
		for (FieldNode field : type.fields) {
			if ((field.access & CONSTANT) != CONSTANT || !field.desc.startsWith("L") || field.visibleAnnotations == null
					|| field.visibleAnnotations.stream().noneMatch(annotation -> annotation.desc.equals(HOLDER))) {
				continue;
			}
			// Synthetic is how Forge tells these from other fields when the game runs.
			field.access = field.access & ~Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC;
			changed = true;
		}
		return changed;
	}
}
