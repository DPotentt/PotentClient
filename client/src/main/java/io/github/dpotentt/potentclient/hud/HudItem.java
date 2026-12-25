package io.github.dpotentt.potentclient.hud;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Theme;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/** An element together with its place on the screen. */
public final class HudItem {
	private final Identifier id;
	private final HudElement element;
	private Spot spot;
	private boolean failed;
	/** What a module wants instead of what the player has chosen. It is never saved. */
	private @Nullable Boolean decided;

	HudItem(Identifier id, HudElement element) {
		this.id = id;
		this.element = element;
		this.spot = element.start();
		Set<String> keys = new HashSet<>();
		for (Option<?> option : element.options()) {
			if (!keys.add(option.key())) {
				throw new IllegalArgumentException("The HUD element " + id + " has two options called " + option.key());
			}
		}
	}

	public Identifier id() {
		return this.id;
	}

	public HudElement element() {
		return this.element;
	}

	public Spot spot() {
		return this.spot;
	}

	/** The change is saved with {@link HudLayout#save}. */
	public void spot(Spot to) {
		this.spot = to;
	}

	/** Whether it is one of Potent Client's own, and not from a module or another mod. */
	public boolean isOwn() {
		return this.id.getNamespace().equals(PotentClient.ID) && !this.id.getPath().startsWith("module/");
	}

	/** @param wanted nothing leaves it to the player again */
	public void decide(@Nullable Boolean wanted) {
		this.decided = wanted;
	}

	/** Whether it is on the screen while playing. */
	public boolean isShown() {
		return this.decided == null ? this.spot.visible() : this.decided;
	}

	/** Whether a module has a say in it at the moment. */
	public boolean isDecided() {
		return this.decided != null || this.element.options().stream().anyMatch(Option::isDecided);
	}

	/** Whether it had an error since the game started. It isn't drawn any more, so that the game goes on. */
	public boolean hasFailed() {
		return this.failed;
	}

	/** @return where it is, or nothing if there is nothing to show */
	public @Nullable HudBox measure(HudFrame frame, float screenWidth, float screenHeight) {
		if (this.failed) {
			return null;
		}
		try {
			HudSize size = this.element.size(frame);
			return size.width() > 0 && size.height() > 0 ? this.spot.box(size, screenWidth, screenHeight) : null;
		} catch (RuntimeException | LinkageError e) {
			this.fail(e);
			return null;
		}
	}

	/** @param box what {@link #measure} has said */
	public void draw(HudFrame frame, HudBox box) {
		Canvas canvas = frame.canvas();
		Canvas.Mark before = canvas.mark();
		boolean menu = Theme.menu(false);
		try {
			canvas.zoom(box.left(), box.top(), this.spot.scale());
			this.element.draw(frame);
		} catch (RuntimeException | LinkageError e) {
			this.fail(e);
		} finally {
			canvas.backTo(before);
			Theme.menu(menu);
		}
	}

	/** @param e also what happens when it was made for another version of the game */
	private void fail(Throwable e) {
		this.failed = true;
		PotentClient.LOG.error("The HUD element {} doesn't work. It stays off until the game starts again.", this.id, e);
	}

	/** Its place, size and options from the beginning. */
	public void reset() {
		this.spot = this.element.start();
		this.element.options().forEach(Option::reset);
	}

	/** Only what the player has changed, because a later release of the element may begin with something better. */
	SavedElement save() {
		return new SavedElement(this.spot.equals(this.element.start()) ? null : this.spot, Options.save(this.element.options()));
	}

	/** What is missing or can't be used is as in the beginning. */
	void restore(SavedElement saved) {
		this.reset();
		Spot place = Spot.checked(saved.spot());
		if (place != null) {
			this.spot = place;
		}
		Options.restore(this.element.options(), saved.options(), "The HUD element " + this.id);
	}
}
