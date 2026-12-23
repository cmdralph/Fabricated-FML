package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/** Pruning where a class has a supertype that nothing here knows: a library's, or an interface a tweaker injects. */
class LinksTest {
	private static final String PACKAGE = "net/minecraft/p/";

	private static Listing listing;
	@TempDir
	static Path temp;

	@BeforeAll
	static void take() throws IOException, MetadataException {
		Fixtures game = new Fixtures().add("lib/Buffer", """
				package lib;
				public class Buffer {
					protected int limit;
					public int size() { return 1; }
				}
				""").add("lib/Extensible", """
				package lib;
				public interface Extensible {
					default String info() { return "info"; }
				}
				""").add(PACKAGE + "Wire", """
				package net.minecraft.p;
				public class Wire extends lib.Buffer {
				+	public Object type = Integer.parseInt("1") > 0 ? "a" : "b";
				+
				+	public Object getType() { return type; }
				+
				+	public Object viaGetter() { return getType(); }
				+
				+	public int sizes() { return size() + limit; }
				}
				""").add(PACKAGE + "Packet", """
				package net.minecraft.p;
				public class Packet extends Wire {
				+	public Object inheritedGetter() { return getType(); }
				+
				+	public Object inheritedField() { return type; }
				+
				+	public int inheritedSize() { return size(); }
				}
				""").add(PACKAGE + "Scaling", """
				package net.minecraft.p;
				-public enum Scaling {
				+public enum Scaling implements lib.Extensible {
					NEVER;
				+
				+	private final Object function = Integer.parseInt("1") > 0 ? "a" : "b";
				+
				+	public Object function() { return function; }
				+
				+	public String describe() { return info(); }
				}
				""");
		Map<String, byte[]> vanilla = game.vanilla();
		Map<String, byte[]> patched = game.patched();
		// The libraries are there for the compiler only: the generator never sees them.
		vanilla.keySet().removeIf(path -> path.startsWith("lib/"));
		patched.keySet().removeIf(path -> path.startsWith("lib/"));
		Map<String, byte[]> platform = Fixtures.platformJar(patched, "", "{\"net/minecraft/p/Scaling\": [\"lib/Extensible\"]}");
		// Every method stays the game's, so that no hook can give a field its value and the reason for leaving it out is listed.
		listing = new Listing(AddedMembers.take(new Platform(vanilla, vanilla.keySet(), patched, platform, game.patches(temp), method -> true), Set.of()));
	}

	@Test
	void leavesOutWhatNeedsAMissingFieldOfTheGameWhateverLibrariesTheClassHas() {
		assertEquals("needs-initialiser", listing.reason(PACKAGE + "Wire#type:Ljava/lang/Object;"));
		assertEquals("unresolved", listing.reason(PACKAGE + "Wire#getType()Ljava/lang/Object;"));
		assertEquals("needs-initialiser", listing.reason(PACKAGE + "Scaling#function:Ljava/lang/Object;"));
		assertEquals("unresolved", listing.reason(PACKAGE + "Scaling#function()Ljava/lang/Object;"), "the interface is injected");
		assertEquals("unresolved", listing.reason(PACKAGE + "Packet#inheritedField()Ljava/lang/Object;"), "declared by a class above");
	}

	@Test
	void leavesOutWhatCallsWhatWasLeftOut() {
		assertEquals("unresolved", listing.reason(PACKAGE + "Wire#viaGetter()Ljava/lang/Object;"));
		assertEquals("unresolved", listing.reason(PACKAGE + "Packet#inheritedGetter()Ljava/lang/Object;"));
	}

	@Test
	void keepsWhatALibraryCanHave() {
		assertEquals(List.of("Packet#inheritedSize()I", "Scaling#describe()Ljava/lang/String;", "Wire#sizes()I"),
				listing.methods().stream().map(key -> key.substring(PACKAGE.length())).toList());
	}
}
