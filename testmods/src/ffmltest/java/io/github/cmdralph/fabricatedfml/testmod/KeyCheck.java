package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.cmdralph.fabricatedfml.testmod.mixin.KeyMappingAccess;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.jspecify.annotations.Nullable;

/** Two key mappings on one key: one that works where the mod says so, one with a modifier. */
public final class KeyCheck {
	private static boolean active;
	private static boolean control;
	private static final IKeyConflictContext WHERE = new IKeyConflictContext() {
		@Override
		public boolean isActive() {
			return active;
		}

		@Override
		public boolean conflicts(IKeyConflictContext other) {
			return other == this;
		}
	};
	private static final InputConstants.Key KEY = InputConstants.getKey("key.keyboard.k");
	private static final KeyMapping.Category CATEGORY = new KeyMapping.Category(Identifier.fromNamespaceAndPath(FfmlTest.ID, "keys"));
	private static final KeyMapping PLAIN = new KeyMapping("key.ffmltest.plain", WHERE, KEY, CATEGORY);
	private static final KeyMapping MODIFIED = new KeyMapping("key.ffmltest.modified", KeyConflictContext.UNIVERSAL, KeyModifier.CONTROL, KEY, CATEGORY);

	private KeyCheck() {
	}

	/** Whether this check holds the Control key. */
	public static boolean holdsControl() {
		return control;
	}

	static void register(IEventBus modBus) {
		modBus.addListener(RegisterKeyMappingsEvent.class, event -> {
			event.registerCategory(CATEGORY);
			event.register(PLAIN);
			event.register(MODIFIED);
		});
	}

	public static void check(Level level) {
		Options options = Minecraft.getInstance().options;
		String problem = pressed();
		if (!List.of(options.keyMappings).containsAll(List.of(PLAIN, MODIFIED))) {
			problem = "the game's options lack a key mapping of the mod: " + Arrays.toString(options.keyMappings);
		}
		Checks.report("keys", level, problem == null ? kept(options) : problem);
	}

	private static @Nullable String pressed() {
		active = false;
		KeyMapping.click(KEY);
		if (PLAIN.consumeClick()) {
			return "a key was taken where its mapping doesn't work";
		}
		active = true;
		KeyMapping.click(KEY);
		if (!PLAIN.consumeClick() || MODIFIED.consumeClick()) {
			return "a key alone reached the mapping with a modifier, or not the one without";
		}
		control = true;
		try {
			KeyMapping.click(KEY);
		} finally {
			control = false;
		}
		if (!KeyMappingAccess.ffmltest$lookup().getAll(KEY).contains(PLAIN)) {
			return "a mapping isn't in the table that a mixin finds";
		}
		if (!MODIFIED.consumeClick() || PLAIN.consumeClick()) {
			return "a key with a modifier didn't reach the mapping that has it, or reached the one without";
		}
		KeyMapping.set(KEY, true);
		boolean down = PLAIN.isDown();
		active = false;
		boolean elsewhere = PLAIN.isDown();
		active = true;
		KeyMapping.set(KEY, false);
		if (!down || elsewhere || PLAIN.isDown()) {
			return "a held key was " + down + ", elsewhere " + elsewhere + ", and let go " + PLAIN.isDown();
		}
		return PLAIN.same(MODIFIED) || !MODIFIED.isDefault() ? "two mappings that differ by the modifier clash" : null;
	}

	/** Another modifier is shown, saved with the options and read again. */
	private static @Nullable String kept(Options options) {
		MODIFIED.setKeyModifierAndCode(KeyModifier.SHIFT, KEY);
		KeyMapping.resetMapping();
		String shown = MODIFIED.getTranslatedKeyMessage().getString();
		boolean changed = !MODIFIED.isDefault();
		options.save();
		MODIFIED.setToDefault();
		options.load();
		KeyModifier read = MODIFIED.getKeyModifier();
		MODIFIED.setToDefault();
		KeyMapping.resetMapping();
		options.save();
		if (!changed || shown.equals(KEY.getDisplayName().getString())) {
			return "with another modifier the mapping is shown as " + shown;
		}
		return read == KeyModifier.SHIFT ? null : "of a saved modifier the game read " + read;
	}
}
