package net.bichal.mods.celeris.client;

import net.minecraft.client.Minecraft;
//? <26.4
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
//? <1.21.11
import net.minecraft.Util;
//? >=1.21.11 && <26.4
//import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Path;

/**
 * What a mod asks of the game itself, not of a world, in the same way on every version. Where one jar runs on versions
 * that do it differently, what it was not built for is looked up by name. Render thread.
 */
public final class ClientGame {

    //? <26.4 {
    private static java.lang.reflect.Method overlay, show;
    private static java.lang.reflect.Field gui;
    //?}

    private ClientGame() {
    }

    /** Shows a screen, or with null what is behind it. */
    public static void setScreen(Screen screen) {
        var game = Minecraft.getInstance();
        //? >=26.4 {
        /*game.gui.setScreen(screen);
        *///?} else {
        try {
            if (show == null) {
                game.setScreen(screen);
                return;
            }
        } catch (NoSuchMethodError moved) { // from 26.2 on
            // Resolve once, on versions where it moved.
        }
        try {
            if (show == null) show = Gui.class.getMethod("setScreen", Screen.class);
            show.invoke(game.gui, screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("this version of Minecraft shows screens in another way", e);
        }
        //?}
    }

    /** Opens a folder in the system's file manager. */
    public static void openFolder(Path folder) throws IOException {
        //? >=26.4 {
        /*com.mojang.blaze3d.Blaze3D.openPath(folder.toAbsolutePath());
        *///?} else {
        try {
            //? >=1.21 {
            Util.getPlatform().openPath(folder.toAbsolutePath());
            //?} else
            /*Util.getPlatform().openFile(folder.toAbsolutePath().toFile());*/
        } catch (NoSuchMethodError moved) { // from 26.3 on
            try {
                Class.forName("com.mojang.blaze3d.Blaze3D").getMethod("openPath", Path.class)
                        .invoke(null, folder.toAbsolutePath());
            } catch (ReflectiveOperationException e) {
                throw new IOException("this version of Minecraft opens folders in another way", e);
            }
        }
        //?}
    }

    /** Whether the game is loading its resources, behind its loading screen. Render thread. */
    public static boolean isLoading() {
        var game = Minecraft.getInstance();
        //? >=26.4 {
        /*return game.gui.overlay() != null;
        *///?} else {
        try {
            if (overlay == null) return game.getOverlay() != null;
        } catch (NoSuchMethodError moved) { // from 26.2 on
            // Resolve once, on versions where it moved.
        }
        try {
            if (overlay == null) {
                gui = Minecraft.class.getField("gui");
                overlay = gui.get(game).getClass().getMethod("overlay");
            }
            return overlay.invoke(gui.get(game)) != null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("this version of Minecraft shows its loading screen in another way", e);
        }
        //?}
    }
}
