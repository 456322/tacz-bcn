package dev.taczbcn;

import org.joml.Vector3f;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Shares baked cube geometry between displays that use the same parsed model.
 *
 * <p>The weakly keyed template is the source POJO identity. Matching model class,
 * version, bone name, cube index, cube type and baked bounds identify cubes made
 * from the same source data. A cube contains immutable geometry only. Per-display
 * bones, animation state and visibility remain owned by each model.</p>
 */
public final class SharedGeometry {
    private static final String CUBE_BOX = "com.tacz.guns.client.model.bedrock.BedrockCubeBox";
    private static final String CUBE_PER_FACE = "com.tacz.guns.client.model.bedrock.BedrockCubePerFace";
    private static final String POLYGON = "com.tacz.guns.client.model.bedrock.BedrockPolygon";
    private static final String VERTEX = "com.tacz.guns.client.model.bedrock.BedrockVertex";
    private static final Map<PojoKey, List<ModelEntry>> MODELS = new HashMap<>();
    private static final ReferenceQueue<Object> EXPIRED_POJOS = new ReferenceQueue<>();
    private static final ClassValue<Field> MODEL_MAP = new ClassValue<>() {
        @Override
        protected Field computeValue(Class<?> type) {
            return field(type, "modelMap");
        }
    };
    private static final ClassValue<Field> MODEL_RENDERER = new ClassValue<>() {
        @Override
        protected Field computeValue(Class<?> type) {
            return field(type, "modelRenderer");
        }
    };
    private static final ClassValue<Field> CUBES = new ClassValue<>() {
        @Override
        protected Field computeValue(Class<?> type) {
            return field(type, "cubes");
        }
    };
    private static final ClassValue<CubeFields> CUBE_FIELDS = new ClassValue<>() {
        @Override
        protected CubeFields computeValue(Class<?> type) {
            return new CubeFields(field(type, "minX"), field(type, "minY"), field(type, "minZ"),
                    field(type, "maxX"), field(type, "maxY"), field(type, "maxZ"), field(type, "polygons"));
        }
    };
    private static final ClassValue<PolygonFields> POLYGON_FIELDS = new ClassValue<>() {
        @Override
        protected PolygonFields computeValue(Class<?> type) {
            return new PolygonFields(field(type, "vertices"), field(type, "normal"));
        }
    };
    private static final ClassValue<VertexFields> VERTEX_FIELDS = new ClassValue<>() {
        @Override
        protected VertexFields computeValue(Class<?> type) {
            return new VertexFields(field(type, "pos"), field(type, "u"), field(type, "v"));
        }
    };
    private static long sharedCubes;

    private SharedGeometry() {}

    /**
     * Called after TaCZ has built one complete model. If a matching model from
     * this exact parsed POJO already exists, replace duplicate cube references.
     */
    public static void shareModel(Object model, Object pojo, Object version) {
        if (!TaczBcn.shareGeometryEnabled() || model == null || pojo == null || version == null) {
            return;
        }
        shareModel(model, pojo, version, true);
    }

    static void shareValidated(Object model, Object pojo, Object version) {
        shareModel(model, pojo, version, false);
    }

    private static void shareModel(Object model, Object pojo, Object version, boolean ordinaryTaczCubesOnly) {
        if (model == null || pojo == null || version == null) {
            return;
        }
        synchronized (MODELS) {
            drainExpired();
            String versionName = String.valueOf(version);
            List<ModelEntry> entries = MODELS.computeIfAbsent(new PojoKey(pojo, EXPIRED_POJOS),
                    unused -> new ArrayList<>(1));
            Object source = null;
            for (Iterator<ModelEntry> it = entries.iterator(); it.hasNext();) {
                ModelEntry entry = it.next();
                Object candidate = entry.model.get();
                if (candidate == null) {
                    it.remove();
                } else if (candidate == model) {
                    return;
                } else if (source == null && candidate.getClass() == model.getClass()
                        && entry.version.equals(versionName)) {
                    source = candidate;
                }
            }
            // Keep alternate weak templates. The first skin to go idle may be the original.
            entries.add(new ModelEntry(new WeakReference<>(model), versionName));
            if (source == null) return;
            try {
                sharedCubes += shareMatchingCubes(source, model, ordinaryTaczCubesOnly);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Unknown layouts or third-party models retain their own geometry.
            }
        }
    }

