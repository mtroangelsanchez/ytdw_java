import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Genera packaging/app.ico (16,32,48,256, PNG incrustado) desde src/main/resources/icons/app.svg.
 * Uso (desde programa_download_videos, con el jar ya compilado):
 *   java -cp target\youtube-downloader-2.0.0.jar packaging\MakeIco.java
 */
public class MakeIco {
    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        int[] sizes = {16, 32, 48, 256};
        File svg = new File("src/main/resources/icons/app.svg");
        byte[][] pngs = new byte[sizes.length][];
        for (int i = 0; i < sizes.length; i++) {
            int s = sizes[i];
            FlatSVGIcon icon = new FlatSVGIcon(svg).derive(s, s);
            BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            icon.paintIcon(null, g, 0, 0);
            g.dispose();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bos);
            pngs[i] = bos.toByteArray();
        }
        ByteBuffer head = ByteBuffer.allocate(6 + 16 * sizes.length).order(ByteOrder.LITTLE_ENDIAN);
        head.putShort((short) 0).putShort((short) 1).putShort((short) sizes.length);
        int offset = 6 + 16 * sizes.length;
        for (int i = 0; i < sizes.length; i++) {
            int s = sizes[i];
            head.put((byte) (s >= 256 ? 0 : s)).put((byte) (s >= 256 ? 0 : s)).put((byte) 0).put((byte) 0);
            head.putShort((short) 1).putShort((short) 32);
            head.putInt(pngs[i].length).putInt(offset);
            offset += pngs[i].length;
        }
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream("packaging/app.ico"))) {
            out.write(head.array());
            for (byte[] p : pngs) out.write(p);
        }
        System.out.println("packaging/app.ico generado (" + offset + " bytes)");
    }
}
