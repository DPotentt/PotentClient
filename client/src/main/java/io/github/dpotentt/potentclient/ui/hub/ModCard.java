package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Picture;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Card;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.Person;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** A mod that is running, with its icon and its version. Everything about it opens when it is pressed. */
final class ModCard extends Card {
	private static final int ICON = 18;

	private final ModContainer mod;
	private final ModIcons icons;
	private final Consumer<ModContainer> open;
	private final Component version;
	private final @Nullable Component summary;
	private final Component letter;
	private final String searched;

	ModCard(ModContainer mod, ModIcons icons, Consumer<ModContainer> open) {
		super(Component.literal(mod.getMetadata().getName()));
		ModMetadata about = mod.getMetadata();
		this.mod = mod;
		this.icons = icons;
		this.open = open;
		this.version = Component.literal(about.getVersion().getFriendlyString());
		String description = about.getDescription().strip().replaceAll("\\s+", " ");
		this.summary = description.isEmpty() ? null : Component.literal(description);
		String name = about.getName();
		this.letter = Component.literal(name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT));
		StringBuilder words = new StringBuilder(about.getId()).append('\n').append(about.getDescription());
		for (Person author : about.getAuthors()) {
			words.append('\n').append(author.getName());
		}
		this.searched = words.toString().toLowerCase(Locale.ROOT);
	}

	@Override
	protected @Nullable Component explanation() {
		return this.summary;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.open.accept(this.mod);
	}

	@Override
	public int matches(String[] words) {
		String name = this.getMessage().getString().toLowerCase(Locale.ROOT);
		boolean inName = true;
		for (String word : words) {
			if (!name.contains(word) && !this.searched.contains(word)) {
				return 0;
			}
			inName &= name.contains(word);
		}
		return inName ? 2 : 1;
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		this.drawFrame(canvas, lit, 0);
		float x = this.getX() + 6;
		float middle = this.getY() + this.getHeight() / 2f;
		Picture icon = this.icons.of(this.mod);
		if (icon != null) {
			canvas.picture(icon, x, middle - ICON / 2f, ICON, 3);
		} else {
			canvas.hexagon(x + ICON / 2f, middle, ICON, Paint.of(0xFF221B2E), Paint.of(0x40A855F7));
			canvas.textCentered(Type.STRONG, this.letter, x + ICON / 2f, middle, Palette.PURPLE_LIGHT);
		}
		float end = this.getRight() - 7;
		this.drawName(canvas, Type.STRONG, x + ICON + 6, end, middle - 5, Palette.mix(Palette.TEXT, Palette.WHITE, lit));
		canvas.text(Type.SMALL, canvas.fit(Type.SMALL, this.version, end - x - ICON - 6), x + ICON + 6, middle + 5.5f, Palette.MUTED);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		this.defaultButtonNarrationText(output);
		output.add(NarratedElementType.POSITION, CommonComponents.joinForNarration(this.version,
				this.summary == null ? CommonComponents.EMPTY : this.summary));
	}
}
