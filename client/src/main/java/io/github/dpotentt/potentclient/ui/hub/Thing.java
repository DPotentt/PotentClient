package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * What a card stands for: an element of the HUD, or another feature.
 *
 * @param isOn   whether it is switched on
 * @param failed whether it had an error and stays off for now
 * @param toggle switches it on or off
 * @param open   shows everything that can be set for it
 */
record Thing(Component name, @Nullable Component explanation, Icon icon, BooleanSupplier isOn, BooleanSupplier failed, Runnable toggle, Runnable open) {
}
