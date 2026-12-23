package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Folders with jars that take too much, or change while the game starts: they lose themselves, and no other. */
class SettlingTroubleTest extends SettlingFolders {
	/** A mod that needs its own copy of {@code api} and this member, and adds to the game. */
	private static TestJars using(String id, String owner, String member, String api) {
		return TranslationFixture.mod(id, "[[mixins]]\nconfig = \"" + id + ".json\"", TranslationFixture.mixinAdding(id + "/mixin/LevelMixin", "game/Level", id),
				TranslationFixture.type(api, null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")),
				TranslationFixture.type(id + "/Main", "Lapi/Mod;", writer -> {
					TranslationFixture.uses(writer, "<clinit>", api, "hello()V");
					TranslationFixture.uses(writer, "<init>", owner, member);
				})).text(id + ".json", "{\"package\": \"" + id + ".mixin\", \"mixins\": [\"LevelMixin\"]}");
	}

	/** A mod with a method that another one may call, and that calls the one of the other. */
	private static TestJars calling(String id, String other) {
		return TranslationFixture.mod(id, "", TranslationFixture.type(id + "/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/First", "open")),
				TranslationFixture.type(id + "/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", other + "/Api", "hello()V")));
	}

	/** In place, as a program does that doesn't make a new file. */
	private void write(String name, byte[] content) {
		try {
			Files.write(temp.resolve(name), content);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Where only a few jars are looked at beside the rest, it isn't one of these that is at fault. */
	@Test
	void aJarThatIsReplacedMeanwhileIsNotThereAtAnyLook() throws Exception {
		for (int when = 1; when < 10; when++) {
			jars.clear();
			String at = when + "-";
			add(at + "aaa.jar", broken(TranslationFixture.mod("aaa", "", TranslationFixture.type("lib/Api", null, writer -> { })), "aaa"));
			add(at + "good.jar", mod("good", "1", ""));
			add(at + "lib.jar", TranslationFixture.mod("lib", "", TranslationFixture.type("lib/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")),
					TranslationFixture.type("lib/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "lib/Api", "hello()V"))));
			int look = when;
			beforeLook = now -> {
				if (now == look) replace(at + "good.jar");
			};
			List<String> loaded = settle();
			if (looks < when) {
				assertTrue(when > 3, "it was never replaced after the first look");
				return;
			}
			assertEquals(List.of(at + "lib.jar"), loaded, "replaced before look " + when);
			assertTrue(reason(at + "good.jar").contains("changed while the game was starting"), reason(at + "good.jar"));
		}
	}

	/** The class it uses is the replaced jar's, which may lack what the new one has. */
	@Test
	void aJarThatIsReplacedMeanwhileIsNoFaultOfOthers() throws Exception {
		add("a.jar", TranslationFixture.mod("aaa", "", TranslationFixture.type("common/Api", null, writer -> { })));
		add("b.jar", TranslationFixture.mod("bbb", "", TranslationFixture.type("common/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")),
				TranslationFixture.type("bbb/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "common/Api", "hello()V"))));
		beforeLook = look -> {
			if (look == 1) replace("a.jar");
		};
		assertEquals(List.of("b.jar"), settle());
	}

	/** Its copies of the other's classes are what makes checking that one take so much. */
	@Test
	void aJarThatUsesUpAnothersRoomKeepsItOutOnlyWhileItIsThere() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 1 << 20);
		byte[][] own = new byte[10][];
		byte[][] copies = new byte[own.length][];
		for (int i = 0; i < own.length; i++) {
			String prefix = "gone/I" + i + "_";
			own[i] = TranslationFixture.type("good/C" + i, null, writer -> { });
			copies[i] = TranslationFixture.withInterfaces(own[i], IntStream.range(0, 1000).mapToObj(number -> prefix + number).toArray(String[]::new));
		}
		add("aaa.jar", TranslationFixture.mod("aaa", "", copies));
		add("good.jar", TranslationFixture.mod("good", "", own));
		assertEquals(List.of("good.jar"), settle());
	}

	/** The bundled mod is quick, so what is known of it from the launch before is no reason to keep it. */
	@Test
	void aModThatTakesTooLongTakesItsWholeJarWithItAtEveryLaunch() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/Slow")) Fence.check();
		};
		add("aaa.jar", broken(TranslationFixture.mod("aaa", "", TranslationFixture.type("good/Api", null, writer -> { })), "aaa"));
		add("good.jar", TranslationFixture.mod("good", "", TranslationFixture.type("good/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open")),
				TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "good/Api", "hello()V"))));
		add("slow.jar", TranslationFixture.mod("slow", "", TranslationFixture.type("slow/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Slow", "open")))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("quick", "1", "quick.jar")).bytes("quick.jar", mod("quick", "1", "").toBytes()));
		assertEquals(List.of("good.jar"), settle());
		for (int launch = 2; launch < 5; launch++) {
			assertEquals(List.of("good.jar"), nextLaunch(), "launch " + launch);
			assertEquals(Fence.TOO_LONG, reason("slow.jar"));
			assertEquals(Fence.TOO_LONG, reason("slow.jar > quick.jar"));
		}
	}

	/** Its main mod is tried again beside each that comes back, and the bundled one is there meanwhile. */
	@Test
	void aModThatRunsOutIsNoFaultOfWhatIsTriedNext() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/Slow") && looks > 1) Fence.check();
		};
		TestJars copies = mod("aaa", "1", "");
		for (String id : List.of("slow", "yak", "zoo")) copies.bytes(id + "/Api.class", TranslationFixture.type(id + "/Api", null, writer -> { }));
		add("aaa.jar", broken(copies, "aaa"));
		add("slow.jar", using("slow", "game/Slow", "open", "slow/Api").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("quick", "1", "quick.jar"))
				.bytes("quick.jar", mod("quick", "1", "").toBytes()));
		add("user.jar", mod("user", "1", needs("user", "quick", "")));
		add("yak.jar", using("yak", "zoo/Api", "hello()V", "yak/Api"));
		add("zoo.jar", using("zoo", "game/Level", "open", "zoo/Api"));
		assertEquals(List.of("slow.jar > quick.jar", "user.jar", "yak.jar", "zoo.jar"), settle());
		assertEquals(Fence.TOO_LONG, reason("slow.jar"));
		assertEquals(List.of("slow.jar > quick.jar", "user.jar", "yak.jar", "zoo.jar"), nextLaunch());
	}

	/** It was slow only beside the broken one, and is not to blame for what ends the first settling. */
	@ParameterizedTest
	@CsvSource({ "bbb.jar, true", "zzz.jar, true", "zzz.jar, false" })
	void aModThatWorksWithoutTheBrokenOneIsNotLostWithAnother(String other, boolean isSlow) throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/First") && there.contains("aaa.jar") || type.equals("game/Last") && isSlow) Fence.check();
		};
		beforeLook = look -> {
			if (!isSlow && !there.contains("aaa.jar") && there.contains("good.jar") && there.contains(other)) replace(other);
		};
		// What it opens changes for the others too, so nothing known of them from beside it holds without it.
		add("aaa.jar", broken(mod("aaa", "1", ""), "aaa").text("META-INF/accesstransformer.cfg", "public game.Level secret\n"));
		add("good.jar", TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/First", "open"))));
		add(other, TranslationFixture.mod("other", "", TranslationFixture.type("other/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Last", "open"))));
		assertEquals(List.of("good.jar"), settle(), () -> reason("good.jar"));
		assertTrue(reason("aaa.jar").contains("gone/Type"), reason("aaa.jar"));
		assertTrue(reason(other).contains(isSlow ? Fence.TOO_LONG : "changed while"), reason(other));
	}

	/** Then it isn't known which of the two is to blame, but a jar that has trouble again and again takes no more with it. */
	@ParameterizedTest
	@ValueSource(ints = { 2, 6 })
	void aModThatRunsOutBesideAnotherTurnsNoThirdOneOff(int others) throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		List<String> names = IntStream.range(0, others).mapToObj(i -> "xmod" + i).toList();
		// Only beside every second of them.
		beforeRead = type -> {
			while (type.equals("game/Last") && IntStream.range(0, others).anyMatch(i -> i % 2 == 0 && there.contains("xmod" + i + ".jar"))) Fence.check();
		};
		TestJars spoiling = broken(mod("aaa", "1", ""), "aaa");
		StringBuilder configs = new StringBuilder();
		List<byte[]> mixins = new ArrayList<>();
		for (String name : names) {
			spoiling.bytes(name + "/Api.class", TranslationFixture.type(name + "/Api", null, writer -> { }));
			configs.append("[[mixins]]\nconfig = \"").append(name).append(".json\"\nrequiredMods = [\"").append(name).append("\"]\n");
			mixins.add(TranslationFixture.mixinAdding("slow/" + name + "/M", "game/Level", name));
			add(name + ".jar", calling(name, name));
		}
		mixins.add(TranslationFixture.type("slow/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Last", "open")));
		TestJars slow = TranslationFixture.mod("slow", configs.toString(), mixins.toArray(byte[][]::new));
		names.forEach(name -> slow.text(name + ".json", "{\"package\": \"slow." + name + "\", \"mixins\": [\"M\"]}"));
		add("aaa.jar", spoiling);
		add("slow.jar", slow);
		List<String> loaded = settle();
		assertTrue(loaded.stream().filter(name -> name.startsWith("xmod")).count() >= others - 1, loaded.toString());
		assertEquals(loaded, nextLaunch());
	}

	/** They use one another's classes without saying so, and are found broken beside a jar with other copies of them. */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void modsThatOnlyWorkTogetherAreFoundWhenAllBeginsAgain(boolean isSlow) throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/Last") && isSlow) Fence.check();
		};
		beforeLook = look -> {
			if (!isSlow && look == 2) replace("aaa.jar");
		};
		add("aaa.jar", TranslationFixture.mod("aaa", "", TranslationFixture.type("aaa/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Last", "open")),
				TranslationFixture.type("one/Api", null, writer -> { }), TranslationFixture.type("two/Api", null, writer -> { })));
		add("one.jar", calling("one", "two"));
		add("two.jar", calling("two", "one"));
		assertEquals(List.of("one.jar", "two.jar"), settle(), () -> reason("one.jar"));
	}

	/** The second broken one is only looked at once the jar it can't be used with is gone, and makes the same mod slow. */
	@Test
	void aModIsForgivenAnewWhenAllBeginsAgain() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/First") && (there.contains("aaa.jar") || there.contains("bbb.jar"))) Fence.check();
		};
		beforeLook = look -> {
			if (!there.contains("aaa.jar") && there.contains("good.jar") && there.contains("zzz.jar")) replace("zzz.jar");
		};
		add("aaa.jar", broken(mod("aaa", "1", ""), "aaa").text("META-INF/accesstransformer.cfg", "public game.Level secret\n"));
		add("bbb.jar", broken(mod("bbb", "1", cantBeUsedWith("bbb", "zzz")), "bbb").text("META-INF/accesstransformer.cfg", "public game.Level secret\n"));
		add("good.jar", TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/First", "open"))));
		add("zzz.jar", mod("zzz", "1", ""));
		assertEquals(List.of("good.jar"), settle(), () -> reason("good.jar"));
	}

	/** The broken one rules out another mod, so all are tried together once more after good.jar has worked beside that one. */
	@Test
	void aModThatWorkedIsNotLostBesideABrokenOneThatIsTriedAgain() throws Exception {
		limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.equals("game/First") && there.contains("aaa.jar")) Fence.check();
		};
		add("aaa.jar", broken(mod("aaa", "1", ""), "aaa").text("META-INF/accesstransformer.cfg", "public game.Level secret\n"));
		add("bbb.jar", mod("bbb", "1", cantBeUsedWith("bbb", "aaa")));
		add("good.jar", TranslationFixture.mod("good", "", TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/First", "open"))));
		assertEquals(List.of("bbb.jar", "good.jar"), settle(), () -> reason("good.jar"));
	}

	/** Each would run out again beside every other that comes back. */
	@Test
	void manyThatRunOutCostFewLooks() throws Exception {
		limits = new Fence.Limits(Duration.ofMillis(300), Duration.ofSeconds(60), 64 << 20);
		beforeRead = type -> {
			while (type.startsWith("slow/")) Fence.check();
		};
		for (int i = 0; i < 10; i++) {
			String id = "slow" + i;
			add(id + ".jar", TranslationFixture.mod(id, "", TranslationFixture.type(id + "/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "slow/" + id, "open"))));
		}
		add("good.jar", mod("good", "1", ""));
		assertEquals(List.of("good.jar"), settle());
		assertTrue(looks < 10, looks + " looks");
	}

	/** What was read of it then must not be kept for the jar it was before, which may come back. */
	@Test
	void aJarWrittenOverWhileOthersAreCheckedLeavesNoTrace() throws Exception {
		add("core.jar", TranslationFixture.mod("core", "", TranslationFixture.type("core/Api", null, writer -> TranslationFixture.uses(writer, "hello", "game/Level", "open"))));
		add("user.jar", TranslationFixture.mod("user", needs("user", "core", ""), TranslationFixture.type("user/Main", "Lapi/Mod;",
				writer -> TranslationFixture.uses(writer, "<clinit>", "core/Api", "hello()V"))));
		assertEquals(List.of("core.jar", "user.jar"), settle());
		add("zoo.jar", using("zoo", "game/Level", "open", "zoo/Api"));
		byte[] before = jars.get("core.jar");
		beforeRead = type -> write("core.jar", new byte[before.length]);
		assertEquals(List.of("zoo.jar"), nextLaunch());
		assertTrue(reason("core.jar").contains("changed while the game was starting"), reason("core.jar"));
		beforeRead = type -> { };
		write("core.jar", before);
		for (int launch = 3; launch < 5; launch++) assertEquals(List.of("core.jar", "user.jar", "zoo.jar"), nextLaunch(), "launch " + launch);
	}

	/** The bundled mod's own file is still there, but belongs to a jar that isn't. */
	@Test
	void aJarThatIsReplacedTakesAllItHoldsWithIt() throws Exception {
		add("evil.jar", broken(mod("evil", "1", ""), "evil"));
		add("host.jar", mod("host", "1", "").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("quick", "1", "quick.jar"))
				.bytes("quick.jar", mod("quick", "1", cantBeUsedWith("quick", "evil")).toBytes()));
		beforeLook = look -> {
			if (look == 1) replace("host.jar");
		};
		assertEquals(List.of(), settle());
		assertTrue(reason("host.jar > quick.jar").contains("changed while"), reason("host.jar > quick.jar"));
	}

	/** A hard link, as a backup program makes them, changes what the file system says of a file, and no byte of it. */
	@ParameterizedTest
	@ValueSource(ints = { 1, 100 })
	void modsAreLookedAtAgainWhenAJarIsOnlyTouched(int times) throws Exception {
		add("good.jar", mod("good", "1", ""));
		add("other.jar", TranslationFixture.mod("other", "", TranslationFixture.type("other/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Last", "open"))));
		List<Path> links = new ArrayList<>();
		String before = TranslationCache.stamp(Files.write(temp.resolve("probe"), new byte[1]));
		Files.createLink(temp.resolve("probe2"), temp.resolve("probe"));
		assumeFalse(before.equals(TranslationCache.stamp(temp.resolve("probe"))), "the file system doesn't tell");
		beforeRead = type -> {
			if (!type.equals("game/Last") || links.size() == times) return;
			links.add(temp.resolve("link" + links.size()));
			try {
				Files.createLink(links.get(links.size() - 1), temp.resolve("good.jar"));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		};
		List<String> loaded = settle();
		if (times == 1) {
			assertEquals(List.of("good.jar", "other.jar"), loaded);
		} else {
			assertEquals(List.of("other.jar"), loaded);
			assertTrue(reason("good.jar").contains("changed while"), reason("good.jar"));
			assertTrue(looks < 10, looks + " looks");
		}
	}

	/** It is the same as before when all is done, but was not when it was read. */
	@ParameterizedTest
	@ValueSource(ints = { 1, 100 })
	void aJarWrittenAnewWhileItIsCheckedLeavesNoTrace(int times) throws Exception {
		add("good.jar", TranslationFixture.mod("good", "[[mixins]]\nconfig = \"good.json\"", TranslationFixture.mixinAdding("good/mixin/LevelMixin", "game/Level", "good"),
				TranslationFixture.type("good/Main", "Lapi/Mod;", writer -> TranslationFixture.uses(writer, "<clinit>", "game/Last", "open")))
				.text("META-INF/accesstransformer.cfg", "public game.First open\n").text("good.json", "{\"package\": \"good.mixin\", \"mixins\": [\"LevelMixin\"]}"));
		byte[] before = jars.get("good.jar");
		byte[] damaged = before.clone();
		String text = new String(before, StandardCharsets.ISO_8859_1);
		int name = text.indexOf("good.json");
		while (!text.startsWith("PK\3\4", name - 30)) name = text.indexOf("good.json", name + 1);
		Arrays.fill(damaged, name + "good.json".length(), text.indexOf("PK", name), (byte) 0x55);
		List<String> reads = new ArrayList<>();
		beforeRead = type -> {
			if (Collections.frequency(reads, type) < times) {
				if (type.equals("game/First")) write("good.jar", damaged);
				if (type.equals("game/Last")) write("good.jar", before);
			}
			reads.add(type);
		};
		assertEquals(times == 1 ? List.of("good.jar") : List.of(), settle(), () -> reason("good.jar"));
		assertTrue(reads.indexOf("game/First") < reads.indexOf("game/Last"), reads.toString());
		beforeRead = type -> { };
		assertEquals(List.of("good.jar"), nextLaunch(), () -> reason("good.jar"));
	}
}
