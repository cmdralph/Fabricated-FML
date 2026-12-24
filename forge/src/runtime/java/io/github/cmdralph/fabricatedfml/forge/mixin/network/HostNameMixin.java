package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.regex.Pattern;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge cuts the host name that a client sends at its first NUL, as its own mark follows one. What a proxy writes behind
 * the name, for a Fabric mod to read, has to stay: only the mark is taken out. Not required: the game keeps the whole name
 * where Forge's hook is left out.
 */
@Mixin(ClientIntentionPacket.class)
abstract class HostNameMixin {
	@Unique
	private static final Pattern FFML$MARK = Pattern.compile("\0FML\\d+\0");

	@WrapOperation(method = "<init>(Lnet/minecraft/network/FriendlyByteBuf;)V", require = 0, at = @At(value = "INVOKE",
			target = "Ljava/lang/String;split(Ljava/lang/String;)[Ljava/lang/String;", remap = false))
	private String[] ffml$onlyForgesMark(String name, String separator, Operation<String[]> split) {
		// Forge takes the first of these.
		return new String[] {FFML$MARK.matcher(name).replaceFirst("")};
	}
}
