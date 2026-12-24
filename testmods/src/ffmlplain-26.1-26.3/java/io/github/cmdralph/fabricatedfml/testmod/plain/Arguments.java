package io.github.cmdralph.fabricatedfml.testmod.plain;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.synchronization.ArgumentTypeInfos;
import net.minecraft.commands.synchronization.SingletonArgumentInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** A command with an argument type of the mod's, which a client without it couldn't read in the commands it is sent. */
@EventBusSubscriber(modid = Plain.ID)
public final class Arguments {
	private Arguments() {
	}

	private static final class Word implements ArgumentType<String> {
		@Override
		public String parse(StringReader reader) {
			return reader.readUnquotedString();
		}
	}

	@SubscribeEvent
	public static void register(RegisterEvent event) {
		event.register(Registries.COMMAND_ARGUMENT_TYPE, Identifier.fromNamespaceAndPath(Plain.ID, "word"),
				() -> ArgumentTypeInfos.registerByClass(Word.class, SingletonArgumentInfo.contextFree(Word::new)));
	}

	@SubscribeEvent
	public static void commands(RegisterCommandsEvent event) {
		event.getDispatcher().register(Commands.literal(Plain.ID).then(Commands.argument("word", new Word()).executes(command -> 1)));
	}
}
