package io.github.cmdralph.fabricatedfml.neoforge.mixin.chunk;

import java.util.List;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.neoforged.neoforge.common.world.PieceBeardifierModifier;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A structure piece that says itself how the terrain fits around it, as NeoForge's {@code PieceBeardifierModifier}. */
@Mixin(Beardifier.class)
abstract class BeardifierMixin {
	@Shadow
	private static BoundingBox includeBoundingBox(@Nullable BoundingBox area, BoundingBox more) {
		throw new AssertionError();
	}

	@WrapOperation(method = "forStructuresInChunk", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/levelgen/structure/StructurePiece;isCloseToChunk(Lnet/minecraft/world/level/ChunkPos;I)Z"))
	private static boolean ffml$ownShape(StructurePiece piece, ChunkPos chunk, int distance, Operation<Boolean> original,
			@Local(name = "rigids") List<Beardifier.Rigid> rigids, @Local(name = "junctions") List<JigsawJunction> junctions,
			@Local(name = "anyPieceBoundingBox") LocalRef<BoundingBox> area) {
		boolean close = original.call(piece, chunk, distance);

		if (!close || !(piece instanceof PieceBeardifierModifier modifier)) {
			return close;
		}

		if (modifier.getTerrainAdjustment() != TerrainAdjustment.NONE) {
			rigids.add(new Beardifier.Rigid(modifier.getBeardifierBox(), modifier.getTerrainAdjustment(),
					modifier.getBeardifierGroundLevelDelta()));
			area.set(includeBoundingBox(area.get(), modifier.getBeardifierBox()));
		}

		int x = chunk.getMinBlockX();
		int z = chunk.getMinBlockZ();

		for (JigsawJunction junction : modifier.getBeardifierJunctions()) {
			int sourceX = junction.getSourceX();
			int sourceZ = junction.getSourceZ();

			if (sourceX > x - 12 && sourceZ > z - 12 && sourceX < x + 15 + 12 && sourceZ < z + 15 + 12) {
				junctions.add(junction);
				area.set(includeBoundingBox(area.get(), new BoundingBox(new BlockPos(sourceX, junction.getSourceGroundY(), sourceZ))));
			}
		}

		return false; // the game's own handling of the piece is left out
	}
}
