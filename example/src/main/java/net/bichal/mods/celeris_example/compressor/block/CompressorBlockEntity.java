package net.bichal.mods.celeris_example.compressor.block;

import net.bichal.mods.celeris.framework.network.ProgressSimulator;
import net.bichal.mods.celeris.framework.ticking.IdleTickFilter;
import net.bichal.mods.celeris_example.compressor.registry.CompressorBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;

/**
 * Turns nine of an item into what nine of it craft into, such as iron ingots
 * into a block of iron.
 *
 * <ul>
 *   <li>{@link IdleTickFilter}: a compressor with nothing to do costs one check
 *       per tick. What wakes it is a change of its inventory.</li>
 *   <li>{@link ProgressSimulator}: the progress is computed from the time it
 *       started when somebody asks for it, instead of counted every tick.</li>
 * </ul>
 */
public final class CompressorBlockEntity extends BlockEntity {

    private static final int PROCESS_TICKS = 100;
    private static final int INPUT_COUNT = 9;

    private final CompressorInventory inventory = new CompressorInventory() {
        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
            idle.forceWake();
        }
    };
    private final RecipeManager.CachedCheck<CraftingInput, CraftingRecipe> recipes = RecipeManager.createCheck(RecipeType.CRAFTING);
    private final IdleTickFilter idle = new IdleTickFilter();
    private final ProgressSimulator progress = new ProgressSimulator();
    /** Ticks already done when this was saved, for the first run after loading it. */
    private int doneBefore;

    public CompressorBlockEntity(BlockPos pos, BlockState state) {
        super(CompressorBlockEntities.COMPRESSOR.get(), pos, state);
    }

    @SuppressWarnings("unused")
    public static void tick(Level level, BlockPos pos, BlockState state, CompressorBlockEntity be) {
        if (be.idle.shouldTick(be.progress.isRunning())) {
            be.work(level);
        }
    }

    private void work(Level level) {
        ItemStack result = result(level);
        long now = level.getGameTime();
        if (result.isEmpty()) {
            progress.stop();
        } else if (!progress.isRunning()) {
            progress.start(now - doneBefore, PROCESS_TICKS);
        } else if (progress.progress(now) >= 1f) {
            progress.stop();
            int made = inventory.getStackInSlot(CompressorInventory.OUTPUT).getCount();
            inventory.setStackInSlot(CompressorInventory.OUTPUT, result.copyWithCount(made + result.getCount()));
            inventory.extractItem(CompressorInventory.INPUT, INPUT_COUNT, false);
        }
        doneBefore = 0;
    }

    /** What the input would become, or nothing: too few items, no recipe, or no room for it. */
    private ItemStack result(Level level) {
        ItemStack input = inventory.getStackInSlot(CompressorInventory.INPUT);
        if (input.getCount() < INPUT_COUNT) {
            return ItemStack.EMPTY;
        }
        CraftingInput grid = CraftingInput.of(3, 3, Collections.nCopies(INPUT_COUNT, input.copyWithCount(1)));
        ItemStack result = recipes.getRecipeFor(grid, level)
                .map(recipe -> recipe.value().assemble(grid, level.registryAccess()))
                .orElse(ItemStack.EMPTY);
        ItemStack output = inventory.getStackInSlot(CompressorInventory.OUTPUT);
        boolean fits = output.isEmpty() || ItemStack.isSameItemSameComponents(output, result)
                && output.getCount() + result.getCount() <= output.getMaxStackSize();
        return fits ? result : ItemStack.EMPTY;
    }

    /** 0 to 1. */
    public float progress() {
        return level == null ? 0f : progress.progress(level.getGameTime());
    }

    public CompressorInventory inventory() {
        return inventory;
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("inventory", inventory.serializeNBT(registries));
        tag.putInt("done", Math.round(progress() * PROCESS_TICKS));
    }

    @Override
    protected void loadAdditional(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        super.loadAdditional(tag, registries);
        inventory.deserializeNBT(registries, tag.getCompound("inventory"));
        doneBefore = tag.getInt("done");
        idle.forceWake();
    }
}
