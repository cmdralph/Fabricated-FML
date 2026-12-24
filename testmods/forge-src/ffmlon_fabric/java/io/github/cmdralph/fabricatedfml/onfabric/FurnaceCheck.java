package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

/**
 * A furnace that burns for some ticks, after which nothing may still hold it, as it holds its world and through that the
 * server. Then the game's test of whether a recipe can be smelted, asked outside a tick, as a Fabric mod's mixin may.
 */
final class FurnaceCheck {
	private static final int HEIGHT = 210;
	private static final int GIVE_UP_TICKS = 40;

	private @Nullable BlockPos pos;
	private int ticks;

	/** At the end of a server's tick; true once the check is over. */
	boolean tick(ServerLevel level) {
		if (pos == null) {
			pos = level.getSharedSpawnPos().atY(HEIGHT);
			level.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState());
			AbstractFurnaceBlockEntity furnace = (AbstractFurnaceBlockEntity) level.getBlockEntity(pos);
			furnace.setItem(0, new ItemStack(Items.RAW_IRON));
			furnace.setItem(1, new ItemStack(Items.COAL));
			return false;
		}
		boolean lit = level.getBlockState(pos).getValue(BlockStateProperties.LIT);
		if (!lit && ++ticks < GIVE_UP_TICKS) return false;
		OnFabric.report("furnace", lit ? problem(level.registryAccess()) : "the furnace never burned");
		level.removeBlockEntity(pos);
		level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
		return true;
	}

	private static @Nullable String problem(RegistryAccess access) {
		try {
			for (Field field : AbstractFurnaceBlockEntity.class.getDeclaredFields()) {
				if (!Modifier.isStatic(field.getModifiers()) || !AbstractFurnaceBlockEntity.class.isAssignableFrom(field.getType())) {
					continue;
				}
				field.setAccessible(true);
				Object held = field.get(null);
				if (held != null) return "after its tick the furnace is still held: " + held;
			}
			return asked(access);
		} catch (ReflectiveOperationException e) {
			return "asking whether a recipe can be smelted ends with " + (e.getCause() == null ? e : e.getCause());
		}
	}

	/** A recipe that makes its result from the input, as a mod's may. */
	private static final class ReadingRecipe extends SmeltingRecipe {
		private ReadingRecipe() {
			super(ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "read_input"), "", CookingBookCategory.MISC,
					Ingredient.of(Items.RAW_IRON), new ItemStack(Items.IRON_INGOT), 0, 1);
		}

		@Override
		public ItemStack assemble(Container input, RegistryAccess registries) {
			return input.getItem(0).isEmpty() ? ItemStack.EMPTY : new ItemStack(Items.IRON_INGOT);
		}
	}

	/** The method has another name at run time than here, so it is found by what it takes. */
	private static @Nullable String asked(RegistryAccess access) throws ReflectiveOperationException {
		SmeltingRecipe recipe = new ReadingRecipe();
		Class<?>[] takes = {RegistryAccess.class, Recipe.class, NonNullList.class, int.class};
		int found = 0;
		for (Method method : AbstractFurnaceBlockEntity.class.getDeclaredMethods()) {
			boolean itsKind = Modifier.isStatic(method.getModifiers()) && method.getReturnType() == boolean.class;
			if (!itsKind || !Arrays.equals(method.getParameterTypes(), takes)) continue;
			NonNullList<ItemStack> slots = NonNullList.withSize(3, ItemStack.EMPTY);
			slots.set(0, new ItemStack(Items.RAW_IRON));
			method.setAccessible(true);
			if (!(boolean) method.invoke(null, access, recipe, slots, 64)) return method.getName() + " refuses a recipe";
			found++;
		}
		return found > 0 ? null : "the furnace has no method that takes a recipe and its slots";
	}
}
