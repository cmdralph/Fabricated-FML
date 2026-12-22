package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small game before and after its patches, with a platform, our mixins and mods, compiled with the JDK's compiler. In a
 * game source a line starting with {@code +} is one the platform adds, one starting with {@code -} one it removes.
 */
final class SeamGame {
	private SeamGame() {
	}

	/** Sources by the class's internal name. */
	private static Map<String, String> platform() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put("net/neoforged/bus/api/Event", "package net.neoforged.bus.api; public abstract class Event {}");
		sources.put("net/neoforged/bus/api/ICancellableEvent", """
				package net.neoforged.bus.api;
				public interface ICancellableEvent {
					default boolean isCanceled() { return false; }
				}
				""");
		sources.put("net/neoforged/bus/api/IEventBus", """
				package net.neoforged.bus.api;
				public interface IEventBus {
					Event post(Event event);
				}
				""");
		sources.put("net/neoforged/neoforge/common/NeoForge", """
				package net.neoforged.neoforge.common;
				public class NeoForge {
					public static net.neoforged.bus.api.IEventBus EVENT_BUS;
				}
				""");
		sources.put("net/neoforged/neoforge/event/entity/EntityEvent", """
				package net.neoforged.neoforge.event.entity;
				public class EntityEvent extends net.neoforged.bus.api.Event {}
				""");
		sources.put("net/neoforged/neoforge/event/entity/JoinEvent", """
				package net.neoforged.neoforge.event.entity;
				public class JoinEvent extends EntityEvent implements net.neoforged.bus.api.ICancellableEvent {}
				""");
		sources.put("net/neoforged/neoforge/event/tick/TickEvent", """
				package net.neoforged.neoforge.event.tick;
				public class TickEvent extends net.neoforged.bus.api.Event {
					public static class Pre extends TickEvent {}
					public static class Post extends TickEvent {}
				}
				""");
		sources.put("net/neoforged/neoforge/event/BootEvent", """
				package net.neoforged.neoforge.event;
				public class BootEvent extends net.neoforged.bus.api.Event {}
				""");
		sources.put("net/neoforged/neoforge/loading/CommonLoader", """
				package net.neoforged.neoforge.loading;
				public class CommonLoader {
					protected static void load(Runnable first) {
						net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.BootEvent());
					}
				}
				""");
		sources.put("net/neoforged/neoforge/loading/ServerLoader", """
				package net.neoforged.neoforge.loading;
				public class ServerLoader extends CommonLoader {
					public static void load(boolean dedicated) { load((Runnable) null); }
				}
				""");
		sources.put("net/neoforged/neoforge/common/extensions/IBlockExtension", """
				package net.neoforged.neoforge.common.extensions;
				public interface IBlockExtension {
					default float getFriction(int light) { return ((net.minecraft.Block) this).getFriction(); }
				}
				""");
		sources.put("net/neoforged/neoforge/common/extensions/IBlockStateExtension", """
				package net.neoforged.neoforge.common.extensions;
				public interface IBlockStateExtension {
					default float getFriction(int light) { return ((net.minecraft.BlockState) this).getBlock().getFriction(light); }
				}
				""");
		sources.put("net/neoforged/neoforge/capabilities/BlockCapability", """
				package net.neoforged.neoforge.capabilities;
				public final class BlockCapability<T> {
					public T find(Object at) { return null; }
				}
				""");
		sources.put("net/neoforged/neoforge/capabilities/Capabilities", """
				package net.neoforged.neoforge.capabilities;
				public class Capabilities {
					public static final BlockCapability<String> ITEM = new BlockCapability<>();
				}
				""");
		sources.put("net/neoforged/neoforge/fluids/Fluids", """
				package net.neoforged.neoforge.fluids;
				public class Fluids {
					public int level() { return new Tank().size() + new net.neoforged.neoforge.registries.Counter().count(); }
				}
				""");
		sources.put("net/neoforged/neoforge/fluids/Tank", """
				package net.neoforged.neoforge.fluids;
				public class Tank {
					public int size() { return 1; }
				}
				""");
		sources.put("net/neoforged/neoforge/registries/Counter", """
				package net.neoforged.neoforge.registries;
				public class Counter {
					public int count() { return 1; }
				}
				""");
		sources.put("net/neoforged/neoforge/common/loot/LootModifierManager", """
				package net.neoforged.neoforge.common.loot;
				public class LootModifierManager {
					public Object getSortedModifiers() { return null; }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Hooks", """
				package net.neoforged.neoforge.common;
				import net.neoforged.neoforge.event.entity.JoinEvent;
				public class Hooks {
					public static boolean onJoin(Object entity) {
						JoinEvent event = new JoinEvent();
						NeoForge.EVENT_BUS.post(event);
						return event.isCanceled();
					}
					public static Object makeData() { return new Object(); }
					public static float slime() { return 0.8F; }
					public static float unused() { return 0; }
					public static int depth(net.neoforged.neoforge.fluids.Fluids fluids) { return fluids.level(); }
				}
				""");
		return sources;
	}

	private static Map<String, String> game() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put("net/minecraft/Entity", """
				package net.minecraft;
				public class Entity {
				+	private Object extra = net.neoforged.neoforge.common.Hooks.makeData();
				+	private Object tag;

					public void join() {
				+		if (net.neoforged.neoforge.common.Hooks.onJoin(this)) return;
						tick();
					}

					public void tick() {}

				+	public Object getTag() { return tag; }
				+
					public void mark() {}
				+
				+	public void mark(Object value) { this.tag = value; }
				+
					public void save() {
				+		Object saved = this.tag;
					}
				}
				""");
		sources.put("net/minecraft/Server", """
				package net.minecraft;
				public class Server {
					public void tickChildren(java.util.List<Entity> all) {
				-		all.forEach(entity -> entity.tick());
				+		all.forEach(entity -> {
				+			net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.TickEvent.Pre());
				+			entity.tick();
				+			net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.TickEvent.Post());
				+		});
					}
				}
				""");
		sources.put("net/minecraft/Block", """
				package net.minecraft;
				-public class Block {
				+public class Block implements net.neoforged.neoforge.common.extensions.IBlockExtension {
					public float getFriction() { return 0.6F; }
				}
				""");
		sources.put("net/minecraft/Slime", """
				package net.minecraft;
				public class Slime extends Block {
				+	@Override
				+	public float getFriction() { return net.neoforged.neoforge.common.Hooks.slime(); }
				+
				+	public float added() { return net.neoforged.neoforge.common.Hooks.unused(); }
				}
				""");
		sources.put("net/minecraft/BlockState", """
				package net.minecraft;
				-public class BlockState {
				+public class BlockState implements net.neoforged.neoforge.common.extensions.IBlockStateExtension {
					public Block getBlock() { return new Block(); }
				}
				""");
		sources.put("net/minecraft/Living", """
				package net.minecraft;
				public class Living {
					public float travel(BlockState state) {
				-		return state.getBlock().getFriction();
				+		return state.getFriction(1);
					}

					public Object drop() {
				-		return null;
				+		return new net.neoforged.neoforge.common.loot.LootModifierManager().getSortedModifiers();
					}

					public Object pull(Object at) {
				-		return null;
				+		return net.neoforged.neoforge.capabilities.Capabilities.ITEM.find(at);
					}
				}
				""");
		sources.put("net/minecraft/Main", """
				package net.minecraft;
				public class Main {
					public static void main() {
				+		net.neoforged.neoforge.loading.ServerLoader.load(true);
					}
				}
				""");
		sources.put("net/minecraft/client/Screen", """
				package net.minecraft.client;
				public class Screen {
					public int draw() {
				-		return 0;
				+		return net.neoforged.neoforge.common.Hooks.depth(new net.neoforged.neoforge.fluids.Fluids());
					}
				}
				""");
		return sources;
	}

	/** One side of the game's sources. */
	private static Map<String, String> side(char kept) {
		Map<String, String> side = new LinkedHashMap<>();
		game().forEach((name, marked) -> {
			StringBuilder text = new StringBuilder();
			for (String line : marked.split("\n")) {
				if (!line.startsWith("+") && !line.startsWith("-")) text.append(line).append('\n');
				else if (line.charAt(0) == kept) text.append(line, 1, line.length()).append('\n');
			}
			side.put(name, text.toString());
		});
		return side;
	}

	static Map<String, byte[]> vanillaJar() {
		return Compiled.compile(side('-'), Map.of());
	}

	static Map<String, byte[]> patchedJar() {
		return only(patchedAndPlatform(), "net/minecraft/");
	}

	static Map<String, byte[]> platformJar() {
		return only(patchedAndPlatform(), "net/neoforged/");
	}

	private static Map<String, byte[]> patchedAndPlatform() {
		Map<String, String> sources = side('+');
		sources.putAll(platform());
		return Compiled.compile(sources, Map.of());
	}

	/** The classes of mods or mixins, compiled against the patched game and the platform. */
	static Map<String, byte[]> against(Map<String, String> sources) {
		return Compiled.compile(sources, patchedAndPlatform());
	}

	private static Map<String, byte[]> only(Map<String, byte[]> classes, String prefix) {
		Map<String, byte[]> only = new LinkedHashMap<>();
		classes.forEach((path, bytes) -> {
			if (path.startsWith(prefix)) only.put(path, bytes);
		});
		return only;
	}

	/** A mixin of ours for a class of the game, as its method's body. */
	static Map<String, String> mixins() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put("org/spongepowered/asm/mixin/Mixin", """
				package org.spongepowered.asm.mixin;
				public @interface Mixin {
					Class<?>[] value();
				}
				""");
		for (List<String> mixin : new ArrayList<>(List.of(
				List.of("mixin/EntityMixin", "net.minecraft.Entity", "net.neoforged.neoforge.common.Hooks.onJoin(this);"),
				List.of("mixin/ServerMixin", "net.minecraft.Server",
						"net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.TickEvent.Pre());"),
				List.of("members/EntityMembers", "net.minecraft.Entity", "net.neoforged.neoforge.common.Hooks.makeData();")))) {
			String name = "io/github/cmdralph/fabricatedfml/neoforge/" + mixin.get(0);
			String simple = name.substring(name.lastIndexOf('/') + 1);
			boolean members = mixin.get(0).startsWith("members/");
			sources.put(name, """
					package %s;
					@org.spongepowered.asm.mixin.Mixin(%s.class)
					public class %s {
						%s {
							%s
						}
					}
					""".formatted(name.substring(0, name.lastIndexOf('/')).replace('/', '.'), mixin.get(1), simple,
					members ? "public " + simple + "()" : "void hook()", mixin.get(2)));
		}
		return sources;
	}
}
