package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import java.util.Queue;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.fml.ModLoader;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Asks NeoForge's mods for the tasks they have for the configuration phase. */
@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class ServerConfigurationMixin extends ServerCommonPacketListenerImpl {
	@Shadow
	@Final
	private Queue<ConfigurationTask> configurationTasks;

	private ServerConfigurationMixin(MinecraftServer server, net.minecraft.network.Connection connection, CommonListenerCookie cookie) {
		super(server, connection, cookie);
	}

	@Inject(method = "addOptionalTasks", at = @At("TAIL"))
	private void ffml$modTasks(CallbackInfo info) {
		configurationTasks.addAll(ModLoader
				.postEventWithReturn(new RegisterConfigurationTasksEvent((ServerConfigurationPacketListenerImpl) (Object) this))
				.getConfigurationTasks());
	}
}
