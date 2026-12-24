package io.github.cmdralph.fabricatedfml.testmod.plain;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.Commands;
import net.minecraft.commands.synchronization.ArgumentTypeInfo;
import net.minecraft.commands.synchronization.ArgumentTypeInfos;
import net.minecraft.commands.synchronization.SingletonArgumentInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryBuilder;
import org.slf4j.Logger;

/**
 * A mod that adds nothing a client needs: a client without Forge has to get into a server that has it, although it has a
 * registry of its own with a tag, an argument type for a command and a potion, and sends a joining player things of
 * Forge's that such a client can't read.
 */
@Mod(Plain.ID)
public final class Plain {
	static final String ID = "ffmlplain";
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final String VERSION = "1";
	/** Lets in a client that has no such channel, or is not Forge's at all. */
	private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(id("hello"), () -> VERSION,
			NetworkRegistry.acceptMissingOr(VERSION), NetworkRegistry.acceptMissingOr(VERSION));

	private record Note(int pitch) {
	}

	private record Hello(String words) {
	}

	public Plain(FMLJavaModLoadingContext context) {
		DeferredRegister<Note> notes = DeferredRegister.create(id("note"), ID);
		// Not synced, as the server alone has a use for it.
		notes.makeRegistry(() -> new RegistryBuilder<Note>().disableSync().hasTags());
		notes.register("low", () -> new Note(0));
		notes.register(context.getModEventBus());
		DeferredRegister<ArgumentTypeInfo<?, ?>> arguments = DeferredRegister.create(ForgeRegistries.COMMAND_ARGUMENT_TYPES, ID);
		arguments.register("word", () -> ArgumentTypeInfos.registerByClass(Word.class, SingletonArgumentInfo.contextFree(Word::new)));
		arguments.register(context.getModEventBus());
		DeferredRegister<Potion> potions = DeferredRegister.create(ForgeRegistries.POTIONS, ID);
		potions.register("tonic", () -> new Potion());
		potions.register(context.getModEventBus());
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RegisterCommandsEvent.class,
				event -> event.getDispatcher().register(Commands.literal(ID).then(Commands.argument("word", new Word()).executes(command -> 1))));
		CHANNEL.registerMessage(0, Hello.class, (hello, buffer) -> buffer.writeUtf(hello.words()),
				buffer -> new Hello(buffer.readUtf()), (hello, network) -> network.get().setPacketHandled(true));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.PlayerLoggedInEvent.class, Plain::joined);
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.PlayerTickEvent.class, Plain::ticked);
	}

	private static void joined(PlayerEvent.PlayerLoggedInEvent event) {
		if (!(event.getEntity() instanceof ServerPlayer player)) {
			return;
		}
		// Held, it gives the player an attribute of Forge's, which the server then tells the client about.
		ItemStack stick = new ItemStack(Items.STICK);
		stick.addAttributeModifier(ForgeMod.SWIM_SPEED.get(),
				new AttributeModifier("ffmlplain swim", 1, AttributeModifier.Operation.ADDITION), EquipmentSlot.MAINHAND);
		player.getInventory().add(stick);
		CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Hello("hello"));
		LOGGER.info("ffmlplain sent a joining player what only a Forge client can read");
	}

	/** A client that couldn't read something is gone by now, and one that could shows this line in its log. */
	private static void ticked(TickEvent.PlayerTickEvent event) {
		if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player && player.tickCount == 60) {
			player.sendSystemMessage(Component.literal("ffmlplain sent everything"));
		}
	}

	/** An argument type that a client without the mod couldn't read in the commands it is sent. */
	private static final class Word implements ArgumentType<String> {
		@Override
		public String parse(StringReader reader) {
			return reader.readUnquotedString();
		}
	}

	private static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(ID, path);
	}
}
