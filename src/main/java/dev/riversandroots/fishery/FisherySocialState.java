package dev.riversandroots.fishery;

import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/** Compact per-person social state. No world-wide registry, searches or client-owned clocks. */
public final class FisherySocialState {
    public static final int NONE = 0,
            WAVE = 1,
            HAT_TIP = 2,
            NOD = 3,
            CHEER = 4,
            CHAT = 5,
            BANTER = 6,
            SHRUG = 7,
            SHOW_CATCH = 8,
            HANDOFF = 9,
            // Carrier's Hut traffic: asking for room and every way of giving it.
            MAKE_WAY = 10,
            STEP_ASIDE = 11,
            HUG = 12,
            HIGH_FIVE = 13,
            HANDSHAKE = 14,
            SQUABBLE = 15,
            PASS_LOAD = 16,
            // Hut-mates at a loose end: rock, paper, scissors.
            HAND_GAME = 17,
            LAST = HAND_GAME;
    public static final int INITIATOR = 0, RESPONDER = 1;
    /** Two porters' hands meet the load half-way through a pass, when it changes hands for real. */
    public static final int PASS_CONTACT_TICK = 30;

    private static final int TYPE_BITS = 5, TYPE_MASK = (1 << TYPE_BITS) - 1;
    public static final int HANDOFF_CONTACT_TICK = 36, HANDOFF_DURATION = 64;
    private static final int MAX_COOLDOWN = 2400;

    record Keys(
            TrackedData<Integer> event,
            TrackedData<Integer> age,
            TrackedData<Integer> partner,
            TrackedData<Float> lookYaw,
            TrackedData<ItemStack> handover,
            TrackedData<Boolean> transferred,
            TrackedData<Integer> handoverLayout) {
        void initialize(DataTracker.Builder builder) {
            builder.add(event, 0);
            builder.add(age, 0);
            builder.add(partner, -1);
            builder.add(lookYaw, 0F);
            builder.add(handover, ItemStack.EMPTY);
            builder.add(transferred, false);
            builder.add(handoverLayout, 0);
        }
    }

    static Keys register(Class<? extends Entity> type) {
        return new Keys(
                DataTracker.registerData(type, TrackedDataHandlerRegistry.INTEGER),
                DataTracker.registerData(type, TrackedDataHandlerRegistry.INTEGER),
                DataTracker.registerData(type, TrackedDataHandlerRegistry.INTEGER),
                DataTracker.registerData(type, TrackedDataHandlerRegistry.FLOAT),
                DataTracker.registerData(type, TrackedDataHandlerRegistry.ITEM_STACK),
                DataTracker.registerData(type, TrackedDataHandlerRegistry.BOOLEAN),
                DataTracker.registerData(type, TrackedDataHandlerRegistry.INTEGER));
    }

    private final Entity owner;
    private final Keys keys;
    private final FisheryCrewAudio audio;
    private @Nullable UUID partner;
    private int previousAge, cooldown, handoverSilence;

    FisherySocialState(Entity owner, Keys keys) {
        this.owner = owner;
        this.keys = keys;
        audio = new FisheryCrewAudio(owner);
    }

    FisheryCrewAudio audio() {
        return audio;
    }

    private DataTracker tracker() {
        return owner.getDataTracker();
    }

    public static int duration(int type, int variant) {
        int base =
                switch (type) {
                    case WAVE -> 56;
                    case HAT_TIP -> 48;
                    case NOD -> 40;
                    case CHEER -> 64;
                    case CHAT -> 88;
                    case BANTER -> 96;
                    case SHRUG -> 60;
                    case SHOW_CATCH -> 72;
                    case HANDOFF -> HANDOFF_DURATION;
                    case MAKE_WAY -> 52;
                    case STEP_ASIDE -> 44;
                    case HUG -> 66;
                    case HIGH_FIVE -> 40;
                    case HANDSHAKE -> 54;
                    case SQUABBLE -> 104;
                    case PASS_LOAD -> 60;
                    case HAND_GAME -> 92;
                    default -> 0;
                };
        // Contact gestures keep one length so both partners' hands meet on the same tick.
        boolean fixed = type == NONE || type == HANDOFF || contact(type);
        return base + (fixed ? 0 : Math.floorMod(variant, 4) * 4);
    }

    /** Gestures where two Coglings' hands actually meet: both play the same clock. */
    public static boolean contact(int type) {
        return type == HUG || type == HIGH_FIVE || type == HANDSHAKE || type == PASS_LOAD || type == HAND_GAME;
    }

    /** True for every gesture type this build knows. */
    public static boolean known(int type) {
        return type > NONE && type <= LAST;
    }

    int type() {
        return tracker().get(keys.event()) & TYPE_MASK;
    }

