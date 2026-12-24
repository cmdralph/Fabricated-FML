package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.MCRegisterPacketHandler;
import net.minecraftforge.network.NetworkEvent;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Forge keeps the channels that the other side says it hears in the set that it sends as those this side hears. A client on
 * a Fabric server would name the server's own channels back to it, and the server's mods would send it what they send only
 * to those who hear them. What was heard is kept apart here, added to and taken from as Fabric does, and the other set is
 * left to what is sent. It is changed in place, as a client may send any number of names: a copy for each packet would cost
 * more with every packet.
 */
@Mixin(value = MCRegisterPacketHandler.ChannelList.class, remap = false)
abstract class ChannelListMixin {
	@Shadow
	private Set<ResourceLocation> remoteLocations;

	@Unique
	private final Set<ResourceLocation> ffml$heard = ConcurrentHashMap.newKeySet();

	/** Forge adds the packet's names to the names of before and tells its channels of all: here of the packet's alone. */
	@WrapOperation(method = "updateFrom", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 0,
			target = "Lnet/minecraftforge/network/MCRegisterPacketHandler$ChannelList;locations:Ljava/util/Set;"))
	private Set<ResourceLocation> ffml$heardBefore(MCRegisterPacketHandler.ChannelList list,
			Operation<Set<ResourceLocation>> sent) {
		return new HashSet<>();
	}

	@WrapOperation(method = "updateFrom", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
			target = "Lnet/minecraftforge/network/MCRegisterPacketHandler$ChannelList;locations:Ljava/util/Set;"))
	private void ffml$heardNow(MCRegisterPacketHandler.ChannelList list, Set<ResourceLocation> named, Operation<Void> sent,
			@Local(argsOnly = true) NetworkEvent.RegistrationChangeType change,
			@Share("named") LocalRef<Set<ResourceLocation>> packet) {
		if (change == NetworkEvent.RegistrationChangeType.REGISTER) ffml$heard.addAll(named);
		// Not removeAll, which goes through all that was heard.
		else named.forEach(ffml$heard::remove);
		packet.set(named);
	}

	/** What Forge's mods read: a view of the set, not the copy that Forge makes. */
	@WrapOperation(method = "updateFrom", at = @At(value = "INVOKE", target = "Ljava/util/Set;copyOf(Ljava/util/Collection;)Ljava/util/Set;"))
	private Set<ResourceLocation> ffml$view(Collection<ResourceLocation> sent, Operation<Set<ResourceLocation>> copy) {
		return Collections.unmodifiableSet(ffml$heard);
	}

	@WrapOperation(method = "updateFrom", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 2,
			target = "Lnet/minecraftforge/network/MCRegisterPacketHandler$ChannelList;locations:Ljava/util/Set;"))
	private Set<ResourceLocation> ffml$named(MCRegisterPacketHandler.ChannelList list, Operation<Set<ResourceLocation>> sent,
			@Share("named") LocalRef<Set<ResourceLocation>> packet) {
		return packet.get();
	}

	/** Fabric writes no NUL after the last name, without which Forge drops it. */
	@ModifyVariable(method = "bytesToResLocation", at = @At("HEAD"), argsOnly = true)
	private byte[] ffml$lastName(byte[] all) {
		return all.length == 0 || all[all.length - 1] == 0 ? all : Arrays.copyOf(all, all.length + 1);
	}
}
