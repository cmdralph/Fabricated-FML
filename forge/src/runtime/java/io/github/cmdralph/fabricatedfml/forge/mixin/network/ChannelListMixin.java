package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.MCRegisterPacketHandler;
import net.minecraftforge.network.NetworkEvent;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Forge keeps the channels that the other side says it hears in the set that it sends as those this side hears. A client on
 * a Fabric server would name the server's own channels back to it, and the server's mods would send it what they send only
 * to those who hear them. What was heard is kept apart here, added to and taken from as Fabric does, and the other set is
 * left to what is sent.
 */
@Mixin(value = MCRegisterPacketHandler.ChannelList.class, remap = false)
abstract class ChannelListMixin {
	@Shadow
	private Set<ResourceLocation> remoteLocations;

	/** Forge tells the mods of these channels and of the newly named ones, which it adds to this set. */
	@WrapOperation(method = "updateFrom", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 0,
			target = "Lnet/minecraftforge/network/MCRegisterPacketHandler$ChannelList;locations:Ljava/util/Set;"))
	private Set<ResourceLocation> ffml$heardBefore(MCRegisterPacketHandler.ChannelList list,
			Operation<Set<ResourceLocation>> sent) {
		return new HashSet<>(remoteLocations);
	}

	@WrapOperation(method = "updateFrom", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
			target = "Lnet/minecraftforge/network/MCRegisterPacketHandler$ChannelList;locations:Ljava/util/Set;"))
	private void ffml$heard(MCRegisterPacketHandler.ChannelList list, Set<ResourceLocation> named, Operation<Void> sent,
			@Local(argsOnly = true) NetworkEvent.RegistrationChangeType change) {
		Set<ResourceLocation> heard = new HashSet<>(remoteLocations);
		if (change == NetworkEvent.RegistrationChangeType.REGISTER) heard.addAll(named);
		else heard.removeAll(named);
		remoteLocations = Set.copyOf(heard);
	}

	@WrapOperation(method = "updateFrom", at = {
			@At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 1,
					target = "Lnet/minecraftforge/network/MCRegisterPacketHandler$ChannelList;locations:Ljava/util/Set;"),
			@At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 2,
					target = "Lnet/minecraftforge/network/MCRegisterPacketHandler$ChannelList;locations:Ljava/util/Set;")})
	private Set<ResourceLocation> ffml$heardNow(MCRegisterPacketHandler.ChannelList list, Operation<Set<ResourceLocation>> sent) {
		return remoteLocations;
	}

	/** Fabric writes no NUL after the last name, without which Forge drops it. */
	@ModifyVariable(method = "bytesToResLocation", at = @At("HEAD"), argsOnly = true)
	private byte[] ffml$lastName(byte[] all) {
		return all.length == 0 || all[all.length - 1] == 0 ? all : Arrays.copyOf(all, all.length + 1);
	}
}
