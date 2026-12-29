package de.nachbarschaft.cb;

import java.util.HashMap;
import java.util.Map;

// Vosk liefert Zahlen als Woerter, also in Ziffern umwandeln (1 bis 64)
final class Numbers {
    private static final Map<String, Integer> WORDS = new HashMap<>();

    static {
        String[] small = {"eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn",
                "elf", "zwölf", "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn"};
        for (int i = 0; i < small.length; i++) WORDS.put(small[i], i + 1);
        WORDS.put("ein", 1);
        WORDS.put("einen", 1);
        String[] tens = {"zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig"};
        for (int t = 0; t < tens.length; t++) {
            int base = (t + 2) * 10;
            WORDS.put(tens[t], base);
            for (int u = 1; u <= 9 && base + u <= 64; u++) {
                String unit = u == 1 ? "ein" : small[u - 1];
                WORDS.put(unit + "und" + tens[t], base + u);
            }
        }
    }

    static String replace(String text) {
        String[] parts = text.split(" ");
        for (int i = 0; i < parts.length; i++) {
            Integer n = WORDS.get(parts[i]);
            if (n != null) parts[i] = n.toString();
        }
        return String.join(" ", parts);
    }
}
