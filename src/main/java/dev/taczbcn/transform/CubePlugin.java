package dev.taczbcn.transform;

import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

import static org.objectweb.asm.Opcodes.*;

/**
 * Guard the complete expression polygons[slot] = makeFace(...), including its vertex array.
 * A constructor RETURN injection would still allocate all missing polygons and remapped vertices.
 * Keep TaCZ's own UV, mirror, rotation and compile code. No dependency on AR or a particular loader.
 */
public final class CubePlugin implements IMixinConfigPlugin {
    private static final String MODEL = "com/tacz/guns/client/model/bedrock/";
    private static final String POLYGON = MODEL + "BedrockPolygon";
    private static final String POJO = "com/tacz/guns/client/resource/pojo/model/";
    private static final String UV = POJO + "FaceUVsItem";
    private static final String FACE = "L" + POJO + "FaceItem;";
    private static final String DIRECTION = "net/minecraft/core/Direction";
    private static final String POLICY = "dev/taczbcn/CubeFaces";
    private static final String VERTEX = "L" + MODEL + "BedrockVertex;";
    private static final String QUAD_ARGS = "([" + VERTEX + "FFL" + DIRECTION + ";L" + UV + ";";
    private static final String BOX_ARGS = "([" + VERTEX + "FFFFFFZL" + DIRECTION + ";)V";
    private static final String[] DIRECTIONS = {"EAST", "WEST", "DOWN", "UP", "NORTH", "SOUTH"};

