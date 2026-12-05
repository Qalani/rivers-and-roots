package dev.riversandroots.ecology;

import dev.riversandroots.restoration.core.HabitatForm;
import java.util.Locale;

/** Habitat expectations describe river character, never a hidden health bonus. */
public enum RiverForm implements HabitatForm {
    MEADOW("Meadow river", .65, 3, .025, .16, .16),
    WOODLAND("Woodland river", .60, 3, .045, .12, .20),
    GRAVEL("Gravel river", .27, 2, .012, .25, .15),
    WETLAND("Wetland river", .75, 3, .030, .30, .12),
    COLD("Cold river", .25, 2, .010, .18, .22),
    DRY("Dry-country river", .22, 2, 0, .18, .20);

    private final String title;
    private final double greenery, woody, shallow, deep;
    private final int groups;

    RiverForm(String title, double greenery, int groups, double woody, double shallow, double deep) {
        this.title = title;
        this.greenery = greenery;
        this.groups = groups;
        this.woody = woody;
        this.shallow = shallow;
        this.deep = deep;
    }

    @Override
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Override
    public String title() {
        return title;
    }

    public double greeneryTarget() {
        return greenery;
    }

    public int groupTarget() {
        return groups;
    }

    public double woodyTarget() {
        return woody;
    }

    public double shallowTarget() {
        return shallow;
    }

    public double deepTarget() {
        return deep;
    }

    public boolean wantsCanopy() {
        return this == WOODLAND || this == WETLAND || this == MEADOW;
    }

    public static RiverForm fromId(String value) {
        for (var form : values()) if (form.id().equals(value)) return form;
        return MEADOW;
    }
}
