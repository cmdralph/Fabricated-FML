package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.stream.Collectors;

import net.neoforged.fml.classloading.transformation.ClassProcessorAuditSource;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

/** What NeoForge's crash reports say of each class in a stack trace: the mixins that changed it, by config and name. */
public final class MixinAudit implements ClassProcessorAuditSource {
	@Override
	public String getAuditString(String type) {
		ClassInfo info = ClassInfo.fromCache(type);
		if (info == null) return "";
		return info.getAppliedMixins().stream().map(mixin -> "mixin:" + mixin.getConfig().getName() + ":" + mixin.getName()).sorted()
				.collect(Collectors.joining(","));
	}
}
