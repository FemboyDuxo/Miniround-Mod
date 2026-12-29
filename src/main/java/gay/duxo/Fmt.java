package gay.duxo.miniround;

import java.util.Locale;

/** Small number formatting helpers. */
public final class Fmt {
    private Fmt() {}

    /** 1.1 -> "1.1", 2.0 -> "2", 1.3310000001 -> "1.33" (max 2 decimals, no trailing zeros). */
    public static String num(double v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        if (s.contains(".")) {
            s = s.replaceAll("0+$", "");
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}