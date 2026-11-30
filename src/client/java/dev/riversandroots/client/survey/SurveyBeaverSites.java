package dev.riversandroots.client.survey;

import dev.riversandroots.network.BeaverSitesPayload;
import dev.riversandroots.network.RestorationPayload;
import java.util.List;
import java.util.UUID;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Read-only site suggestions scoped to the currently open live survey. */
public final class SurveyBeaverSites {
    public static final int SUITABLE_COLOR = 0xFF8ED69A;
    public static final int NEEDS_RESTORATION_COLOR = 0xFFE7BC71;
    public static final int NEEDS_TREES_COLOR = NEEDS_RESTORATION_COLOR;
    public static final int UNSUITABLE_COLOR = 0xFFE09585;
    public static final int UNEXPLORED_COLOR = 0xFFA4ADB5;
    private static BeaverSitesPayload latest;
    private static BlockPos selectedForage;
    private static UUID scopeSession;
    private static int scopeRange;
    private static long invalidatedRevision = Long.MIN_VALUE;
    private static boolean visible, explicitSelection;

    private SurveyBeaverSites() {}

    public static boolean belongsTo(BeaverSitesPayload payload, RestorationPayload survey) {
        return survey != null
                && survey.status() != RestorationPayload.CLOSED
                && payload.session().equals(survey.session())
                && payload.revision() == survey.revision()
                && payload.range() == survey.range();
    }

    public static void accept(BeaverSitesPayload payload) {
        var survey = SurveyCameraController.data();
        if (!belongsTo(payload, survey) || payload.revision() <= invalidatedRevision) return;
        latest = payload;
        boolean finished =
                payload.status() == BeaverSitesPayload.COMPLETE || payload.status() == BeaverSitesPayload.UNAVAILABLE;
        if (!explicitSelection || finished && selectedIndex() < 0) {
            selectedForage = preferred(payload.sites());
            explicitSelection = false;
        }
        SurveyCameraController.beaverSitesUpdated();
    }

    /** Automatic background rescans preserve selection; the server rebinds their snapshot. */
    public static void surveyUpdated(RestorationPayload survey) {
        if (scopeSession == null || !scopeSession.equals(survey.session()) || scopeRange != survey.range()) {
            latest = null;
            selectedForage = null;
            explicitSelection = false;
            invalidatedRevision = Long.MIN_VALUE;
        }
        scopeSession = survey.session();
        scopeRange = survey.range();
        if (survey.revision() > invalidatedRevision) invalidatedRevision = Long.MIN_VALUE;
    }

    /** Explicit refresh/size changes hide prior recommendations immediately. */
    public static void invalidate() {
        var survey = SurveyCameraController.data();
        latest = null;
        selectedForage = null;
        explicitSelection = false;
        invalidatedRevision = survey == null ? Long.MIN_VALUE : survey.revision();
    }

    public static void clear() {
        latest = null;
        selectedForage = null;
        scopeSession = null;
        scopeRange = 0;
        invalidatedRevision = Long.MIN_VALUE;
        visible = false;
        explicitSelection = false;
    }

    public static void setVisible(boolean value) {
        visible = value;
    }

    public static boolean visible() {
        return visible && SurveyCameraController.isActive();
    }

    @Nullable
    public static BeaverSitesPayload data() {
        return latest != null
                        && belongsTo(latest, SurveyCameraController.data())
                        && latest.revision() > invalidatedRevision
                ? latest
                : null;
    }

    public static List<BeaverSitesPayload.Site> sites() {
        var data = data();
        return data == null ? List.of() : data.sites();
    }

    public static int selectedIndex() {
        if (selectedForage == null) return -1;
        var sites = sites();
        for (int i = 0; i < sites.size(); i++) if (sites.get(i).forage().equals(selectedForage)) return i;
        return -1;
    }

    @Nullable
    public static BeaverSitesPayload.Site selected() {
        int index = selectedIndex();
        return index < 0 ? null : sites().get(index);
    }

    public static void select(int index) {
        var sites = sites();
        if (index < 0 || index >= sites.size()) return;
        selectedForage = sites.get(index).forage();
        explicitSelection = true;
        SurveyCameraController.focusBeaverSite(selectedForage);
    }

    public static void focusNext() {
        var sites = sites();
        if (sites.isEmpty()) return;
        select((selectedIndex() + 1) % sites.size());
    }

    private static BlockPos preferred(List<BeaverSitesPayload.Site> sites) {
        for (var site : sites) if (site.suitability() == BeaverSitesPayload.SUITABLE) return site.forage();
        for (var site : sites) if (site.suitability() == BeaverSitesPayload.NEEDS_RESTORATION) return site.forage();
        return sites.isEmpty() ? null : sites.getFirst().forage();
    }

    public static int color(int suitability) {
        return switch (suitability) {
            case BeaverSitesPayload.SUITABLE -> SUITABLE_COLOR;
            case BeaverSitesPayload.NEEDS_RESTORATION -> NEEDS_RESTORATION_COLOR;
            case BeaverSitesPayload.UNSUITABLE -> UNSUITABLE_COLOR;
            default -> UNEXPLORED_COLOR;
        };
    }

    public static String label(int suitability) {
        return switch (suitability) {
            case BeaverSitesPayload.SUITABLE -> "Suitable";
            case BeaverSitesPayload.NEEDS_RESTORATION -> "Restore river condition";
            case BeaverSitesPayload.UNSUITABLE -> "Not suitable";
            default -> "Terrain not checked";
        };
    }

    public static String label(BeaverSitesPayload.Site site) {
        return site.suitability() == BeaverSitesPayload.SUITABLE && site.earthworks() > 0
                ? "Suitable after earthworks"
                : label(site.suitability());
    }

    public static String progress() {
        var data = data();
        if (data == null) {
            var survey = SurveyCameraController.data();
            return survey != null && survey.status() == RestorationPayload.SCANNING
                    ? "Waiting for the current river survey..."
                    : "Preparing the bank survey...";
        }
        return switch (data.status()) {
            case BeaverSitesPayload.SCANNING -> data.total() == 0
                    ? "Finding candidate banks..."
                    : "Checking banks: " + data.checked() + " / " + data.total();
            case BeaverSitesPayload.COMPLETE -> "Checked " + data.checked() + " of " + data.total()
                    + " candidate banks";
            case BeaverSitesPayload.UNAVAILABLE -> "Beaver survey unavailable";
            default -> "Preparing the bank survey...";
        };
    }

    public static String placementInstruction(BeaverSitesPayload.Site site) {
        return site.suitability() == BeaverSitesPayload.SUITABLE
                ? "Place a Beaver Forage Bundle on the marked bank. The colony will do the shown earthworks before completing its habitat."
                : site.suitability() == BeaverSitesPayload.NEEDS_RESTORATION
                        ? "Improve the connected river to its attraction target, then refresh. The site card shows its score and suggested improvements."
                        : site.suitability() == BeaverSitesPayload.UNEXPLORED
                                ? "Use a table closer to this bank, or load its surroundings, then refresh."
                                : "Choose another bank or address the reported problem, then refresh.";
    }
}
