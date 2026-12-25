package io.github.dpotentt.potentclient.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import io.github.dpotentt.potentclient.features.ParticleStyle;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
//? if >=26.4
import net.minecraft.core.Holder;
//? end
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * What a module does when something happens. All of it stays on this computer: there is nothing here that a server could notice, and
 * nothing may ever be added that it could. The list for the AI is in shared/src/modules/pieces.json.
 */
interface Action {
	void run();

	int MOST_PARTICLES = 100;

	/** Some actions, one after the other. After a pause the rest of them follow. */
	record Row(Module module, Action[] actions, Node[] pauses) {
		void run() {
			this.run(0);
		}

		void run(int from) {
			for (int i = from; i < this.actions.length; i++) {
				this.module.spend();
				if (this.pauses[i] != null) {
					this.module.later(this, i + 1, this.pauses[i].number());
					return;
				}
				this.actions[i].run();
			}
		}
	}

	static Row all(Read around, JsonArray list) {
		List<Action> actions = new ArrayList<>();
		Node[] pauses = new Node[list.size()];
		for (JsonElement one : list) {
			Read read = around.other(one);
			String kind = read.word("action", "");
			if (kind.equals("wait")) {
				pauses[actions.size()] = read.number("seconds");
				actions.add(() -> {
				});
			} else {
				actions.add(make(kind, read));
			}
		}
		return new Row(around.module(), actions.toArray(Action[]::new), pauses);
	}

	private static Action make(String kind, Read read) {
		return switch (kind) {
			case "set" -> set(read);
			case "sound" -> sound(read);
			case "show" -> show(read);
			case "flash" -> flash(read);
			case "particles" -> particles(read);
			case "pop" -> pop(read);
			case "if" -> choose(read);
			default -> throw new ModuleException("there is no action " + kind);
		};
	}

	private static Action set(Read read) {
		String name = read.word("var", "");
		Var var = read.module().var(name);
		Node to = Formula.read(read.from().get("to"), read.scope(), var.kind);
		return () -> var.set(to);
	}

	private static Action sound(Read read) {
		Node sound = read.text("sound");
		Node volume = read.number("volume", 1);
		Node pitch = read.number("pitch", 1);
		Module module = read.module();
		return () -> {
			Identifier id = Identifier.tryParse(sound.text());
			if (id != null && module.mayDo()) {
				//? if >=26.4
				Holder<SoundEvent> found = Holder.direct(SoundEvent.createVariableRangeEvent(id));
				//? else
				//- SoundEvent found = SoundEvent.createVariableRangeEvent(id);
				//? end
				Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(found, Math.clamp(pitch.real(), 0.5f, 2), Math.clamp(volume.real(), 0, 1)));
			}
		};
	}

	private static Action show(Read read) {
		Node text = read.text("text");
		Node color = read.color("color", Palette.WHITE);
		Node seconds = read.number("seconds", 2);
		String place = read.word("place", "action_bar");
		if (!List.of("chat", "action_bar", "title", "subtitle").contains(place)) {
			throw new ModuleException("place is chat, action_bar, title or subtitle");
		}
		Module module = read.module();
		return () -> {
			LocalPlayer player = Minecraft.getInstance().player;
			if (player != null && module.mayDo()) {
				Component shown = Component.literal(text.text()).withColor(color.color() & 0xFFFFFF);
				Modules.quietly(() -> show(player, place, shown, (int) (Math.clamp(seconds.number(), 0.1, 60) * 20)));
			}
		};
	}

	private static void show(LocalPlayer player, String place, Component text, int ticks) {
		Minecraft game = Minecraft.getInstance();
		switch (place) {
			//? if >=26.1
			case "chat" -> player.sendSystemMessage(text);
			//? else
			//- case "chat" -> player.displayClientMessage(text, false);
			//? end
			case "action_bar" -> game.gui.hud.setOverlayMessage(text, false);
			default -> {
				game.gui.hud.setTimes(3, ticks, 8);
				if (place.equals("subtitle")) {
					// It is only shown below a title.
					game.gui.hud.setSubtitle(text);
					game.gui.hud.setTitle(Component.literal(" "));
				} else {
					game.gui.hud.setSubtitle(Component.empty());
					game.gui.hud.setTitle(text);
				}
			}
		}
	}

	private static Action flash(Read read) {
		Node color = read.color("color");
		Node seconds = read.number("seconds", 0.4);
		Module module = read.module();
		return () -> module.flash(color.color(), Math.clamp(seconds.number(), 0.05, 10));
	}

	private static Action particles(Read read) {
		Node particle = read.text("particle");
		Node count = read.number("count", 10);
		Node spread = read.number("spread", 0.5);
		Node speed = read.number("speed", 0.1);
		boolean colored = read.has("color");
		Node color = read.color("color", 0);
		String at = read.word("at", "me");
		if (!List.of("me", "target", "crosshair").contains(at)) {
			throw new ModuleException("at is me, target or crosshair");
		}
		Module module = read.module();
		return () -> {
			Minecraft game = Minecraft.getInstance();
			Vec3 place = game.level == null || game.player == null ? null : place(game, at);
			Identifier id = Identifier.tryParse(particle.text());
			if (place == null || id == null || !module.mayDo()
					|| !(BuiltInRegistries.PARTICLE_TYPE.getOptional(id).orElse(null) instanceof ParticleOptions options)) {
				return;
			}
			RandomSource random = game.level.getRandom();
			double wide = Math.clamp(spread.number(), 0, 5);
			double fast = Math.clamp(speed.number(), 0, 3);
			for (int i = (int) Math.clamp(count.number(), 0, MOST_PARTICLES); i > 0; i--) {
				Particle made = game.particleEngine.createParticle(options, place.x + random.nextGaussian() * wide / 2, place.y + random.nextGaussian() * wide / 2,
						place.z + random.nextGaussian() * wide / 2, random.nextGaussian() * fast, random.nextGaussian() * fast, random.nextGaussian() * fast);
				if (colored && made instanceof ParticleStyle.Particle own) {
					own.potentClient$tint(color.color() | 0xFF000000);
				}
			}
		};
	}

	private static Vec3 place(Minecraft game, String at) {
		Entity target = at.equals("target") ? Happenings.target() : null;
		if (target != null) {
			return target.position().add(0, target.getBbHeight() / 2, 0);
		}
		return at.equals("me") || game.hitResult == null ? game.player.position().add(0, 1, 0) : game.hitResult.getLocation();
	}

	private static Action pop(Read read) {
		Node item = read.text("item");
		Module module = read.module();
		return () -> {
			Minecraft game = Minecraft.getInstance();
			ItemStack stack = game.player == null ? ItemStack.EMPTY : Shape.stack(item.text());
			if (!stack.isEmpty() && module.mayDo()) {
				//? if >=26.3
				game.player.displayItemActivation(stack);
				//? else
				//- game.gameRenderer.displayItemActivation(stack);
				//? end
			}
		};
	}

	private static Action choose(Read read) {
		Node which = Formula.read(read.from().get("if"), read.scope(), Node.Kind.BOOL);
		Row yes = all(read, read.list("do"));
		Row no = all(read, read.list("else"));
		return () -> (which.on() ? yes : no).run();
	}
}
