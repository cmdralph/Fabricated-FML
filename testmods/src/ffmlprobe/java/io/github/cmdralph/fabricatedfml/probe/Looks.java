package io.github.cmdralph.fabricatedfml.probe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What a run can ask a client's probe to look at, for what a mod does without adding anything to a registry. Each look has
 * the game do something and logs what came of it as "PROBE look ..." lines, which ci/corpus-checks.tsv reads. None of it
 * goes into probe.json.
 */
final class Looks {
	/** The looks asked for, separated by commas. */
	private static final String PROPERTY = "ffml.probe.look";
	/** How often the leaves tick: enough for one time in a hundred to come up many times. */
	private static final int LEAF_TICKS = 5000;
	/** Where the leaves are put: in the open air over the player, with room to fall. */
	private static final int ABOVE_PLAYER = 10;

	private final Minecraft minecraft;
	private final Findings findings;

	Looks(Minecraft minecraft, Findings findings) {
		this.minecraft = minecraft;
		this.findings = findings;
	}

	void run() {
		for (String name : System.getProperty(PROPERTY, "").split(",")) {
			if (!name.isEmpty()) {
				String error = findings.attempt(() -> look(name));
				if (error != null) {
					Findings.LOGGER.error("PROBE look {} failed: {}", name, error);
				}
			}
		}
	}

	private void look(String name) throws ReflectiveOperationException {
		switch (name) {
			case "leaves" -> leaves();
			case "title" -> widgets("title", new TitleScreen());
			case "inventory" -> widgets("inventory", new InventoryScreen(minecraft.player));
			case "tooltips" -> tooltips();
			case "create-world" -> createWorld();
			case "rain" -> rain();
			default -> throw new IllegalArgumentException("there is no such look");
		}
	}

	/** Which particles oak leaves let fall when they tick, as those around a player do. */
	private void leaves() throws ReflectiveOperationException {
		ClientLevel level = minecraft.level;
		BlockPos pos = minecraft.player.blockPosition().above(ABOVE_PLAYER);
		BlockState before = level.getBlockState(pos);
		BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState();
		Field queue = ParticleEngine.class.getDeclaredField("particlesToAdd");
		queue.setAccessible(true);
		Collection<?> waiting = (Collection<?>) queue.get(minecraft.particleEngine);
		level.setBlock(pos, leaves, Block.UPDATE_CLIENTS);
		waiting.clear();
		RandomSource random = RandomSource.create(42);
		for (int i = 0; i < LEAF_TICKS; i++) {
			leaves.getBlock().animateTick(leaves, level, pos, random);
		}
		Findings.LOGGER.info("PROBE look leaves particles: {}", classes(waiting.stream()));
		waiting.clear();
		level.setBlock(pos, before, Block.UPDATE_CLIENTS);
	}

	/** The widgets of a screen, set up as the game sets it up but never shown. */
	private void widgets(String name, Screen screen) {
		screen.init(minecraft.getWindow().getGuiScaledWidth(), minecraft.getWindow().getGuiScaledHeight());
		Findings.LOGGER.info("PROBE look {} widgets: {}", name, classes(screen.children().stream()));
	}

	private static String classes(Stream<?> things) {
		return things.map(thing -> thing.getClass().getName()).distinct().sorted().collect(Collectors.joining(" "));
	}

	/** What the tooltips of a few foods say, by the translation keys of their lines. */
	private void tooltips() {
		for (Item item : List.of(Items.GOLDEN_APPLE, Items.ROTTEN_FLESH)) {
			List<String> keys = new ArrayList<>();
			new ItemStack(item)
					.getTooltipLines(Item.TooltipContext.of(minecraft.level), minecraft.player, TooltipFlag.NORMAL)
					.forEach(line -> keys(line, keys));
			Findings.LOGGER.info("PROBE look tooltip {}: {}", BuiltInRegistries.ITEM.getKey(item), String.join(" ", keys));
		}
	}

	private static void keys(Component text, List<String> found) {
		if (text.getContents() instanceof TranslatableContents words) {
			found.add(words.getKey());
			for (Object argument : words.getArgs()) {
				if (argument instanceof Component part) {
					keys(part, found);
				}
			}
		}
		text.getSiblings().forEach(part -> keys(part, found));
	}

	/** The world creation screen, opened as the title screen's way to it does, and closed again. */
	private void createWorld() {
		CreateWorldScreen.openFresh(minecraft, () -> {
		});
		// How a screen is set differs between versions; closing any screen takes away the one that is shown on all of them.
		new Screen(Component.empty()) {
		}.onClose();
		Findings.LOGGER.info("PROBE look create-world: opened and closed");
	}

	/** How hard it rains on a client low down and above the clouds, with the world's rain all the way on. */
	private void rain() {
		ClientLevel level = minecraft.level;
		LocalPlayer player = minecraft.player;
		Vec3 at = player.position();
		float before = level.getRainLevel(1);
		level.setRainLevel(1);
		player.setPos(at.x, 64, at.z);
		float low = level.getRainLevel(1);
		player.setPos(at.x, 300, at.z);
		float high = level.getRainLevel(1);
		player.setPos(at);
		level.setRainLevel(before);
		Findings.LOGGER.info("PROBE look rain at y 64: {}, at y 300: {}", low, high);
	}
}
