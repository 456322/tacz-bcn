package dev.taczbcn.transform;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.util.jar.JarFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Check actual intermediary bytecode. Optional injections would otherwise fail silently on API drift. */
public final class RefabricatedTest {
    private static final String BASE = "com/tacz/guns/";
    private static final String RESOURCE = BASE + "client/resource/";
    private static final String MODEL = BASE + "client/model/bedrock/";
    private static final String POJO = RESOURCE + "pojo/model/";
    private static final String SCOPE = BASE + "client/renderer/scope/";

    private static ClassNode read(JarFile jar, String name) throws IOException {
        var entry = jar.getJarEntry(name + ".class");
        assertNotNull(name, entry);
        try (var stream = jar.getInputStream(entry)) {
            var type = new ClassNode();
            new ClassReader(stream).accept(type, 0);
            return type;
        }
    }

    private static void method(ClassNode type, String name, String descriptor) {
        assertTrue(type.name + "." + name + descriptor,
                type.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(descriptor)));
    }

    @Test
    public void productionHooksAndCubeTransformsMatch() throws IOException {
        String path = System.getProperty("refabricatedJar");
        assumeNotNull(path);
        try (var jar = new JarFile(path)) {
            method(read(jar, BASE + "resource/GunPackLoader"), "fromZipPath",
                    "(Ljava/nio/file/Path;)L" + BASE + "resource/GunPackLoader$GunPack;");
            var display = read(jar, RESOURCE + "GunDisplayInstance");
            method(display, "create", "(Lnet/minecraft/class_2960;L" + RESOURCE +
                    "pojo/display/gun/GunDisplay;)L" + RESOURCE + "GunDisplayInstance;");
            method(display, "warmUpModel", "()V");
            method(display, "getGunModel", "()L" + BASE + "client/model/BedrockGunModel;");
            assertTrue(read(jar, RESOURCE + "ClientIndexManager").fields.stream()
                    .anyMatch(f -> f.name.equals("GUN_DISPLAY") && f.desc.equals("Ljava/util/Map;")));
            method(read(jar, MODEL + "BedrockModel"), "<init>",
                    "(L" + POJO + "BedrockModelPOJO;L" + POJO + "BedrockVersion;)V");
            var lens = read(jar, SCOPE + "ScopeLensRenderer");
            method(lens, "prepareCapture", "(IILjava/nio/IntBuffer;Lorg/lwjgl/system/MemoryStack;)L" +
                    SCOPE + "ScopeLensRenderer$Capture;");
            method(lens, "close", "()V");
            var thermal = read(jar, SCOPE + "ScopeThermalRenderer");
            method(thermal, "attachSceneDepth", "(III)V");
            method(thermal, "close", "()V");
            for (String name : new String[]{"BedrockCubePerFace", "BedrockCubeBox"}) {
                var cube = read(jar, MODEL + name);
                new CubePlugin().postApply(cube.name, cube, "dev.taczbcn.mixin.CubeBakeMixin", null);
                boolean patched = false;
                for (var ctor : cube.methods) {
                    if (!ctor.name.equals("<init>")) continue;
                    for (var insn : ctor.instructions) {
                        if (insn instanceof org.objectweb.asm.tree.MethodInsnNode call &&
                                call.owner.equals("dev/taczbcn/CubeFaces") && call.name.equals("count")) {
                            patched = true;
                        }
                    }
                }
                assertTrue("No recognized constructor in " + cube.name, patched);
            }
        }
    }
}
