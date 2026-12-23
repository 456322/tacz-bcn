package dev.taczbcn;

import java.io.EOFException;
import java.nio.ByteBuffer;
import java.io.IOException;
import java.io.InputStream;

/** Read only the IHDR prefix before deciding whether to take ownership of a SimpleTexture. */
record UploadPlan(int width, int height) {
    static final int MAX_BYTES = 256 << 20;
    static final int CHUNK = 1 << 20;

    static UploadPlan read(InputStream source) throws IOException {
        byte[] prefix = source.readNBytes(24);
        if (prefix.length != 24) throw new EOFException("Truncated PNG header");
        ByteBuffer in = ByteBuffer.wrap(prefix);
        if (in.getLong() != 0x89504e470d0a1a0aL || in.getInt() != 13 || in.getInt() != 0x49484452) return null;
        int w = in.getInt(), h = in.getInt();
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
