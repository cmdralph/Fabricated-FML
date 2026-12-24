package io.github.cmdralph.fabricatedfml.testmod;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/** A particle of the mod's: the game makes it by what the mod registered, with its sprite, and draws it. */
final class ParticleCheck {
	private static final int WAIT_TICKS = 100;
	private static @Nullable Particle made;

	/** Counts how often it is drawn. */
	private static final class Spark extends TextureSheetParticle {
		private int drawn;

		private Spark(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
			super(level, x, y, z);
			pickSprite(sprites);
			lifetime = WAIT_TICKS;
			gravity = 0;
		}

		private TextureAtlasSprite sprite() {
			return sprite;
		}

		@Override
		public ParticleRenderType getRenderType() {
			return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
		}

		@Override
		public void render(VertexConsumer consumer, Camera camera, float partialTick) {
			drawn++;
			super.render(consumer, camera, partialTick);
		}

		/** Drawn wherever the player looks. */
		@Override
		public boolean shouldCull() {
			return false;
		}
	}

	private ParticleCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterParticleProvidersEvent.class,
				event -> event.registerSpriteSet(Content.SPARK.get(),
						sprites -> (type, level, x, y, z, dx, dy, dz) -> new Spark(level, x, y, z, sprites)));
		ClientChecks.step("particle", (minecraft, level, tick) -> {
			if (tick == 0) {
				Vec3 at = minecraft.player.getEyePosition().add(minecraft.player.getLookAngle());
				made = minecraft.particleEngine.createParticle(Content.SPARK.get(), at.x, at.y, at.z, 0, 0, 0);
				return false;
			}
			if (made instanceof Spark spark && spark.drawn == 0 && tick < WAIT_TICKS) return false;
			Checks.run("particle", level, ParticleCheck::judge);
			if (made != null) made.remove();
			return true;
		});
	}

	private static @Nullable String judge() {
		if (!(made instanceof Spark spark)) return "the game made " + made + " for the mod's particle";
		ResourceLocation wanted = ResourceLocation.withDefaultNamespace("generic_0");
		ResourceLocation name = spark.sprite().contents().name();
		if (!name.equals(wanted)) return "the particle has the sprite " + name + ", not " + wanted;
		return spark.drawn > 0 ? null : "the particle was never drawn";
	}
}
