package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Tint;
import io.github.dpotentt.potentclient.features.Particles;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Whether everything that can be chosen about particles does what it says, about all, a group and a single one. */
public final class ParticlesTest extends GameTest {
	private static final int[] SIZE = {1280, 720, 2};
	/** Some that are white in the game's files, and some that have a colour of their own there. */
	private static final List<ParticleOptions> SHOWN = List.of(ParticleTypes.FLAME, ParticleTypes.HEART, ParticleTypes.CRIT, ParticleTypes.SOUL_FIRE_FLAME,
			ParticleTypes.ANGRY_VILLAGER, ParticleTypes.CHERRY_LEAVES, ParticleTypes.LARGE_SMOKE, ParticleTypes.SQUID_INK, ParticleTypes.DAMAGE_INDICATOR);

	@Override
	protected void run() {
		this.steps.size(SIZE);
		this.knowsAll();
		this.enterWorld();
		this.context.runOnClient(game -> {
			Features.PARTICLES.reset();
			Features.PARTICLES.turn(true);
		});
		this.shows();
		this.counts();
		this.countsPieces();
		this.colours();
		this.saves();
		this.hasPages();
		this.context.runOnClient(game -> {
			Features.PARTICLES.reset();
			Features.save();
		});
		this.leaveWorld();
	}

	private static Particles.One one(String name) {
		return Features.PARTICLES.one(name);
	}

	/** Every particle of this version has a name that somebody has written, and a group. */
	private void knowsAll() {
		this.context.runOnClient(game -> {
			List<String> names = BuiltInRegistries.PARTICLE_TYPE.keySet().stream().map(Particles::name).toList();
			check(names.stream().filter(name -> !Texts.exists("particle." + name)).toList().isEmpty(),
					"these have no name: " + names.stream().filter(name -> !Texts.exists("particle." + name)).toList());
			List<String> left = Features.PARTICLES.kinds().getLast().members().stream().map(Particles.One::id).toList();
			check(left.isEmpty(), "these are in no group: " + left);
		});
	}

	private boolean makes(ParticleOptions particle) {
		return this.context.computeOnClient(game -> game.particleEngine.createParticle(particle, game.player.getX(), game.player.getY() + 1, game.player.getZ(), 0, 0, 0) != null);
	}

	private void set(Runnable change) {
		this.context.runOnClient(game -> {
			change.run();
			Features.PARTICLES.changed();
		});
	}

	private void again() {
		this.set(() -> {
			Features.PARTICLES.reset();
			Features.PARTICLES.turn(true);
		});
	}

	private void shows() {
		check(this.makes(ParticleTypes.CRIT) && this.makes(ParticleTypes.ENCHANTED_HIT), "at first there are all particles");
		this.set(() -> one("crit").choice.shown.set(false));
		check(!this.makes(ParticleTypes.CRIT), "a single one can be left out");
		check(this.makes(ParticleTypes.ENCHANTED_HIT), "others of its group stay");
		this.set(() -> one("heart").kind.choice.shown.set(false));
		check(!this.makes(ParticleTypes.HEART) && !this.makes(ParticleTypes.NOTE), "a whole group can be left out");
		this.set(() -> Features.PARTICLES.turn(false));
		check(this.makes(ParticleTypes.CRIT) && this.makes(ParticleTypes.HEART), "nothing is left out if it is off");
		this.again();
	}

	/** @return how many particles there are after something has made some */
	private int count(Runnable make) {
		this.context.runOnClient(game -> game.particleEngine.clearParticles());
		return this.context.computeOnClient(game -> {
			make.run();
			game.particleEngine.tick();
			String text = game.particleEngine.countParticles();
			game.particleEngine.clearParticles();
			return Integer.parseInt(text.substring(text.lastIndexOf(' ') + 1));
		});
	}

	private int flames() {
		return this.count(() -> {
			for (int i = 0; i < 200; i++) {
				var game = Minecraft.getInstance();
				game.particleEngine.createParticle(ParticleTypes.FLAME, game.player.getX(), game.player.getY() + 1, game.player.getZ(), 0, 0, 0);
			}
		});
	}

	private static void about(int is, int wanted, String what) {
		check(Math.abs(is - wanted) <= Math.max(12, wanted / 4), what + ": " + is + " instead of about " + wanted);
	}

	private void counts() {
		about(this.flames(), 200, "flames as they are");
		this.set(() -> one("flame").choice.amount.set(0.5f));
		about(this.flames(), 100, "half of the flames");
		this.set(() -> one("flame").choice.amount.set(3f));
		about(this.flames(), 600, "three times the flames");
		this.set(() -> one("flame").kind.choice.amount.set(0.5f));
		about(this.flames(), 300, "three times as many, but half of the group");
		this.set(() -> Features.PARTICLES.all.amount.set(0f));
		check(this.flames() == 0, "none of anything");
		this.again();
	}

	private int broken() {
		return this.count(() -> {
			var level = Minecraft.getInstance().level;
			level.addDestroyBlockEffect(BlockPos.containing(Minecraft.getInstance().player.position()).above(3), Blocks.DIRT.defaultBlockState());
		});
	}

	/** The pieces of blocks have no name in the game, and are made at once. */
	private void countsPieces() {
		check(this.broken() == 64, "a block breaks into 64 pieces");
		this.set(() -> one(Particles.MINING).choice.shown.set(false));
		check(this.broken() == 64, "mining isn't breaking");
		this.set(() -> one(Particles.BREAKING).choice.amount.set(0.5f));
		about(this.broken(), 32, "half of the pieces");
		this.set(() -> one(Particles.BREAKING).choice.amount.set(2.5f));
		about(this.broken(), 160, "more pieces");
		this.set(() -> one(Particles.BREAKING).choice.shown.set(false));
		check(this.broken() == 0, "no pieces");
		this.again();
		int mined = this.mined();
		check(mined == 20, "a piece for each hit: " + mined);
		this.set(() -> one(Particles.MINING).choice.amount.set(2f));
		check(this.mined() == 40, "two pieces for each hit");
		this.set(() -> one(Particles.MINING).choice.shown.set(false));
		check(this.mined() == 0 && this.broken() == 64, "none for a hit, but for a broken block");
		this.again();
	}

