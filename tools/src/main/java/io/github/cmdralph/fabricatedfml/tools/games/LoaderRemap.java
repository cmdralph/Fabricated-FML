package io.github.cmdralph.fabricatedfml.tools.games;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Gives an official game jar the names of Intermediary as Fabric Loader does it when the game runs: with the remapper that
 * Loader's own jar holds, set up as its {@code GameProviderHelper} and {@code MappingConfiguration} set it up. A hook's
 * fingerprint of a game method only holds if the method is the same instruction for instruction, which no other remapper
 * promises.
 */
final class LoaderRemap implements AutoCloseable {
	private static final String LOADER = "net.fabricmc.loader.impl.";
	private static final String REMAPPER = LOADER + "lib.tinyremapper.";
	private static final String MAPPINGIO = LOADER + "lib.mappingio.";
	private static final String MAPPINGS = "mappings/mappings.tiny";

	private final URLClassLoader loader;

	/** @param classPath Fabric Loader's jar and the ASM that it runs on */
	LoaderRemap(List<Path> classPath) throws IOException {
		URL[] urls = new URL[classPath.size()];
		for (int i = 0; i < urls.length; i++) {
			if (!Files.isRegularFile(classPath.get(i))) throw new GameException("No such jar: " + classPath.get(i));
			try {
				urls[i] = classPath.get(i).toUri().toURL();
			} catch (MalformedURLException e) {
				throw new GameException("No such jar: " + classPath.get(i), e);
			}
		}
		// Only the JDK above it, so that the ASM of this program plays no part.
		loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
	}

	/**
	 * Writes {@code in}, renamed, to {@code out}: every class as Loader's cache has it, and the other files with it, in a jar
	 * whose bytes depend on nothing else.
	 *
	 * @param intermediary the jar that holds Intermediary's mappings
	 */
	void remap(Path intermediary, Path in, Path out) throws IOException {
		Path raw = Files.createTempFile(out.toAbsolutePath().getParent(), "remap", ".jar");
		try {
			Files.delete(raw);
			run(intermediary, in, raw);
			DeterministicJarWriter.write(out, Jars.read(List.of(raw)));
		} finally {
			Files.deleteIfExists(raw);
		}
	}

	private void run(Path intermediary, Path in, Path out) throws IOException {
		try {
			Object tree = make(MAPPINGIO + "tree.MemoryMappingTree");
			Class<?> visitor = type(MAPPINGIO + "MappingVisitor");
			Object filtering = type(LOADER + "util.mappings.FilteringMappingVisitor").getConstructor(visitor).newInstance(tree);
			try (ZipFile zip = new ZipFile(intermediary.toFile())) {
				ZipEntry entry = zip.getEntry(MAPPINGS);
				if (entry == null) throw new GameException("No " + MAPPINGS + " in " + intermediary);
				try (BufferedReader reader = new BufferedReader(new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
					call(type(MAPPINGIO + "MappingReader").getMethod("read", Reader.class, visitor), null, reader, filtering);
				}
			}
			Object provider = call(type(REMAPPER + "TinyUtils").getMethod("createMappingProvider", type(MAPPINGIO + "tree.MappingTreeView"),
					String.class, String.class), null, tree, "official", "intermediary");

			Class<?> category = type(LOADER + "util.log.LogCategory");
			Object logger = type(LOADER + "util.log.TinyRemapperLoggerAdapter").getConstructor(category)
					.newInstance(category.getField("GAME_REMAP").get(null));
			Class<?> remapperType = type(REMAPPER + "TinyRemapper");
			Object builder = call(remapperType.getMethod("newRemapper", type(REMAPPER + "api.TrLogger")), null, logger);
			Class<?> builderType = builder.getClass();
			call(builderType.getMethod("withMappings", type(REMAPPER + "IMappingProvider")), builder, provider);
			call(builderType.getMethod("rebuildSourceFilenames", boolean.class), builder, true);
			Object remapper = call(builderType.getMethod("build"), builder);

			Class<?> consumerBuilderType = type(REMAPPER + "OutputConsumerPath$Builder");
			Object consumerBuilder = consumerBuilderType.getConstructor(Path.class).newInstance(out);
			call(consumerBuilderType.getMethod("assumeArchive", boolean.class), consumerBuilder, true);
			Object consumer = call(consumerBuilderType.getMethod("build"), consumerBuilder);
			try {
				Class<?> consumerType = consumer.getClass();
				Object tag = call(remapperType.getMethod("createInputTag"), remapper);
				Class<?> mode = type(REMAPPER + "NonClassCopyMode");
				call(consumerType.getMethod("addNonClassFiles", Path.class, mode, remapperType), consumer, in,
						mode.getField("FIX_META_INF").get(null), remapper);
				Class<?> tagType = type(REMAPPER + "InputTag");
				call(remapperType.getMethod("readInputsAsync", tagType, Path[].class), remapper, tag, new Path[] {in});
				Object tags = Array.newInstance(tagType, 1);
				Array.set(tags, 0, tag);
				call(remapperType.getMethod("apply", BiConsumer.class, tags.getClass()), remapper, consumer, tags);
			} finally {
				((AutoCloseable) consumer).close();
				call(remapperType.getMethod("finish"), remapper);
			}
		} catch (IOException e) {
			throw e;
		} catch (Exception e) {
			throw new GameException("Fabric Loader's remapper failed on " + in + ": " + e, e);
		}
	}

	private Class<?> type(String name) throws ClassNotFoundException {
		return Class.forName(name, true, loader);
	}

	private Object make(String name) throws ReflectiveOperationException {
		return type(name).getConstructor().newInstance();
	}

	/** An I/O error of Loader's stays one. */
	private static Object call(Method method, Object on, Object... arguments) throws IOException, ReflectiveOperationException {
		try {
			return method.invoke(on, arguments);
		} catch (InvocationTargetException e) {
			if (e.getCause() instanceof IOException cause) throw cause;
			throw e;
		}
	}

	@Override
	public void close() throws IOException {
		loader.close();
	}
}
