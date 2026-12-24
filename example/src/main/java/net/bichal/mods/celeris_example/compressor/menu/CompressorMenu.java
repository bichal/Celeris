package net.bichal.mods.celeris_example.compressor.menu;

import net.bichal.mods.celeris_example.compressor.block.CompressorInventory;
import net.bichal.mods.celeris_example.compressor.registry.CompressorBlocks;
import net.bichal.mods.celeris_example.compressor.registry.CompressorMenus;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.SlotItemHandler;
import org.jetbrains.annotations.NotNull;

import java.util.function.DoubleSupplier;

/** The slots of a compressor and its progress, which the server sends as the menu's only number. */
public final class CompressorMenu extends AbstractContainerMenu {

    static final int INPUT_X = 26;
    static final int OUTPUT_X = 134;
    static final int SLOT_Y = 35;

    /** The progress travels as a whole number, and the game sends no more than 16 bits of it. */
    private static final int SCALE = 10_000;

    private static final int INVENTORY_START = CompressorInventory.SLOTS;
    private static final int HOTBAR_START = INVENTORY_START + 27;
    private static final int END = HOTBAR_START + 9;

    private final ContainerLevelAccess access;
    private final DoubleSupplier progress;
    private final DataSlot syncedProgress = addDataSlot(DataSlot.standalone());

    /** The client's: its slots and its progress are filled in by what the server sends. */
    public CompressorMenu(int id, Inventory playerInventory) {
        this(id, playerInventory, new CompressorInventory(), null, ContainerLevelAccess.NULL);
    }

    public CompressorMenu(int id, Inventory playerInventory, CompressorInventory inventory, DoubleSupplier progress,
                          ContainerLevelAccess access) {
        super(CompressorMenus.COMPRESSOR.get(), id);
        this.access = access;
        this.progress = progress;
        addSlot(new SlotItemHandler(inventory, CompressorInventory.INPUT, INPUT_X, SLOT_Y));
        addSlot(new SlotItemHandler(inventory, CompressorInventory.OUTPUT, OUTPUT_X, SLOT_Y));
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(playerInventory, column + row * 9 + 9, 8 + column * 18, 84 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(playerInventory, column, 8 + column * 18, 142));
        }
    }

    @Override
    public void broadcastChanges() {
        if (progress != null) {
            syncedProgress.set((int) (progress.getAsDouble() * SCALE));
        }
        super.broadcastChanges();
    }

    /** 0 to 1, as of the last message from the server. */
    float syncedProgress() {
        return syncedProgress.get() / (float) SCALE;
    }

    @Override
    public boolean stillValid(@NotNull Player player) {
        return stillValid(access, player, CompressorBlocks.COMPRESSOR.get());
    }

    /** Shift-click: out of the compressor to the player; from the player to the input, or between inventory and hotbar. */
    @Override
    public @NotNull ItemStack quickMoveStack(@NotNull Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        boolean moved = index < INVENTORY_START ? moveItemStackTo(stack, INVENTORY_START, END, true)
                : moveItemStackTo(stack, CompressorInventory.INPUT, CompressorInventory.INPUT + 1, false)
                || (index < HOTBAR_START ? moveItemStackTo(stack, HOTBAR_START, END, false)
                : moveItemStackTo(stack, INVENTORY_START, HOTBAR_START, false));
        if (!moved) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        slot.onTake(player, stack);
        return before;
    }
}