	private int mined() {
		return this.count(() -> {
			var game = Minecraft.getInstance();
			BlockPos under = BlockPos.containing(game.player.position()).below();
			for (int i = 0; i < 20; i++) {
				//? if >=26.3
				game.level.addBreakingBlockEffects(under, Direction.UP, false);
				//? else
				//- game.level.addBreakingBlockEffect(under, Direction.UP);
				//? end
			}
		});
	}

	private void show(String name) {
		this.context.runOnClient(game -> {
			game.particleEngine.clearParticles();
			game.player.setXRot(0);
			Vec3 ahead = Vec3.directionFromRotation(0, game.player.getYRot());
			Vec3 side = new Vec3(-ahead.z, 0, ahead.x);
			for (int i = 0; i < SHOWN.size(); i++) {
				Vec3 at = game.player.getEyePosition().add(ahead.scale(2)).add(side.scale((i - (SHOWN.size() - 1) / 2.0) * 0.45));
				game.particleEngine.createParticle(SHOWN.get(i), at.x, at.y, at.z, 0, 0, 0);
			}
		});
		this.context.waitTicks(3);
		this.steps.screenshot(name, SIZE);
	}

	/** To be looked at: the colours have to be right for pictures that are coloured already. */
	private void colours() {
		this.show("particles-own");
		this.set(() -> {
			Features.PARTICLES.all.colored.set(true);
			Features.PARTICLES.all.color.set(new Tint(0xFF3060FF, false));
		});
		this.show("particles-blue");
		this.set(() -> {
			one("heart").choice.colored.set(true);
			one("heart").choice.color.set(new Tint(0xFF40FF40, false));
			one("heart").choice.size.set(3f);
			one("flame").kind.choice.colored.set(true);
			one("flame").kind.choice.color.set(new Tint(0xFFFFFFFF, false));
		});
		this.show("particles-mixed");
		this.again();
	}

	private void saves() {
		this.set(() -> {
			one("crit").choice.amount.set(2f);
			one("somemod:sparkle").choice.shown.set(false);
			one("flame").kind.choice.size.set(1.5f);
		});
		this.context.runOnClient(game -> {
			Features.save();
			String file;
			try {
				file = Files.readString(PotentClient.folder().resolve("features.json"));
			} catch (IOException e) {
				throw new AssertionError(e);
			}
			check(file.contains("crit/amount") && file.contains("somemod:sparkle/shown") && file.contains("group.fire/size"), "single ones are saved: " + file);
			check(!file.contains("heart/"), "only what is changed is saved");
			Features.PARTICLES.reset();
			check(!one("crit").isChanged() && !one("somemod:sparkle").isChanged() && !one("flame").kind.isLookChanged(), "everything is as it was at first");
			try {
				Method restore = Feature.class.getDeclaredMethod("restoreMore", Map.class);
				restore.setAccessible(true);
				restore.invoke(Features.PARTICLES, Map.of("crit/amount", new JsonPrimitive(2), "later:thing/color", new JsonPrimitive("#FF0000"), "group.fire/size", new JsonPrimitive(1.5)));
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
			check(one("crit").choice.amount.get() == 2 && one("later:thing").isChanged() && one("flame").kind.choice.size.get() == 1.5f, "it comes back from the file");
		});
		this.again();
	}

	private void hasPages() {
		this.context.setScreen(() -> new Hub(null, Hub.Place.VIDEO));
		this.context.waitTicks(5);
		this.steps.reach("Customise particles");
		this.context.waitTicks(5);
		this.steps.screenshot("particles-entry", SIZE);
		this.steps.clickRow("Customise particles");
		this.context.waitTicks(8);
		this.steps.screenshot("particles-page", SIZE);
		this.set(() -> {
			one("enchanted_hit").choice.shown.set(false);
			one("crit").choice.colored.set(true);
			one("crit").choice.color.set(new Tint(0xFFFF40C0, false));
			one("crit").choice.size.set(2f);
		});
		this.steps.clickRow("Hits", 100, InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTicks(8);
		this.steps.screenshot("particles-group", SIZE);
		this.steps.clickRow("Critical hit", 100, InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTicks(8);
		this.steps.screenshot("particles-single", SIZE);
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.context.waitTicks(5);
		this.steps.screenshot("particles-back", SIZE);
		this.steps.clickRow("Damage hearts", 33, InputConstants.MOUSE_BUTTON_LEFT);
		check(this.context.computeOnClient(game -> !one("damage_indicator").isShown()), "the switch in the list works");
		this.steps.clickRow("Damage hearts", 100, InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTicks(3);
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.context.waitTicks(3);
		this.steps.clickRow("Portals and enchanting", 100, InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTicks(8);
		this.steps.screenshot("particles-magic", SIZE);
		this.context.setScreen(() -> null);
		check(this.context.computeOnClient(game -> Features.PARTICLES.isOwnOn()), "it is still on");
		this.context.setScreen(() -> new Hub(null, Hub.Place.WORLD));
		this.context.waitTicks(3);
		check(!this.steps.hasRow("Particles"), "they aren't among the mods as well");
		this.context.setScreen(() -> null);
	}
}
