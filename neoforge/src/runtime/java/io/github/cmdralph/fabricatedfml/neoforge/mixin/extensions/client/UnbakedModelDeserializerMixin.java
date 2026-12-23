package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.lang.reflect.Type;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.fabricmc.fabric.impl.client.model.loading.UnbakedModelJsonDeserializer;
import net.minecraft.client.resources.model.UnbakedModel;
import net.neoforged.neoforge.client.model.UnbakedModelParser;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * NeoForge's model deserializer takes the place of Fabric API's, which is registered before it. This gives Fabric API's
 * the models that name one of its deserializers.
 */
@Mixin(value = UnbakedModelParser.Deserializer.class, remap = false)
abstract class UnbakedModelDeserializerMixin {
	@Unique
	private static final UnbakedModelJsonDeserializer FFML$FABRIC = new UnbakedModelJsonDeserializer();

	@WrapMethod(method = "deserialize(Lcom/google/gson/JsonElement;Ljava/lang/reflect/Type;Lcom/google/gson/JsonDeserializationContext;)Lnet/minecraft/client/resources/model/UnbakedModel;")
	private UnbakedModel ffml$fabricModels(JsonElement element, Type type, JsonDeserializationContext context, Operation<UnbakedModel> original) {
		// A model that names both is one for NeoForge's loader.
		if (element.isJsonObject() && element.getAsJsonObject().has("fabric:type") && !element.getAsJsonObject().has("loader")) {
			return FFML$FABRIC.deserialize(element, type, context);
		}

		return original.call(element, type, context);
	}
}
