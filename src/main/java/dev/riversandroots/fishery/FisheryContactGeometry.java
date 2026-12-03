package dev.riversandroots.fishery;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * Where two Coglings' hands meet for a hug, a high five, a handshake or a load passed over, in world space. Both
 * partners compute the same meeting point from the same two positions, so their hands land together, and each
 * leans half the remaining gap towards the other.
 */
public record FisheryContactGeometry(
        Vec3d shift, @Nullable Vec3d left, @Nullable Vec3d right, Vec3d meeting, float weight) {
    /** Furthest apart two Coglings can be and still touch hands with a lean. */
    static final double REACH = 1.2, MAX_LEAN = .14;

    @Nullable
    public static FisheryContactGeometry of(int type, FisherySocialAnimation.Pose pose, Vec3d self, Vec3d partner) {
        float weight = pose.contact();
        int hands = pose.contactHands();
        if (!(weight > .001F) || hands == 0) return null;
        Vec3d flat = new Vec3d(partner.x - self.x, 0, partner.z - self.z);
        double distance = flat.length();
        if (distance < 1e-4 || distance > REACH) return null;
        Vec3d toward = flat.multiply(1 / distance), across = new Vec3d(-toward.z, 0, toward.x);
        double gap =
                switch (type) {
                    case FisherySocialState.HUG -> .26;
                    case FisherySocialState.HANDSHAKE -> .34;
                    case FisherySocialState.PASS_LOAD -> .36;
                    default -> .38;
                };
        Vec3d shift = toward.multiply(MathHelper.clamp((distance - gap) * .5, 0, MAX_LEAN) * weight);
        double height =
                switch (type) {
                    case FisherySocialState.HIGH_FIVE -> .56;
                    case FisherySocialState.HUG -> .22;
                    case FisherySocialState.PASS_LOAD -> .204;
                    default -> .20;
                };
        Vec3d meeting =
                new Vec3d((self.x + partner.x) * .5, self.y + height + pose.contactLift(), (self.z + partner.z) * .5);
        Vec3d left = null, right = null;
        if (type == FisherySocialState.HUG) {
            // Round the partner's back, one hand to each side.
            Vec3d around = new Vec3d(partner.x, self.y + height, partner.z).add(toward.multiply(.03));
            left = around.add(across.multiply(-.10));
            right = around.add(across.multiply(.10));
        } else if (type == FisherySocialState.PASS_LOAD) {
            left = meeting.add(across.multiply(-.05));
            right = meeting.add(across.multiply(.05));
        } else {
            if ((hands & FisherySocialAnimation.Pose.RIGHT_HAND) != 0) right = meeting;
            if ((hands & FisherySocialAnimation.Pose.LEFT_HAND) != 0) left = meeting;
        }
        return new FisheryContactGeometry(shift, left, right, meeting, weight);
    }

    /** Where this hand reaches, or null when it takes no part. */
    @Nullable
    public Vec3d hand(boolean rightHand) {
        return rightHand ? right : left;
    }

    /** A load being passed over: from where its carrier holds it to the meeting point, as the hands meet. */
    public Vec3d load(Vec3d held) {
        return held.lerp(meeting, weight);
    }
}
