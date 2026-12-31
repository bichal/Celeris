package net.bichal.mods.celeris.client.gl;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL33;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.IntBuffer;

/**
 * Everything that drawing something of one's own changes in OpenGL, as it was: the game and other mods keep their own notes of that
 * state and would not know. While one is open, the state is set for drawing over a whole target: no blending,
 * depth, scissor, culling or anything else in the way, pixels packed and unpacked without gaps, and a vertex
 * array without attributes. Render thread.
 */
public final class GlState implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/GlState");

    /** Texture units that are put back, from the first. */
    public static final int UNITS = 2;
    private static final int[] SWITCHES = {GL11.GL_DEPTH_TEST, GL11.GL_CULL_FACE, GL11.GL_SCISSOR_TEST,
            GL11.GL_STENCIL_TEST, GL11.GL_COLOR_LOGIC_OP, GL30.GL_RASTERIZER_DISCARD, GL30.GL_FRAMEBUFFER_SRGB,
            GL13.GL_SAMPLE_ALPHA_TO_COVERAGE, GL13.GL_SAMPLE_COVERAGE, GL32.GL_SAMPLE_MASK};
    private static final int[] PIXELS = {GL11.GL_PACK_ALIGNMENT, GL11.GL_PACK_ROW_LENGTH, GL11.GL_PACK_SKIP_ROWS,
            GL11.GL_PACK_SKIP_PIXELS, GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS,
            GL11.GL_UNPACK_SKIP_PIXELS};

    private static final IntBuffer QUERY = BufferUtils.createIntBuffer(4);
    private static int emptyArray;

    private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int vertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int drawTarget = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    private final int readTarget = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int packBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
    private final int unpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
    private final int activeUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    private final int x, y, width, height, polygonMode;
    private final boolean red, green, blue, alpha;
    private final int[] pixels = new int[PIXELS.length];
    private int enabled;
    private final int[] textures = new int[UNITS], samplers = new int[UNITS];
    private final boolean hasSamplers = GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_sampler_objects;

    private final boolean blend = GL30.glIsEnabledi(GL11.GL_BLEND, 0);

    public GlState() {
        this(true);
    }

    /** A draw with its own attributes supplies its own vertex array. */
    public GlState(boolean needEmptyArray) {
        // A driver query can block. Keep Java arrays out of critical JNI calls.
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, QUERY);
        x = QUERY.get(0);
        y = QUERY.get(1);
        width = QUERY.get(2);
        height = QUERY.get(3);
        GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, QUERY);
        red = QUERY.get(0) != 0;
        green = QUERY.get(1) != 0;
        blue = QUERY.get(2) != 0;
        alpha = QUERY.get(3) != 0;
        GL11.glGetIntegerv(GL11.GL_POLYGON_MODE, QUERY);
        polygonMode = QUERY.get(0);
        for (int i = 0; i < SWITCHES.length; i++) {
            if (GL11.glIsEnabled(SWITCHES[i])) {
                enabled |= 1 << i;
                GL11.glDisable(SWITCHES[i]);
            }
        }
        for (int i = 0; i < PIXELS.length; i++) {
            pixels[i] = GL11.glGetInteger(PIXELS[i]);
            int value = tight(PIXELS[i]);
            if (pixels[i] != value) GL11.glPixelStorei(PIXELS[i], value);
        }
        for (int unit = UNITS - 1; unit >= 0; unit--) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            textures[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            if (hasSamplers) {
                samplers[unit] = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
                if (samplers[unit] != 0) GL33.glBindSampler(unit, 0);
            }
        }
        if (blend) {
            GL30.glDisablei(GL11.GL_BLEND, 0);
        }
        if (!(red && green && blue && alpha)) GL30.glColorMaski(0, true, true, true, true);
        if (polygonMode != GL11.GL_FILL) {
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
        }
        if (packBuffer != 0) GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        if (unpackBuffer != 0) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        if (needEmptyArray) {
            if (emptyArray == 0) {
                emptyArray = GL30.glGenVertexArrays();
            }
            GL30.glBindVertexArray(emptyArray);
        }
    }

    /**
     * Whether the current program can be changed and put back. One the game has deleted, as it does with all of them
     * in a reload, lives on until another is used; it could not be put back then, and its name could go to a new one
     * that the game believes to be current. By the next frame the game has moved on.
     */
    public static boolean canDraw() {
        int current = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        return current == 0 || GL20.glGetProgrami(current, GL20.GL_DELETE_STATUS) == GL11.GL_FALSE;
    }

    /** Forgets the errors of others, which would be taken for those of what comes next. */
    public static void clearErrors() {
        for (int i = 0; i < 16 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
            LOGGER.trace("an error from before");
        }
    }

    /** Rows of pixels one after the other, from the start. */
    public static void tightPixels() {
        for (int name : PIXELS) {
            GL11.glPixelStorei(name, tight(name));
        }
    }

    private static int tight(int name) {
        return name == GL11.GL_PACK_ALIGNMENT || name == GL11.GL_UNPACK_ALIGNMENT ? 1 : 0;
    }

    @Override
    public void close() {
        if (GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) != program) {
            GL20.glUseProgram(program);
        }
        GL30.glBindVertexArray(vertexArray);
        if (drawTarget == readTarget) {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, drawTarget);
        } else {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawTarget);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readTarget);
        }
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, packBuffer);
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
        for (int unit = 0; unit < UNITS; unit++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textures[unit]);
            if (hasSamplers) {
                GL33.glBindSampler(unit, samplers[unit]);
            }
        }
        GL13.glActiveTexture(activeUnit);
        GL11.glViewport(x, y, width, height);
        // The caller may have enabled any of these inside the scope.
        if (blend) GL30.glEnablei(GL11.GL_BLEND, 0);
        else GL30.glDisablei(GL11.GL_BLEND, 0);
        GL30.glColorMaski(0, red, green, blue, alpha);
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, polygonMode);
        for (int i = 0; i < SWITCHES.length; i++) {
            if ((enabled & (1 << i)) != 0) GL11.glEnable(SWITCHES[i]);
            else GL11.glDisable(SWITCHES[i]);
        }
        for (int i = 0; i < PIXELS.length; i++) {
            GL11.glPixelStorei(PIXELS[i], pixels[i]);
        }
    }
}
