import org.jetbrains.skia.*;
import java.nio.file.*;
public class Fonts {
    static long t; static StringBuilder out = new StringBuilder();
    static void lap(String n) { long now = System.nanoTime(); out.append(String.format("%s=%.2f ", n, (now - t) / 1e6)); t = System.nanoTime(); }
    static Typeface base(byte[] b) { return FontMgr.Companion.getDefault().makeFromData(Data.Companion.makeFromBytes(b, 0, b.length), 0); }
    static Typeface varied(Typeface f, float w, float width) { return f.makeClone(new FontVariation[]{ new FontVariation("wght", w), new FontVariation("wdth", width) }, 0); }
    static void glyph(Typeface f) { Font x = new Font(f, 13f); x.measureTextWidth("Files and layers", null); }
    public static void main(String[] a) throws Exception {
        boolean warm = a[1].equals("warm");
        org.jetbrains.skiko.Library.INSTANCE.load();
        // The JVM's own first steps (classes, natives) are not what is asked.
        varied(Typeface.Companion.makeEmpty(), 400, 100);
        t = System.nanoTime();
        byte[][] b = new byte[4][]; String[] n = {"roboto-flex","jetbrains-mono","source-code-pro","source-code-pro-italic"};
        for (int i = 0; i < 4; i++) b[i] = Files.readAllBytes(java.nio.file.Path.of(a[0], n[i] + ".ttf"));
        lap("read4");
        if (warm) { Thread th = new Thread(() -> { glyph(varied(base(b[0]), 400, 100)); }); th.start(); th.join(); lap("otherThread"); }
        FontMgr m = FontMgr.Companion.getDefault(); lap("manager");
        FontStyleSet s = m.matchFamily("Segoe UI"); if (s.count() > 0) glyph(s.getTypeface(0)); lap("segoe");
        Typeface f = base(b[0]); lap("base1");
        Typeface v = varied(f, 400, 100); lap("clone1");
        glyph(v); lap("measure1");
        for (int i = 2; i <= 6; i++) { f = base(b[0]); lap("base" + i); v = varied(f, 400 + 100 * (i % 4), i > 4 ? 108 : 100); lap("clone" + i); glyph(v); lap("measure" + i); }
        f = base(b[1]); lap("mono"); glyph(varied(f, 400, 100)); lap("monoRest");
        System.out.println((warm ? "warm " : "cold ") + out);
    }
}
