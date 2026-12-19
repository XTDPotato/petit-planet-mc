package xbgd;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

final class FieldRecording {
    private static final int FPS = 60;
    private final Process encoder;
    private final BufferedOutputStream input;
    private final Path output, partial;
    private final ByteBuffer pixels;
    private final int width, height;
    private final long started = System.nanoTime();
    private long frames;

    FieldRecording(Minecraft mc) {
        var target = mc.getMainRenderTarget();
        width = target.width;
        height = target.height;
        pixels = ByteBuffer.allocate(width * height * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        output = Path.of(System.getProperty("xbgd.fieldRecording"));
        partial = output.resolveSibling(output.getFileName() + ".partial.mp4");
        try {
            if (output.getParent() != null) Files.createDirectories(output.getParent());
            encoder = new ProcessBuilder(System.getProperty("xbgd.ffmpeg", "ffmpeg"), "-y", "-loglevel", "error",
                    "-f", "rawvideo", "-pixel_format", "rgba", "-video_size", width + "x" + height,
                    "-framerate", Integer.toString(FPS), "-i", "pipe:0", "-c:v", "libx264", "-threads", "4",
                    "-preset", "ultrafast", "-crf", "18", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                    partial.toString()).redirectError(output.resolveSibling("field-encoder.log").toFile()).start();
            input = new BufferedOutputStream(encoder.getOutputStream());
        } catch (IOException error) {
            throw new IllegalStateException("Could not start recording", error);
        }
    }

    long seconds() {
        return Duration.ofNanos(System.nanoTime() - started).toSeconds();
    }

    void frame(Minecraft mc) {
        var target = mc.getMainRenderTarget();
        long due = (System.nanoTime() - started) * FPS / 1_000_000_000L + 1;
        if (frames >= due) return;
        if (target.width != width || target.height != height || mc.screen != null)
            throw new IllegalStateException("Game window or screen changed during recording");
        try (var image = Screenshot.takeScreenshot(target)) {
            if (frames == 0) pixels.asIntBuffer().put(image.getPixelsRGBA());
            // Retain the last rendered image if a frame arrives late instead of cutting time.
            while (frames + 1 < due) {
                input.write(pixels.array());
                frames++;
            }
            pixels.asIntBuffer().put(image.getPixelsRGBA());
            input.write(pixels.array());
            frames++;
        } catch (IOException error) {
            throw new IllegalStateException("Recording frame failed", error);
        }
    }

    void finish() {
        try {
            input.close();
            if (!encoder.waitFor(25, TimeUnit.SECONDS)) {
                encoder.destroyForcibly();
                throw new IllegalStateException("Video encoding did not finish");
            }
            if (encoder.exitValue() != 0) throw new IllegalStateException("FFmpeg failed: " + encoder.exitValue());
            Files.move(partial, output, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            throw new IllegalStateException("Could not finalize recording", error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while finalizing recording", error);
        }
    }
}
