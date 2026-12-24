package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.BasicItemListing;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.village.VillagerTradesEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

/** A command a mod adds, and what it sells through a villager. */
final class EventsCheck {
	private static final int ANSWER = 42;

	private EventsCheck() {
	}

	static void register() {
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RegisterCommandsEvent.class,
				event -> event.getDispatcher().register(Commands.literal(FfmlTest.ID).executes(context -> ANSWER)));
		// A nitwit has nothing to sell unless a mod says so.
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VillagerTradesEvent.class, event -> {
			if (event.getType() == VillagerProfession.NITWIT) {
				event.getTrades().get(1).add(new BasicItemListing(1, new ItemStack(FfmlTest.TOKEN.get()), 1, 1));
			}
		});
	}

	static void check(ServerLevel level) {
		Checks.run("commands", level, () -> {
			var source = level.getServer().createCommandSourceStack().withSuppressedOutput();
			int answer = level.getServer().getCommands().performPrefixedCommand(source, FfmlTest.ID);
			return answer == ANSWER ? null : "the mod's command answered " + answer;
		});
		Checks.run("trades", level, () -> trades(level));
	}

	private static @Nullable String trades(ServerLevel level) {
		Villager villager = new Villager(EntityType.VILLAGER, level);
		villager.setVillagerData(villager.getVillagerData().setProfession(VillagerProfession.NITWIT));
		var offers = villager.getOffers();
		return offers.size() == 1 && offers.get(0).getResult().is(FfmlTest.TOKEN.get()) ? null
				: "a nitwit has " + offers.size() + " offers instead of the mod's one";
	}
}
