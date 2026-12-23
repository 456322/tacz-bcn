package dev.taczbcn;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.*;

public class UploadPlanTest {
    private static UploadPlan plan(int w, int h) throws IOException {
        byte[] header = ByteBuffer.allocate(24).putLong(0x89504e470d0a1a0aL).putInt(13)
                .putInt(0x49484452).putInt(w).putInt(h).array();
        return UploadPlan.read(new ByteArrayInputStream(header));
    }

    @Test
    public void validatesActualSourceDimensionsBeforeScheduling() throws IOException {
        assertNull(plan(64, 64));
        assertNull(plan(64, 1));
        assertNull(plan(1023, 1023));
        assertEquals(new UploadPlan(1, 1024), plan(1, 1024));
        assertEquals(1547 * 516 * 4, plan(1547, 516).bytes());
        assertEquals(UploadPlan.MAX_BYTES, plan(8192, 8192).bytes());
        assertNull(plan(8192, 8193));
        assertNull(plan(Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertNull(plan(-1, 4096));
        assertNull(UploadPlan.read(new ByteArrayInputStream(new byte[24])));
        assertThrows(EOFException.class, () -> UploadPlan.read(new ByteArrayInputStream(new byte[4])));
    }

    @Test
    public void respectsBothFrameLimitsAndDoesNotRoundUpTheFinalCopy() {
        assertEquals(0, UploadPlan.nextChunk(21, 1024, 1500000, 1500));
        assertEquals(0, UploadPlan.nextChunk(21, 0, 0, 1500));
        assertEquals(21, UploadPlan.nextChunk(21, 1024, 1499999, 1500));
        assertEquals(16, UploadPlan.nextChunk(21, 16, 0, 1500));
        assertEquals(UploadPlan.CHUNK, UploadPlan.nextChunk(8 << 20, 4 << 20, 0, 1500));
    }

    @Test
    public void previewPreservesRgbaOrderAndDoesNotExceed256OnLongAxis() {
        for (var order : new ByteOrder[]{ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN}) {
            var input = ByteBuffer.allocate(1024 * 4).order(order);
            input.putInt(8, 0x11223344);
            var image = TexturePreparation.preview(input, 1024, 1, false, true);
            assertEquals(256, image.width());
            assertEquals(1, image.height());
            assertEquals(0x11223344, ByteBuffer.wrap(image.data()).order(order).getInt());
            assertEquals(0, input.position());
            assertTrue(image.clamp());
        }
    }
}
