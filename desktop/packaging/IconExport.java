import fuellog.Icons;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes the app icon (drawn in code by {@link Icons}) as the files installers need, with no image
 * tools: {@code fuel-log.png} (Linux), {@code fuel-log.ico} (Windows) and {@code fuel-log.icns} (macOS).
 *
 * <p>Run with the app classes on the class path:
 * {@code java -cp build/classes packaging/IconExport.java build/icons}
 */
public final class IconExport {
    public static void main(String[] args) throws IOException {
        Path out = Path.of(args.length > 0 ? args[0] : "build/icons");
        Files.createDirectories(out);
        Files.write(out.resolve("fuel-log.png"), png(512));
        Files.write(out.resolve("fuel-log.ico"), ico(new int[] {16, 24, 32, 48, 64, 128, 256}));
        Map<String, Integer> icns = new LinkedHashMap<>();
        // ICNS types holding PNG data: 32, 64, 128, 256, 512 and 1024 pixels.
        icns.put("ic11", 32);
        icns.put("ic12", 64);
        icns.put("ic07", 128);
        icns.put("ic08", 256);
        icns.put("ic09", 512);
        icns.put("ic10", 1024);
        Files.write(out.resolve("fuel-log.icns"), icns(icns));
        System.out.println("Wrote icons to " + out.toAbsolutePath());
    }

    static byte[] png(int size) throws IOException {
        BufferedImage image = Icons.render(size);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    /** A Windows icon with PNG-compressed images (supported since Windows Vista). */
    static byte[] ico(int[] sizes) throws IOException {
        byte[][] images = new byte[sizes.length][];
        int total = 6 + 16 * sizes.length;
        for (int i = 0; i < sizes.length; i++) {
            images[i] = png(sizes[i]);
            total += images[i].length;
        }
        ByteBuffer b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) 0).putShort((short) 1).putShort((short) sizes.length);
        int offset = 6 + 16 * sizes.length;
        for (int i = 0; i < sizes.length; i++) {
            int s = sizes[i] >= 256 ? 0 : sizes[i]; // 0 means 256
            b.put((byte) s).put((byte) s).put((byte) 0).put((byte) 0);
            b.putShort((short) 1).putShort((short) 32);
            b.putInt(images[i].length).putInt(offset);
            offset += images[i].length;
        }
        for (byte[] image : images) b.put(image);
        return b.array();
    }

    /** A macOS icon file: a big-endian header followed by PNG entries. */
    static byte[] icns(Map<String, Integer> entries) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (Map.Entry<String, Integer> e : entries.entrySet()) {
            byte[] image = png(e.getValue());
            body.write(e.getKey().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            body.write(ByteBuffer.allocate(4).putInt(image.length + 8).array());
            body.write(image);
        }
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write("icns".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        file.write(ByteBuffer.allocate(4).putInt(body.size() + 8).array());
        body.writeTo(file);
        return file.toByteArray();
    }
}
