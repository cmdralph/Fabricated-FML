package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.invoke.MethodHandles;
import net.minecraft.client.resources.model.BakedModel;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Subclasses of Fabric API's wrapper, as a Fabric mod's are: written here, as the mod is not built against Fabric API. One
 * says of itself what the model inside says, one that it is drawn through Fabric's renderer.
 */
final class Wrappers {
	private static final String WRAPPER = "net/fabricmc/fabric/api/renderer/v1/model/ForwardingBakedModel";

	private static final Class<?> AS_IT_IS = define("$AsItIs", false);
	private static final Class<?> DRAWN = define("$Drawn", true);

	private Wrappers() {
	}

	static BakedModel wrap(BakedModel model, boolean drawn) {
		try {
			return (BakedModel) (drawn ? DRAWN : AS_IT_IS).getConstructor(BakedModel.class).newInstance(model);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Class<?> define(String suffix, boolean drawn) {
		String name = Type.getInternalName(Wrappers.class) + suffix;
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, WRAPPER, null);
		MethodVisitor made = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>",
				Type.getMethodDescriptor(Type.VOID_TYPE, Type.getType(BakedModel.class)), null, null);
		made.visitCode();
		made.visitVarInsn(Opcodes.ALOAD, 0);
		made.visitMethodInsn(Opcodes.INVOKESPECIAL, WRAPPER, "<init>", "()V", false);
		made.visitVarInsn(Opcodes.ALOAD, 0);
		made.visitVarInsn(Opcodes.ALOAD, 1);
		made.visitFieldInsn(Opcodes.PUTFIELD, name, "wrapped", Type.getDescriptor(BakedModel.class));
		made.visitInsn(Opcodes.RETURN);
		made.visitMaxs(0, 0);
		made.visitEnd();
		if (drawn) {
			MethodVisitor adapter = writer.visitMethod(Opcodes.ACC_PUBLIC, "isVanillaAdapter", "()Z", null, null);
			adapter.visitCode();
			adapter.visitInsn(Opcodes.ICONST_0);
			adapter.visitInsn(Opcodes.IRETURN);
			adapter.visitMaxs(0, 0);
			adapter.visitEnd();
		}
		writer.visitEnd();
		try {
			return MethodHandles.lookup().defineClass(writer.toByteArray());
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}
}
