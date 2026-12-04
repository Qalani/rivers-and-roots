package dev.riversandroots.client.model;

import dev.riversandroots.animation.EaglePose;
import dev.riversandroots.entity.WhiteTailedEagleEntity;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.SinglePartEntityModel;

/** The white-tailed eagle, posed each frame from {@link EaglePose}. Its parts come from WhiteTailedEagleModelData. */
public final class WhiteTailedEagleEntityModel extends SinglePartEntityModel<WhiteTailedEagleEntity> {
    private final ModelPart root;
    private final Map<EaglePose.Part, ModelPart> centre = new EnumMap<>(EaglePose.Part.class),
            left = new EnumMap<>(EaglePose.Part.class),
            right = new EnumMap<>(EaglePose.Part.class);
    private float delta;

    public WhiteTailedEagleEntityModel(ModelPart root) {
        this.root = root;
        ModelPart eagle = root.getChild("eagle"), body = eagle.getChild("body");
        ModelPart neck = body.getChild("neck"), head = neck.getChild("head");
        centre.put(EaglePose.Part.BODY, body);
        centre.put(EaglePose.Part.NECK, neck);
        centre.put(EaglePose.Part.HEAD, head);
        centre.put(EaglePose.Part.JAW, head.getChild("bill").getChild("jaw"));
        centre.put(EaglePose.Part.TAIL, body.getChild("tail"));
        for (String side : new String[] {"left", "right"}) {
            Map<EaglePose.Part, ModelPart> parts = side.equals("left") ? left : right;
            ModelPart wing = body.getChild(side + "_wing"), hand = wing.getChild(side + "_hand");
            ModelPart leg = body.getChild(side + "_leg"), shank = leg.getChild(side + "_shank");
            parts.put(EaglePose.Part.WING, wing);
            parts.put(EaglePose.Part.HAND, hand);
            parts.put(EaglePose.Part.FINGERS, hand.getChild(side + "_fingers"));
            parts.put(EaglePose.Part.LEG, leg);
            parts.put(EaglePose.Part.SHANK, shank);
            parts.put(EaglePose.Part.FOOT, shank.getChild(side + "_foot"));
        }
    }

    @Override
    public ModelPart getPart() {
        return root;
    }

    @Override
    public void animateModel(WhiteTailedEagleEntity eagle, float limbAngle, float limbDistance, float tickDelta) {
        delta = tickDelta;
    }

    @Override
    public void setAngles(
            WhiteTailedEagleEntity eagle,
            float limbAngle,
            float limbDistance,
            float animationProgress,
            float headYaw,
            float headPitch) {
        root.traverse().forEach(ModelPart::resetTransform);
        float[][] pose = EaglePose.pose(new EaglePose.Input(
                eagle.flight(delta),
                eagle.dive(delta),
                eagle.feed(delta),
                eagle.flap(delta),
                eagle.phase(delta),
                eagle.bank(delta),
                headYaw,
                headPitch,
                eagle.getPitch(delta),
                animationProgress));
        for (var part : centre.entrySet())
            apply(part.getValue(), pose[part.getKey().ordinal()]);
        for (var part : left.entrySet())
            apply(part.getValue(), pose[part.getKey().ordinal()]);
        for (var part : right.entrySet())
            apply(part.getValue(), EaglePose.mirror(pose[part.getKey().ordinal()]));
    }

    private static void apply(ModelPart part, float[] angles) {
        part.pitch += angles[EaglePose.PITCH];
        part.yaw += angles[EaglePose.YAW];
        part.roll += angles[EaglePose.ROLL];
        part.pivotX += angles[EaglePose.X];
        part.pivotY += angles[EaglePose.Y];
        part.pivotZ += angles[EaglePose.Z];
    }
}
