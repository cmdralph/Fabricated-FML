package io.github.cmdralph.fabricatedfml.forge;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import cpw.mods.modlauncher.api.INameMappingService;
import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.core.names.Reflected;

/**
 * Members that are asked for by their SRG names while the game runs, as through {@code ObfuscationReflectionHelper}: the
 * game here has other names (see {@code runtime.rules}, which brings FML's look-ups here).
 */
public final class SrgReflection {
	private static final class Table {
		private static final Names NAMES = read();
		private static final Reflected REFLECTED = new Reflected(NAMES);

		private static Names read() {
			try (InputStream in = Objects.requireNonNull(SrgReflection.class.getClassLoader().getResourceAsStream("fabricated-fml/names.txt"),
					"Fabricated-FML's table of names is missing")) {
				return Names.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
	}

	private SrgReflection() {
	}

	/** What FML's own names answer, for the names that don't depend on the class. */
	public static String name(INameMappingService.Domain domain, String name) {
		return domain == INameMappingService.Domain.CLASS ? Table.NAMES.type(name.replace('.', '/')).replace('/', '.') : Table.NAMES.member(name);
	}

	public static Method getDeclaredMethod(Class<?> owner, String name, Class<?>... parameters) throws NoSuchMethodException {
		return Table.REFLECTED.method(owner, name, parameters);
	}

	public static Field getDeclaredField(Class<?> owner, String name) throws NoSuchFieldException {
		return Table.REFLECTED.field(owner, name);
	}
}
