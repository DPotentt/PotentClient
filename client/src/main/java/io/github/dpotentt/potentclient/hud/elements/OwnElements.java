package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.HudLayout;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** All elements that Potent Client brings. */
public final class OwnElements {
	private static final Map<HudItem, OwnElement> ALL = new LinkedHashMap<>();

	private OwnElements() {
	}

	public static void addTo(HudLayout layout) {
		for (OwnElement element : List.of(new FrameRate(), new Coordinates(), new Armor(), new ClickRate(), new Ping(), new Keystrokes(), new Compass(),
				new Effects(), new ItemCounter(), new InventoryView(), new LookedAt(), new HorseStats(), new StopwatchElement(), new FightTexts.Combo(),
				new FightTexts.Reach(), new SmallTexts.ViewAngles(), new SmallTexts.Clock(), new SmallTexts.WorldTime(), new SmallTexts.PlayTime(),
				new SmallTexts.Memory(), new SmallTexts.Speed(), new SmallTexts.ServerAddress(), new SmallTexts.Light(), new SmallTexts.HeightLimit(),
				new SmallTexts.Movement(), new FrameGraph())) {
			ALL.put(layout.add(PotentClient.id(element.id()), element), element);
		}
	}

	public static List<KeyMapping> keys() {
		return List.of(StopwatchElement.START, StopwatchElement.RESET);
	}

	public static void checkKeys() {
		StopwatchElement.checkKeys();
	}

	/** Called 20 times a second while there is a world. */
	public static void tick(Minecraft game, boolean shown) {
		Fight.tick(game.player);
		ALL.forEach((item, element) -> {
			boolean visible = shown && item.isShown() && !item.hasFailed();
			if (visible) {
				element.tick();
			}
			if (element instanceof Effects list) {
				Effects.replaces(visible, list);
			}
		});
	}
}
