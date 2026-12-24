package io.github.cmdralph.fabricatedfml.testlanguage;

import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraftforge.forgespi.language.ILifecycleEvent;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.forgespi.language.IModLanguageProvider;
import net.minecraftforge.forgespi.language.ModFileScanData;
import org.objectweb.asm.Type;

/**
 * A mod language of its own: a mod is the one class its jar marks with {@link Entry}. It finds that class as the
 * platform's own loader does, through the module layer it is given, which Fabric Loader doesn't have.
 */
public final class TestLanguage implements IModLanguageProvider {
	@Override
	public String name() {
		return "ffmllang";
	}

	/** Names a loader for each mod that a jar in this language has a class for. */
	@Override
	public Consumer<ModFileScanData> getFileVisitor() {
		Type marker = Type.getType(Entry.class);
		return scan -> scan.addLanguageLoader(scan.getAnnotations().stream()
				.filter(found -> marker.equals(found.annotationType()))
				.collect(Collectors.toMap(found -> (String) found.annotationData().get("value"),
						found -> new Loader(found.clazz().getClassName()))));
	}

	@Override
	public <R extends ILifecycleEvent<R>> void consumeLifecycleEvent(Supplier<R> event) {
		// The language has nothing to do at any step of the loading.
	}

	private record Loader(String className) implements IModLanguageLoader {
		/** The interface leaves it to the caller what a container is, so no cast to it can be checked. */
		@SuppressWarnings("unchecked")
		@Override
		public <T> T loadMod(IModInfo info, ModFileScanData scan, ModuleLayer layer) {
			Module module = layer.findModule(info.getOwningFile().moduleName()).orElseThrow();
			Class<?> entry = Class.forName(module, className);
			if (entry == null) {
				throw new IllegalStateException("There is no class " + className);
			}
			return (T) new TestContainer(info, entry);
		}
	}
}
