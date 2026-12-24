package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;

/** A command of the client, which the server doesn't have. */
final class CommandCheck {
	private static final String NAME = FfmlTest.ID + "client";
	private static final int NUMBER = 7;
	private static int given;

	private CommandCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RegisterClientCommandsEvent.class,
				event -> event.getDispatcher().register(Commands.literal(NAME)
						.then(Commands.argument("number", IntegerArgumentType.integer()).executes(context -> {
							given = IntegerArgumentType.getInteger(context, "number");
							return given;
						}))));
		ClientChecks.once("command", (minecraft, level) -> {
			given = 0;
			minecraft.player.connection.sendCommand(NAME + " " + NUMBER);
			return given == NUMBER ? null : "the mod's command got " + given + " instead of " + NUMBER;
		});
	}
}
