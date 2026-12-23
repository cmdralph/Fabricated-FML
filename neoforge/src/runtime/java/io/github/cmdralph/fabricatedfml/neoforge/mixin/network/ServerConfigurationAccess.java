package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerConfigurationPacketListenerImpl.class)
public interface ServerConfigurationAccess {
	@Accessor("currentTask")
	ConfigurationTask ffml$currentTask();
}