    /** Release weak template bookkeeping at resource reload. */
    public static void clear() {
        synchronized (MODELS) {
            MODELS.clear();
            while (EXPIRED_POJOS.poll() != null) {
                // Drain old-generation keys.
            }
            sharedCubes = 0;
        }
    }

    static long sharedCubes() {
        synchronized (MODELS) {
            return sharedCubes;
        }
    }

    static int trackedTemplates() {
        synchronized (MODELS) {
            drainExpired();
            return MODELS.size();
        }
    }

    private static long shareMatchingCubes(Object sourceModel, Object targetModel, boolean ordinaryTaczCubesOnly)
            throws ReflectiveOperationException {
        Map<?, ?> sourceBones = (Map<?, ?>) MODEL_MAP.get(sourceModel.getClass()).get(sourceModel);
        Map<?, ?> targetBones = (Map<?, ?>) MODEL_MAP.get(targetModel.getClass()).get(targetModel);
        if (sourceBones == null || targetBones == null) {
            return 0;
        }

        long shared = 0;
        for (Map.Entry<?, ?> entry : targetBones.entrySet()) {
            Object name = entry.getKey();
            Object sourceWrapper = sourceBones.get(name);
            Object targetWrapper = entry.getValue();
            if (sourceWrapper == null || targetWrapper == null) {
                continue;
            }
            Object sourcePart = MODEL_RENDERER.get(sourceWrapper.getClass()).get(sourceWrapper);
            Object targetPart = MODEL_RENDERER.get(targetWrapper.getClass()).get(targetWrapper);
            if (sourcePart == null || targetPart == null) {
                continue;
            }
            @SuppressWarnings("unchecked")
            List<Object> sourceCubes = (List<Object>) CUBES.get(sourcePart.getClass()).get(sourcePart);
            @SuppressWarnings("unchecked")
            List<Object> targetCubes = (List<Object>) CUBES.get(targetPart.getClass()).get(targetPart);
            if (sourceCubes == null || targetCubes == null || sourceCubes.size() != targetCubes.size()) {
                continue;
            }

            for (int i = 0; i < targetCubes.size(); i++) {
                Object sourceCube = sourceCubes.get(i);
                Object targetCube = targetCubes.get(i);
                if (sourceCube == targetCube || !sameBakedCube(sourceCube, targetCube, ordinaryTaczCubesOnly)) {
                    continue;
                }
                targetCubes.set(i, sourceCube);
                shared++;
            }
        }
        return shared;
    }

    private static boolean sameBakedCube(Object left, Object right, boolean ordinaryTaczCubesOnly)
            throws ReflectiveOperationException {
        if (left == null || right == null || left.getClass() != right.getClass()
                || ordinaryTaczCubesOnly && !isOrdinaryTaczCube(left)) {
            return false;
        }
        return geometryMatches(left, right, ordinaryTaczCubesOnly);
    }

    static boolean geometryMatches(Object left, Object right) {
        return geometryMatches(left, right, false);
    }

    private static boolean geometryMatches(Object left, Object right, boolean ordinaryTaczCubesOnly) {
        if (left == null || right == null || left.getClass() != right.getClass()) {
            return false;
        }
        try {
            CubeFields fields = CUBE_FIELDS.get(left.getClass());
            return Float.floatToRawIntBits(fields.minX.getFloat(left)) == Float.floatToRawIntBits(fields.minX.getFloat(right))
                    && Float.floatToRawIntBits(fields.minY.getFloat(left)) == Float.floatToRawIntBits(fields.minY.getFloat(right))
                    && Float.floatToRawIntBits(fields.minZ.getFloat(left)) == Float.floatToRawIntBits(fields.minZ.getFloat(right))
                    && Float.floatToRawIntBits(fields.maxX.getFloat(left)) == Float.floatToRawIntBits(fields.maxX.getFloat(right))
                    && Float.floatToRawIntBits(fields.maxY.getFloat(left)) == Float.floatToRawIntBits(fields.maxY.getFloat(right))
                    && Float.floatToRawIntBits(fields.maxZ.getFloat(left)) == Float.floatToRawIntBits(fields.maxZ.getFloat(right))
                    && samePolygons((Object[]) fields.polygons.get(left), (Object[]) fields.polygons.get(right),
                    ordinaryTaczCubesOnly);
        } catch (ReflectiveOperationException | RuntimeException unsupportedCube) {
            return false;
        }
    }

