package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** A made-up game in package {@code game} and a mod's mixins in package {@code mod}, compiled when a test runs. */
public final class MixinFixture {
	static final String THING = "game/Thing";

	static final String IMPORTS = """
			import org.spongepowered.asm.mixin.*;
			import org.spongepowered.asm.mixin.gen.*;
			import org.spongepowered.asm.mixin.injection.*;
			import org.spongepowered.asm.mixin.injection.callback.*;
			import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
			import com.llamalad7.mixinextras.injector.*;
			import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
			import com.llamalad7.mixinextras.injector.wrapoperation.*;
			import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
			import com.llamalad7.mixinextras.sugar.Local;
			import game.*;
			""";

	private static final List<String> GAME = List.of("""
			package game;
			public class Base {
				protected int inherited;
				protected void reset() { inherited = 0; }
			}
			""", """
			package game;
			public class Thing extends Base {
				private int count;
				private final String label = "thing";
				private static int total;

				public Thing() { super(); this.count = 7; }

				public void tick() {
					helper(count);
					log("tick");
					log("tock");
				}

				public void tick(int times) {
					for (int i = 0; i < times; i++) tick();
				}

				private void helper(int amount) {
					int doubled = amount * 2;
					total = doubled;
				}

				public int size() {
					if (count > 5) return 5;
					return count;
				}

				public static String describe(int code) { return String.valueOf(code); }

				public void log(String message) { }

				public void mix(int first, int second, long third) { }

				public void stir() {
					mix(1, 2, 3000L);
					new StringBuilder("x").append(1.5F);
				}
			}
			""", """
			package game;
			public interface Named {
				String name();
			}
			""", """
			package game;
			public class Unrelated {
			}
			""");

	private final Map<String, byte[]> classes;

	private MixinFixture(Map<String, byte[]> classes) {
		this.classes = classes;
	}

	/** Compiles the mod's sources (each naming its package first) against the game and the stubs. */
	static MixinFixture of(String... modSources) {
		List<String> sources = new ArrayList<>(MixinStubs.sources());
		sources.addAll(GAME);
		for (String source : modSources) sources.add(source);
		return new MixinFixture(compile(sources));
	}

	/** Compiles these sources against the stubs of Mixin's annotations only, for a test with a game of its own. */
	public static Map<String, byte[]> classes(String... sources) {
		List<String> all = new ArrayList<>(MixinStubs.sources());
		all.addAll(List.of(sources));
		return compile(all);
	}

	/** A source of the mixin package with the usual imports. */
	public static String source(String declaration) {
		return "package mod;\n" + IMPORTS + declaration;
	}

	/** A mixin class {@code mod.M} into the game's {@code Thing}, with these members. */
	static String thingMixin(String members) {
		return source("@Mixin(Thing.class)\nabstract class M {\n" + members + "\n}\n");
	}

	static String config(String... mixins) {
		return "{\"required\": true, \"package\": \"mod\", \"mixins\": [" + quoted(mixins)
				+ "], \"injectors\": {\"defaultRequire\": 1}}";
	}

	static String quoted(String... names) {
		return java.util.Arrays.stream(names).map(name -> "\"" + name + "\"").collect(Collectors.joining(", "));
	}

	/** Compiles {@code mod.M} and checks it under the usual required config. */
	static MixinChecker.Result run(String members) {
		return of(thingMixin(members)).check(config("M"));
	}

