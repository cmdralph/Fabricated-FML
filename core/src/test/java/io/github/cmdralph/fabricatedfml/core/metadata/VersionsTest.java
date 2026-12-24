package io.github.cmdralph.fabricatedfml.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class VersionsTest {
	/**
	 * The known limit of {@link Versions}: each of these is answered the other way by the maven-artifact 3.8.5 that Forge 47
	 * runs with, which also refuses the last range. A new version of the library that changes an answer is to be noticed.
	 */
	@Test
	void forgesOwnMavenAnswersTheseTheOtherWay() throws MetadataException {
		assertEquals(true, Versions.matches("[1.20.1-0.5.1-beta,)", "1.20.1-0.5.1.hotfix"));
		assertEquals(false, Versions.matches("[1.20.1-0.5.1.f,)", "1.20.1-0.5.1+1.20.1"));
		assertEquals(false, Versions.matches("[1.20.1-0.5.1.f,)", "1.20.1-0.5.1-rc1"));
		assertEquals(false, Versions.matches("[0.5.1.f]", "0.5.1.f.0"));
		assertEquals(true, Versions.matches("[1.0,1.0]", "1.0"));
	}
}
