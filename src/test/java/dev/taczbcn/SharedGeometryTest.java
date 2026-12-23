package dev.taczbcn;

import org.junit.Test;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.lang.ref.WeakReference;

import static org.junit.Assert.*;

public class SharedGeometryTest {
    @Test
    public void sharesMatchingCubesFromTheSamePojoAndBone() {
        SharedGeometry.clear();
        Object pojo = new Object();
        Model source = model(1, 2, 3, 4);
        Model duplicate = model(1, 2, 3, 4);

        SharedGeometry.shareValidated(source, pojo, "NEW");
        SharedGeometry.shareValidated(duplicate, pojo, "NEW");

        assertSame(cube(source, "root", 0), cube(duplicate, "root", 0));
        assertSame(cube(source, "root", 1), cube(duplicate, "root", 1));
        assertEquals(4, SharedGeometry.sharedCubes());
        assertNotSame(part(source, "root"), part(duplicate, "root"));
        assertNotSame(part(source, "slide"), part(duplicate, "slide"));
    }

    @Test
    public void doesNotShareCubesAcrossDifferentPojos() {
        SharedGeometry.clear();
        Model source = model(1, 2);
        Model duplicate = model(1, 2);

        SharedGeometry.shareValidated(source, new Object(), "NEW");
        SharedGeometry.shareValidated(duplicate, new Object(), "NEW");

        assertNotSame(cube(source, "root", 0), cube(duplicate, "root", 0));
        assertEquals(0, SharedGeometry.sharedCubes());
    }

    @Test
    public void doesNotShareCubesAcrossModelVersions() {
        SharedGeometry.clear();
        Object pojo = new Object();
        Model source = model(1, 2);
        Model duplicate = model(1, 2);

        SharedGeometry.shareValidated(source, pojo, "NEW");
        SharedGeometry.shareValidated(duplicate, pojo, "LEGACY");

        assertNotSame(cube(source, "root", 0), cube(duplicate, "root", 0));
        assertEquals(0, SharedGeometry.sharedCubes());
    }

    @Test
    public void checksCubeBoundsAndKeepsDifferentGeometryIndependent() {
        SharedGeometry.clear();
        Object pojo = new Object();
        Model source = model(1, 2);
        Model duplicate = model(1, 9);

        SharedGeometry.shareValidated(source, pojo, "NEW");
        SharedGeometry.shareValidated(duplicate, pojo, "NEW");

        assertSame(cube(source, "root", 0), cube(duplicate, "root", 0));
        assertNotSame(cube(source, "root", 1), cube(duplicate, "root", 1));
        assertEquals(1, SharedGeometry.sharedCubes());
    }

    @Test
    public void validatesPositionsUvsAndNormalsBitForBit() {
        Cube original = new Cube(1, 0.25f, 0, 1);
        Cube same = new Cube(1, 0.25f, 0, 1);
        Cube differentPosition = new Cube(1, 0.25f, 0, 1.001f);
        Cube differentUv = new Cube(1, 0.251f, 0, 1);
        Cube differentNormal = new Cube(1, 0.25f, 0.001f, 1);

        assertTrue(SharedGeometry.geometryMatches(original, same));
        assertFalse(SharedGeometry.geometryMatches(original, differentPosition));
        assertFalse(SharedGeometry.geometryMatches(original, differentUv));
        assertFalse(SharedGeometry.geometryMatches(original, differentNormal));
    }

    @Test
    public void acceptsOnlyTheTwoStandardTaczCubeClasses() {
        assertFalse(SharedGeometry.isOrdinaryTaczCube(new Cube(1, 0.25f, 0, 1)));
        assertFalse(SharedGeometry.isOrdinaryTaczCube(new Object()));
    }

    @Test
    public void clearStartsANewResourceGeneration() {
        SharedGeometry.clear();
        Object pojo = new Object();
        Model source = model(1);
        SharedGeometry.shareValidated(source, pojo, "NEW");
        SharedGeometry.clear();
        Model duplicate = model(1);

        SharedGeometry.shareValidated(duplicate, pojo, "NEW");

        assertNotSame(cube(source, "root", 0), cube(duplicate, "root", 0));
        assertEquals(0, SharedGeometry.sharedCubes());
    }

    @Test
    public void weakPojoKeysAreDrainedAfterTheSourceIsCollected() throws InterruptedException {
        SharedGeometry.clear();
        WeakReference<Object> pojo = addTemporaryTemplate();
        for (int attempt = 0; attempt < 40 && pojo.get() != null; attempt++) {
            System.gc();
            Thread.sleep(25);
        }

        assertNull(pojo.get());
        assertEquals(0, SharedGeometry.trackedTemplates());
    }

    private static WeakReference<Object> addTemporaryTemplate() {
        Object pojo = new Object();
        SharedGeometry.shareValidated(model(1), pojo, "NEW");
        return new WeakReference<>(pojo);
    }

    private static Model model(float... cubeX) {
        Model model = new Model();
        Part root = new Part();
        for (float x : cubeX) {
            root.cubes.add(new Cube(x, 0.25f, 0, x));
        }
        model.modelMap.put("root", new Wrapper(root));
        model.modelMap.put("slide", new Wrapper(new Part()));
        return model;
    }

    private static Part part(Model model, String name) {
        return ((Wrapper) model.modelMap.get(name)).modelRenderer;
    }

    private static Object cube(Model model, String bone, int index) {
        return part(model, bone).cubes.get(index);
    }

    private static final class Model {
        private final Map<String, Wrapper> modelMap = new HashMap<>();
    }

    private static final class Wrapper {
        private final Part modelRenderer;

        private Wrapper(Part modelRenderer) {
            this.modelRenderer = modelRenderer;
        }
    }

    private static final class Part {
        private final List<Object> cubes = new ArrayList<>();
    }

    private static final class Cube {
        private final float minX;
        private final float minY;
        private final float minZ;
        private final float maxX;
        private final float maxY;
        private final float maxZ;
        private final Polygon[] polygons;

        private Cube(float x, float u, float normalZ, float positionX) {
            minX = x;
            minY = 0;
            minZ = 0;
            maxX = x + 1;
            maxY = 1;
            maxZ = 1;
            Vector3f normal = new Vector3f(0, 0, normalZ == 0 ? 1 : normalZ);
            polygons = new Polygon[]{new Polygon(new Vertex[]{
                    new Vertex(new Vector3f(positionX, 0, 0), u, 0),
                    new Vertex(new Vector3f(positionX + 1, 0, 0), u + 0.1f, 0),
                    new Vertex(new Vector3f(positionX + 1, 1, 0), u + 0.1f, 0.1f),
                    new Vertex(new Vector3f(positionX, 1, 0), u, 0.1f)
            }, normal)};
        }
    }

    private static final class Polygon {
        private final Vertex[] vertices;
        private final Vector3f normal;

        private Polygon(Vertex[] vertices, Vector3f normal) {
            this.vertices = vertices;
            this.normal = normal;
        }
    }

    private static final class Vertex {
        private final Vector3f pos;
        private final float u;
        private final float v;

        private Vertex(Vector3f pos, float u, float v) {
            this.pos = pos;
            this.u = u;
            this.v = v;
        }
    }
}
