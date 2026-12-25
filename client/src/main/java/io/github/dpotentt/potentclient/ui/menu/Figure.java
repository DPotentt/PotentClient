package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
//? if >=26.2
import net.minecraft.client.model.Model;
//? end
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
//? if <=26.1.2
//- import net.minecraft.client.model.player.PlayerModel;
//? end
//? if >=26.2
import net.minecraft.client.renderer.rendertype.RenderTypes;
//? end
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

/** The player's character. It stands there and looks at the mouse, or at what the keyboard is at. */
final class Figure {
	/** The game draws a model so that its feet are this far above the lower edge of the picture, in blocks. */
	private static final float FEET = 0.101f;
	/** From the feet to the top of the head, in blocks. */
	private static final float TALL = 2;
	/** Degrees. The body is always turned a little towards the buttons, and follows the head for a part of the way. */
	private static final float TURNED = 14;
	private static final float FOLLOWS = 0.3f;
	private static final float FURTHEST_ASIDE = 60;
	private static final float FURTHEST_UP = 38;

	private final Body wide;
	private final Body slim;
	private final Motion yaw = new Motion(0, 0.08f);
	private final Motion pitch = new Motion(0, 0.08f);

	private static final class Body {
		//? if >=26.2
		private final Model.Simple model;
		//? else
		//- private final PlayerModel model;
		//? end
		private final ModelPart head;
		private final ModelPart torso;
		private final ModelPart leftArm;
		private final ModelPart rightArm;
		private final ModelPart leftLeg;
		private final ModelPart rightLeg;

		private Body(EntityModelSet models, ModelLayerLocation layer) {
			ModelPart root = models.bakeLayer(layer);
			//? if >=26.2
			this.model = new Model.Simple(root, RenderTypes::entityTranslucent);
			//? else
			//- this.model = new PlayerModel(root, layer == ModelLayers.PLAYER_SLIM);
			//? end
			this.head = root.getChild("head");
			this.torso = root.getChild("body");
			this.leftArm = root.getChild("left_arm");
			this.rightArm = root.getChild("right_arm");
			this.leftLeg = root.getChild("left_leg");
			this.rightLeg = root.getChild("right_leg");
		}

		/** Which parts of the second layer the player wants to have. */
		private void dress(Options options) {
			this.head.getChild("hat").visible = options.isModelPartEnabled(PlayerModelPart.HAT);
			this.torso.getChild("jacket").visible = options.isModelPartEnabled(PlayerModelPart.JACKET);
			this.leftArm.getChild("left_sleeve").visible = options.isModelPartEnabled(PlayerModelPart.LEFT_SLEEVE);
			this.rightArm.getChild("right_sleeve").visible = options.isModelPartEnabled(PlayerModelPart.RIGHT_SLEEVE);
			this.leftLeg.getChild("left_pants").visible = options.isModelPartEnabled(PlayerModelPart.LEFT_PANTS_LEG);
			this.rightLeg.getChild("right_pants").visible = options.isModelPartEnabled(PlayerModelPart.RIGHT_PANTS_LEG);
		}

		/** The arms move as they do in the game when somebody stands still. */
		private void move(float ticks, float headYaw, float headPitch) {
			// The parts of a model turn the other way around than the whole picture does.
			this.head.yRot = -(float) Math.toRadians(headYaw);
			this.head.xRot = (float) Math.toRadians(headPitch);
			float aside = (float) Math.cos(ticks * 0.09f) * 0.05f + 0.05f;
			float forward = (float) Math.sin(ticks * 0.067f) * 0.05f;
			this.rightArm.zRot = aside;
			this.rightArm.xRot = forward;
			this.leftArm.zRot = -aside;
			this.leftArm.xRot = -forward;
		}
	}

	/** Loads the shapes that the game itself uses for players, so they follow resource packs. */
	Figure(EntityModelSet models) {
		this.wide = new Body(models, ModelLayers.PLAYER);
		this.slim = new Body(models, ModelLayers.PLAYER_SLIM);
	}

	/** How much room it takes to both sides, compared to its height. */
	static float width(float height) {
		return height * 0.56f;
	}

	/**
	 * @param floor  what it stands on
	 * @param height from its feet to the top of its head
	 * @param lookX  what it looks at
	 */
	void draw(Canvas canvas, PlayerSkin skin, float centerX, float floor, float height, float lookX, float lookY) {
		float eyes = floor - height * 0.86f;
		// As if everything on the screen were on a pane in front of it.
		float pane = height * 0.75f;
		float yaw = this.yaw.to(canvas, degrees(lookX - centerX, pane, FURTHEST_ASIDE));
		float pitch = this.pitch.to(canvas, degrees(lookY - eyes, pane, FURTHEST_UP));
		float body = TURNED + yaw * FOLLOWS;

		Body shown = skin.model() == PlayerModelType.SLIM ? this.slim : this.wide;
		shown.dress(Minecraft.getInstance().options);
		shown.move(Motion.isStill() ? 0 : Util.getMillis() / 50f % 100_000, yaw - body, pitch);

		float block = height / TALL;
		int half = (int) Math.ceil(height * 0.45f);
		int x = Math.round(centerX);
		int bottom = Math.round(floor + FEET * block);
		int top = bottom - (int) Math.ceil(height * 1.15f);
		canvas.graphics().skin(shown.model, skin.body().texturePath(), block, -3, body, -1.0625f, x - half, top, x + half, bottom);
	}

	private static float degrees(float aside, float away, float furthest) {
		return Math.clamp((float) Math.toDegrees(Math.atan2(aside, away)), -furthest, furthest);
	}
}
