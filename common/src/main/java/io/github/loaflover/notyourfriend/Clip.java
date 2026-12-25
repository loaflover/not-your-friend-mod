package io.github.loaflover.notyourfriend;

import java.util.ArrayList;
import java.util.List;

/**
 * A few seconds of real movement. "heading" is the direction of what it was a reaction to, so that it can be turned
 * towards someone else when it is played again.
 */
record Clip(List<Trail.Step> steps, float heading) {
    /** Something plausible for when nothing has been learned yet. */
    static Clip invented(Situation when, java.util.function.IntUnaryOperator random) {
        List<Trail.Step> out = new ArrayList<>();
        int length = when == Situation.HURT ? 16 : 24 + random.applyAsInt(20);
        int crouches = when == Situation.MEET ? 2 + random.applyAsInt(3) : 0;
        int start = 4 + random.applyAsInt(8);
        double back = 0;
        float yaw = 0;
        float pitch = 0;
        float yawTo = 0;
        float pitchTo = 0;
        for (int i = 0; i < length; i++) {
            if (when == Situation.TOGETHER && i % 9 == 0) {
                yawTo = random.applyAsInt(110) - 55;
                pitchTo = random.applyAsInt(35) - 10;
            }
            if (when == Situation.HURT && i < 8) back -= 0.35;
            yaw += (yawTo - yaw) * 0.4F;
            pitch += (pitchTo - pitch) * 0.4F;
            boolean sneak = i >= start && i < start + crouches * 4 && (i - start) % 4 < 2;
            boolean swing = when == Situation.WORK && i % 3 == 0;
            out.add(new Trail.Step(null, 0, 0, back, yaw, when == Situation.WORK ? 25 : pitch, sneak, false, swing, true, 0, null));
        }
        return new Clip(out, 0);
    }
}