	/** Gives a class one more interface, for what the compiler refuses. */
	MixinFixture giving(String type, String more) {
		ClassWriter writer = new ClassWriter(0);
		new ClassReader(classes.get(type)).accept(new ClassVisitor(Opcodes.ASM9, writer) {
			@Override
			public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
				List<String> all = new ArrayList<>(List.of(interfaces));
				all.add(more);
				super.visit(version, access, name, signature, superName, all.toArray(String[]::new));
			}
		}, 0);
		classes.put(type, writer.toByteArray());
		return this;
	}

	byte[] bytes(String internalName) {
		return classes.get(internalName);
	}

	/** The world has the mod's classes as well, but none of package {@code gone}. */
	MixinChecker checker(boolean client) {
		return checker(client, Map.of());
	}

	private MixinChecker checker(boolean client, Map<String, List<String>> added) {
		ClassIndex world = new ClassIndex(name -> name.startsWith("gone/") ? null : classes.get(name), new ClassTweaks(), added);
		return new MixinChecker(world, name -> name.startsWith("mod/") ? classes.get(name) : null, name -> false, client);
	}

	MixinChecker.Result check(String config) {
		return check(config, Map.of());
	}

	MixinChecker.Result check(String config, Map<String, String> resources) {
		return checker(true).check("mod.mixins.json", config.getBytes(StandardCharsets.UTF_8), name -> {
			String text = resources.get(name);
			return text == null ? null : text.getBytes(StandardCharsets.UTF_8);
		});
	}

	/** In a game to which everything is added that the mod's mixins add, as it is when mods are checked. */
	MixinChecker.Result checkInGame(String config) {
		byte[] json = config.getBytes(StandardCharsets.UTF_8);
		return checker(true, checker(true).additions("mod.mixins.json", json, name -> null)).check("mod.mixins.json", json, name -> null);
	}

	static void assertClean(MixinChecker.Result result) {
		assertTrue(result.problems().isEmpty(), result.problems().toString());
	}

	/** Exactly this kind of problem, and no other broken one. */
	static void assertBroken(MixinChecker.Result result, String message) {
		assertProblem(result, true, message);
	}

	static void assertWarning(MixinChecker.Result result, String message) {
		assertTrue(result.problems().stream().noneMatch(MixinProblem::broken), result.problems().toString());
		assertProblem(result, false, message);
	}

	private static void assertProblem(MixinChecker.Result result, boolean broken, String message) {
		assertTrue(result.problems().stream().anyMatch(problem -> problem.broken() == broken && problem.message().contains(message)),
				(broken ? "no broken problem" : "no warning") + " saying \"" + message + "\" in " + result.problems());
	}

	private static Map<String, byte[]> compile(List<String> sources) {
		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
		Map<String, ByteArrayOutputStream> output = new LinkedHashMap<>();
		List<JavaFileObject> units = sources.stream().<JavaFileObject>map(MixinFixture::unit).toList();
		try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8);
				JavaFileManager memory = new ForwardingJavaFileManager<>(files) {
					@Override
					public JavaFileObject getJavaFileForOutput(Location location, String name, JavaFileObject.Kind kind, FileObject sibling) {
						ByteArrayOutputStream bytes = new ByteArrayOutputStream();
						output.put(name.replace('.', '/'), bytes);
						return new SimpleJavaFileObject(URI.create("memory:///" + name.replace('.', '/') + kind.extension), kind) {
							@Override
							public OutputStream openOutputStream() {
								return bytes;
							}
						};
					}
				}) {
			List<String> options = List.of("--release", "17", "-g", "-proc:none", "-nowarn");
			boolean compiled = compiler.getTask(null, memory, diagnostics, options, null, units).call();
			assertTrue(compiled, diagnostics.getDiagnostics().stream().map(Diagnostic::toString).collect(Collectors.joining("\n")));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		Map<String, byte[]> classes = new LinkedHashMap<>();
		output.forEach((name, bytes) -> classes.put(name, bytes.toByteArray()));
		return classes;
	}

	private static JavaFileObject unit(String source) {
		Matcher pack = Pattern.compile("package ([\\w.]+);").matcher(source);
		Matcher type = Pattern.compile("^\\s*(?:public |abstract |final |sealed )*(?:class|@?interface|enum) (\\w+)", Pattern.MULTILINE)
				.matcher(source);
		Matcher oneLine = Pattern.compile("public (?:class|@interface|interface|enum) (\\w+)").matcher(source);
		assertTrue(pack.find(), source);
		String name;
		if (type.find()) {
			name = type.group(1);
		} else {
			assertTrue(oneLine.find(), source);
			name = oneLine.group(1);
		}
		URI uri = URI.create("string:///" + pack.group(1).replace('.', '/') + "/" + name + ".java");
		return new SimpleJavaFileObject(uri, JavaFileObject.Kind.SOURCE) {
			@Override
			public CharSequence getCharContent(boolean ignoreEncodingErrors) {
				return source;
			}
		};
	}
}
