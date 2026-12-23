package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.neoforged.neoforge.common.tooltip.ItemTooltipHandler;
import net.neoforged.neoforge.common.tooltip.TooltipAppender;
import org.jspecify.annotations.Nullable;

/**
 * The tooltip appenders that stand among NeoForge's appenders for the game's component lines, each with the number of
 * those lines it comes after. The game writes its component lines itself, so only these are written between them.
 */
public final class ModTooltipAppenders {
	private record Placed(TooltipAppender appender, int after) { }

	private static final Map<DataComponentType<?>, Integer> LINES = new IdentityHashMap<>();
	private static Placed[] placed = new Placed[0];

	private ModTooltipAppenders() { }

	/** Takes what NeoForge ordered, once, leaving out the appenders in {@code games}. */
	public static void collect(List<TooltipAppender> ordered, Collection<TooltipAppender> games) {
		Map<TooltipAppender, Boolean> game = new IdentityHashMap<>();
		games.forEach(appender -> game.put(appender, true));
		List<Placed> others = new ArrayList<>();
		int after = 0;

		for (TooltipAppender appender : ordered) {
			if (game.containsKey(appender)) {
				after++;
			} else {
				others.add(new Placed(appender, after));
			}
		}

		for (DataComponentType<?> type : ItemTooltipHandler.getVanillaAppenderOrder()) {
			LINES.put(type, LINES.size());
		}

		placed = others.toArray(Placed[]::new);
	}

	/** How many of the game's component lines come before this one's, or -1 for a component without one. */
	public static int lineOf(DataComponentType<?> type) {
		Integer line = LINES.get(type);
		return line == null ? -1 : line;
	}

	/** Writes what is left, from {@code next} on, that comes before line {@code line}; returns where it stopped. */
	public static int write(int next, int line, ItemStack stack, Item.TooltipContext context, TooltipDisplay display,
			@Nullable Player player, TooltipFlag flag, Consumer<Component> builder) {
		while (next < placed.length && placed[next].after() <= line) {
			placed[next++].appender().append(stack, context, display, player, flag, builder);
		}

		return next;
	}
}
