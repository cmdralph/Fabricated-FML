package io.github.cmdralph.fabricatedfml.testmod.plain;

import java.util.List;

import com.mojang.logging.LogUtils;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlaceGhostRecipePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.fluids.crafting.display.FluidSlotDisplay;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;
import org.slf4j.Logger;

/**
 * A mod that adds nothing a client needs: a client without NeoForge has to get into a server that has it, although it
 * has a registry of its own with a tag and an argument type for a command ({@code Arguments}), and sends a joining player
 * things of NeoForge's that such a client can't read.
 */
@Mod(Plain.ID)
public final class Plain {
	static final String ID = "ffmlplain";
	private static final Logger LOGGER = LogUtils.getLogger();

	private record Note(int pitch) {
	}

	private static final ResourceKey<Registry<Note>> NOTES = ResourceKey.createRegistryKey(id("note"));

	public Plain(IEventBus bus) {
		Registry<Note> registry = new RegistryBuilder<>(NOTES).create();
		DeferredRegister<Note> notes = DeferredRegister.create(NOTES, ID);
		notes.register("low", () -> new Note(0));
		notes.register(bus);
		bus.addListener(NewRegistryEvent.class, event -> event.register(registry));
		NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, Plain::joined);
		NeoForge.EVENT_BUS.addListener(PlayerTickEvent.Post.class, Plain::ticked);
	}

	private static void joined(PlayerEvent.PlayerLoggedInEvent event) {
		// Typed more narrowly from 26.4 on, where a cast would be a warning.
		if (!(event.getEntity() instanceof ServerPlayer player)) return;
		// Held, it gives the player an attribute of NeoForge's, which the server then tells the client about.
		ItemStack stick = new ItemStack(Items.STICK);
		stick.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder().add(NeoForgeMod.SWIM_SPEED,
				new AttributeModifier(id("swim"), 1, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND).build());
		player.getInventory().add(stick);
		player.connection.send(new ClientboundPlaceGhostRecipePacket(player.containerMenu.containerId,
				new ShapelessCraftingRecipeDisplay(
						List.of(new FluidSlotDisplay(BuiltInRegistries.FLUID.wrapAsHolder(Fluids.WATER))),
						SlotDisplay.Empty.INSTANCE, SlotDisplay.Empty.INSTANCE)));
		LOGGER.info("ffmlplain sent a joining player what only a NeoForge client can read");
	}

	/** A client that couldn't read something is gone by now, and one that could shows this line in its log. */
	private static void ticked(PlayerTickEvent.Post event) {
		if (event.getEntity() instanceof ServerPlayer player && player.tickCount == 60) {
			player.sendSystemMessage(Component.literal("ffmlplain sent everything"));
		}
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ID, path);
	}
}
