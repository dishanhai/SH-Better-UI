// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.internal;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30.*;

/** Standalone, opt-in driver test. Never opens a visible window or uses the running game. */
public final class GlassCaptureRecoverySmoke {
    private GlassCaptureRecoverySmoke() {}

    public static void main(String[] args) throws InterruptedException {
        if (!glfwInit()) throw new IllegalStateException("No GLFW display available");
        long window = 0;
        try {
            glfwDefaultWindowHints();
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            window = glfwCreateWindow(32, 32, "UUK offscreen recovery test", 0, 0);
            check(window != 0, "no hidden GL 3.2 context");
            glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            System.out.println("GL: " + glGetString(GL_RENDERER) + " / " + glGetString(GL_VERSION));
            exercise();
            System.out.println("PASS: attachment switch, retry, pixel, GL state, per-pass cache, log deduplication");
        } finally {
            if (window != 0) glfwDestroyWindow(window);
            glfwTerminate();
        }
    }

    private static void exercise() throws InterruptedException {
        int fbo = glGenFramebuffers(), texture = glGenTextures();
        int[] errors = {0};
        try (var capture = new GlassSceneCapture((label, error) -> errors[0]++)) {
            glBindTexture(GL_TEXTURE_2D, texture);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 32, 32, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
            glBindFramebuffer(GL_FRAMEBUFFER, fbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
            glViewport(0, 0, 32, 32);
            glClearColor(1, 0, 0, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);  // deliberately split the host bindings
            glEnable(GL_SCISSOR_TEST);
            glScissor(1, 1, 1, 1);

            glDrawBuffer(GL_NONE);
            check(next(capture) == null && errors[0] == 1, "unreadable source was not rejected");
            check(next(capture) == null && errors[0] == 1, "failed passes spam duplicate logs");
            glDrawBuffer(GL_COLOR_ATTACHMENT0);
            var restored = next(capture);
            check(restored != null, "same FBO failed to recover when its draw attachment changed");

            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, 0, 0);
            check(next(capture) == null && errors[0] == 2, "incomplete FBO was not rejected");
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
            long start = System.nanoTime();
            do {
                restored = next(capture);
                if (restored != null) break;
                Thread.sleep(20);
            } while (System.nanoTime() - start < 3_000_000_000L);
            check(restored != null && errors[0] == 2, "reattached source never recovered");
            check(glGetInteger(GL_READ_FRAMEBUFFER_BINDING) == 0
                    && glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) == fbo
                    && glIsEnabled(GL_SCISSOR_TEST), "capture leaked framebuffer/scissor state");
            glBindFramebuffer(GL_READ_FRAMEBUFFER, restored.framebuffer());
            try (var stack = MemoryStack.stackPush()) {
                var pixel = stack.malloc(4);
                glReadPixels(15, 15, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
                check((pixel.get(0) & 255) == 255 && pixel.get(1) == 0 && pixel.get(2) == 0,
                        "snapshot outside host scissor did not preserve source pixels");
            }
            check(glGetError() == GL_NO_ERROR, "unexpected GL error");
        } finally {
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glDeleteFramebuffers(fbo);
            glDeleteTextures(texture);
        }
    }

    private static GlassSceneCapture.Snapshot next(GlassSceneCapture capture) {
        capture.begin();
        try {
            var image = capture.snapshot();
            check(image == capture.snapshot(), "capture repeated inside the same pass");
            return image;
        } finally {
            capture.end();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
