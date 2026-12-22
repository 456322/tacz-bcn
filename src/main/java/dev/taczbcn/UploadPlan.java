package dev.taczbcn;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Read only the IHDR prefix before deciding whether to take ownership of a SimpleTexture. */
record UploadPlan(int width, int height) {
    static final int MAX_BYTES = 256 << 20;
    static final int CHUNK = 1 << 20;

    static UploadPlan read(InputStream source) throws IOException {
        DataInputStream in = new DataInputStream(source);
        if (in.readLong() != 0x89504e470d0a1a0aL || in.readInt() != 13 || in.readInt() != 0x49484452) return null;
        int w = in.readInt(), h = in.readInt();
        if (w <= 0 || h <= 0 || Math.max(w, h) < 1024 || (long) w * h > MAX_BYTES / 4) return null;
        return new UploadPlan(w, h);
    }

    int bytes() {
        return width * height * 4;
    }

    static int nextChunk(int remaining, int allowance, long elapsedNanos, int micros) {
        if (elapsedNanos >= micros * 1000L || allowance <= 0 || remaining <= 0) return 0;
        return Math.min(CHUNK, Math.min(remaining, allowance));
    }
}
