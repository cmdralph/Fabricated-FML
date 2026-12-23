package io.github.cmdralph.fabricatedfml.probe;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import org.jspecify.annotations.Nullable;

/** Which of NeoForge's item, fluid and energy capabilities a block, an item or an entity answers. */
final class Answers {
	private Answers() {
	}

	/** Each with the sides that answer, "none" for a question that names no side. */
	static List<String> block(ServerLevel level, BlockPos pos) {
		List<String> answers = new ArrayList<>();
		sided(answers, "energy", Capabilities.Energy.BLOCK, level, pos);
		sided(answers, "fluids", Capabilities.Fluid.BLOCK, level, pos);
		sided(answers, "items", Capabilities.Item.BLOCK, level, pos);
		return answers;
	}

	private static <T> void sided(List<String> answers, String name, BlockCapability<T, @Nullable Direction> capability,
			ServerLevel level, BlockPos pos) {
		List<String> sides = new ArrayList<>();
		if (capability.getCapability(level, pos, null, null, null) != null) {
			sides.add("none");
		}
		for (Direction side : Direction.values()) {
			if (capability.getCapability(level, pos, null, null, side) != null) {
				sides.add(side.getName());
			}
		}
		if (!sides.isEmpty()) {
			answers.add(name + ":" + String.join(",", sides));
		}
	}

	static List<String> entity(Entity entity) {
		List<String> answers = new ArrayList<>();
		add(answers, "energy", Capabilities.Energy.ENTITY.getCapability(entity, null));
		add(answers, "fluids", Capabilities.Fluid.ENTITY.getCapability(entity, null));
		add(answers, "items", Capabilities.Item.ENTITY.getCapability(entity, null));
		add(answers, "items for automation", Capabilities.Item.ENTITY_AUTOMATION.getCapability(entity, null));
		return answers;
	}

	static List<String> item(ItemStack stack) {
		List<String> answers = new ArrayList<>();
		ItemAccess access = ItemAccess.forStack(stack);
		add(answers, "energy", Capabilities.Energy.ITEM.getCapability(stack, access));
		add(answers, "fluids", Capabilities.Fluid.ITEM.getCapability(stack, access));
		add(answers, "items", Capabilities.Item.ITEM.getCapability(stack, access));
		return answers;
	}

	private static void add(List<String> answers, String name, @Nullable Object answer) {
		if (answer != null) {
			answers.add(name);
		}
	}
}
