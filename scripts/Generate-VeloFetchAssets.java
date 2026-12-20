import com.downloader.branding.VeloFetchMark;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.ArrayList;

/** Run after compiling the project with target/classes on the classpath. */
public class GenerateVeloFetchAssets {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length == 0 ? "assets" : args[0]);
        Files.createDirectories(out);
        ImageIO.write(VeloFetchMark.image(512), "png", out.resolve("velofetch-icon.png").toFile());
        BufferedImage logo = new BufferedImage(560, 160, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = logo.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        VeloFetchMark.paint(g, 4, 4, 152);
        g.setFont(new Font("Segoe UI", Font.BOLD, 72));
        g.setColor(new Color(0x14213f));
        g.drawString("VeloFetch", 171, 105);
        g.dispose();
        ImageIO.write(logo, "png", out.resolve("velofetch-logo.png").toFile());
        int[] sizes = {16, 24, 32, 48, 64, 128, 256};
        var frames = new ArrayList<byte[]>();
        for (int size : sizes) {
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(VeloFetchMark.image(size), "png", bytes);
            frames.add(bytes.toByteArray());
        }
        var header = ByteBuffer.allocate(6 + 16 * sizes.length).order(ByteOrder.LITTLE_ENDIAN);
        header.putShort((short)0).putShort((short)1).putShort((short)sizes.length);
        int offset = header.capacity();
        for (int i = 0; i < sizes.length; i++) {
            int size = sizes[i], length = frames.get(i).length;
            header.put((byte)(size == 256 ? 0 : size)).put((byte)(size == 256 ? 0 : size));
            header.put((byte)0).put((byte)0).putShort((short)1).putShort((short)32);
            header.putInt(length).putInt(offset); offset += length;
        }
        try (var stream = Files.newOutputStream(out.resolve("velofetch.ico"))) {
            stream.write(header.array());
            for (byte[] frame : frames) stream.write(frame);
        }
    }
}
