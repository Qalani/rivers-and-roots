package dev.riversandroots.fishery;

import java.util.UUID;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryWrapper;
import org.jetbrains.annotations.Nullable;

/** One visible, persistent contact. Source inventory custody is never represented by this preview. */
final class RiverDeliveryTransfer {
    enum Result {
        WAITING,
        DONE,
        ABORTED
    }

    final UUID workerId, boatId, receipt;
    final boolean loading;
    private ItemStack offered;
    private int age, greetingAge, greetingType, workerVariant, boatVariant;
    private boolean greeted, transferred;
    private boolean pair;
    private int sourceSlot;
    private int parcelLimit;

    @Nullable
    private UUID cargoOrigin;

    RiverDeliveryTransfer(FisheryDockhandEntity worker, FisherySkiffEntity boat, boolean loading) {
        this(worker, boat, loading, true, boat.deliveryParcelLimit(), null);
    }

    RiverDeliveryTransfer(
            FisheryDockhandEntity worker,
            FisherySkiffEntity boat,
            boolean loading,
            boolean greet,
            int maximum,
            @Nullable UUID origin) {
        workerId = worker.getUuid();
        boatId = boat.getUuid();
        receipt = UUID.randomUUID();
        this.loading = loading;
        greeted = !greet;
        parcelLimit = Math.clamp(maximum, 1, boat.deliveryParcelLimit());
        cargoOrigin = origin;
        offered = (loading ? worker.carriedStack() : firstCargo(boat)).copyWithCount(1);
        pair = !boat.visibleCargoFish(1).isEmpty();
        sourceSlot = pair && ItemStack.areItemsAndComponentsEqual(boat.visibleCargoFish(1), offered) ? 1 : 0;
        greetingType = worker.getCrewPersonality().chooseSocial(worker.getRandom(), true);
        workerVariant = worker.getCrewPersonality().chooseVariant(worker.getRandom());
        boatVariant = boat.getCrewPersonality().replyVariant(boat.getRandom(), workerVariant);
    }

    private RiverDeliveryTransfer(UUID worker, UUID boat, UUID receipt, boolean loading) {
        this.workerId = worker;
        this.boatId = boat;
        this.receipt = receipt;
        this.loading = loading;
    }

    static ItemStack firstCargo(FisherySkiffEntity boat) {
        for (int i = 0; i < boat.size(); i++)
            if (!boat.getStack(i).isEmpty()) return boat.getStack(i).copy();
        return ItemStack.EMPTY;
    }

    boolean transferred() {
        return transferred;
    }

    int age() {
        return age;
    }

    Result tick(FisheryDockhandEntity worker, FisherySkiffEntity boat) {
        if (!workerId.equals(worker.getUuid())
                || !boatId.equals(boat.getUuid())
                || offered.isEmpty()
                || !worker.isAlive()
                || !boat.isAlive()
                || !boat.hasCrew()
                || !boat.docked()) return Result.ABORTED;
        if (!worker.reserveDelivery(boatId)) return Result.WAITING;
        if (!worker.deliveryAt(true)) {
            worker.deliveryGoTo(true);
            return Result.WAITING;
        }
        worker.deliveryHold(FisheryDockhandEntity.COLLECTING, loading);
        worker.deliveryFace(boat.getPos());
        if (!worker.deliveryContactClear(boat)) return Result.WAITING;
        if (!greeted) {
            if (greetingAge == 0 || !worker.socialState().pairedWith(boat)) {
                worker.socialState().interrupt();
                boat.socialState().interrupt();
                worker.socialState().start(greetingType, FisherySocialState.INITIATOR, workerVariant, boat, 240);
                boat.socialState().start(greetingType, FisherySocialState.RESPONDER, boatVariant, worker, 300);
                worker.socialState().setAge(greetingAge);
                boat.socialState().setAge(greetingAge);
            }
            if (++greetingAge
                    < Math.max(
                            FisherySocialState.duration(greetingType, workerVariant),
                            FisherySocialState.duration(greetingType, boatVariant))) return Result.WAITING;
            greeted = true;
            worker.socialState().interrupt();
            boat.socialState().interrupt();
        }
        if (!transferred) {
            if (loading
                    && boat.receivedCargoHandover(receipt, offered) == 0
                    && (!worker.hasCargo() || !ItemStack.areItemsAndComponentsEqual(worker.carriedStack(), offered)))
                return Result.ABORTED;
            if (!loading && !boat.hasHandoverCargo(offered) && !boat.hasHandoverReceipt(receipt)) return Result.ABORTED;
        }
        if (worker.socialType() != FisherySocialState.HANDOFF
                || boat.socialType() != FisherySocialState.HANDOFF
                || !worker.socialState().pairedWith(boat)
                || !boat.socialState().pairedWith(worker)) {
            worker.socialState().interrupt();
            boat.socialState().interrupt();
            worker.socialState()
                    .start(
                            FisherySocialState.HANDOFF,
                            loading ? FisherySocialState.INITIATOR : FisherySocialState.RESPONDER,
                            workerVariant,
                            boat,
                            240);
            boat.socialState()
                    .start(
                            FisherySocialState.HANDOFF,
                            loading ? FisherySocialState.RESPONDER : FisherySocialState.INITIATOR,
                            boatVariant,
                            worker,
                            300);
        }
        if (age < FisherySocialState.HANDOFF_CONTACT_TICK || transferred && age < FisherySocialState.HANDOFF_DURATION)
            age++;
        if (age >= FisherySocialState.HANDOFF_CONTACT_TICK && !transferred) {
            if (loading) {
                int accepted = boat.receivedCargoHandover(receipt, offered);
                if (accepted == 0)
                    accepted = boat.receiveCargoHandover(
                            receipt,
                            worker.carriedStack(),
                            Math.min(parcelLimit, boat.deliveryParcelLimit()),
                            worker.pickupCargoOrigins());
                if (accepted == 0) return Result.WAITING;
                worker.settleDeliveryGiving(receipt, offered, accepted);
                transferred = true;
            } else if (boat.hasHandoverReceipt(receipt)) transferred = true;
            else {
                if (worker.hasCargo()) return Result.WAITING;
                var received =
                        boat.transferCargoParcel(receipt, offered, Math.min(parcelLimit, boat.deliveryParcelLimit()));
                if (received.stack().isEmpty()) return Result.ABORTED;
                if (cargoOrigin == null) worker.setPickedUpCargo(received.stack(), received.origins());
                else worker.setReceivedDeliveryCargo(received.stack(), cargoOrigin);
                transferred = true;
            }
        }
        worker.socialState().setHandover(offered, transferred, age, sourceSlot, pair);
        boat.socialState().setHandover(offered, transferred, age, sourceSlot, pair);
        if (age >= FisherySocialState.HANDOFF_DURATION) {
            worker.releaseDelivery(boatId);
            return Result.DONE;
        }
        return Result.WAITING;
    }

