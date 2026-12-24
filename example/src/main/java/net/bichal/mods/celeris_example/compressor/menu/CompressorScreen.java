package net.bichal.mods.celeris_example.compressor.menu;

import net.bichal.mods.celeris_example.CelerisExample;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.NotNull;

/** The input, a bar that fills with the server's progress, and the output. */
public final class CompressorScreen extends AbstractContainerScreen<CompressorMenu> {

    private static final ResourceLocation BACKGROUND =
            ResourceLocation.fromNamespaceAndPath(CelerisExample.MOD_ID, "textures/gui/container/generic_screen.png");

    private static final int BAR_X = 50;
    private static final int BAR_Y = 38;
    private static final int BAR_WIDTH = 76;
    private static final int BAR_HEIGHT = 10;

    private static final int SHADE = 0xFF373737;
    private static final int LIGHT = 0xFFFFFFFF;
    private static final int SLOT = 0xFF8B8B8B;
    private static final int BAR = 0xFFFAFAFA;

    public CompressorScreen(CompressorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(BACKGROUND, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        sunken(graphics, CompressorMenu.INPUT_X, CompressorMenu.SLOT_Y, 16, 16);
        sunken(graphics, CompressorMenu.OUTPUT_X, CompressorMenu.SLOT_Y, 16, 16);
        sunken(graphics, BAR_X, BAR_Y, BAR_WIDTH, BAR_HEIGHT);
        int x = leftPos + BAR_X;
        int y = topPos + BAR_Y;
        graphics.fill(x, y, x + Math.round(menu.syncedProgress() * BAR_WIDTH), y + BAR_HEIGHT, BAR);
    }

    /** The background has no slots of its own above the player's: an area as the game draws them, with a border of a pixel. */
    private void sunken(GuiGraphics graphics, int x, int y, int width, int height) {
        int left = leftPos + x;
        int top = topPos + y;
        graphics.fill(left - 1, top - 1, left + width, top + height, SHADE);
        graphics.fill(left, top, left + width + 1, top + height + 1, LIGHT);
        graphics.fill(left, top, left + width, top + height, SLOT);
    }

    @Override
    public void render(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
