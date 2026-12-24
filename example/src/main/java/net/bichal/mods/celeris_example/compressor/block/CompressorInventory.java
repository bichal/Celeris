package net.bichal.mods.celeris_example.compressor.block;

import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.jetbrains.annotations.NotNull;

/** The two slots of a compressor. The menu of a client has one of its own, which only mirrors the server's. */
public class CompressorInventory extends ItemStackHandler {

    public static final int INPUT = 0;
    public static final int OUTPUT = 1;
    public static final int SLOTS = 2;

    public CompressorInventory() {
        super(SLOTS);
    }

    @Override
    public boolean isItemValid(int slot, @NotNull ItemStack stack) {
        return slot == INPUT;
    }
}
