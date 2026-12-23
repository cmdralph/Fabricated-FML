package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.Builders;
import io.github.cmdralph.fabricatedfml.testmod.Checks;
import io.github.cmdralph.fabricatedfml.testmod.LootCheck;
import io.github.cmdralph.fabricatedfml.testmod.Scenario;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
	@Shadow
	private int tickCount;

	@Unique
	private final Scenario ffmltest$scenario = new Scenario();

	@Unique
	private boolean ffmltest$checked;

	@Inject(method = "tickServer", at = @At("TAIL"))
	private void ffmltest$tick(BooleanSupplier haveTime, CallbackInfo info) {
		MinecraftServer server = (MinecraftServer) (Object) this;
		if (!ffmltest$checked) {
			ffmltest$checked = true;
			ServerLevel level = server.overworld();
			Checks.mixin(level, tickCount > 0 && tickCount == server.getTickCount() ? null
					: "the shadowed tick count is " + tickCount + ", the server says " + server.getTickCount());
			Checks.registry(level);
			Checks.access(level);
			Checks.added(level);
			Checks.members(level);
			Checks.enums(level);
			Builders.check(level);
			Checks.tags(level);
			LootCheck.check(level);
		}
		ffmltest$scenario.tick(server);
	}
}
