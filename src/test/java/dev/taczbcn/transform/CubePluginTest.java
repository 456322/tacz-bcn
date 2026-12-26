package dev.taczbcn.transform;

import org.junit.Test;
import org.objectweb.asm.tree.*;

import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

public class CubePluginTest {
    private static final String MODEL = "com/tacz/guns/client/model/bedrock/";
    private static final String OWNER = MODEL + "BedrockCubePerFace";
    private static final String POLYGON = MODEL + "BedrockPolygon";
    private static final String VERTEX = MODEL + "BedrockVertex";
    private static final String UV = "com/tacz/guns/client/resource/pojo/model/FaceUVsItem";
    private static final String FACE = "com/tacz/guns/client/resource/pojo/model/FaceItem";
    private static final String DIR = "net/minecraft/core/Direction";
    private static final String INTERMEDIARY_DIR = "net/minecraft/class_2350";
    private static final String[] NAMES = {"EAST", "WEST", "DOWN", "UP", "NORTH", "SOUTH"};
    private static final String[] INTERMEDIARY_NAMES = {
            "field_11034", "field_11039", "field_11033", "field_11036", "field_11043", "field_11035"
    };

    // Reproduce both TaCZ call signatures without a game or a TaCZ test dependency.
    private static MethodNode constructor(boolean legacy) {
        return constructor(legacy, false);
    }

