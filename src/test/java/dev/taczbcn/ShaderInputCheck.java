package dev.taczbcn;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL32C.*;

/** Draw a pixel per sampler so the test checks shader-visible RGBA, including alpha. */
final class ShaderInputCheck {
    private ShaderInputCheck() {}

    static int[] sample(int base, int normal, int specular) {
        int previousUnit = glGetInteger(GL_ACTIVE_TEXTURE);
        int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int previousDraw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int previousVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int previousProgram = glGetInteger(GL_CURRENT_PROGRAM);
        int[] viewport = new int[4];
        glGetIntegerv(GL_VIEWPORT, viewport);
        int[] inputs = {base, normal, specular};
        int[] previousTextures = new int[inputs.length];
        String[] names = {"gtexture", "normals", "specular"};
        int[] caps = {GL_BLEND, GL_DEPTH_TEST, GL_SCISSOR_TEST, GL_CULL_FACE, GL_DITHER};
        boolean[] enabled = new boolean[caps.length];
        int fbo = glGenFramebuffers(), target = glGenTextures();
        int vao = glGenVertexArrays(), program = glCreateProgram();
        for (int i = 0; i < caps.length; i++) {
            enabled[i] = glIsEnabled(caps[i]);
            glDisable(caps[i]);
        }
        for (int i = 0; i < inputs.length; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            previousTextures[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
        }
        try {
            attach(program, GL_VERTEX_SHADER, """
                    #version 150
                    void main() {
                        vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);
                        gl_Position = vec4(p, 0.0, 1.0);
                    }
                    """);
            attach(program, GL_FRAGMENT_SHADER, """
                    #version 150
                    uniform sampler2D gtexture, normals, specular;
                    out vec4 color;
                    void main() {
                        vec2 uv = vec2(0.5);
                        vec4 b = texture(gtexture, uv);
                        vec4 n = texture(normals, uv);
                        vec4 s = texture(specular, uv);
                        color = gl_FragCoord.x < 1.0 ? b : (gl_FragCoord.x < 2.0 ? n : s);
                    }
                    """);
            glLinkProgram(program);
            if (glGetProgrami(program, GL_LINK_STATUS) == 0) throw new AssertionError(glGetProgramInfoLog(program));
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindTexture(GL_TEXTURE_2D, target);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 3, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
            glBindFramebuffer(GL_FRAMEBUFFER, fbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target, 0);
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
                throw new AssertionError("Incomplete shader test framebuffer");
            }
            glViewport(0, 0, 3, 1);
            for (int i = 0; i < inputs.length; i++) {
                glActiveTexture(GL_TEXTURE0 + i);
                glBindTexture(GL_TEXTURE_2D, inputs[i]);
                glUniform1i(glGetUniformLocation(program, names[i]), i);
            }
            glDrawArrays(GL_TRIANGLES, 0, 3);
            ByteBuffer pixels = ByteBuffer.allocateDirect(12);
            glReadPixels(0, 0, 3, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
            if (glGetError() != GL_NO_ERROR) throw new AssertionError("GL error while sampling shader inputs");
            return new int[]{pixels.getInt(), pixels.getInt(), pixels.getInt()};
        } finally {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, previousDraw);
            glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            glBindVertexArray(previousVao);
            glUseProgram(previousProgram);
            for (int i = 0; i < inputs.length; i++) {
                glActiveTexture(GL_TEXTURE0 + i);
                glBindTexture(GL_TEXTURE_2D, previousTextures[i]);
            }
            glActiveTexture(previousUnit);
            for (int i = 0; i < caps.length; i++) if (enabled[i]) glEnable(caps[i]);
            glDeleteProgram(program);
            glDeleteVertexArrays(vao);
            glDeleteFramebuffers(fbo);
            glDeleteTextures(target);
        }
    }

    private static void attach(int program, int type, String source) {
        int shader = glCreateShader(type);
        try {
            glShaderSource(shader, source);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) throw new AssertionError(glGetShaderInfoLog(shader));
            glAttachShader(program, shader);
        } finally {
            glDeleteShader(shader);
        }
    }
}
