package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.cmdralph.fabricatedfml.testmod.mixin.KeyMappingAccess;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.IKeyConflictContext;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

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
	private static final KeyMapping PLAIN = new KeyMapping("key.ffmltest.plain", WHERE, KEY, "key.categories.ffmltest");
	private static final KeyMapping MODIFIED = new KeyMapping("key.ffmltest.modified", KeyConflictContext.UNIVERSAL,
			KeyModifier.CONTROL, KEY, "key.categories.ffmltest");

	private KeyCheck() {
	}

	/** Whether this check holds the Control key. */
	public static boolean holdsControl() {
		return control;
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterKeyMappingsEvent.class, event -> {
			event.register(PLAIN);
			event.register(MODIFIED);
		});
		ClientChecks.once("keys", (minecraft, level) -> {
			Options options = minecraft.options;
			if (!List.of(options.keyMappings).containsAll(List.of(PLAIN, MODIFIED))) {
				return "the game's options lack a key mapping of the mod: " + Arrays.toString(options.keyMappings);
			}
			String problem = pressed();
			return problem == null ? kept(options) : problem;
		});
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
