package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.Additions;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;

/**
 * One side's game as a launch has it when a mixin of ours is applied: the game's classes with what the platform adds to
 * them and the hooks of a state, what other mixins of ours have merged in by then, and all beside the game.
 */
final class SideGame {
	private final ClassFiles game;
	private final GamePatches patches;
	private final ClassTweaks tweaks;
	/** The runtime library, the mod and the class path: whatever of them isn't a class of the game's. */
	private final ClassBytesSource beside;
	private final Set<String> gamesBothSides;
	/** The game's classes as patched, by name and hooks: a class with many hooks is looked at in the same forms by each mixin. */
	private final Map<String, Map<Set<String>, GamePatches.Patched>> patched = new HashMap<>();

	/** @param gamesBothSides the classes of both sides' games, which nothing beside this side's may stand in for */
	SideGame(ClassFiles game, GamePatches patches, ClassTweaks tweaks, ClassBytesSource beside, Set<String> gamesBothSides) {
		this.game = game;
		this.patches = patches;
		this.tweaks = tweaks;
		this.beside = beside;
		this.gamesBothSides = gamesBothSides;
	}

	/** Whether there is such a class on this side. */
	boolean has(String type) throws IOException {
		return game.contains(type) || !isGames(type) && beside.read(type) != null;
	}

	private boolean isGames(String type) {
		return type.startsWith("net/minecraft/") || gamesBothSides.contains(type + ".class");
	}

	/**
	 * @param target  the class looked at, which gets the hooks of the state
	 * @param state   which hooks it has
	 * @param earlier the mixins of ours that are applied before the one looked at
	 * @param failed  gets why the class can't be patched, where it can't
	 */
	ClassIndex world(String target, HookStates.State state, List<ShippedMixins.Mixin> earlier, List<String> failed) {
		boolean isPlain = state.hooks() == null;
		Map<String, List<String>> additions = new LinkedHashMap<>();
		for (ShippedMixins.Mixin mixin : earlier) {
			Additions.of(mixin.name(), mixin.data()).forEach((type, more) -> additions.computeIfAbsent(type, key -> new ArrayList<>()).addAll(more));
		}
		ClassBytesSource source = name -> {
			byte[] data = game.read(name);
			if (data == null) return isGames(name) ? null : beside.read(name);
			if (isPlain) return data;
			GamePatches.Patched made = patched(name, data, name.equals(target) ? state.hooks() : Set.of());
			if (name.equals(target) && made.failure() != null) failed.add(made.failure());
			return made.bytes();
		};
		return new ClassIndex(source, isPlain ? new ClassTweaks() : tweaks, additions);
	}

	private GamePatches.Patched patched(String type, byte[] data, Set<String> hooks) throws IOException {
		Map<Set<String>, GamePatches.Patched> forms = patched.computeIfAbsent(type, key -> new HashMap<>());
		GamePatches.Patched made = forms.get(hooks);
		if (made == null) {
			made = patches.patch(type, data, hooks::contains);
			forms.put(hooks, made);
		}
		return made;
	}
}
