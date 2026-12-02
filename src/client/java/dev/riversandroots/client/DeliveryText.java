package dev.riversandroots.client;

import net.minecraft.client.resource.language.I18n;

/**
 * Route status wording for landings and depots. A Wagon Depot uses its own overland text where the river text
 * would speak of water, skiffs or landings, and the shared text everywhere else.
 */
public final class DeliveryText {
    private DeliveryText() {}

    public static String status(int status, boolean land) {
        return key("status.", "land_status.", status, land);
    }

    public static String hint(int status, boolean land) {
        return key("status_hint.", "land_status_hint.", status, land);
    }

    private static String key(String river, String road, int status, boolean land) {
        String overland = "delivery.riversandroots." + road + status;
        return land && I18n.hasTranslation(overland) ? overland : "delivery.riversandroots." + river + status;
    }
}
