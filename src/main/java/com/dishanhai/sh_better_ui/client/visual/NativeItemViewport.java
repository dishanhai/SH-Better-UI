// Author: dishanhai
package com.dishanhai.sh_better_ui.client.visual;

import com.dishanhai.sh_better_ui.client.gui.scaled.GuiStateGuard;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/** Reusable isolated GUI thumbnail for stable item stacks displayed in a navigable viewport. */
public final class NativeItemViewport implements AutoCloseable {
    public record Camera(float yaw, float pitch, float zoom, float panX, float panY) {}

    private TextureTarget target;
    private Camera camera;
    private ItemStack item;
    private final Matrix4f projection = new Matrix4f();

    /** Composite into the caller's GUI clip. The viewport's depth attachment stays private. */
    public void draw(GuiGraphics gui, ItemStack stack, Camera view, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0 || stack.isEmpty()) return;
        var client = Minecraft.getInstance();
        int edge = Math.min(width, height);
        int pixels = Math.min(768, (int) Math.ceil(edge * client.getWindow().getGuiScale()));
        int resolution = Math.max(128, (pixels + 127) / 128 * 128);
        gui.flush();
        if (target == null || target.width < resolution || item != stack || !view.equals(camera)) {
            GuiStateGuard.draw(() -> capture(client, stack, view, resolution));
        }
        GuiStateGuard.draw(() -> composite(gui, x + (width - edge) / 2f, y + (height - edge) / 2f, edge));
    }

    private void capture(Minecraft client, ItemStack stack, Camera view, int resolution) {
        RenderSystem.disableScissor();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(true);
        if (target == null) target = new TextureTarget(resolution, resolution, true, Minecraft.ON_OSX);
        else if (target.width < resolution) target.resize(resolution, resolution, Minecraft.ON_OSX);
        int extent = target.width;
        target.setClearColor(0, 0, 0, 0);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        var previousProjection = RenderSystem.getProjectionMatrix();
        var previousSorting = RenderSystem.getVertexSorting();
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        try {
            RenderSystem.setProjectionMatrix(projection.setOrtho(0, extent, extent, 0, 1000, 21000),
                    VertexSorting.ORTHOGRAPHIC_Z);
            modelView.last().pose().identity().translate(0, 0, -11000);
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            var local = new GuiGraphics(client, client.renderBuffers().bufferSource());
            var pose = local.pose();
            pose.translate(extent * (.5f + view.panX()), extent * (.5f + view.panY()), 0f);
            float scale = extent / 27f * view.zoom();
            pose.scale(scale, scale, scale);
            pose.mulPose(Axis.XP.rotation(view.pitch()));
            pose.mulPose(Axis.YP.rotation(view.yaw()));
            // GUI item rendering adds its own depth offset before the model transform.
            pose.translate(0, 0, -150f);
            local.renderItem(stack, -8, -8);
            local.flush();
            item = stack;
            camera = view;
        } finally {
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, previousSorting);
        }
    }

    private void composite(GuiGraphics gui, float x, float y, float edge) {
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, target.getColorTextureId());
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
        var pose = gui.pose().last().pose();
        var vertices = Tesselator.getInstance().getBuilder();
        vertices.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        vertices.vertex(pose, x, y + edge, 0).uv(0, 0).endVertex();
        vertices.vertex(pose, x + edge, y + edge, 0).uv(1, 0).endVertex();
        vertices.vertex(pose, x + edge, y, 0).uv(1, 1).endVertex();
        vertices.vertex(pose, x, y, 0).uv(0, 1).endVertex();
        BufferUploader.drawWithShader(vertices.end());
    }

    @Override public void close() {
        if (target == null) return;
        GuiStateGuard.draw(target::destroyBuffers);
        target = null;
        item = null;
        camera = null;
    }
}
