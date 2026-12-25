package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.features.BoxPreview;
import io.github.dpotentt.potentclient.features.Tooltips;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What is in the box next to the mouse. */
@Mixin(ItemStack.class)
abstract class ItemStackMixin {
	@ModifyReturnValue(method = "getTooltipImage", at = @At("RETURN"))
	private Optional<TooltipComponent> potentClient$picture(Optional<TooltipComponent> picture) {
		return picture.isPresent() ? picture : Optional.ofNullable(Tooltips.picture((ItemStack) (Object) this));
	}

	@Inject(method = "addToTooltip(Lnet/minecraft/core/component/DataComponentType;Lnet/minecraft/world/item/Item$TooltipContext;"
			+ "Lnet/minecraft/world/item/component/TooltipDisplay;Ljava/util/function/Consumer;Lnet/minecraft/world/item/TooltipFlag;)V",
			at = @At("HEAD"), cancellable = true)
	private void potentClient$list(DataComponentType<?> type, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> lines,
			TooltipFlag flag, CallbackInfo info) {
		if (BoxPreview.replacesList(type)) {
			info.cancel();
		}
	}

	@ModifyReturnValue(method = "getTooltipLines", at = @At("RETURN"))
	private List<Component> potentClient$lines(List<Component> lines, Item.TooltipContext context, @Nullable Player player, TooltipFlag flag) {
		// The game's own details have the durability already.
		if (!Features.TOOLTIPS.isOn() || flag.isAdvanced() || lines.isEmpty()) {
			return lines;
		}
		List<Component> all = new ArrayList<>(lines);
		Features.TOOLTIPS.describe((ItemStack) (Object) this, all);
		return all;
	}
}
