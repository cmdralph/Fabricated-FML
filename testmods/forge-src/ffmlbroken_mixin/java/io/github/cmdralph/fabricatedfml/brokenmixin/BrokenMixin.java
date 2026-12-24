package io.github.cmdralph.fabricatedfml.brokenmixin;

import net.minecraftforge.fml.common.Mod;
import org.slf4j.LoggerFactory;

@Mod("ffmlbroken_mixin")
public final class BrokenMixin {
	public BrokenMixin() {
		LoggerFactory.getLogger("ffmlbroken_mixin").info("[ffmlbroken_mixin] LOADED");
	}
}
