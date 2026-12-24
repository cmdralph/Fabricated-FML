package io.github.cmdralph.fabricatedfml.brokendep;

import net.minecraftforge.fml.common.Mod;
import org.slf4j.LoggerFactory;

@Mod("ffmlbroken_dep")
public final class BrokenDep {
	public BrokenDep() {
		LoggerFactory.getLogger("ffmlbroken_dep").info("[ffmlbroken_dep] LOADED");
	}
}
