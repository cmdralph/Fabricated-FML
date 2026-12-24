package io.github.cmdralph.fabricatedfml.testmod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.stream.Stream;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.common.crafting.AbstractIngredient;
import net.minecraftforge.common.crafting.IIngredientSerializer;
import org.jetbrains.annotations.Nullable;

/** A kind of ingredient of the mod's own: anything that is enchanted. */
final class EnchantedIngredient extends AbstractIngredient {
	static final IIngredientSerializer<EnchantedIngredient> SERIALIZER = new IIngredientSerializer<>() {
		@Override
		public EnchantedIngredient parse(FriendlyByteBuf buffer) {
			return new EnchantedIngredient();
		}

		@Override
		public EnchantedIngredient parse(JsonObject json) {
			return new EnchantedIngredient();
		}

		@Override
		public void write(FriendlyByteBuf buffer, EnchantedIngredient ingredient) {
		}
	};

	/** The book is what a recipe book shows. */
	private EnchantedIngredient() {
		super(Stream.of(new Ingredient.ItemValue(new ItemStack(Items.ENCHANTED_BOOK))));
	}

	@Override
	public boolean test(@Nullable ItemStack stack) {
		return stack != null && stack.isEnchanted();
	}

	@Override
	public boolean isSimple() {
		return false;
	}

	@Override
	public IIngredientSerializer<? extends Ingredient> getSerializer() {
		return SERIALIZER;
	}

	@Override
	public JsonElement toJson() {
		JsonObject json = new JsonObject();
		json.addProperty("type", FfmlTest.ID + ":enchanted");
		return json;
	}
}
