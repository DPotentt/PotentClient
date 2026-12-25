package io.github.dpotentt.potentclient.ui.hub;

import com.google.common.collect.ImmutableList;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.UnsupportedGraphicsWarningScreen;
import net.minecraft.client.gui.screens.options.UnsupportedGraphicsWarningScreen.ButtonOption;
import net.minecraft.client.renderer.GpuWarnlistManager;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The question that the game has for its best transparency on graphics cards with known problems. In this version,
 * nothing in the game itself brings it up any more, but another mod can.
 */
final class GraphicsWarning {
	private GraphicsWarning() {
	}

	/** @return whether the last change needs the question, which is open now */
	static boolean showIfNeeded(Minecraft game, Screen back) {
		GpuWarnlistManager warnings = game.getGpuWarnlistManager();
		if (!warnings.isShowingWarning()) {
			return false;
		}
		Component option = Component.translatable("options.improvedTransparency").withStyle(ChatFormatting.ITALIC);
		List<Component> message = new ArrayList<>();
		message.add(Component.translatable("options.graphics.warning.message", option, option));
		message.add(CommonComponents.NEW_LINE);
		add(message, "options.graphics.warning.renderer", warnings.getRendererWarnings());
		add(message, "options.graphics.warning.vendor", warnings.getVendorWarnings());
		add(message, "options.graphics.warning.version", warnings.getVersionWarnings());
		game.gui.setScreen(new UnsupportedGraphicsWarningScreen(
				Component.translatable("options.graphics.warning.title").withStyle(ChatFormatting.RED),
				message,
				ImmutableList.of(
						new ButtonOption(Component.translatable("options.graphics.warning.accept"), button -> {
							game.options.improvedTransparency().set(true);
							game.levelExtractor.allChanged();
							answer(game, warnings, back);
						}),
						new ButtonOption(Component.translatable("options.graphics.warning.cancel"), button -> {
							game.options.improvedTransparency().set(false);
							answer(game, warnings, back);
						}))));
		return true;
	}

	private static void answer(Minecraft game, GpuWarnlistManager warnings, Screen back) {
		warnings.dismissWarning();
		game.gui.setScreen(back);
	}

	private static void add(List<Component> message, String key, @Nullable String details) {
		if (details != null) {
			message.add(CommonComponents.NEW_LINE);
			message.add(Component.translatable(key, details).withStyle(ChatFormatting.GRAY));
		}
	}
}
