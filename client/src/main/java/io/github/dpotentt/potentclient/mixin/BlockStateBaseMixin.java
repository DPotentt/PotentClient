package io.github.dpotentt.potentclient.mixin;

import io.github.dpotentt.potentclient.terrain.Numbered;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Remembers the number that the game has given to a state of a block. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin implements Numbered {
	/** One more than the number, because 0 is what a new state has here. */
	@Unique
	private int potent$numberAndOne;

	@Override
	public int potent$number() {
		int known = this.potent$numberAndOne;
		if (known == 0) {
			known = Block.BLOCK_STATE_REGISTRY.getIdOrThrow((BlockState) (Object) this) + 1;
			this.potent$numberAndOne = known;
		}
		return known - 1;
	}
}