    int role() {
        return (tracker().get(keys.event()) >>> TYPE_BITS) & 1;
    }

    int variant() {
        return (tracker().get(keys.event()) >>> TYPE_BITS + 1) & 3;
    }

    private static int pack(int type, int role, int variant) {
        return Math.clamp(type, NONE, LAST)
                | Math.clamp(role, 0, 1) << TYPE_BITS
                | Math.floorMod(variant, 4) << TYPE_BITS + 1;
    }

    int duration() {
        return duration(type(), variant());
    }

    int age() {
        return tracker().get(keys.age());
    }

    float age(float delta) {
        return MathHelper.lerp(Math.clamp(delta, 0, 1), Math.min(previousAge, age()), age());
    }

    int partnerId() {
        return tracker().get(keys.partner());
    }

    float lookYaw() {
        return tracker().get(keys.lookYaw());
    }

    ItemStack handover() {
        return tracker().get(keys.handover()).copy();
    }

    boolean transferred() {
        return tracker().get(keys.transferred());
    }

    int handoverSlot() {
        return (tracker().get(keys.handoverLayout()) >>> 1) & 1;
    }

    boolean handoverPair() {
        return (tracker().get(keys.handoverLayout()) & 1) != 0;
    }

    boolean active() {
        return type() != NONE && age() < duration();
    }

    boolean ready() {
        return !active() && cooldown == 0;
    }

    boolean holdsMovement() {
        int type = type();
        return active()
                && (type == CHAT
                        || type == BANTER
                        || type == SHOW_CATCH
                        || type == HANDOFF
                        || type == MAKE_WAY
                        || type == SQUABBLE
                        || contact(type));
    }

    /** Remaining ticks of the current gesture, or 0 when none is playing. */
    int remaining() {
        return active() ? duration() - age() : 0;
    }

    boolean pairedWith(Entity entity) {
        return partner != null && partner.equals(entity.getUuid());
    }

    @Nullable
    Entity partnerEntity() {
        return owner.getWorld() instanceof ServerWorld world && partner != null ? world.getEntity(partner) : null;
    }

    void start(int type, int role, int variant, Entity other, int cooldownTicks) {
        audio.beginSocial();
        partner = other.getUuid();
        previousAge = 0;
        handoverSilence = 0;
        cooldown = Math.clamp(cooldownTicks, 0, MAX_COOLDOWN);
        tracker().set(keys.event(), pack(type, role, variant));
        tracker().set(keys.age(), 0);
        tracker().set(keys.partner(), other.getId());
        tracker().set(keys.handover(), ItemStack.EMPTY);
        tracker().set(keys.transferred(), false);
        lookAt(other);
    }

    void setHandover(ItemStack stack, boolean transferred, int ticks, int slot, boolean pair) {
        if (type() != HANDOFF) return;
        handoverSilence = 0;
        ItemStack preview = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        if (!ItemStack.areEqual(tracker().get(keys.handover()), preview))
            tracker().set(keys.handover(), preview);
        tracker().set(keys.transferred(), transferred);
        tracker().set(keys.handoverLayout(), (pair ? 1 : 0) | (Math.clamp(slot, 0, 1) << 1));
        setAge(ticks);
        audio.handover(role(), variant(), age(), transferred);
    }

    void setAge(int ticks) {
        previousAge = age();
        tracker().set(keys.age(), Math.clamp(ticks, 0, duration()));
    }

    void tick() {
        previousAge = age();
        if (!(owner.getWorld() instanceof ServerWorld)) return;
        audio.tick();
        if (cooldown > 0) cooldown--;
        if (type() == NONE) return;
        Entity other = partnerEntity();
        if (other == null
                || !other.isAlive()
                || other.getWorld() != owner.getWorld()
                || owner.squaredDistanceTo(other) > 100) {
            clear();
            return;
        }
        if (partnerId() != other.getId()) tracker().set(keys.partner(), other.getId());
        if ((owner.age & 3) == 0) lookAt(other);
        // The collecting worker alone owns the shared handoff clock, including after contact.
        if (type() != HANDOFF) {
            tracker().set(keys.age(), age() + 1);
            if (!active()) clear();
            else audio.social(type(), role(), variant(), age());
        } else if (++handoverSilence > 10) interrupt();
    }

    private void lookAt(Entity other) {
        Vec3d direction = other.getPos().subtract(owner.getPos());
        if (direction.horizontalLengthSquared() > .00001)
            tracker().set(keys.lookYaw(), (float) Math.toDegrees(Math.atan2(-direction.x, -direction.z)));
    }

