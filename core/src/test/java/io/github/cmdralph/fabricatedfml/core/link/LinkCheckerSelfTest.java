package io.github.cmdralph.fabricatedfml.core.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** Code that javac compiled and that runs has no problems: the checker must find none in its own module. */
class LinkCheckerSelfTest {
	@Test
	void findsNothingInThisModulesOwnClasses() throws IOException, URISyntaxException {
		ClassBytesSource classPath = name -> {
			try (InputStream in = LinkCheckerSelfTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
				return in == null ? null : in.readAllBytes();
			}
		};
		ClassIndex world = new ClassIndex(classPath);
		LinkChecker checker = new LinkChecker(world);
		Path root = Path.of(LinkChecker.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		List<String> names;
		try (Stream<Path> files = Files.walk(root)) {
			names = files.map(file -> root.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/"))
					.filter(file -> file.endsWith(".class")).map(file -> file.substring(0, file.length() - 6)).sorted().toList();
		}

		assertTrue(names.contains("io/github/cmdralph/fabricatedfml/core/link/LinkChecker"), names.toString());
		List<String> problems = names.parallelStream().flatMap(name -> checker.check(world.readNode(name)).stream())
				.map(LinkProblem::describe).toList();
		assertEquals(List.of(), problems);
	}
}