    static boolean isOrdinaryTaczCube(Object cube) {
        if (cube == null) {
            return false;
        }
        String name = cube.getClass().getName();
        return CUBE_BOX.equals(name) || CUBE_PER_FACE.equals(name);
    }

    private static boolean samePolygons(Object[] left, Object[] right, boolean ordinaryTaczCubesOnly)
            throws ReflectiveOperationException {
        if (left == null || right == null || left.getClass() != right.getClass() || left.length != right.length) {
            return false;
        }
        for (int i = 0; i < left.length; i++) {
            Object a = left[i];
            Object b = right[i];
            if (a == b) {
                continue;
            }
            if (a == null || b == null || a.getClass() != b.getClass()
                    || ordinaryTaczCubesOnly && !POLYGON.equals(a.getClass().getName())) {
                return false;
            }
            PolygonFields polygon = POLYGON_FIELDS.get(a.getClass());
            if (!sameVector(polygon.normal.get(a), polygon.normal.get(b))) {
                return false;
            }
            Object[] av = (Object[]) polygon.vertices.get(a);
            Object[] bv = (Object[]) polygon.vertices.get(b);
            if (av == null || bv == null || av.getClass() != bv.getClass() || av.length != bv.length) {
                return false;
            }
            for (int j = 0; j < av.length; j++) {
                Object va = av[j];
                Object vb = bv[j];
                if (va == vb) {
                    continue;
                }
                if (va == null || vb == null || va.getClass() != vb.getClass()
                        || ordinaryTaczCubesOnly && !VERTEX.equals(va.getClass().getName())) {
                    return false;
                }
                VertexFields vertex = VERTEX_FIELDS.get(va.getClass());
                if (!sameVector(vertex.position.get(va), vertex.position.get(vb))
                        || Float.floatToRawIntBits(vertex.u.getFloat(va))
                        != Float.floatToRawIntBits(vertex.u.getFloat(vb))
                        || Float.floatToRawIntBits(vertex.v.getFloat(va))
                        != Float.floatToRawIntBits(vertex.v.getFloat(vb))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean sameVector(Object left, Object right) {
        if (left == right) return true;
        if (!(left instanceof Vector3f a) || !(right instanceof Vector3f b)
                || a.getClass() != Vector3f.class || b.getClass() != Vector3f.class) return false;
        return Float.floatToRawIntBits(a.x) == Float.floatToRawIntBits(b.x)
                && Float.floatToRawIntBits(a.y) == Float.floatToRawIntBits(b.y)
                && Float.floatToRawIntBits(a.z) == Float.floatToRawIntBits(b.z);
    }

    private static Field field(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Field value = current.getDeclaredField(name);
                value.setAccessible(true);
                return value;
            } catch (NoSuchFieldException ignored) {
                // Search inherited TaCZ fields on specialised model and bone classes.
            } catch (RuntimeException failure) {
                throw new IllegalStateException("Unsupported model geometry field " + type.getName() + "." + name, failure);
            }
        }
        throw new IllegalStateException("Missing model geometry field " + type.getName() + "." + name);
    }

    private static void drainExpired() {
        PojoKey expired;
        while ((expired = (PojoKey) EXPIRED_POJOS.poll()) != null) {
            MODELS.remove(expired);
        }
    }

    private static final class PojoKey extends WeakReference<Object> {
        private final int identityHash;

        private PojoKey(Object pojo, ReferenceQueue<Object> queue) {
            super(pojo, queue);
            identityHash = System.identityHashCode(pojo);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof PojoKey key)) {
                return false;
            }
            Object value = get();
            return value != null && value == key.get();
        }
    }

    private record ModelEntry(WeakReference<Object> model, String version) {}
    private record CubeFields(Field minX, Field minY, Field minZ, Field maxX, Field maxY, Field maxZ,
                              Field polygons) {}
    private record PolygonFields(Field vertices, Field normal) {}
    private record VertexFields(Field position, Field u, Field v) {}
}
