package io.github.cmdralph.fabricatedfml.testmod.plain;

import com.mojang.brigadier.StringReader;
import com.mojang.serialization.MapCodec;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.StreamCodec;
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

	private static final class Word implements SerializableArgument.ContextFree<String> {
		private static final Word INSTANCE = new Word();
		private static final SerializableArgument.Type<Word> TYPE =
				new SerializableArgument.Type<>(MapCodec.unit(INSTANCE), StreamCodec.unit(INSTANCE));

		@Override
		public String parse(StringReader reader) {
			return reader.readUnquotedString();
		}

		@Override
		public SerializableArgument.Type<Word> type() {
			return TYPE;
		}
	}

	@SubscribeEvent
	public static void register(RegisterEvent event) {
		event.register(Registries.COMMAND_ARGUMENT_TYPE, Identifier.fromNamespaceAndPath(Plain.ID, "word"), () -> Word.TYPE);
	}

	@SubscribeEvent
	public static void commands(RegisterCommandsEvent event) {
		event.getDispatcher().register(Commands.literal(Plain.ID)
				.then(Commands.argument("word", Word.INSTANCE.toBrigadier()).executes(command -> 1)));
	}
}
