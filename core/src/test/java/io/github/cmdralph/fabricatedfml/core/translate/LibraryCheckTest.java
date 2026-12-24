package io.github.cmdralph.fabricatedfml.core.translate;

import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mixin;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mixinAdding;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.type;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.withInterfaces;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.testutil.CacheDamage;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;
import io.github.cmdralph.fabricatedfml.core.translate.LibraryCheck.Checked;

class LibraryCheckTest {
	private static final String SEAMS = "{\"seams\": ["
			+ "{\"id\": \"event\", \"configs\": [], \"triggers\": [\"api/Event\", \"file:data/tags\"]},"
			+ "{\"id\": \"level\", \"configs\": [], \"triggers\": [\"never/Hit\"], \"methods\": {\"game/Level\": [\"tick()V\"]}}]}";

	@TempDir
	Path folder;
	private final TranslationFixture fixture = new TranslationFixture();
	/** The classes of the mods. */
	private final Map<String, byte[]> mods = new HashMap<>();
	/** Which jar in the mods folder brings a library, where it isn't one of its own. */
	private final Map<Path, String> owners = new HashMap<>();
	/** The files of the mods' jars by name, which the class path has before the libraries'. */
	private final Map<String, String> modFiles = new HashMap<>();
	/** The mods' jars that the class path has before the libraries. */
	private final List<Path> modJars = new ArrayList<>();
	/** How often a library was looked into: the seams are asked for then only. */
	private final AtomicInteger looks = new AtomicInteger();
	private final AtomicBoolean slow = new AtomicBoolean();
	private Fence.Limits limits = Fence.Limits.DEFAULT;
	private ClassBytesSource game = fixture.game::get;

	private Library library(TestJars jar) throws IOException {
		return new Library(new TranslationCache(folder.resolve("game"), true, true).storeNested(jar.toBytes()), null, true);
	}

	private static TestJars jar(String configs, byte[]... classes) {
		TestJars jar = TestJars.create().text("META-INF/MANIFEST.MF",
				"Manifest-Version: 1.0\r\nFMLModType: GAMELIBRARY\r\n" + (configs == null ? "" : "MixinConfigs: " + configs + "\r\n") + "\r\n");
		for (byte[] one : classes) jar.bytes(new ClassReader(one).getClassName() + ".class", one);
		return jar;
	}

	private static String config(String mixinPackage, String... mixins) {
		return "{\"package\": \"" + mixinPackage + "\", \"required\": true, \"mixins\": [\"" + String.join("\", \"", mixins) + "\"]}";
	}

