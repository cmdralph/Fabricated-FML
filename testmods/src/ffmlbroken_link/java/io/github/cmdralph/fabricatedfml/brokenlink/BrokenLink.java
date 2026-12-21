package io.github.cmdralph.fabricatedfml.brokenlink;

import net.minecraft.SharedConstants;
import net.neoforged.fml.common.Mod;
import org.slf4j.LoggerFactory;

@Mod("ffmlbroken_link")
public final class BrokenLink {
	public BrokenLink() {
		LoggerFactory.getLogger("ffmlbroken_link").info("[ffmlbroken_link] LOADED");
		// Minecraft has no such method: src/linkStub only lets this compile.
		SharedConstants.ffmlMissingMethod();
	}
}
