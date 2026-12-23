package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** A command of the client, with a rule and an argument that no server could send. */
public final class CommandCheck {
	private static final int NUMBER = 7;
	private static int given;

	private CommandCheck() {
	}

	static void register() {
		NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, event -> event.getDispatcher().register(Commands.literal(FfmlTest.ID)
				.requires(source -> source.getEntity() != null)
				.then(Commands.argument("number", IntegerArgumentType.integer()).executes(context -> {
					given = IntegerArgumentType.getInteger(context, "number");
					return given;
				}))));
	}

	public static void check(Level level) {
		given = 0;
		Minecraft.getInstance().player.connection.sendCommand(FfmlTest.ID + " " + NUMBER);
		Checks.report("command", level, given == NUMBER ? null : "the mod's command got " + given + " instead of " + NUMBER);
	}
}
