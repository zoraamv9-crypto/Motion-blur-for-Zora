package com.simplemotionblur;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.Mod.EventHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

/**
 * Motion blur without the OpenGL accumulation buffer.
 *
 * Each frame, after the world is drawn and before the HUD:
 *   1. the previous frame is drawn semi-transparently over the current one;
 *   2. the blended result is copied into a second framebuffer for next frame.
 *
 * Only framebuffers, textured quads and alpha blending are used, which
 * gl4es (Pojav / MojoLauncher on Android) supports.
 */
@Mod(modid = MotionBlurMod.MODID, name = "Simple Motion Blur", version = "1.0",
        clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public class MotionBlurMod {

    public static final String MODID = "simplemotionblur";

    /** 0 = off, 1..9 = how much of the previous frame stays visible (10%..90%). */
    public static int strength = 5;

    private static Configuration config;
    private Framebuffer previousFrame;

    @EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        config = new Configuration(event.getSuggestedConfigurationFile());
        strength = config.getInt("strength", Configuration.CATEGORY_GENERAL, 5, 0, 9,
                "0 = off, 1-9 = blur strength");
        if (config.hasChanged()) config.save();
    }

    @EventHandler
    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
        ClientCommandHandler.instance.registerCommand(new MotionBlurCommand());
    }

    public static void setStrength(int value) {
        strength = value;
        config.get(Configuration.CATEGORY_GENERAL, "strength", 5).set(value);
        config.save();
    }

    @SubscribeEvent
    public void onRenderOverlay(RenderGameOverlayEvent.Pre event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;

        Minecraft mc = Minecraft.getMinecraft();
        if (strength <= 0 || mc.theWorld == null || !OpenGlHelper.isFramebufferEnabled()) {
            return;
        }

        Framebuffer main = mc.getFramebuffer();
        int w = main.framebufferWidth;
        int h = main.framebufferHeight;

        // (Re)create the history buffer on first use or after a resize.
        boolean fresh = false;
        if (previousFrame == null
                || previousFrame.framebufferWidth != w
                || previousFrame.framebufferHeight != h) {
            if (previousFrame != null) previousFrame.deleteFramebuffer();
            previousFrame = new Framebuffer(w, h, false);
            previousFrame.setFramebufferFilter(GL11.GL_LINEAR);
            fresh = true;
        }

        boolean depthWasOn = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);

        // Own pixel-space projection; restored afterwards.
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0.0D, w, h, 0.0D, 1000.0D, 3000.0D);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.translate(0.0F, 0.0F, -2000.0F);

        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.disableAlpha();   // alpha test would drop the faint overlay
        GlStateManager.disableLighting();
        GlStateManager.enableTexture2D();

        // 1. Blend last frame over the current frame (main is still bound).
        main.bindFramebuffer(true);
        if (!fresh) {
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(
                    GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
            GlStateManager.colorMask(true, true, true, false);
            drawFramebuffer(previousFrame, w, h, strength / 10.0F);
            GlStateManager.colorMask(true, true, true, true);
        }

        // 2. Copy the blended result into the history buffer.
        previousFrame.bindFramebuffer(true);
        GlStateManager.disableBlend();
        drawFramebuffer(main, w, h, 1.0F);

        // Back to the normal target and state for the HUD.
        main.bindFramebuffer(true);

        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.popMatrix();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.popMatrix();

        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.depthMask(true);
        if (depthWasOn) GlStateManager.enableDepth();
        GlStateManager.enableAlpha();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
                GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
    }

    /** Draws a framebuffer's colour texture as a full-screen quad. */
    private static void drawFramebuffer(Framebuffer fb, int w, int h, float alpha) {
        GlStateManager.bindTexture(fb.framebufferTexture);
        float u = (float) fb.framebufferWidth / (float) fb.framebufferTextureWidth;
        float v = (float) fb.framebufferHeight / (float) fb.framebufferTextureHeight;

        GlStateManager.color(1.0F, 1.0F, 1.0F, alpha);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        // Framebuffer textures are stored bottom-up, hence the flipped v.
        wr.pos(0, h, 0).tex(0, 0).endVertex();
        wr.pos(w, h, 0).tex(u, 0).endVertex();
        wr.pos(w, 0, 0).tex(u, v).endVertex();
        wr.pos(0, 0, 0).tex(0, v).endVertex();
        tessellator.draw();
    }
}
