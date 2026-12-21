package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * The event check: EntityJoinLevelEvent for an item entity of the mod's own item. A client is told an item entity's
 * stack only after the entity has joined, so there the entity waits for the next tick.
 */
public final class JoinCheck {
	private static final List<ItemEntity> UNKNOWN = new ArrayList<>(); // the client's thread only

	private JoinCheck() {
	}

	static void joined(EntityJoinLevelEvent event) {
		if (!(event.getEntity() instanceof ItemEntity item)) {
			return;
		}
		if (item.level() != event.getLevel()) {
			Checks.report("event", event.getLevel(), "the event names another level than the entity's");
		} else if (event.getLevel().isClientSide()) {
			UNKNOWN.add(item);
		} else {
			judge(item);
		}
	}

	public static void clientTick() {
		UNKNOWN.removeIf(item -> {
			if (item.getItem().isEmpty()) {
				return item.isRemoved();
			}
			judge(item);
			return true;
		});
	}

	private static void judge(ItemEntity item) {
		if (item.getItem().getItem() == FfmlTest.TOKEN.get()) {
			Checks.report("event", item.level(), null);
		}
	}
}