    void cancel(FisheryDockhandEntity worker) {
        worker.releaseDelivery(boatId);
    }

    NbtCompound write(RegistryWrapper.WrapperLookup lookup) {
        NbtCompound tag = new NbtCompound();
        tag.putUuid("Worker", workerId);
        tag.putUuid("Boat", boatId);
        tag.putUuid("Receipt", receipt);
        tag.putBoolean("Loading", loading);
        tag.putBoolean("Transferred", transferred);
        tag.putBoolean("Greeted", greeted);
        tag.putBoolean("Pair", pair);
        tag.putInt("SourceSlot", sourceSlot);
        tag.putInt("Age", age);
        tag.putInt("GreetingAge", greetingAge);
        tag.putInt("GreetingType", greetingType);
        tag.putInt("WorkerVariant", workerVariant);
        tag.putInt("BoatVariant", boatVariant);
        tag.putInt("ParcelLimit", parcelLimit);
        if (cargoOrigin != null) tag.putUuid("CargoOrigin", cargoOrigin);
        if (!offered.isEmpty()) tag.put("Offered", offered.encode(lookup));
        return tag;
    }

    static RiverDeliveryTransfer read(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
        if (!tag.containsUuid("Worker") || !tag.containsUuid("Boat") || !tag.containsUuid("Receipt")) return null;
        var result = new RiverDeliveryTransfer(
                tag.getUuid("Worker"), tag.getUuid("Boat"), tag.getUuid("Receipt"), tag.getBoolean("Loading"));
        result.offered = tag.contains("Offered", NbtElement.COMPOUND_TYPE)
                ? ItemStack.fromNbt(lookup, tag.getCompound("Offered")).orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        if (result.offered.isEmpty()) return null;
        result.transferred = tag.getBoolean("Transferred");
        result.greeted = tag.getBoolean("Greeted");
        result.age = Math.clamp(tag.getInt("Age"), 0, 64);
        result.pair = tag.getBoolean("Pair");
        result.sourceSlot = Math.clamp(tag.getInt("SourceSlot"), 0, 1);
        result.greetingAge = Math.clamp(tag.getInt("GreetingAge"), 0, 120);
        result.greetingType = Math.clamp(tag.getInt("GreetingType"), 1, 8);
        result.workerVariant = Math.floorMod(tag.getInt("WorkerVariant"), 4);
        result.boatVariant = Math.floorMod(tag.getInt("BoatVariant"), 4);
        result.parcelLimit =
                tag.contains("ParcelLimit", NbtElement.INT_TYPE) ? Math.clamp(tag.getInt("ParcelLimit"), 1, 64) : 64;
        result.cargoOrigin = tag.containsUuid("CargoOrigin") ? tag.getUuid("CargoOrigin") : null;
        return result;
    }
}
