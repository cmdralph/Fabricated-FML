package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

class ResourceOrderTest {
	@TempDir
	Path folder;

	private final ResourceOrder order = new ResourceOrder("the-platform");

	/** What a mod with these files comes after, and nothing where its metadata says nothing. */
	private List<?> after(String id, String... files) throws IOException, JsonException {
		Path path = folder.resolve(id + ".jar");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
			for (String file : files) {
				zip.putNextEntry(new ZipEntry(file));
				zip.closeEntry();
			}
		}
		try (SafeArchive jar = SafeArchive.open(path, ArchiveLimits.DEFAULTS)) {
			Map<String, Object> written = Json.parseObject(order.add("{\"id\": \"" + id + "\", \"version\": \"1\"}", jar));
			assertEquals("1", written.get("version"));
			if (!(written.get("custom") instanceof Map<?, ?> custom)) return List.of();
			return (List<?>) ((Map<?, ?>) custom.get("fabric:resource_load_order")).get("after");
		}
	}

	/** A mod whose id sorts first still replaces the data of the one it builds on. */
	@Test
	void aModsResourcesComeAfterThoseOfTheModBeforeIt() throws IOException, JsonException {
		assertEquals(List.of("the-platform"), after("zoo", "data/zoo/tags/a.json", "assets/zoo/lang/en_us.json"));
		assertEquals(List.of("zoo"), after("aviary", "data/zoo/tags/a.json", "assets/aviary/lang/en_us.json"));
	}

	/** Fabric API asks only a mod that has data for the order of the data. */
	@Test
	void aModWithoutResourcesIsNoLinkOfTheChain() throws IOException, JsonException {
		after("first", "data/first/a.json", "assets/first/a.json");
		assertEquals(List.of(), after("code", "code/Main.class", "data/readme.txt", "assets/NOT VALID/a.json"));
		assertEquals(List.of("first"), after("textures", "assets/textures/a.png"));
		assertEquals(List.of("first", "textures"), after("both", "data/both/a.json", "assets/both/a.json"));
	}
}
