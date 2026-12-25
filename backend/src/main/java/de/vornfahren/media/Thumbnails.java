package de.vornfahren.media;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Verkleinerte Vorschaubilder als JPEG, beim ersten Ansehen erzeugt und unter der Prüfsumme des Originals aufgehoben.
 * Große Scans werden schon beim Lesen ausgedünnt, damit sie nicht in voller Größe in den Speicher müssen.
 */
@Component
public class Thumbnails {

    private static final Logger log = LoggerFactory.getLogger(Thumbnails.class);
    /** längste Kante der Vorschau */
    static final int EDGE = 360;
    private static final long MAX_PIXELS = 400_000_000L;
    private static final Set<String> READABLE = Set.of("image/jpeg", "image/png", "image/gif", "image/bmp", "image/tiff");

    private final Path cache;
    /** höchstens zwei zugleich: eine Seite fragt viele auf einmal an */
    private final Semaphore slots = new Semaphore(2);

    public Thumbnails(@Value("${vornfahren.storage.media-dir}") String mediaDir) {
        this.cache = Path.of(mediaDir).toAbsolutePath().normalize().resolve("thumbs");
    }

    static boolean readable(String contentType) {
        return contentType != null && READABLE.contains(contentType);
    }

    /** @param key Prüfsumme des Originals, null wenn unbekannt (dann wird nichts aufgehoben) */
    Optional<byte[]> of(Path original, String key) {
        Path kept = key == null || !key.matches("[0-9a-f]{64}") ? null : cache.resolve(key.substring(0, 2)).resolve(key + ".jpg");
        try {
            if (kept != null && Files.isRegularFile(kept)) {
                return Optional.of(Files.readAllBytes(kept));
            }
            slots.acquireUninterruptibly();
            byte[] made;
            try {
                made = make(original);
            } finally {
                slots.release();
            }
            if (made != null && kept != null) {
                keep(kept, made);
            }
            return Optional.ofNullable(made);
        } catch (IOException | RuntimeException e) {
            // z. B. CMYK-JPEG oder eine beschädigte Datei: dann gibt es eben keine Vorschau
            log.info("Keine Vorschau möglich: {}", e.toString());
            return Optional.empty();
        }
    }

    private static void keep(Path target, byte[] content) throws IOException {
        Files.createDirectories(target.getParent());
        Path part = Files.createTempFile(target.getParent(), "t-", ".part");
        try {
            Files.write(part, content);
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static byte[] make(Path original) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(original.toFile())) {
            var readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * height > MAX_PIXELS) {
                    return null;
                }
                ImageReadParam param = reader.getDefaultReadParam();
                int step = Math.max(1, Math.max(width, height) / (EDGE * 2));
                param.setSourceSubsampling(step, step, 0, 0);
                return jpeg(scale(reader.read(0, param), orientation(original)));
            } finally {
                reader.dispose();
            }
        }
    }

    /** verkleinert auf EDGE, dreht wie vom Aufnahmegerät vermerkt und legt Durchsichtiges auf Weiß */
    private static BufferedImage scale(BufferedImage source, int orientation) {
        double factor = Math.min(1.0, (double) EDGE / Math.max(source.getWidth(), source.getHeight()));
        int w = Math.max(1, (int) Math.round(source.getWidth() * factor));
        int h = Math.max(1, (int) Math.round(source.getHeight() * factor));
        boolean turned = orientation >= 5;
        BufferedImage out = new BufferedImage(turned ? h : w, turned ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        AffineTransform turn = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
        g.transform(turn);
        g.drawImage(source, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private static byte[] jpeg(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        return out.toByteArray();
    }

    /** Die EXIF-Ausrichtung (1–8) eines JPEG; 1, wenn keine vermerkt ist. */
    static int orientation(Path file) {
        try (InputStream raw = Files.newInputStream(file); DataInputStream in = new DataInputStream(new BufferedInputStream(raw))) {
            if (in.readUnsignedShort() != 0xFFD8) {
                return 1;
            }
            while (true) {
                int marker = in.readUnsignedShort();
                int length = in.readUnsignedShort() - 2;
                if ((marker & 0xFF00) != 0xFF00 || marker == 0xFFDA || length < 0) {
                    return 1;
                }
                if (marker == 0xFFE1) {
                    byte[] data = in.readNBytes(length);
                    if (data.length > 14 && new String(data, 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("Exif")) {
                        return fromTiff(java.nio.ByteBuffer.wrap(data, 6, data.length - 6).slice());
                    }
                } else {
                    in.skipNBytes(length);
                }
            }
        } catch (IOException | RuntimeException e) {
            return 1;
        }
    }

    private static int fromTiff(java.nio.ByteBuffer tiff) {
        tiff.order(tiff.get(0) == 'I' ? java.nio.ByteOrder.LITTLE_ENDIAN : java.nio.ByteOrder.BIG_ENDIAN);
        int directory = tiff.getInt(4);
        int entries = tiff.getShort(directory) & 0xFFFF;
        for (int i = 0; i < entries; i++) {
            int entry = directory + 2 + i * 12;
            if ((tiff.getShort(entry) & 0xFFFF) == 0x0112) {
                int value = tiff.getShort(entry + 8);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }
}
