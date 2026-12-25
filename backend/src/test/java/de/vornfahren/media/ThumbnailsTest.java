package de.vornfahren.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ThumbnailsTest {

    private static final String KEY = "a".repeat(64);

    @TempDir
    Path folder;

    private Thumbnails thumbnails() {
        return new Thumbnails(folder.toString());
    }

    /** links rot, rechts blau, damit man die Drehung sieht */
    private static byte[] picture(String format, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, width / 2, height);
        g.setColor(Color.BLUE);
        g.fillRect(width / 2, 0, width - width / 2, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    private Path file(String name, byte[] content) throws IOException {
        return Files.write(folder.resolve(name), content);
    }

    private static BufferedImage read(byte[] content) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(content));
    }

    @Test
    void largePicturesBecomeSmallOnes() throws IOException {
        for (String format : new String[] {"jpg", "png", "gif", "bmp", "tiff"}) {
            var small = read(thumbnails().of(file("gross." + format, picture(format, 2000, 1000)), null).orElseThrow());
            assertThat(small.getWidth()).as(format).isEqualTo(Thumbnails.EDGE);
            assertThat(small.getHeight()).as(format).isEqualTo(Thumbnails.EDGE / 2);
        }
        var tiny = read(thumbnails().of(file("klein.png", picture("png", 40, 30)), null).orElseThrow());
        assertThat(tiny.getWidth()).as("nicht vergrößert").isEqualTo(40);
    }

    @Test
    void thePictureIsTurnedAsTheCameraNotedIt() throws IOException {
        byte[] jpeg = picture("jpg", 800, 400);
        // EXIF mit Ausrichtung 6: zum Ansehen um 90 Grad im Uhrzeigersinn drehen
        ByteBuffer exif = ByteBuffer.allocate(38);
        exif.putShort((short) 0xFFD8).putShort((short) 0xFFE1).putShort((short) 34)
                .put("Exif\0\0".getBytes(StandardCharsets.US_ASCII))
                .put("MM".getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(8)
                .putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) 6).putShort((short) 0)
                .putInt(0);
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.write(exif.array());
        content.write(jpeg, 2, jpeg.length - 2);
        Path photo = file("hochkant.jpg", content.toByteArray());

        assertThat(Thumbnails.orientation(photo)).isEqualTo(6);
        var small = read(thumbnails().of(photo, null).orElseThrow());
        assertThat(small.getWidth()).isEqualTo(Thumbnails.EDGE / 2);
        assertThat(small.getHeight()).isEqualTo(Thumbnails.EDGE);
        Color top = new Color(small.getRGB(90, 20));
        Color bottom = new Color(small.getRGB(90, 340));
        assertThat(top.getRed()).isGreaterThan(200);
        assertThat(bottom.getBlue()).isGreaterThan(200);
    }

    @Test
    void djvuIsNotShownAsAPicture() {
        Media media = new Media();
        media.setContentType("image/vnd.djvu");
        assertThat(MediaMapper.toDto(media, false).image()).isFalse();
        media.setContentType("image/jpeg");
        assertThat(MediaMapper.toDto(media, false).image()).isTrue();
    }

    @Test
    void aMadeThumbnailIsKeptAndWhatIsNoPictureGivesNone() throws IOException {
        Path original = file("bild.png", picture("png", 500, 500));
        assertThat(thumbnails().of(original, KEY)).isPresent();
        assertThat(folder.resolve("thumbs/aa/" + KEY + ".jpg")).exists();
        Files.delete(original);
        assertThat(thumbnails().of(original, KEY)).as("aus der Ablage").isPresent();

        assertThat(thumbnails().of(file("kaputt.jpg", new byte[] {1, 2, 3}), null)).isEmpty();
    }
}
