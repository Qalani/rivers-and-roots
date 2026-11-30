package dev.riversandroots.client.survey;

import dev.riversandroots.network.BeaverSurveyPayload;
import java.util.List;

/** Annotations expire with their live camera session; they never reveal unrelated terrain. */
public final class SurveyBeaverOverlay {
    private static BeaverSurveyPayload latest;

    private SurveyBeaverOverlay() {}

    public static void accept(BeaverSurveyPayload payload) {
        var data = SurveyCameraController.data();
        if (data != null && data.session().equals(payload.session())) latest = payload;
    }

    public static void clear() {
        latest = null;
    }

    public static List<BeaverSurveyPayload.ColonyView> colonies() {
        var data = SurveyCameraController.data();
        return latest == null || data == null || !data.session().equals(latest.session())
                ? List.of()
                : latest.colonies();
    }

    public static String notice() {
        var colonies = colonies();
        if (colonies.isEmpty()) return "";
        var c = colonies.getFirst();
        if (c.phase().equals("planning")) return "Beavers: surveying a suitable basin. " + c.notice();
        return "Beavers: " + c.phase() + " · " + c.work()
                + " work remaining. Blue: planned pool edge. Amber: dam and lodge. " + c.notice();
    }
}