    private static MethodNode constructor(boolean legacy, boolean intermediary) {
        String matrix = legacy ? "" : "Lorg/joml/Matrix4fc;";
        String direction = intermediary ? INTERMEDIARY_DIR : DIR;
        MethodNode m = new MethodNode(ACC_PUBLIC, "<init>", "(FFFFFFFFFL" + UV + ";" + matrix + ")V", null, null);
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        m.visitVarInsn(ALOAD, 0);
        m.visitIntInsn(BIPUSH, 6);
        m.visitTypeInsn(ANEWARRAY, POLYGON);
        m.visitFieldInsn(PUTFIELD, OWNER, "polygons", "[L" + POLYGON + ";");
        if (!legacy) {
            m.visitInsn(ACONST_NULL);
            m.visitVarInsn(ASTORE, 12);
        }
        for (int slot : new int[]{2, 3, 1, 4, 0, 5}) {
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, OWNER, "polygons", "[L" + POLYGON + ";");
            m.visitInsn(ICONST_0 + slot);
            m.visitVarInsn(ALOAD, 0);
            m.visitInsn(ICONST_4);
            m.visitTypeInsn(ANEWARRAY, VERTEX);
            m.visitVarInsn(FLOAD, 8);
            m.visitVarInsn(FLOAD, 9);
            m.visitFieldInsn(GETSTATIC, direction, intermediary ? INTERMEDIARY_NAMES[slot] : NAMES[slot],
                    "L" + direction + ";");
            m.visitVarInsn(ALOAD, 10);
            if (!legacy) m.visitVarInsn(ALOAD, 12);
            m.visitMethodInsn(INVOKEVIRTUAL, OWNER, "getTexturedQuad",
                    "([L" + VERTEX + ";FFL" + direction + ";L" + UV + ";"
                            + (legacy ? "" : "L" + VERTEX + ";") + ")L" + POLYGON + ";", false);
            m.visitInsn(AASTORE);
        }
        m.visitInsn(RETURN);
        m.visitMaxs(10, legacy ? 11 : 13);
        return m;
    }

    @Test
    public void guardsAllSixExpressionsAndAllocatesFromTheMask() {
        for (boolean legacy : new boolean[]{true, false}) {
            MethodNode m = constructor(legacy);
            int locals = m.maxLocals;
            assertTrue(CubePlugin.patch(OWNER, m, true));
            assertEquals(locals + 1, m.maxLocals);
            int guards = 0, indices = 0, allocations = 0, count = 0;
            for (AbstractInsnNode n : m.instructions) {
                if (n instanceof MethodInsnNode call && call.name.equals("index")) indices++;
                if (n instanceof TypeInsnNode type && type.desc.equals(POLYGON)) {
                    assertEquals("count", ((MethodInsnNode) n.getPrevious()).name);
                    count++;
                }
                if (n instanceof JumpInsnNode branch && n.getPrevious().getOpcode() == IAND) {
                    assertEquals(IFEQ, branch.getOpcode());
                    assertEquals(ALOAD, n.getNext().getOpcode());
                    assertEquals(AASTORE, branch.label.getPrevious().getOpcode());
                    assertEquals(locals, ((VarInsnNode) n.getPrevious().getPrevious().getPrevious()).var);
                    guards++;
                }
                if (n instanceof TypeInsnNode type && type.desc.equals(VERTEX)) {
                    assertEquals(++allocations, guards);
                }
            }
            assertEquals(1, count);
            assertEquals(6, guards);
            assertEquals(6, indices);
            assertEquals(6, allocations);
            assertRejectedWithoutEdits(m);
        }
    }

    @Test
    public void rejectsChangesEvenAtTheLastStore() {
        MethodNode m = constructor(true);
        for (AbstractInsnNode n : m.instructions) {
            if (n instanceof FieldInsnNode f && f.name.equals("SOUTH")) f.name = "EAST";
        }
        assertRejectedWithoutEdits(m);
        m = constructor(false);
        m.instructions.remove(m.instructions.getLast().getPrevious());
        assertRejectedWithoutEdits(m);
    }

    @Test
    public void rejectsAnUnrecognizedArrayConsumer() {
        MethodNode m = constructor(false);
        InsnList extra = new InsnList();
        extra.add(new VarInsnNode(ALOAD, 0));
        extra.add(new FieldInsnNode(GETFIELD, OWNER, "polygons", "[L" + POLYGON + ";"));
        extra.add(new VarInsnNode(ALOAD, 11));
        extra.add(new MethodInsnNode(INVOKESTATIC, OWNER, "consume", "([L" + POLYGON + ";Lorg/joml/Matrix4fc;)V", false));
        m.instructions.insertBefore(m.instructions.getLast(), extra);
        assertRejectedWithoutEdits(m);
    }

    @Test
    public void supportsFabricIntermediaryDirectionFieldsAndDescriptors() {
        for (boolean legacy : new boolean[]{true, false}) {
            MethodNode m = constructor(legacy, true);
            int getFaceCalls = 0;
            assertTrue(CubePlugin.patch(OWNER, m, true));
            for (AbstractInsnNode n : m.instructions) {
                if (n instanceof MethodInsnNode call && call.name.equals("getFace")) {
                    getFaceCalls++;
                    assertEquals("(L" + INTERMEDIARY_DIR + ";)L" + FACE + ";",
                            call.desc);
                }
                if (n instanceof MethodInsnNode call && call.name.equals("getTexturedQuad")) {
                    assertTrue(call.desc.contains("L" + INTERMEDIARY_DIR + ";"));
                }
            }
            assertEquals(6, getFaceCalls);
        }
    }

    @Test
    public void rejectsMixedOrMismatchedDirectionNamesWithoutEditing() {
        MethodNode mixed = constructor(true);
        for (AbstractInsnNode n : mixed.instructions) {
            if (n instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC) {
                field.owner = INTERMEDIARY_DIR;
                field.name = INTERMEDIARY_NAMES[2];
                field.desc = "L" + INTERMEDIARY_DIR + ";";
            }
            if (n instanceof MethodInsnNode call && call.name.equals("getTexturedQuad")) {
                // The first store is internally consistent. The second uses a different namespace.
                call.desc = call.desc.replace("L" + DIR + ";", "L" + INTERMEDIARY_DIR + ";");
                break;
            }
        }
        assertRejectedWithoutEdits(mixed);

        MethodNode mismatched = constructor(true, true);
        for (AbstractInsnNode n : mismatched.instructions) {
            if (n instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC) {
                field.name = INTERMEDIARY_NAMES[1];
                break;
            }
        }
        assertRejectedWithoutEdits(mismatched);

        MethodNode unknown = constructor(true, true);
        for (AbstractInsnNode n : unknown.instructions) {
            if (n instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC) {
                field.name = "field_unknown";
                break;
            }
        }
        assertRejectedWithoutEdits(unknown);
    }

    private static void assertRejectedWithoutEdits(MethodNode m) {
        var original = m.instructions.toArray();
        int locals = m.maxLocals, stack = m.maxStack;
        assertFalse(CubePlugin.patch(OWNER, m, true));
        assertArrayEquals(original, m.instructions.toArray());
        assertEquals(locals, m.maxLocals);
        assertEquals(stack, m.maxStack);
    }
}