    void clear() {
        partner = null;
        previousAge = 0;
        handoverSilence = 0;
        tracker().set(keys.event(), 0);
        tracker().set(keys.age(), 0);
        tracker().set(keys.partner(), -1);
        tracker().set(keys.handover(), ItemStack.EMPTY);
        tracker().set(keys.transferred(), false);
    }

    void interrupt() {
        Entity other = partnerEntity();
        FisherySocialState peer = of(other);
        if (peer != null && peer.pairedWith(owner)) peer.clear();
        clear();
    }

    static @Nullable FisherySocialState of(@Nullable Entity entity) {
        return entity instanceof FisherySkiffEntity skiff
                ? skiff.socialState()
                : entity instanceof FisheryDockhandEntity worker ? worker.socialState() : null;
    }

    static boolean startPair(Entity first, Entity second, int type, int variant, int replyVariant, int cooldown) {
        FisherySocialState a = of(first), b = of(second);
        if (a == null
                || b == null
                || !a.ready()
                || !b.ready()
                || !first.isAlive()
                || !second.isAlive()
                || first.getWorld() != second.getWorld()
                || first.squaredDistanceTo(second) > 25) return false;
        a.start(type, INITIATOR, variant, second, cooldown);
        b.start(type, RESPONDER, replyVariant, first, cooldown + 60 + replyVariant * 17);
        return true;
    }

    /**
     * Starts a gesture for two Coglings at once whatever they were doing, for the moments the porters themselves
     * decide on: asking for room, a hug in the doorway, a load passed over.
     */
    static boolean force(Entity first, Entity second, int type, int variant, int replyVariant, int cooldown) {
        FisherySocialState a = of(first), b = of(second);
        if (a == null || b == null || !first.isAlive() || !second.isAlive() || first.getWorld() != second.getWorld())
            return false;
        a.interrupt();
        b.interrupt();
        a.start(type, INITIATOR, variant, second, cooldown);
        b.start(type, RESPONDER, replyVariant, first, cooldown + 40);
        return true;
    }

    /** One Cogling's own gesture towards someone, a player or a mob, who has no gestures of their own. */
    void startAlone(int type, int variant, Entity other, int cooldown) {
        interrupt();
        start(type, INITIATOR, variant, other, cooldown);
    }

    void write(NbtCompound root) {
        NbtCompound nbt = new NbtCompound();
        nbt.putInt("Type", type());
        nbt.putInt("Role", role());
        nbt.putInt("Variant", variant());
        nbt.putInt("Age", age());
        nbt.putInt("Cooldown", cooldown);
        if (partner != null) nbt.putUuid("Partner", partner);
        nbt.putFloat("LookYaw", lookYaw());
        nbt.putBoolean("Transferred", transferred());
        nbt.putInt("Layout", tracker().get(keys.handoverLayout()));
        if (!handover().isEmpty()) nbt.put("Preview", handover().encode(owner.getRegistryManager()));
        root.put("FisherySocial", nbt);
    }

    void read(NbtCompound root) {
        clear();
        cooldown = 0;
        if (!root.contains("FisherySocial", NbtElement.COMPOUND_TYPE)) return;
        NbtCompound nbt = root.getCompound("FisherySocial");
        // Saves before the Carrier's Hut gestures packed four type bits, one role bit and two variant bits.
        int event = nbt.getInt("Event");
        boolean current = nbt.contains("Type", NbtElement.INT_TYPE);
        int type = current ? nbt.getInt("Type") : event & 15;
        int role = current ? nbt.getInt("Role") : event >>> 4 & 1;
        int variant = current ? nbt.getInt("Variant") : event >>> 5 & 3;
        cooldown = Math.clamp(nbt.getInt("Cooldown"), 0, MAX_COOLDOWN);
        if (!known(type) || !nbt.containsUuid("Partner")) return;
        partner = nbt.getUuid("Partner");
        tracker().set(keys.event(), pack(type, role, variant));
        tracker().set(keys.age(), Math.clamp(nbt.getInt("Age"), 0, duration()));
        previousAge = age();
        float yaw = nbt.getFloat("LookYaw");
        tracker().set(keys.lookYaw(), Float.isFinite(yaw) ? yaw : 0);
        tracker().set(keys.transferred(), nbt.getBoolean("Transferred"));
        tracker().set(keys.handoverLayout(), nbt.getInt("Layout") & 3);
        if (type == HANDOFF && nbt.contains("Preview", NbtElement.COMPOUND_TYPE))
            tracker()
                    .set(
                            keys.handover(),
                            ItemStack.fromNbt(owner.getRegistryManager(), nbt.getCompound("Preview"))
                                    .orElse(ItemStack.EMPTY)
                                    .copyWithCount(1));
        audio.restoreHandover(age(), transferred());
        if (!active()) clear();
    }
}