    @Override public void onLoad(String pkg) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) { return true; }
    @Override public void acceptTargets(Set<String> targets, Set<String> other) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode type, String mixin, IMixinInfo info) {}

    @Override
    public void postApply(String name, ClassNode type, String mixin, IMixinInfo info) {
        if (!mixin.endsWith(".CubeBakeMixin")) return;
        boolean perFace = type.name.equals(MODEL + "BedrockCubePerFace");
        if (!perFace && !type.name.equals(MODEL + "BedrockCubeBox")) return;
        String args = perFace ? "(FFFFFFFFFL" + UV + ";" : "(FFFFFFFFFZFF";
        for (MethodNode method : type.methods) {
            if ("<init>".equals(method.name) && (method.desc.equals(args + ")V")
                    || method.desc.equals(args + "Lorg/joml/Matrix4fc;)V"))
                    && patch(type.name, method, perFace)) return;
        }
        System.getLogger("TaCZ BCn").log(System.Logger.Level.WARNING,
                "Unrecognized cube constructor, keeping original faces for " + name);
    }

    private record Store(AbstractInsnNode start, AbstractInsnNode index, FieldInsnNode direction,
                         AbstractInsnNode end) {}

    // Match all six stores before editing anything. A later read for bakeTransform is not a store.
    static boolean patch(String owner, MethodNode ctor, boolean perFace) {
        Store[] stores = new Store[6];
        AbstractInsnNode size = null;
        int seen = 0;
        for (AbstractInsnNode n : ctor.instructions) {
            if (!(n instanceof FieldInsnNode f) || !owner.equals(f.owner) || !"polygons".equals(f.name)
                    || !("[L" + POLYGON + ";").equals(f.desc)) continue;
            if (f.getOpcode() == PUTFIELD) {
                if (size != null || !(n.getPrevious() instanceof TypeInsnNode allocation)
                        || allocation.getOpcode() != ANEWARRAY || !POLYGON.equals(allocation.desc)
                        || !(allocation.getPrevious() instanceof IntInsnNode six)
                        || six.getOpcode() != BIPUSH || six.operand != 6) return false;
                size = six;
                continue;
            }
            if (size == null || f.getOpcode() != GETFIELD || n.getNext() == null) return false;
            int slot = n.getNext().getOpcode() - ICONST_0;
            if (slot < 0 || slot > 5) {
                if (seen == 6 && isBakeTransform(n.getNext())) continue;
                return false;
            }
            if (stores[slot] != null || !(n.getPrevious() instanceof VarInsnNode start)
                    || start.getOpcode() != ALOAD || start.var != 0) return false;
            Store store = matchStore(start, n.getNext(), owner, perFace);
            if (store == null || !DIRECTIONS[slot].equals(store.direction.name)) return false;
            stores[slot] = store;
            seen++;
        }
        if (seen != 6) return false;

        int mask = ctor.maxLocals++;
        ctor.instructions.insertBefore(size, computeMask(stores, perFace, mask));
        ctor.instructions.remove(size);
        for (int slot = 0; slot < 6; slot++) {
            Store store = stores[slot];
            LabelNode skip = new LabelNode();
            InsnList guard = new InsnList();
            guard.add(new VarInsnNode(ILOAD, mask));
            guard.add(new IntInsnNode(BIPUSH, 1 << slot));
            guard.add(new InsnNode(IAND));
            guard.add(new JumpInsnNode(IFEQ, skip));
            ctor.instructions.insertBefore(store.start, guard);
            ctor.instructions.insertBefore(store.index, new VarInsnNode(ILOAD, mask));
            ctor.instructions.insert(store.index, new MethodInsnNode(INVOKESTATIC, POLICY, "index", "(II)I", false));
            ctor.instructions.insert(store.end, skip);
        }
        ctor.maxStack += 8;
        return true;
    }

    private static boolean isBakeTransform(AbstractInsnNode n) {
        if (n.getOpcode() != ALOAD) return false;
        for (n = n.getNext(); n != null; n = n.getNext()) {
            if (n instanceof MethodInsnNode call) {
                return call.getOpcode() == INVOKESTATIC && POLYGON.equals(call.owner)
                        && "bakeTransform".equals(call.name)
                        && ("([L" + POLYGON + ";Lorg/joml/Matrix4fc;[" + VERTEX + ")V").equals(call.desc);
            }
            int op = n.getOpcode();
            if (op != BIPUSH && op != ANEWARRAY && op != ALOAD && op != AASTORE
                    && op != DUP && (op < ICONST_0 || op > ICONST_5)) return false;
        }
        return false;
    }

    private static Store matchStore(AbstractInsnNode start, AbstractInsnNode index, String owner, boolean perFace) {
        FieldInsnNode direction = null;
        for (AbstractInsnNode n = index.getNext(); n != null; n = n.getNext()) {
            if (n instanceof FieldInsnNode field) {
                if (direction != null || field.getOpcode() != GETSTATIC || !DIRECTION.equals(field.owner)
                        || !("L" + DIRECTION + ";").equals(field.desc)) return null;
                direction = field;
            } else if (n instanceof MethodInsnNode call) {
                if (direction == null || n.getNext() == null || n.getNext().getOpcode() != AASTORE) return null;
                if (perFace) {
                    if (call.getOpcode() != INVOKEVIRTUAL || !owner.equals(call.owner)
                            || !"getTexturedQuad".equals(call.name)
                            || !(call.desc.equals(QUAD_ARGS + ")L" + POLYGON + ";")
                            || call.desc.equals(QUAD_ARGS + VERTEX + ")L" + POLYGON + ";"))) return null;
                } else if (call.getOpcode() != INVOKESPECIAL || !POLYGON.equals(call.owner)
                        || !"<init>".equals(call.name) || !BOX_ARGS.equals(call.desc)) return null;
                return new Store(start, index, direction, n.getNext());
            } else if (n.getOpcode() != ALOAD && n.getOpcode() != ILOAD && n.getOpcode() != FLOAD
                    && n.getOpcode() != DUP && n.getOpcode() != NEW && n.getOpcode() != ANEWARRAY
                    && n.getOpcode() != AASTORE && (n.getOpcode() < ICONST_0 || n.getOpcode() > ICONST_5)) {
                return null;
            }
        }
        return null;
    }

    private static InsnList computeMask(Store[] stores, boolean perFace, int mask) {
        InsnList code = new InsnList();
        LabelNode ready = new LabelNode();
        code.add(new IntInsnNode(BIPUSH, 63));
        code.add(new VarInsnNode(ISTORE, mask));
        code.add(new MethodInsnNode(INVOKESTATIC, "dev/taczbcn/TaczBcn", "compactCubesEnabled", "()Z", false));
        code.add(new JumpInsnNode(IFEQ, ready));
        if (perFace) {
            // Use TaCZ's own mapping (notably, the east/west and up/down swaps).
            for (int i = 0; i < stores.length; i++) {
                LabelNode present = new LabelNode();
                code.add(new VarInsnNode(ALOAD, 10));
                code.add(stores[i].direction.clone(null));
                code.add(new MethodInsnNode(INVOKEVIRTUAL, UV, "getFace", "(L" + DIRECTION + ";)" + FACE, false));
                code.add(new FieldInsnNode(GETSTATIC, POJO + "FaceItem", "EMPTY", FACE));
                code.add(new JumpInsnNode(IF_ACMPNE, present));
                code.add(new IincInsnNode(mask, -(1 << i)));
                code.add(present);
            }
        }
        code.add(new VarInsnNode(ILOAD, mask));
        int origin = perFace ? 1 : 3;
        for (int i = 0; i < 7; i++) code.add(new VarInsnNode(FLOAD, origin + i));
        code.add(new MethodInsnNode(INVOKESTATIC, POLICY, "mask", "(IFFFFFFF)I", false));
        code.add(new VarInsnNode(ISTORE, mask));
        code.add(ready);
        code.add(new VarInsnNode(ILOAD, mask));
        code.add(new MethodInsnNode(INVOKESTATIC, POLICY, "count", "(I)I", false));
        return code;
    }
}
