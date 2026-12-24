//? if fabric || <1.21 {
/*package net.bichal.mods.celeris.client;

import net.bichal.mods.celeris.config.CelerisSettings;
import net.bichal.mods.celeris.config.OtherMods;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/^*
 * Celeris's settings, opened from Mod Menu on Fabric ({@code CelerisModMenu}) and from
 * the mod list on NeoForge before Minecraft 1.21, where NeoForge has no screen of its
 * own for {@code CelerisConfig}. Built from vanilla widgets only; the values are saved
 * when the screen closes.
 ^/
public final class CelerisConfigScreen extends Screen {

    private static final int WIDTH = 200;
    private static final int RANGE = CelerisSettings.MAX_COMPRESSION_LEVEL - CelerisSettings.MIN_COMPRESSION_LEVEL;

    private final Screen parent;
    private int level = CelerisSettings.compressionLevel();
    private boolean fastGameCompression;
    private final Save save;

    /^* Where the settings go: the file of the loader. ^/
    public interface Save {
        void settings(int compressionLevel, boolean fastGameCompression);
    }

    public CelerisConfigScreen(Screen parent, boolean fastGameCompression, Save save) {
        super(Component.translatable("celeris.configuration.title"));
        this.parent = parent;
        this.fastGameCompression = fastGameCompression;
        this.save = save;
    }

    @Override
    protected void init() {
        int x = this.width / 2 - WIDTH / 2;
        int y = this.height / 2 - 42;
        addRenderableWidget(new StringWidget(x, y - 24, WIDTH, 9, this.title, this.font));
        LevelSlider slider = new LevelSlider(x, y, WIDTH, 20);
        slider.setTooltip(Tooltip.create(Component.translatable("celeris.configuration.compressionLevel.tooltip")));
        addRenderableWidget(slider);
        // A mod that already does one of the two keeps it, and one that does both leaves nothing to turn on.
        String packets = OtherMods.packets(), chunks = OtherMods.chunks();
        Component left = packets != null && chunks != null
                ? Component.translatable("celeris.configuration.fastGameCompression.leftBoth", packets, chunks)
                : packets != null ? Component.translatable("celeris.configuration.fastGameCompression.leftPackets", packets)
                : chunks != null ? Component.translatable("celeris.configuration.fastGameCompression.leftChunks", chunks) : null;
        if (left != null) {
            addRenderableWidget(new StringWidget(this.width / 2 - 155, y + 46, 310, 9, left.copy().withStyle(ChatFormatting.GOLD), this.font));
        }
        Button fast = addRenderableWidget(Button.builder(fastGameCompressionLabel(), button -> {
                    this.fastGameCompression = !this.fastGameCompression;
                    button.setMessage(fastGameCompressionLabel());
                })
                .bounds(x, y + 24, WIDTH, 20)
                .tooltip(Tooltip.create(Component.translatable("celeris.configuration.fastGameCompression.tooltip")))
                .build());
        fast.active = packets == null || chunks == null;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(x, y + 60, WIDTH, 20)
                .build());
    }

    @Override
    public void onClose() {
        this.save.settings(this.level, this.fastGameCompression);
        //? if >=26.4 {
        /^Minecraft.getInstance().gui.setScreen(this.parent);
        ^///?} else {
        try {
            Minecraft.getInstance().setScreen(this.parent);
        } catch (NoSuchMethodError moved) { // from 26.2 on
            try {
                Gui.class.getMethod("setScreen", Screen.class).invoke(Minecraft.getInstance().gui, this.parent);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("this version of Minecraft shows screens in another way", e);
            }
        }
        //?}
    }

    private Component fastGameCompressionLabel() {
        return CommonComponents.optionStatus(Component.translatable("celeris.configuration.fastGameCompression"),
                this.fastGameCompression);
    }

    private static Component levelLabel(int level) {
        Component value = level == 0
                ? Component.translatable("celeris.configuration.compressionLevel.off")
                : Component.literal(Integer.toString(level));
        return Component.translatable("celeris.configuration.compressionLevel.value",
                Component.translatable("celeris.configuration.compressionLevel"), value);
    }

    private final class LevelSlider extends AbstractSliderButton {

        LevelSlider(int x, int y, int width, int height) {
            super(x, y, width, height, levelLabel(level),
                    (double) (level - CelerisSettings.MIN_COMPRESSION_LEVEL) / RANGE);
        }

        @Override
        protected void updateMessage() {
            setMessage(levelLabel(level));
        }

        @Override
        protected void applyValue() {
            level = CelerisSettings.MIN_COMPRESSION_LEVEL + (int) Math.round(this.value * RANGE);
        }
    }
}
*///?}