	private static byte[] listener(String name) {
		return type(name, null, writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "on", "(Lapi/Event;)V", null, null);
			code.visitCode();
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 1);
			code.visitEnd();
		});
	}

	private static byte[] anInterface(String name) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null, TranslationFixture.OBJECT, null);
		return writer.toByteArray();
	}

	/** A library with a config that applies and one that names a mixin it doesn't have. */
	private static TestJars mixins() {
		return jar("good.json,bad.json", mixinAdding("lib/good/Adds", "game/Level", "added")).text("good.json", config("lib.good", "Adds"))
				.text("bad.json", config("lib.bad", "Gone"));
	}

	/** One launch. */
	private List<Checked> check(KeyParts parts, Library... libraries) throws IOException {
		TranslationCache cache = new TranslationCache(folder.resolve("game"), true, true);
		Seams seams;
		try {
			seams = Seams.deferred("{\"seams\": []}", () -> {
				looks.incrementAndGet();
				return SEAMS;
			});
		} catch (JsonException e) {
			throw new AssertionError(e);
		}
		LibraryCheck check = new LibraryCheck(TestPlatform.PLATFORM, seams, cache, parts, limits);
		try (JarPool pool = new JarPool()) {
			OpenJars jars = open(pool, libraries);
			World world = new World(game, ClassBytesSource.EMPTY, ((ClassBytesSource) fixture.fabric::get).or(mods::get).or(jars), fixture.tweaks,
					fixture.additions,
					fixture::fabricHas, name -> {
						while (slow.get() && name.equals("slow")) Fence.check();
						return false;
					});
			List<Checked> checked = check.check(List.of(libraries), path -> owners.getOrDefault(path, path.toString()), jars, world);
			cache.finish(3);
			return checked;
		}
	}

	/** What is found out about a damaged copy would be kept under the hash of the jar it should be. */
	@Test
	void aDamagedLibraryIsNotLookedInto() throws IOException {
		byte[] content = mixins().toBytes();
		TranslationCache first = new TranslationCache(folder.resolve("game"), true, true);
		Library library = new Library(first.storeNested(content), null, true);
		first.finish(3);
		List<Checked> sound = check(library);
		CacheDamage.keepingTheStamp(library.path().getParent().getParent(), library.path(), DamagedCopyTest.zeroed(content, "good.json"));
		TranslationCache next = new TranslationCache(folder.resolve("game"), true, true);
		assertEquals(Optional.empty(), next.storedNested(TranslationCache.nestedSha(library.path())), "whoever finds the library makes it again");
		assertEquals(library.path(), next.storeNested(content));
		next.finish(3);
		assertEquals(sound.toString(), check(library).toString());
	}

	@Test
	void nothingIsKeptOfALibraryDamagedAfterItWasFound() throws IOException {
		byte[] content = mixins().toBytes();
		Library library = new Library(new TranslationCache(folder.resolve("game"), true, true).storeNested(content), null, true);
		Files.write(library.path(), DamagedCopyTest.zeroed(content, "good.json"));
		List<Checked> damaged = check(library);
		assertEquals(library.path(), new TranslationCache(folder.resolve("game"), true, true).storeNested(content));
		int before = looks.get();
		List<Checked> sound = check(library);
		assertNotEquals(damaged.toString(), sound.toString());
		assertTrue(looks.get() > before, "it is looked into again");
	}

	private List<Checked> check(Library... libraries) throws IOException {
		return check(TestPlatform.parts(false), libraries);
	}

	private OpenJars open(JarPool pool, Library... libraries) {
		return new OpenJars(Stream.concat(modJars.stream(), List.of(libraries).stream().map(Library::path)).toList(), pool);
	}

	private LibraryCheck.Registration registration(List<Checked> checked, Set<String> taken, Library... libraries) throws IOException {
		try (JarPool pool = new JarPool()) {
			return LibraryCheck.registered(List.of(libraries), checked, open(pool, libraries), taken,
					name -> modFiles.containsKey(name) ? modFiles.get(name).getBytes(StandardCharsets.UTF_8) : null);
		}
	}

	private List<String> registered(List<Checked> checked, Set<String> taken, Library... libraries) throws IOException {
		return registration(checked, taken, libraries).configs();
	}

	@Test
	void aListenerAndTheFilesOfALibraryNeedTheirSeams() throws IOException {
		Checked one = check(library(jar(null, listener("lib/Listener")))).get(0);
		assertEquals(Set.of("api/Event"), one.triggers());
		assertNull(one.problem());
		assertEquals(Set.of("file:data/tags"), check(library(jar(null).text("data/lib/tags/item/x.json", "{}"))).get(0).triggers());
	}

	@Test
	void aMixinOfALibraryIntoAChangedClassNeedsThatClass() throws IOException {
		Checked one = check(library(mixins())).get(0);
		assertEquals(Set.of("@game/Level"), one.triggers());
		assertEquals(Map.of("game/Level", List.of("added()V")), one.additions());
	}

	@Test
	void aConfigThatCantBeAppliedIsLeftOutAndTheOtherStays() throws IOException {
		Library library = library(mixins());
		List<Checked> checked = check(library);
		assertEquals(Set.of("bad.json"), checked.get(0).leftOut().keySet());
		assertEquals(List.of("good.json"), registered(checked, Set.of(), library));
		List<String> warnings = checked.get(0).warnings("tools.jar", "Test Platform");
		assertEquals(1, warnings.size(), warnings.toString());
		assertTrue(warnings.get(0).startsWith("The mixin config bad.json of the library tools.jar is left out, as it can't be applied: "
				+ "mixin bad.json, lib/bad/Gone: "), warnings.get(0));
	}

	/** A crafted library can list thousands, which would bury what else the report says. */
	@Test
	void aLibraryGetsOneWarningHoweverManyOfItsConfigsAreLeftOut() throws IOException {
		TestJars jar = jar("a.json,b.json,c.json,d.json,e.json");
		for (String name : List.of("a", "b", "c", "d", "e")) jar.text(name + ".json", config("lib." + name, "Gone"));
		List<String> warnings = check(library(jar)).get(0).warnings("tools.jar", "Test Platform");
		assertEquals(1, warnings.size(), warnings.toString());
		assertTrue(warnings.get(0).startsWith("The mixin configs a.json, b.json, c.json and 2 others of the library tools.jar are left out, "
				+ "as they can't be applied: mixin a.json, lib/a/Gone: "), warnings.get(0));
		assertTrue(LibraryCheck.Registration.warning("tools.jar", List.of("a.json", "b.json", "c.json", "d.json"))
				.startsWith("The mixin configs a.json, b.json, c.json and 1 other of the library tools.jar are left out, "));
	}

	/** The class path gives the first library's file to whoever asks for the name. */
	@Test
	void aNameIsRegisteredOnceAndForTheFirstLibraryThatHasIt() throws IOException {
		Library broken = library(jar("shared.json").text("shared.json", config("first", "Gone")));
		Library fine = library(jar("shared.json,own.json,taken.json", mixinAdding("second/Adds", "game/Level", "added"))
				.text("shared.json", config("second", "Adds")).text("own.json", config("second", "Adds")).text("taken.json", "{}"));
		List<Checked> checked = check(broken, fine);
		LibraryCheck.Registration registration = registration(checked, Set.of("taken.json"), broken, fine);
		assertEquals(List.of("own.json"), registration.configs());
		assertEquals(Map.of(fine.path(), List.of("shared.json", "taken.json")), registration.shadowed());
	}

	@Test
	void aConfigWhoseNameAModHasIsLeftToTheModAndThePlayerToldWhereTheyDiffer() throws IOException {
		modFiles.put("differs.json", config("mod", "Adds"));
		modFiles.put("same.json", config("lib.good", "Adds"));
		Library library = library(jar("differs.json,same.json", mixinAdding("lib/good/Adds", "game/Level", "added"))
				.text("differs.json", config("lib.good", "Adds")).text("same.json", config("lib.good", "Adds")));
		LibraryCheck.Registration registration = registration(check(library), Set.of("differs.json", "same.json"), library);
		assertEquals(List.of(), registration.configs());
		assertEquals(Map.of(library.path(), List.of("differs.json")), registration.shadowed());
		assertEquals("The mixin config differs.json of the library tools.jar is left out, as a file of that name in a mod or an earlier "
				+ "library is the one that would be read", LibraryCheck.Registration.warning("tools.jar", registration.shadowed().get(library.path())));
	}

	/** Mixin asks the class path for a name, so a file that no mod registers goes before the library's too. */
	@Test
	void aConfigThatAnotherFileGoesBeforeIsNotRegistered() throws IOException {
		modFiles.put("in-a-mod.json", "{}");
		Library first = library(jar(null).text("in-a-library.json", "{}"));
		Library second = library(jar("in-a-mod.json,in-a-library.json,own.json", mixinAdding("lib/good/Adds", "game/Level", "added"))
				.text("in-a-mod.json", config("lib.good", "Adds")).text("in-a-library.json", config("lib.good", "Adds"))
				.text("own.json", config("lib.good", "Adds")));
		LibraryCheck.Registration registration = registration(check(first, second), Set.of(), first, second);
		assertEquals(List.of("own.json"), registration.configs());
		assertEquals(Map.of(second.path(), List.of("in-a-mod.json", "in-a-library.json")), registration.shadowed());
	}

	/** The runtime library's names are taken and no mod has a file of them. */
	@Test
	void aConfigOfATakenNameWithNoFileToCompareCountsAsDiffering() throws IOException {
		Library library = library(jar("runtime.json", mixinAdding("lib/Adds", "game/Level", "added")).text("runtime.json", config("lib", "Adds")));
		assertEquals(Map.of(library.path(), List.of("runtime.json")), registration(check(library), Set.of("runtime.json"), library).shadowed());
	}

	/** A mod's library is checked with the mod. */
	@Test
	void aLibraryThatAModBringsIsPassedOver() throws IOException {
		Path jar = library(mixins()).path();
		Library bundled = new Library(jar, new Candidate(null, "mod.jar", false, "mod.jar"), true);
		assertEquals(List.of(), check(bundled));
		assertEquals(List.of("good.json", "bad.json"), registered(List.of(), Set.of(), bundled));
	}

	@Test
	void theSecondLaunchAnswersFromTheCacheWithoutLookingIntoTheJar() throws IOException {
		Library library = library(mixins().bytes("lib/Listener.class", listener("lib/Listener")));
		List<Checked> first = check(library);
		assertEquals(1, looks.get());
		assertEquals(first, check(library));
		assertEquals(1, looks.get());
	}

	@Test
	void aChangedJarOrGameOrWhatItLookedAtIsLookedIntoAgain() throws IOException {
		Library library = library(jar(null, listener("lib/Listener")).text("note", "1"));
		mods.put("api/Event", type("api/Event", null, writer -> { }));
		check(library);
		check(library(jar(null, listener("lib/Listener")).text("note", "2")));
		assertEquals(2, looks.get());
		check(TestPlatform.parts(false).withGame("another"), library);
		assertEquals(3, looks.get());
		fixture.additions.put("game/Level", List.of("more()V"));
		check(library);
		assertEquals(4, looks.get());
		check(library);
		assertEquals(4, looks.get());
	}

	@Test
	void aClassOfAModThatItLookedAtCountsAsItIsNow() throws IOException {
		Library library = library(jar("a.json", mixinAdding("lib/Adds", "mod/Thing", "added")).text("a.json", config("lib", "Adds")));
		assertEquals(Map.of("mod/Thing", List.of()), check(library).get(0).additions());
		mods.put("mod/Thing", type("mod/Thing", null, writer -> { }));
		assertEquals(Map.of("mod/Thing", List.of("added()V")), check(library).get(0).additions());
		assertEquals(2, looks.get());
	}

	/** A library with a class of its own, and a mixin that needs a method of it. */
	private static TestJars mixinIntoItself() {
		byte[] thing = type("lib/Thing", null, writer -> writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "present", "()V", null, null)
				.visitEnd());
		byte[] shadows = mixin("lib/mixin/Shadows", List.of("lib/Thing"), writer -> {
			MethodVisitor shadow = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "present", "()V", null, null);
			shadow.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd();
			shadow.visitEnd();
		});
		return jar("a.json", thing, shadows).text("a.json", config("lib.mixin", "Shadows"));
	}

	/** The same class without the method. */
	private static byte[] olderThing() {
		return type("lib/Thing", null, writer -> { });
	}

	@Test
	void aCopyOfALibrarysOwnClassThatAFabricModBringsCounts() throws IOException {
		Library library = library(mixinIntoItself());
		assertEquals(Set.of(), check(library).get(0).leftOut().keySet());
		fixture.fabric.put("lib/Thing", olderThing());
		assertEquals(Set.of("a.json"), check(library).get(0).leftOut().keySet());
		fixture.fabric.remove("lib/Thing");
		assertEquals(Set.of(), check(library).get(0).leftOut().keySet());
		assertEquals(2, looks.get());
	}

	@Test
	void aCopyOfALibrarysOwnClassThatAModHadStopsCountingWithTheMod() throws IOException {
		Library library = library(mixinIntoItself());
		modJars.add(library(TestJars.create().bytes("lib/Thing.class", olderThing())).path());
		assertEquals(Set.of("a.json"), check(library).get(0).leftOut().keySet());
		modJars.clear();
		assertEquals(Set.of(), check(library).get(0).leftOut().keySet());
	}

	/** A mixin whose handler has to be injected into this method. */
	private static byte[] injecting(String name, String target, String method) {
		return mixin(name, List.of(target), writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PRIVATE, "handler",
					"(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", null, null);
			AnnotationVisitor inject = code.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
			AnnotationVisitor methods = inject.visitArray("method");
			methods.visit(null, method);
			methods.visitEnd();
			AnnotationVisitor ats = inject.visitArray("at");
			AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
			at.visit("value", "HEAD");
			at.visitEnd();
			ats.visitEnd();
			inject.visit("require", 1);
			inject.visitEnd();
			code.visitCode();
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 2);
			code.visitEnd();
		});
	}

	/** Applied after the others, as Mixin asks of one that injects into what another adds. */
	private static String later(String mixinPackage, String mixin) {
		return "{\"package\": \"" + mixinPackage + "\", \"required\": true, \"mixinPriority\": 2000, \"mixins\": [\"" + mixin + "\"]}";
	}

	private static TestJars adding(String... mixins) {
		return jar("a.json", mixinAdding("lib/a/Adds", "game/Level", "added")).text("a.json", config("lib.a", mixins));
	}

	private static TestJars injectingIntoAdded() {
		return jar("b.json", injecting("lib/b/Into", "game/Level", "added")).text("b.json", later("lib.b", "Into"));
	}

	@Test
	void aConfigMayRelyOnWhatAnotherConfigOfItsLibraryAdds() throws IOException {
		TestJars jar = jar("a.json,b.json", mixinAdding("lib/a/Adds", "game/Level", "added"), injecting("lib/b/Into", "game/Level", "added"))
				.text("a.json", config("lib.a", "Adds")).text("b.json", later("lib.b", "Into"));
		assertEquals(Map.of(), check(library(jar)).get(0).leftOut());
	}

	@Test
	void aLibraryMayRelyOnWhatAnotherLibraryAdds() throws IOException {
		Library adds = library(adding("Adds"));
		Library injects = library(injectingIntoAdded());
		assertEquals(Map.of(), check(injects, adds).get(0).leftOut());
		// Without the other library the result is another.
		assertEquals(Set.of("b.json"), check(injects).get(0).leftOut().keySet());
		assertEquals(Map.of(), check(injects, adds).get(0).leftOut());
	}

	@Test
	void whatAConfigThatIsLeftOutWouldAddDoesNotCount() throws IOException {
		Library adds = library(adding("Adds", "Gone"));
		Library injects = library(injectingIntoAdded());
		List<Checked> checked = check(injects, adds);
		assertEquals(Set.of("b.json"), checked.get(0).leftOut().keySet());
		assertEquals(Set.of("a.json"), checked.get(1).leftOut().keySet());
		assertEquals(checked, check(injects, adds));
	}

	/** The libraries as a launch has them, told which of their configs another file of the name goes before. */
	private Library[] shadowing(Library... libraries) throws IOException {
		try (JarPool pool = new JarPool()) {
			return LibraryCheck.shadowing(List.of(libraries), open(pool, libraries), Set.of(),
					name -> modFiles.containsKey(name) ? modFiles.get(name).getBytes(StandardCharsets.UTF_8) : null).toArray(Library[]::new);
		}
	}

	@Test
	void aLibraryIsToldWhichOfItsConfigsAreShadowedAlsoWhereAModBringsIt() throws IOException {
		Library first = library(jar("shared.json,own.json").text("shared.json", config("lib", "A")).text("own.json", config("lib", "B")));
		Library second = new Library(library(jar("shared.json").text("shared.json", config("other", "A"))).path(),
				new Candidate(null, "mod.jar", false, "mod.jar"), true);
		assertEquals(List.of(Set.of(), Set.of("shared.json")), Stream.of(shadowing(first, second)).map(Library::shadowed).toList());
		modFiles.put("own.json", "another");
		assertEquals(List.of(Set.of("own.json"), Set.of("shared.json")), Stream.of(shadowing(first, second)).map(Library::shadowed).toList());
	}

	/** Forge's launcher doesn't show Mixin its plugins. */
	@Test
	void ofALibraryThatMixinIsntShownNoConfigIsRegisteredOrInTheWay() throws IOException {
		Library shown = library(jar("x.json", mixinAdding("lib/Adds", "game/Level", "added")).text("x.json", config("lib", "Adds")));
		Library plugin = new Library(shown.path(), null, false);
		Checked checked = check(shadowing(plugin)).get(0);
		assertEquals(Map.of(), checked.additions());
		LibraryCheck.Registration registration = registration(List.of(checked), Set.of(), plugin);
		assertEquals(List.of(), registration.configs());
		assertEquals(Map.of(), registration.shadowed());
		assertEquals(Map.of("game/Level", List.of("added()V")), check(shadowing(shown)).get(0).additions(), "the same jar as another's");
	}

	/** A config that is never registered runs no mixin, so no mod may be passed for what it would add. */
	@Test
	void whatAShadowedConfigWouldAddDoesNotCount() throws IOException {
		Library library = library(jar("x.json", mixinAdding("lib/Adds", "game/Level", "added")).text("x.json", config("lib", "Adds")));
		assertEquals(Map.of("game/Level", List.of("added()V")), check(shadowing(library)).get(0).additions());
		modFiles.put("x.json", "another");
		Checked shadowed = check(shadowing(library)).get(0);
		assertEquals(Map.of(), shadowed.additions());
		assertEquals(Map.of(library.path(), List.of("x.json")), registration(List.of(shadowed), Set.of(), library).shadowed());
		modFiles.clear();
		assertEquals(Map.of("game/Level", List.of("added()V")), check(shadowing(library)).get(0).additions(), "shadowed no longer");
	}

	/** It isn't registered, so that it can't be applied says nothing either. */
	@Test
	void aShadowedConfigIsNotChecked() throws IOException {
		Library library = library(mixins());
		modFiles.put("bad.json", "another");
		Checked one = check(shadowing(library)).get(0);
		assertEquals(Map.of(), one.leftOut());
		LibraryCheck.Registration registration = registration(List.of(one), Set.of(), library);
		assertEquals(List.of("good.json"), registration.configs());
		assertEquals(Map.of(library.path(), List.of("bad.json")), registration.shadowed());
	}

	@Test
	void aLibraryThatTakesTooLongCostsOnlyTheJarThatBringsIt() throws IOException {
		Library hostile = library(jar("slow.json").text("slow.json", config("slow", "Gone")));
		Library beside = library(jar(null, listener("lib/Listener")));
		Library good = library(mixins());
		owners.put(hostile.path(), "hostile.jar");
		owners.put(beside.path(), "hostile.jar");
		limits = new Fence.Limits(Duration.ofSeconds(2), Duration.ofSeconds(60), 64 << 20);
		slow.set(true);
		List<Checked> checked = assertTimeoutPreemptively(Duration.ofSeconds(60), () -> check(hostile, beside, good));
		assertEquals(Fence.TOO_LONG, checked.get(0).problem());
		assertEquals(Fence.TOO_LONG, checked.get(1).problem());
		assertNull(checked.get(2).problem());
		assertEquals(Set.of("@game/Level"), checked.get(2).triggers());
		assertEquals(List.of("good.json"), registered(checked, Set.of(), hostile, beside, good));
		assertEquals(List.of("Of the library hostile.jar nothing is known: " + Fence.TOO_LONG
				+ ". Its mixins are left out, and what it needs of Test Platform may be missing"), checked.get(0).warnings("hostile.jar", "Test Platform"));
		// Nothing was kept of it.
		slow.set(false);
		assertNull(check(hostile, beside, good).get(0).problem());
	}

	/** A library that gives the level this many interfaces, and a method. */
	private static TestJars giving(String in, int count) {
		String[] interfaces = IntStream.range(0, count).mapToObj(i -> in + "/I" + i).toArray(String[]::new);
		TestJars jar = jar("a.json", withInterfaces(mixin(in + "/mixin/Gives", List.of("game/Level"), writer -> { }), interfaces),
				mixinAdding(in + "/mixin/Adds", "game/Level", "added")).text("a.json", config(in.replace('/', '.') + ".mixin", "Gives", "Adds"));
		for (String name : interfaces) jar.bytes(name + ".class", anInterface(name));
		return jar;
	}

	@Test
	void aLibraryWhoseMixinsGiveTooManyInterfacesHasNoneApplied() throws IOException {
		Library library = library(giving("lib", 300));
		List<Checked> checked = check(library);
		assertEquals("its mixins give classes more interfaces than can be kept track of", checked.get(0).problem());
		assertEquals(Map.of(), checked.get(0).additions());
		assertEquals(List.of(), registered(checked, Set.of(), library));
		// The refusal holds without looking into the jar again.
		assertEquals(checked, check(library));
		assertEquals(1, looks.get());
	}

	@Test
	void theLimitOnInterfacesIsForWhatTheLibrariesOfOneJarGiveTogether() throws IOException {
		Library one = library(giving("one", 200));
		Library two = library(giving("two", 200));
		owners.put(one.path(), "many.jar");
		owners.put(two.path(), "many.jar");
		assertNull(check(one).get(0).problem());
		assertEquals(2, check(one, two).stream().filter(checked -> checked.problem() != null).count());
		assertNull(check(one).get(0).problem());
		assertEquals(2, check(one, two).stream().filter(checked -> checked.problem() != null).count());
		assertEquals(2, looks.get());
	}

	@Test
	void whatARefusedLibraryWouldAddDoesNotCount() throws IOException {
		List<Checked> checked = check(library(injectingIntoAdded()), library(giving("lib", 300)));
		assertEquals(Set.of("b.json"), checked.get(0).leftOut().keySet());
	}

	@Test
	void aRefusalForTooManyNamesIsKeptToo() throws IOException {
		String[] mixins = IntStream.range(0, 6).mapToObj(i -> "M" + i).toArray(String[]::new);
		byte[][] classes = IntStream.range(0, mixins.length).mapToObj(i -> mixin("lib/mixin/M" + i,
				IntStream.range(0, 100).mapToObj(j -> "gone/C" + i + "_" + j + "x".repeat(8_000)).toList(), writer -> { })).toArray(byte[][]::new);
		Library library = library(jar("a.json", classes).text("a.json", config("lib.mixin", mixins)));
		List<Checked> checked = check(library);
		assertEquals("it names more classes of other mods than can be kept track of", checked.get(0).problem());
		assertEquals(checked, check(library));
		assertEquals(1, looks.get());
	}

	/** Mixin gets a library's configs from the class loader, which takes the copy for a newer Java where there is one. */
	@Test
	void aLibrarysConfigsAreThoseThatJavaGives() throws IOException {
		Library library = library(TestJars.create()
				.text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nFMLModType: GAMELIBRARY\nMulti-Release: true\nMixinConfigs: changed.json,added.json,other.json\n\n")
				.bytes("lib/good/Adds.class", mixinAdding("lib/good/Adds", "game/Level", "added"))
				.text("changed.json", config("lib.good", "Adds")).text("META-INF/versions/9/changed.json", config("lib.good", "Gone"))
				.text("META-INF/versions/9/added.json", config("lib.good", "Adds"))
				.text("other.json", config("lib.good", "Adds")).text("META-INF/versions/9/other.json", config("lib.good", "Adds").replace("true", "false")));
		List<Checked> checked = check(library);
		assertEquals(Set.of("changed.json"), checked.get(0).leftOut().keySet());
		assertEquals(List.of("added.json", "other.json"), registered(checked, Set.of(), library));
		// A mod's file of the name is compared with the copy that Java would give of the library's.
		modFiles.put("other.json", config("lib.good", "Adds"));
		assertEquals(Map.of(library.path(), List.of("other.json")), registration(checked, Set.of(), library).shadowed());
	}

	@Test
	void whatFollowsFromADiskThatFailedIsNotKept() throws IOException {
		Library library = library(mixins());
		game = name -> {
			throw new IOException("the disk failed");
		};
		assertThrows(IOException.class, () -> check(library));
		game = fixture.game::get;
		assertEquals(Set.of("bad.json"), check(library).get(0).leftOut().keySet());
		assertEquals(2, looks.get());
	}

	@Test
	void whatLibrariesAddIsBesideWhatWasAddedBefore() {
		World world = new World(game, ClassBytesSource.EMPTY, ClassBytesSource.EMPTY, fixture.tweaks,
				Map.of("game/Level", new ArrayList<>(List.of("a()V"))), name -> false, name -> false);
		World more = world.adding(List.of(Map.of("game/Level", List.of("b()V")), Map.of("game/Other", List.of("c()V"))));
		assertEquals(Map.of("game/Level", List.of("a()V", "b()V"), "game/Other", List.of("c()V")), more.additions());
		assertEquals(Map.of("game/Level", List.of("a()V")), world.additions());
	}
}
